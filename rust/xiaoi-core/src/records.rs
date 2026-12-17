//! 运行日志 / token 用量 / 其他记录 的纯逻辑（零依赖、无 I/O）。
//!
//! 这里承载记录功能的「知识资产」：脱敏规则、JSONL 行编码、日志过滤与分页、
//! 用量分桶聚合、日汇总归档、保留裁剪决策与导出文本拼装。文件读写、文件锁、
//! 原子写与 JNI 胶水留在 Java 侧；本模块只收字符串、吐字符串，可 cargo test 秒级验证。

use std::collections::BTreeMap;

/// 记录 schema 版本。
pub const SCHEMA: i64 = 1;
/// 单条日志消息落盘前的字符上限。
pub const LOG_MSG_MAX_CHARS: usize = 1024;

// ============================================================ JSON 基础

/// JSON 字符串转义（不含两侧引号）。
pub fn json_escape(s: &str) -> String {
    let mut out = String::with_capacity(s.len() + 8);
    for ch in s.chars() {
        match ch {
            '"' => out.push_str("\\\""),
            '\\' => out.push_str("\\\\"),
            '\n' => out.push_str("\\n"),
            '\r' => out.push_str("\\r"),
            '\t' => out.push_str("\\t"),
            c if (c as u32) < 0x20 => out.push_str(&format!("\\u{:04x}", c as u32)),
            c => out.push(c),
        }
    }
    out
}

fn jstr(s: &str) -> String {
    format!("\"{}\"", json_escape(s))
}

fn fmt_money(v: f64) -> String {
    if !v.is_finite() || v <= 0.0 {
        return "0".to_string();
    }
    let rounded = (v * 1_000_000.0).round() / 1_000_000.0;
    format!("{}", rounded)
}

fn truncate_chars(s: &str, max: usize) -> String {
    if max == 0 {
        return String::new();
    }
    if s.chars().count() <= max {
        return s.to_string();
    }
    let mut out: String = s.chars().take(max.saturating_sub(1)).collect();
    out.push('…');
    out
}

// ============================================================ 脱敏

fn starts_with_ci(b: &[u8], i: usize, pat: &[u8]) -> bool {
    if i + pat.len() > b.len() {
        return false;
    }
    b[i..i + pat.len()].eq_ignore_ascii_case(pat)
}

fn is_token_char(c: u8) -> bool {
    c.is_ascii_alphanumeric() || c == b'-' || c == b'_' || c == b'.'
}

fn is_delim(c: u8) -> bool {
    c.is_ascii_whitespace()
        || matches!(
            c,
            b'&' | b',' | b';' | b')' | b']' | b'}' | b'"' | b'\'' | b'<' | b'>'
        )
}

/// 命中 key=value / key: "value" 时返回值区间（不含引号）。
fn match_secret_pair(b: &[u8], i: usize) -> Option<(usize, usize)> {
    if i > 0 && (b[i - 1].is_ascii_alphanumeric() || b[i - 1] == b'_' || b[i - 1] == b'-') {
        return None;
    }
    const KEYS: [&[u8]; 8] = [
        b"api_key",
        b"apikey",
        b"api-key",
        b"access_token",
        b"refresh_token",
        b"token",
        b"secret",
        b"password",
    ];
    let mut klen = 0usize;
    for k in KEYS.iter() {
        if starts_with_ci(b, i, k) {
            klen = k.len();
            break;
        }
    }
    if klen == 0 {
        return None;
    }
    let mut j = i + klen;
    if j < b.len() && (b[j] == b'"' || b[j] == b'\'') {
        j += 1;
    }
    while j < b.len() && b[j] == b' ' {
        j += 1;
    }
    if j >= b.len() || (b[j] != b'=' && b[j] != b':') {
        return None;
    }
    j += 1;
    while j < b.len() && b[j] == b' ' {
        j += 1;
    }
    let quote = if j < b.len() && (b[j] == b'"' || b[j] == b'\'') {
        let q = b[j];
        j += 1;
        Some(q)
    } else {
        None
    };
    let start = j;
    if start >= b.len() {
        return None;
    }
    let mut end = start;
    if let Some(q) = quote {
        while end < b.len() && b[end] != q {
            end += 1;
        }
        if end == start {
            return None;
        }
    } else {
        while end < b.len() && !is_delim(b[end]) && b[end] != b'=' {
            end += 1;
        }
        if end == start {
            return None;
        }
    }
    // 已脱敏占位（`生效 API_KEY = 已设置(125 字符)`）本身不含密钥，保留可读性。
    if b[start..].starts_with("已设置".as_bytes()) {
        return None;
    }
    Some((start, end))
}

/// 记录脱敏：密钥、Bearer、URL 路径与 query 一律抹掉，只留 scheme://host。
///
/// 规则克制且确定，便于单测与排障：被替换成 *** 的文本不会影响诊断价值
/// （日志里真正要看的「生效 BASE_URL = host」仍保留 host）。
pub fn redact(input: &str) -> String {
    let b = input.as_bytes();
    let mut out: Vec<u8> = Vec::with_capacity(b.len());
    let mut i = 0usize;
    while i < b.len() {
        // URL：保留 scheme://authority，其余替换为 /***
        let scheme_len = if starts_with_ci(b, i, b"https://") {
            8
        } else if starts_with_ci(b, i, b"http://") {
            7
        } else {
            0
        };
        if scheme_len > 0 {
            let mut end = i + scheme_len;
            while end < b.len() && !is_delim(b[end]) {
                end += 1;
            }
            let mut cut = i + scheme_len;
            while cut < end && !matches!(b[cut], b'/' | b'?' | b'#') {
                cut += 1;
            }
            out.extend_from_slice(&b[i..cut]);
            if cut < end {
                out.extend_from_slice(b"/***");
            }
            i = end;
            continue;
        }
        // Bearer token
        if starts_with_ci(b, i, b"bearer ") {
            out.extend_from_slice(b"Bearer ***");
            let mut j = i + 7;
            while j < b.len() && !is_delim(b[j]) {
                j += 1;
            }
            i = j;
            continue;
        }
        // sk-xxxx（长度 >= 8 才当作密钥）
        if i + 3 < b.len() && &b[i..i + 3] == b"sk-" {
            let mut j = i + 3;
            while j < b.len() && is_token_char(b[j]) {
                j += 1;
            }
            if j - (i + 3) >= 8 {
                out.extend_from_slice(b"sk-***");
                i = j;
                continue;
            }
        }
        // key=value / key: "value"
        if let Some((val_start, val_end)) = match_secret_pair(b, i) {
            out.extend_from_slice(&b[i..val_start]);
            out.extend_from_slice(b"***");
            i = val_end;
            continue;
        }
        out.push(b[i]);
        i += 1;
    }
    String::from_utf8_lossy(&out).into_owned()
}

// ============================================================ 行编码

fn norm_level(level: &str) -> &'static str {
    match level.trim().chars().next() {
        Some(c) if c.eq_ignore_ascii_case(&'W') => "W",
        Some(c) if c.eq_ignore_ascii_case(&'E') || c.eq_ignore_ascii_case(&'F') => "E",
        _ => "I",
    }
}

fn sanitize_role(role: &str) -> String {
    let mut out = String::new();
    for ch in role.trim().chars() {
        if ch.is_ascii_alphanumeric() || ch == '_' || ch == '-' {
            out.push(ch.to_ascii_lowercase());
        } else if ch == ':' || ch == ' ' || ch == '.' {
            out.push('_');
        }
        if out.len() >= 16 {
            break;
        }
    }
    if out.is_empty() {
        "main".to_string()
    } else {
        out
    }
}

fn normalize_source(source: &str) -> &'static str {
    match source.trim().to_ascii_lowercase().as_str() {
        "router" | "official" => "router",
        "upstream" => "upstream",
        "local" => "local",
        _ => "local",
    }
}

/// 一条日志的 JSONL 行：先脱敏、再截断到 1024 字符。
pub fn log_line(t: i64, role: &str, seq: i64, level: &str, msg: &str) -> String {
    let p = sanitize_role(role);
    let lvl = norm_level(level);
    let clean = truncate_chars(&redact(msg), LOG_MSG_MAX_CHARS);
    format!(
        "{{\"v\":{},\"t\":{},\"p\":{},\"seq\":{},\"lvl\":{},\"msg\":{}}}",
        SCHEMA,
        t,
        jstr(&p),
        seq,
        jstr(lvl),
        jstr(&clean)
    )
}

/// 一条用量明细的 JSONL 行。
#[allow(clippy::too_many_arguments)]
pub fn usage_line(
    t: i64,
    role: &str,
    seq: i64,
    seg: i64,
    source: &str,
    model: &str,
    prompt: i64,
    completion: i64,
    reasoning: i64,
    cached: i64,
    cost: f64,
    cur: &str,
) -> String {
    let p = sanitize_role(role);
    let src = normalize_source(source);
    let md = truncate_chars(model.trim(), 200);
    let currency = {
        let c = cur.trim();
        let c = if c.is_empty() { "CNY" } else { c };
        truncate_chars(c, 8)
    };
    let id = format!("{}-{}-{}", t, p, seq);
    let cost = if cost.is_finite() && cost > 0.0 { cost } else { 0.0 };
    let nn = |v: i64| if v < 0 { 0 } else { v };
    format!(
        "{{\"v\":{},\"t\":{},\"id\":{},\"seg\":{},\"p\":{},\"seq\":{},\"source\":{},\"model\":{},\"prompt\":{},\"completion\":{},\"reasoning\":{},\"cached\":{},\"cost\":{},\"cur\":{}}}",
        SCHEMA,
        t,
        jstr(&id),
        seg,
        jstr(&p),
        seq,
        jstr(src),
        jstr(&md),
        nn(prompt),
        nn(completion),
        nn(reasoning),
        nn(cached),
        fmt_money(cost),
        jstr(&currency)
    )
}

/// 上游账本快照行。
pub fn upstream_line(t: i64, used: f64, remaining: f64, plan: &str, host: &str) -> String {
    let used = if used.is_finite() && used > 0.0 { used } else { 0.0 };
    let remaining = if remaining.is_finite() { remaining } else { -1.0 };
    let p = truncate_chars(plan.trim(), 80);
    let h = truncate_chars(host.trim(), 120);
    format!(
        "{{\"v\":{},\"t\":{},\"used\":{},\"remaining\":{},\"plan\":{},\"host\":{}}}",
        SCHEMA,
        t,
        fmt_money(used),
        fmt_money(if remaining < 0.0 { 0.0 } else { remaining }),
        jstr(&p),
        jstr(&h)
    )
}

/// MCP 工具调用行（只记工具名，不记参数内容）。
pub fn stat_line(t: i64, tool: &str) -> String {
    let name = truncate_chars(tool.trim(), 64);
    format!(
        "{{\"v\":{},\"t\":{},\"tool\":{}}}",
        SCHEMA,
        t,
        jstr(&name)
    )
}

// ============================================================ 微型 JSON 解析

#[derive(Clone, Debug, PartialEq)]
pub enum JVal {
    Null,
    Bool(bool),
    Num(f64),
    Str(String),
    Arr(Vec<JVal>),
    Obj(Vec<(String, JVal)>),
}

struct Parser<'a> {
    b: &'a [u8],
    i: usize,
}

impl<'a> Parser<'a> {
    fn new(s: &'a str) -> Self {
        Parser {
            b: s.as_bytes(),
            i: 0,
        }
    }

    fn parse(&mut self) -> Option<JVal> {
        self.ws();
        let v = self.value()?;
        self.ws();
        if self.i == self.b.len() {
            Some(v)
        } else {
            None
        }
    }

    fn ws(&mut self) {
        while self.i < self.b.len() && self.b[self.i].is_ascii_whitespace() {
            self.i += 1;
        }
    }

    fn value(&mut self) -> Option<JVal> {
        self.ws();
        if self.i >= self.b.len() {
            return None;
        }
        match self.b[self.i] {
            b'{' => self.object(),
            b'[' => self.array(),
            b'"' => self.string().map(JVal::Str),
            b't' => {
                self.lit(b"true")?;
                Some(JVal::Bool(true))
            }
            b'f' => {
                self.lit(b"false")?;
                Some(JVal::Bool(false))
            }
            b'n' => {
                self.lit(b"null")?;
                Some(JVal::Null)
            }
            _ => self.number(),
        }
    }

    fn lit(&mut self, lit: &[u8]) -> Option<()> {
        if self.b[self.i..].starts_with(lit) {
            self.i += lit.len();
            Some(())
        } else {
            None
        }
    }

    fn object(&mut self) -> Option<JVal> {
        self.i += 1;
        let mut out = Vec::new();
        self.ws();
        if self.i < self.b.len() && self.b[self.i] == b'}' {
            self.i += 1;
            return Some(JVal::Obj(out));
        }
        loop {
            self.ws();
            let key = self.string()?;
            self.ws();
            if self.i >= self.b.len() || self.b[self.i] != b':' {
                return None;
            }
            self.i += 1;
            let v = self.value()?;
            out.push((key, v));
            self.ws();
            if self.i >= self.b.len() {
                return None;
            }
            match self.b[self.i] {
                b',' => self.i += 1,
                b'}' => {
                    self.i += 1;
                    return Some(JVal::Obj(out));
                }
                _ => return None,
            }
        }
    }

    fn array(&mut self) -> Option<JVal> {
        self.i += 1;
        let mut out = Vec::new();
        self.ws();
        if self.i < self.b.len() && self.b[self.i] == b']' {
            self.i += 1;
            return Some(JVal::Arr(out));
        }
        loop {
            let v = self.value()?;
            out.push(v);
            self.ws();
            if self.i >= self.b.len() {
                return None;
            }
            match self.b[self.i] {
                b',' => self.i += 1,
                b']' => {
                    self.i += 1;
                    return Some(JVal::Arr(out));
                }
                _ => return None,
            }
        }
    }

    fn string(&mut self) -> Option<String> {
        if self.i >= self.b.len() || self.b[self.i] != b'"' {
            return None;
        }
        self.i += 1;
        let mut out = String::new();
        while self.i < self.b.len() {
            let c = self.b[self.i];
            if c == b'"' {
                self.i += 1;
                return Some(out);
            }
            if c == b'\\' {
                self.i += 1;
                if self.i >= self.b.len() {
                    return None;
                }
                let e = self.b[self.i];
                self.i += 1;
                match e {
                    b'"' => out.push('"'),
                    b'\\' => out.push('\\'),
                    b'/' => out.push('/'),
                    b'b' => out.push('\u{0008}'),
                    b'f' => out.push('\u{000c}'),
                    b'n' => out.push('\n'),
                    b'r' => out.push('\r'),
                    b't' => out.push('\t'),
                    b'u' => {
                        let cp = self.hex4()?;
                        if (0xD800..0xDC00).contains(&cp) {
                            if self.i + 2 <= self.b.len()
                                && self.b[self.i] == b'\\'
                                && self.b[self.i + 1] == b'u'
                            {
                                self.i += 2;
                                let low = self.hex4()?;
                                let combined =
                                    0x10000 + ((cp - 0xD800) << 10) + (low.saturating_sub(0xDC00));
                                out.push(char::from_u32(combined).unwrap_or('\u{fffd}'));
                            } else {
                                out.push('\u{fffd}');
                            }
                        } else {
                            out.push(char::from_u32(cp).unwrap_or('\u{fffd}'));
                        }
                    }
                    _ => return None,
                }
            } else {
                let start = self.i;
                while self.i < self.b.len() && self.b[self.i] != b'"' && self.b[self.i] != b'\\'
                {
                    self.i += 1;
                }
                out.push_str(std::str::from_utf8(&self.b[start..self.i]).ok()?);
            }
        }
        None
    }

    fn hex4(&mut self) -> Option<u32> {
        if self.i + 4 > self.b.len() {
            return None;
        }
        let s = std::str::from_utf8(&self.b[self.i..self.i + 4]).ok()?;
        let v = u32::from_str_radix(s, 16).ok()?;
        self.i += 4;
        Some(v)
    }

    fn number(&mut self) -> Option<JVal> {
        let start = self.i;
        if self.i < self.b.len() && (self.b[self.i] == b'-' || self.b[self.i] == b'+') {
            self.i += 1;
        }
        while self.i < self.b.len()
            && (self.b[self.i].is_ascii_digit()
                || matches!(self.b[self.i], b'.' | b'e' | b'E' | b'-' | b'+'))
        {
            self.i += 1;
        }
        if self.i == start {
            return None;
        }
        let s = std::str::from_utf8(&self.b[start..self.i]).ok()?;
        let v: f64 = s.parse().ok()?;
        Some(JVal::Num(v))
    }
}

fn parse_json(text: &str) -> Option<JVal> {
    Parser::new(text).parse()
}

fn get<'a>(v: &'a JVal, key: &str) -> Option<&'a JVal> {
    match v {
        JVal::Obj(entries) => entries.iter().find(|(k, _)| k == key).map(|(_, val)| val),
        _ => None,
    }
}

fn as_str(v: Option<&JVal>) -> String {
    match v {
        Some(JVal::Str(s)) => s.clone(),
        _ => String::new(),
    }
}

fn as_f64(v: Option<&JVal>) -> f64 {
    match v {
        Some(JVal::Num(n)) => *n,
        Some(JVal::Str(s)) => s.parse().unwrap_or(0.0),
        _ => 0.0,
    }
}

fn as_i64(v: Option<&JVal>) -> i64 {
    match v {
        Some(JVal::Num(n)) => *n as i64,
        Some(JVal::Str(s)) => s.parse().unwrap_or(0),
        _ => 0,
    }
}

fn has_num(v: &JVal, key: &str) -> bool {
    matches!(get(v, key), Some(JVal::Num(_)))
}

#[allow(dead_code)]
fn as_bool(v: Option<&JVal>) -> bool {
    matches!(v, Some(JVal::Bool(true)))
}

// ============================================================ 日期与分桶

fn civil_from_days(z: i64) -> (i64, i64, i64) {
    let z = z + 719468;
    let era = if z >= 0 { z } else { z - 146096 } / 146097;
    let doe = z - era * 146097;
    let yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365;
    let y = yoe + era * 400;
    let doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
    let mp = (5 * doy + 2) / 153;
    let d = doy - (153 * mp + 2) / 5 + 1;
    let m = if mp < 10 { mp + 3 } else { mp - 9 };
    (if m <= 2 { y + 1 } else { y }, m, d)
}

fn days_from_civil(y: i64, m: i64, d: i64) -> i64 {
    let y = if m <= 2 { y - 1 } else { y };
    let era = if y >= 0 { y } else { y - 399 } / 400;
    let yoe = y - era * 400;
    let doy = (153 * (if m > 2 { m - 3 } else { m + 9 }) + 2) / 5 + d - 1;
    let doe = yoe * 365 + yoe / 4 - yoe / 100 + doy;
    era * 146097 + doe - 719468
}

fn day_string_from_day(day: i64) -> String {
    let (y, m, d) = civil_from_days(day);
    format!("{:04}-{:02}-{:02}", y, m, d)
}

fn day_string(t: i64, tz_min: i64) -> String {
    let local = t + tz_min * 60_000;
    day_string_from_day(local.div_euclid(86_400_000))
}

fn bucket_start_end(t: i64, bucket: &str, tz_min: i64) -> (i64, i64) {
    let local = t + tz_min * 60_000;
    let day = local.div_euclid(86_400_000);
    let (start_day, end_day) = match bucket {
        "week" => {
            let ws = day - (day + 3).rem_euclid(7);
            (ws, ws + 7)
        }
        "month" => {
            let (y, m, _) = civil_from_days(day);
            let (ny, nm) = if m == 12 { (y + 1, 1) } else { (y, m + 1) };
            (days_from_civil(y, m, 1), days_from_civil(ny, nm, 1))
        }
        _ => (day, day + 1),
    };
    let off = tz_min * 60_000;
    (start_day * 86_400_000 - off, end_day * 86_400_000 - off)
}

fn bucket_end_from_start(bs: i64, bucket: &str, tz_min: i64) -> i64 {
    let local = bs + tz_min * 60_000;
    let day = local.div_euclid(86_400_000);
    let end_day = match bucket {
        "week" => day + 7,
        "month" => {
            let (y, m, _) = civil_from_days(day);
            let (ny, nm) = if m == 12 { (y + 1, 1) } else { (y, m + 1) };
            days_from_civil(ny, nm, 1)
        }
        _ => day + 1,
    };
    end_day * 86_400_000 - tz_min * 60_000
}

// ============================================================ 日志过滤 / 分页

#[derive(Clone)]
struct LogEntry {
    t: i64,
    p: String,
    seq: i64,
    lvl: String,
    msg: String,
}

impl LogEntry {
    fn id(&self) -> String {
        format!("{}-{}-{}", self.t, self.p, self.seq)
    }
}

fn parse_log_lines(lines: &str) -> Vec<LogEntry> {
    let mut map: BTreeMap<(i64, String, i64), LogEntry> = BTreeMap::new();
    for line in lines.lines() {
        let line = line.trim();
        if line.is_empty() {
            continue;
        }
        let v = match parse_json(line) {
            Some(v) => v,
            None => continue,
        };
        if !matches!(v, JVal::Obj(_)) || !has_num(&v, "t") {
            continue;
        }
        let t = as_i64(get(&v, "t"));
        let p = {
            let s = as_str(get(&v, "p"));
            if s.is_empty() {
                "main".to_string()
            } else {
                s
            }
        };
        let seq = as_i64(get(&v, "seq"));
        let lvl = norm_level(&as_str(get(&v, "lvl"))).to_string();
        let msg = as_str(get(&v, "msg"));
        map.entry((t, p.clone(), seq)).or_insert(LogEntry {
            t,
            p,
            seq,
            lvl,
            msg,
        });
    }
    map.into_values().collect()
}

/// 把游标 id（t-p-seq）拆成可比较的元组。
fn parse_cursor_id(s: &str) -> Option<(i64, String, i64)> {
    let s = s.trim();
    if s.is_empty() {
        return None;
    }
    let mut parts = s.splitn(3, '-');
    let t: i64 = parts.next()?.parse().ok()?;
    let p = parts.next()?.to_string();
    let seq: i64 = parts.next()?.parse().ok()?;
    Some((t, p, seq))
}

/// 日志过滤：返回离目标最近的一页（按时间从旧到新），支持 before 向前翻页。
///
/// 返回 JSON：entries[] + hasMore + nextBefore。
pub fn log_filter(
    lines: &str,
    level: &str,
    q: &str,
    since_ms: i64,
    until_ms: i64,
    before_id: &str,
    limit: usize,
) -> String {
    let want_level = {
        let lv = level.trim();
        if lv.is_empty() {
            "".to_string()
        } else {
            norm_level(lv).to_string()
        }
    };
    let ql = q.trim().to_lowercase();
    let before = parse_cursor_id(before_id);
    let limit = if limit == 0 { 80 } else { limit };

    let mut all: Vec<LogEntry> = parse_log_lines(lines)
        .into_iter()
        .filter(|e| {
            let level_ok = want_level.is_empty() || e.lvl == want_level;
            let time_ok =
                (since_ms <= 0 || e.t >= since_ms) && (until_ms <= 0 || e.t < until_ms);
            let q_ok = ql.is_empty() || e.msg.to_lowercase().contains(&ql);
            let before_ok = match &before {
                Some(c) => &(e.t, e.p.clone(), e.seq) < c,
                None => true,
            };
            level_ok && time_ok && q_ok && before_ok
        })
        .collect();

    let has_more = all.len() > limit;
    let page: Vec<LogEntry> = if has_more {
        all.split_off(all.len() - limit)
    } else {
        all
    };
    let next_before = if has_more {
        page.first().map(|e| e.id()).unwrap_or_default()
    } else {
        String::new()
    };

    let mut s = String::new();
    s.push_str("{\"entries\":[");
    for (i, e) in page.iter().enumerate() {
        if i > 0 {
            s.push(',');
        }
        s.push_str(&format!(
            "{{\"id\":{},\"t\":{},\"p\":{},\"seq\":{},\"lvl\":{},\"msg\":{}}}",
            jstr(&e.id()),
            e.t,
            jstr(&e.p),
            e.seq,
            jstr(&e.lvl),
            jstr(&e.msg)
        ));
    }
    s.push_str(&format!(
        "],\"hasMore\":{},\"nextBefore\":{}}}",
        if has_more { "true" } else { "false" },
        jstr(&next_before)
    ));
    s
}

// ============================================================ 用量解析与聚合

#[derive(Clone)]
struct UsageRow {
    t: i64,
    id: String,
    seg: i64,
    role: String,
    seq: i64,
    source: String,
    model: String,
    prompt: i64,
    completion: i64,
    reasoning: i64,
    cached: i64,
    cost: f64,
    cur: String,
    calls: i64,
    archived: bool,
}

fn parse_usage_lines(lines: &str) -> Vec<UsageRow> {
    let mut out = Vec::new();
    for line in lines.lines() {
        let line = line.trim();
        if line.is_empty() {
            continue;
        }
        let v = match parse_json(line) {
            Some(v) => v,
            None => continue,
        };
        if !matches!(v, JVal::Obj(_)) || !has_num(&v, "t") {
            continue;
        }
        let t = as_i64(get(&v, "t"));
        let role = {
            let s = as_str(get(&v, "p"));
            if s.is_empty() {
                "main".to_string()
            } else {
                s
            }
        };
        let seq = as_i64(get(&v, "seq"));
        let id_field = as_str(get(&v, "id"));
        let id = if id_field.is_empty() {
            format!("{}-{}-{}", t, role, seq)
        } else {
            id_field
        };
        let archived = get(&v, "calls").is_some();
        let source = normalize_source(&as_str(get(&v, "source"))).to_string();
        let model = as_str(get(&v, "model"));
        let calls = {
            let c = as_i64(get(&v, "calls"));
            if archived && c > 0 {
                c
            } else {
                1
            }
        };
        let seg = if has_num(&v, "seg") {
            as_i64(get(&v, "seg"))
        } else {
            -1
        };
        let cur = {
            let c = as_str(get(&v, "cur"));
            if c.is_empty() {
                "CNY".to_string()
            } else {
                c
            }
        };
        out.push(UsageRow {
            t,
            id,
            seg,
            role,
            seq,
            source,
            model,
            prompt: as_i64(get(&v, "prompt")).max(0),
            completion: as_i64(get(&v, "completion")).max(0),
            reasoning: as_i64(get(&v, "reasoning")).max(0),
            cached: as_i64(get(&v, "cached")).max(0),
            cost: as_f64(get(&v, "cost")).max(0.0),
            cur,
            calls,
            archived,
        });
    }
    out
}

#[derive(Default, Clone)]
struct Acc {
    calls: i64,
    prompt: i64,
    completion: i64,
    reasoning: i64,
    cached: i64,
    cost: f64,
}

impl Acc {
    fn add(&mut self, r: &UsageRow) {
        self.calls += r.calls;
        self.prompt += r.prompt;
        self.completion += r.completion;
        self.reasoning += r.reasoning;
        self.cached += r.cached;
        self.cost += r.cost;
    }

    fn fields(&self) -> String {
        format!(
            "\"calls\":{},\"prompt\":{},\"completion\":{},\"reasoning\":{},\"cached\":{},\"cost\":{}",
            self.calls,
            self.prompt,
            self.completion,
            self.reasoning,
            self.cached,
            fmt_money(self.cost)
        )
    }
}

fn source_rank(s: &str) -> i32 {
    match s {
        "local" => 0,
        "router" => 1,
        "official" => 2,
        "upstream" => 3,
        _ => 9,
    }
}

/// 用量聚合。opts：{from,to,tz,seg,bucket,groupBy}。
///
/// 输出 calls/prompt/... + bySource[] + breakdown[] + series[]。
pub fn usage_aggregate(lines: &str, opts_json: &str) -> String {
    let opts = parse_json(opts_json).unwrap_or(JVal::Null);
    let from = as_i64(get(&opts, "from"));
    let to = as_i64(get(&opts, "to"));
    let tz = as_i64(get(&opts, "tz"));
    let seg_filter = if has_num(&opts, "seg") {
        as_i64(get(&opts, "seg"))
    } else {
        -1
    };
    let bucket = {
        let s = as_str(get(&opts, "bucket"));
        if s.is_empty() {
            "day".to_string()
        } else {
            s
        }
    };
    let group_by = {
        let s = as_str(get(&opts, "groupBy"));
        if s.is_empty() {
            "sourceModel".to_string()
        } else {
            s
        }
    };

    let mut total = Acc::default();
    let mut by_source: BTreeMap<String, Acc> = BTreeMap::new();
    let mut breakdown: BTreeMap<String, (String, String, String, i64, Acc)> = BTreeMap::new();
    let mut series: BTreeMap<(i64, String), Acc> = BTreeMap::new();

    for r in parse_usage_lines(lines) {
        if seg_filter >= 0 && r.seg != seg_filter {
            continue;
        }
        if from > 0 && r.t < from {
            continue;
        }
        if to > 0 && r.t >= to {
            continue;
        }
        total.add(&r);
        by_source.entry(r.source.clone()).or_default().add(&r);
        let (bs, _) = bucket_start_end(r.t, &bucket, tz);
        series.entry((bs, r.source.clone())).or_default().add(&r);

        let (key, src_label, model_label, t_label, t_value) = match group_by.as_str() {
            "source" => (r.source.clone(), r.source.clone(), String::new(), String::new(), 0),
            "model" => (r.model.clone(), String::new(), r.model.clone(), String::new(), 0),
            "day" | "week" | "month" => (bs.to_string(), String::new(), String::new(), day_string(bs, tz), bs),
            _ => (
                format!("{}|{}", r.source, r.model),
                r.source.clone(),
                r.model.clone(),
                String::new(),
                0,
            ),
        };
        let entry = breakdown.entry(key).or_insert_with(|| {
            (src_label, model_label, t_label, t_value, Acc::default())
        });
        entry.4.add(&r);
    }

    let mut sources: Vec<(String, Acc)> = by_source.into_iter().collect();
    sources.sort_by(|(a, _), (b, _)| {
        source_rank(a)
            .cmp(&source_rank(b))
            .then_with(|| a.cmp(b))
    });

    let mut rows: Vec<(String, String, String, String, i64, Acc)> = breakdown
        .into_iter()
        .map(|(k, (src, model, label, tv, acc))| (k, src, model, label, tv, acc))
        .collect();
    rows.sort_by(|a, b| b.5.calls.cmp(&a.5.calls).then_with(|| a.0.cmp(&b.0)));

    let mut s = String::new();
    s.push_str(&format!(
        "{{\"calls\":{},\"prompt\":{},\"completion\":{},\"reasoning\":{},\"cached\":{},\"cost\":{},",
        total.calls, total.prompt, total.completion, total.reasoning, total.cached, fmt_money(total.cost)
    ));
    s.push_str("\"bySource\":[");
    for (i, (src, acc)) in sources.iter().enumerate() {
        if i > 0 {
            s.push(',');
        }
        s.push_str(&format!("{{\"source\":{},{}}}", jstr(src), acc.fields()));
    }
    s.push_str("],\"breakdown\":[");
    for (i, (key, src, model, label, tv, acc)) in rows.iter().enumerate() {
        if i > 0 {
            s.push(',');
        }
        let mut item = format!(
            "{{\"key\":{},\"source\":{},\"model\":{},\"label\":{}",
            jstr(key),
            jstr(src),
            jstr(model),
            jstr(label)
        );
        if *tv > 0 {
            item.push_str(&format!(",\"t\":{}", tv));
        }
        item.push(',');
        item.push_str(&acc.fields());
        item.push('}');
        s.push_str(&item);
    }
    s.push_str("],\"series\":[");
    for (i, ((bs, src), acc)) in series.iter().enumerate() {
        if i > 0 {
            s.push(',');
        }
        let be = bucket_end_from_start(*bs, &bucket, tz);
        s.push_str(&format!(
            "{{\"t\":{},\"end\":{},\"source\":{},{}}}",
            bs,
            be,
            jstr(src),
            acc.fields()
        ));
    }
    s.push_str("]}");
    s
}

/// 用量明细分页：按时间倒序（新->旧），cursor 为上一页最后一条的 id。
pub fn usage_detail(lines: &str, opts_json: &str) -> String {
    let opts = parse_json(opts_json).unwrap_or(JVal::Null);
    let from = as_i64(get(&opts, "from"));
    let to = as_i64(get(&opts, "to"));
    let seg_filter = if has_num(&opts, "seg") {
        as_i64(get(&opts, "seg"))
    } else {
        -1
    };
    let cursor = parse_cursor_id(&as_str(get(&opts, "cursor")));
    let limit = {
        let n = as_i64(get(&opts, "limit"));
        if n <= 0 {
            50usize
        } else {
            (n as usize).min(300)
        }
    };

    let mut rows: Vec<UsageRow> = parse_usage_lines(lines)
        .into_iter()
        .filter(|r| {
            !r.archived
                && (seg_filter < 0 || r.seg == seg_filter)
                && (from <= 0 || r.t >= from)
                && (to <= 0 || r.t < to)
                && match &cursor {
                    Some(c) => &(r.t, r.role.clone(), r.seq) < c,
                    None => true,
                }
        })
        .collect();
    rows.sort_by(|a, b| (b.t, &b.role, b.seq).cmp(&(a.t, &a.role, a.seq)));
    let has_more = rows.len() > limit;
    rows.truncate(limit);
    let next_cursor = if has_more {
        rows.last().map(|r| r.id.clone()).unwrap_or_default()
    } else {
        String::new()
    };

    let mut s = String::new();
    s.push_str("{\"entries\":[");
    for (i, r) in rows.iter().enumerate() {
        if i > 0 {
            s.push(',');
        }
        s.push_str(&format!(
            "{{\"id\":{},\"t\":{},\"seg\":{},\"p\":{},\"source\":{},\"model\":{},\"prompt\":{},\"completion\":{},\"reasoning\":{},\"cached\":{},\"cost\":{},\"cur\":{}}}",
            jstr(&r.id),
            r.t,
            r.seg,
            jstr(&r.role),
            jstr(&r.source),
            jstr(&r.model),
            r.prompt,
            r.completion,
            r.reasoning,
            r.cached,
            fmt_money(r.cost),
            jstr(&r.cur)
        ));
    }
    s.push_str(&format!(
        "],\"hasMore\":{},\"nextCursor\":{}}}",
        if has_more { "true" } else { "false" },
        jstr(&next_cursor)
    ));
    s
}

/// 把一批用量明细压成日汇总行（按 日 + segment + 来源 + 模型 聚合）。opts：{tz}。
pub fn usage_archive(lines: &str, opts_json: &str) -> String {
    let opts = parse_json(opts_json).unwrap_or(JVal::Null);
    let tz = as_i64(get(&opts, "tz"));
    let mut groups: BTreeMap<(i64, i64, String, String, String), Acc> = BTreeMap::new();
    for r in parse_usage_lines(lines) {
        if r.archived {
            continue;
        }
        let (day_start, _) = bucket_start_end(r.t, "day", tz);
        groups
            .entry((day_start, r.seg, r.source.clone(), r.model.clone(), r.cur.clone()))
            .or_default()
            .add(&r);
    }
    let mut out = String::new();
    for ((day_start, seg, source, model, cur), acc) in groups {
        if !out.is_empty() {
            out.push('\n');
        }
        out.push_str(&format!(
            "{{\"v\":{},\"t\":{},\"day\":{},\"seg\":{},\"source\":{},\"model\":{},\"calls\":{},\"prompt\":{},\"completion\":{},\"reasoning\":{},\"cached\":{},\"cost\":{},\"cur\":{}}}",
            SCHEMA,
            day_start,
            jstr(&day_string_from_day((day_start + tz * 60_000).div_euclid(86_400_000))),
            seg,
            jstr(&source),
            jstr(&model),
            acc.calls,
            acc.prompt,
            acc.completion,
            acc.reasoning,
            acc.cached,
            fmt_money(acc.cost),
            jstr(&cur)
        ));
    }
    out
}

// ============================================================ 保留裁剪决策

fn parse_num_at(b: &[u8], start: usize, len: usize) -> Option<i64> {
    if start + len > b.len() {
        return None;
    }
    let s = std::str::from_utf8(&b[start..start + len]).ok()?;
    s.parse::<i64>().ok()
}

/// 从文件名里解析日期（YYYY-MM-DD 或 YYYY-MM）-> 自 1970-01-01 起的天数。
fn file_day(path: &str) -> Option<i64> {
    let name = path.rsplit(|c| c == '/' || c == '\\').next().unwrap_or(path);
    let b = name.as_bytes();
    for i in 0..b.len() {
        if i + 7 <= b.len()
            && b[i].is_ascii_digit()
            && b[i + 1].is_ascii_digit()
            && b[i + 2].is_ascii_digit()
            && b[i + 3].is_ascii_digit()
            && b[i + 4] == b'-'
            && b[i + 5].is_ascii_digit()
            && b[i + 6].is_ascii_digit()
        {
            let y = parse_num_at(b, i, 4)?;
            let m = parse_num_at(b, i + 5, 2)?;
            if i + 10 <= b.len()
                && b[i + 7] == b'-'
                && b[i + 8].is_ascii_digit()
                && b[i + 9].is_ascii_digit()
            {
                let d = parse_num_at(b, i + 8, 2)?;
                return Some(days_from_civil(y, m, d));
            }
            return Some(days_from_civil(y, m, 1));
        }
    }
    None
}

/// 保留裁剪决策：只决定删哪些文件，不执行 I/O。
///
/// files：[{path,kind,size,rows}]；opts：{now,tz,logsDays,logsMaxBytes,usageDays,usageMaxRows,dailyDays,upstreamDays,upstreamRows,statsDays}。
/// 输出 {delete:[{path,kind,archive}],droppedFiles,sizeAfter,rowsAfter}。
pub fn retention_plan(files_json: &str, opts_json: &str) -> String {
    let files_val = parse_json(files_json).unwrap_or(JVal::Arr(Vec::new()));
    let opts = parse_json(opts_json).unwrap_or(JVal::Null);
    let now = as_i64(get(&opts, "now"));
    let tz = as_i64(get(&opts, "tz"));
    let param = |key: &str, def: i64| -> i64 {
        if has_num(&opts, key) {
            as_i64(get(&opts, key))
        } else {
            def
        }
    };
    let logs_days = param("logsDays", 7);
    let logs_max_bytes = param("logsMaxBytes", 2 * 1024 * 1024);
    let usage_days = param("usageDays", 90);
    let usage_max_rows = param("usageMaxRows", 20_000);
    let daily_days = param("dailyDays", 366);
    let upstream_days = param("upstreamDays", 90);
    let upstream_rows = param("upstreamRows", 2_000);
    let stats_days = param("statsDays", 120);

    #[derive(Clone)]
    struct Item {
        path: String,
        kind: String,
        size: i64,
        rows: i64,
        day: i64,
    }

    let mut items: Vec<Item> = Vec::new();
    if let JVal::Arr(list) = &files_val {
        for f in list {
            let path = as_str(get(f, "path"));
            if path.is_empty() {
                continue;
            }
            let kind = as_str(get(f, "kind"));
            items.push(Item {
                path: path.clone(),
                kind,
                size: as_i64(get(f, "size")).max(0),
                rows: as_i64(get(f, "rows")).max(0),
                day: file_day(&path).unwrap_or(i64::MAX),
            });
        }
    }

    let today = (now + tz * 60_000).div_euclid(86_400_000);
    let keep_from = |days: i64| today - days + 1;
    let mut deleted: Vec<(String, String, bool)> = Vec::new();

    let mut kept: Vec<Item> = Vec::new();
    for it in items {
        let days = match it.kind.as_str() {
            "log" => logs_days,
            "usage" => usage_days,
            "daily" => daily_days,
            "upstream" => upstream_days,
            "stats" => stats_days,
            _ => i64::MAX,
        };
        let expired = it.day != i64::MAX && it.day < keep_from(days);
        if expired {
            let archive = it.kind == "usage";
            deleted.push((it.path, it.kind, archive));
        } else {
            kept.push(it);
        }
    }

    let enforce = |kind: &str,
                   max: i64,
                   by_rows: bool,
                   kept: &mut Vec<Item>,
                   deleted: &mut Vec<(String, String, bool)>| {
        let mut total: i64 = kept
            .iter()
            .filter(|i| i.kind == kind)
            .map(|i| if by_rows { i.rows } else { i.size })
            .sum();
        if max <= 0 || total <= max {
            return;
        }
        let mut order: Vec<usize> = kept
            .iter()
            .enumerate()
            .filter(|(_, i)| i.kind == kind)
            .map(|(idx, _)| idx)
            .collect();
        order.sort_by(|&a, &b| {
            kept[a]
                .day
                .cmp(&kept[b].day)
                .then_with(|| kept[a].path.cmp(&kept[b].path))
        });
        let mut drop_idx: Vec<usize> = Vec::new();
        for idx in order {
            if total <= max {
                break;
            }
            total -= if by_rows { kept[idx].rows } else { kept[idx].size };
            drop_idx.push(idx);
        }
        drop_idx.sort_unstable();
        drop_idx.reverse();
        for idx in drop_idx {
            let it = kept.remove(idx);
            let archive = it.kind == "usage";
            deleted.push((it.path, it.kind, archive));
        }
    };

    enforce("log", logs_max_bytes, false, &mut kept, &mut deleted);
    enforce("usage", usage_max_rows, true, &mut kept, &mut deleted);
    enforce("upstream", upstream_rows, true, &mut kept, &mut deleted);

    let size_after: i64 = kept.iter().map(|i| i.size).sum();
    let rows_after: i64 = kept.iter().map(|i| i.rows).sum();
    let logs_bytes_after: i64 = kept
        .iter()
        .filter(|i| i.kind == "log")
        .map(|i| i.size)
        .sum();
    let usage_rows_after: i64 = kept
        .iter()
        .filter(|i| i.kind == "usage")
        .map(|i| i.rows)
        .sum();

    let mut s = String::new();
    s.push_str(&format!(
        "{{\"sizeAfter\":{},\"rowsAfter\":{},\"logsBytesAfter\":{},\"usageRowsAfter\":{},\"delete\":[",
        size_after, rows_after, logs_bytes_after, usage_rows_after
    ));
    for (i, (path, kind, archive)) in deleted.iter().enumerate() {
        if i > 0 {
            s.push(',');
        }
        s.push_str(&format!(
            "{{\"path\":{},\"kind\":{},\"archive\":{}}}",
            jstr(path),
            jstr(kind),
            if *archive { "true" } else { "false" }
        ));
    }
    s.push_str("]}");
    s
}

// ============================================================ 导出 Markdown

fn format_local(ms: i64, tz_min: i64) -> String {
    let local = ms + tz_min * 60_000;
    let day = local.div_euclid(86_400_000);
    let rem = local.rem_euclid(86_400_000);
    let (y, m, d) = civil_from_days(day);
    let sec = rem / 1000;
    format!(
        "{:04}-{:02}-{:02} {:02}:{:02}:{:02}",
        y,
        m,
        d,
        sec / 3600,
        (sec % 3600) / 60,
        sec % 60
    )
}

fn one_line(s: &str) -> String {
    s.replace(['\n', '\r'], " ").trim().to_string()
}

/// 拼装导出 Markdown（日志 + 用量汇总/明细）。
///
/// meta：{title,generated,app,sdk,device,tz}；usage_json 为 usage_aggregate 的输出。
pub fn export_markdown(log_lines: &str, usage_json: &str, meta_json: &str) -> String {
    let meta = parse_json(meta_json).unwrap_or(JVal::Null);
    let tz = as_i64(get(&meta, "tz"));
    let title = {
        let s = as_str(get(&meta, "title"));
        if s.is_empty() {
            "小爱plus 记录导出".to_string()
        } else {
            s
        }
    };
    let generated = {
        let s = as_str(get(&meta, "generated"));
        if s.is_empty() {
            format_local(0, tz)
        } else {
            s
        }
    };
    let usage = parse_json(usage_json).unwrap_or(JVal::Null);
    let mut md = String::new();
    md.push_str(&format!("# {}\n\n", redact(&one_line(&title))));
    md.push_str(&format!(
        "> 导出时间：{} · 格式：Markdown\n\n",
        redact(&one_line(&generated))
    ));
    md.push_str("## 1. 环境\n\n");
    for (label, key) in [("应用", "app"), ("SDK", "sdk"), ("设备", "device")] {
        let v = as_str(get(&meta, key));
        if !v.is_empty() {
            md.push_str(&format!("- {}：{}\n", label, redact(&one_line(&v))));
        }
    }
    let note = as_str(get(&meta, "note"));
    if !note.is_empty() {
        md.push_str(&format!("- 说明：{}\n", redact(&one_line(&note))));
    }
    md.push_str("\n## 2. 用量汇总\n\n");
    md.push_str(&format!(
        "- 调用次数：{}\n- 输入 tokens：{}\n- 输出 tokens：{}\n- 思考 tokens：{}\n- 缓存命中 tokens：{}\n- 已知费用：{} 元（只有上游返回成本时才计）\n\n",
        as_i64(get(&usage, "calls")),
        as_i64(get(&usage, "prompt")),
        as_i64(get(&usage, "completion")),
        as_i64(get(&usage, "reasoning")),
        as_i64(get(&usage, "cached")),
        fmt_money(as_f64(get(&usage, "cost")))
    ));
    md.push_str("### 按来源\n\n| 来源 | 调用 | 输入 | 输出 | 思考 | 缓存 | 费用（元） |\n|---|---:|---:|---:|---:|---:|---:|\n");
    if let Some(JVal::Arr(list)) = get(&usage, "bySource") {
        for row in list {
            md.push_str(&format!(
                "| {} | {} | {} | {} | {} | {} | {} |\n",
                redact(&as_str(get(row, "source"))),
                as_i64(get(row, "calls")),
                as_i64(get(row, "prompt")),
                as_i64(get(row, "completion")),
                as_i64(get(row, "reasoning")),
                as_i64(get(row, "cached")),
                fmt_money(as_f64(get(row, "cost")))
            ));
        }
    }
    md.push_str("\n### 按来源与模型\n\n| 来源 | 模型 | 调用 | 输入 | 输出 | 思考 | 缓存 | 费用（元） |\n|---|---|---:|---:|---:|---:|---:|---:|\n");
    if let Some(JVal::Arr(list)) = get(&usage, "breakdown") {
        for row in list {
            md.push_str(&format!(
                "| {} | {} | {} | {} | {} | {} | {} | {} |\n",
                redact(&as_str(get(row, "source"))),
                redact(&as_str(get(row, "model"))),
                as_i64(get(row, "calls")),
                as_i64(get(row, "prompt")),
                as_i64(get(row, "completion")),
                as_i64(get(row, "reasoning")),
                as_i64(get(row, "cached")),
                fmt_money(as_f64(get(row, "cost")))
            ));
        }
    }
    md.push_str("\n### 趋势\n\n| 时间 | 来源 | 调用 | 输入 | 输出 | 费用（元） |\n|---|---|---:|---:|---:|---:|\n");
    if let Some(JVal::Arr(list)) = get(&usage, "series") {
        for row in list {
            let t = as_i64(get(row, "t"));
            md.push_str(&format!(
                "| {} | {} | {} | {} | {} | {} |\n",
                format_local(t, tz),
                redact(&as_str(get(row, "source"))),
                as_i64(get(row, "calls")),
                as_i64(get(row, "prompt")),
                as_i64(get(row, "completion")),
                fmt_money(as_f64(get(row, "cost")))
            ));
        }
    }
    md.push_str("\n## 3. 运行日志\n\n");
    let logs = parse_log_lines(log_lines);
    if logs.is_empty() {
        md.push_str("（没有符合条件的日志）\n");
    } else {
        md.push_str("`\n");
        for e in logs {
            md.push_str(&format!(
                "{} [{}] [{}] {}\n",
                format_local(e.t, tz),
                e.p,
                e.lvl,
                redact(&one_line(&e.msg))
            ));
        }
        md.push_str("`\n");
    }
    md
}

// ============================================================ 测试

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn redact_masks_secrets_and_urls() {
        assert_eq!(redact("key sk-abcdefgh12345 end"), "key sk-*** end");
        assert_eq!(
            redact("Authorization: Bearer abc.def-123"),
            "Authorization: Bearer ***"
        );
        assert_eq!(redact("api_key=plainvalue&x=1"), "api_key=***&x=1");
        assert_eq!(redact("token: \"abc123\""), "token: \"***\"");
        assert_eq!(
            redact("GET https://api.example.com/v1/chat?x=1 ok"),
            "GET https://api.example.com/*** ok"
        );
        assert_eq!(redact("http://host:8080"), "http://host:8080");
        assert_eq!(redact("普通日志，没有密钥"), "普通日志，没有密钥");
        // 文档化的「已设置(N 字符)」占位不能被截断成 `*** 字符)`
        assert_eq!(
            redact("生效 API_KEY = 已设置(125 字符)"),
            "生效 API_KEY = 已设置(125 字符)"
        );
        assert_eq!(
            redact("api_key=已设置(19 字符) ok"),
            "api_key=已设置(19 字符) ok"
        );
        assert_eq!(redact("api_key=realsecret123"), "api_key=***");
    }

    #[test]
    fn log_line_escapes_and_truncates() {
        let line = log_line(1000, "main", 7, "w", "a\"b\\c\napi_key=secret");
        assert!(line.contains("\"p\":\"main\""));
        assert!(line.contains("\"lvl\":\"W\""));
        assert!(line.contains("a\\\"b\\\\c\\napi_key=***"));
        let long = "x".repeat(2000);
        let l = log_line(1, "core", 1, "I", &long);
        assert!(l.len() < 2500);
        let v = parse_json(&l).unwrap();
        let msg = as_str(get(&v, "msg"));
        assert_eq!(msg.chars().count(), LOG_MSG_MAX_CHARS);
        assert!(msg.ends_with('…'));
    }

    #[test]
    fn log_filter_pages_and_filters() {
        let mut lines = String::new();
        for i in 1..=5 {
            lines.push_str(&log_line(
                1000 + i,
                "main",
                i,
                if i % 2 == 0 { "W" } else { "I" },
                if i == 3 { "needle here" } else { "plain" },
            ));
            lines.push('\n');
        }
        let out = log_filter(&lines, "", "", 0, 0, "", 2);
        let v = parse_json(&out).unwrap();
        let entries = match get(&v, "entries") {
            Some(JVal::Arr(a)) => a.clone(),
            _ => vec![],
        };
        assert_eq!(entries.len(), 2);
        assert_eq!(as_i64(get(&entries[0], "seq")), 4);
        assert_eq!(as_i64(get(&entries[1], "seq")), 5);
        assert_eq!(as_bool(get(&v, "hasMore")), true);
        let next = as_str(get(&v, "nextBefore"));
        assert!(!next.is_empty());

        let older = log_filter(&lines, "", "", 0, 0, &next, 5);
        let ov = parse_json(&older).unwrap();
        let oe = match get(&ov, "entries") {
            Some(JVal::Arr(a)) => a.clone(),
            _ => vec![],
        };
        assert_eq!(oe.len(), 3);
        assert_eq!(as_i64(get(&oe[2], "seq")), 3);

        let only_w = log_filter(&lines, "W", "", 0, 0, "", 10);
        let wv = parse_json(&only_w).unwrap();
        let we = match get(&wv, "entries") {
            Some(JVal::Arr(a)) => a.clone(),
            _ => vec![],
        };
        assert_eq!(we.len(), 2);

        let q = log_filter(&lines, "", "NEEDLE", 0, 0, "", 10);
        let qv = parse_json(&q).unwrap();
        let qe = match get(&qv, "entries") {
            Some(JVal::Arr(a)) => a.clone(),
            _ => vec![],
        };
        assert_eq!(qe.len(), 1);
        assert_eq!(as_i64(get(&qe[0], "seq")), 3);
    }

    #[test]
    fn aggregation_buckets_by_day_week_month() {
        let mut lines = String::new();
        // 2026-12-18 10:00 +08:00
        let t1 = 1_797_415_200_000i64;
        lines.push_str(&usage_line(t1, "main", 1, 1, "local", "m1", 10, 20, 0, 0, 0.1, "CNY"));
        lines.push('\n');
        lines.push_str(&usage_line(t1 + 3_600_000, "main", 2, 1, "local", "m2", 5, 5, 0, 1, 0.2, "CNY"));
        lines.push('\n');
        lines.push_str(&usage_line(t1 + 86_400_000, "main", 3, 2, "router", "r", 1, 1, 0, 0, 0.0, "CNY"));
        lines.push('\n');

        let day = usage_aggregate(&lines, "{\"tz\":480,\"bucket\":\"day\",\"seg\":-1}");
        let dv = parse_json(&day).unwrap();
        assert_eq!(as_i64(get(&dv, "calls")), 3);
        assert_eq!(as_i64(get(&dv, "prompt")), 16);
        let series = match get(&dv, "series") {
            Some(JVal::Arr(a)) => a.clone(),
            _ => vec![],
        };
        assert_eq!(series.len(), 2);

        let week = usage_aggregate(&lines, "{\"tz\":480,\"bucket\":\"week\",\"seg\":-1}");
        let wv = parse_json(&week).unwrap();
        let ws = match get(&wv, "series") {
            Some(JVal::Arr(a)) => a.clone(),
            _ => vec![],
        };
        assert_eq!(ws.len(), 2);
        let week_calls: i64 = ws.iter().map(|w| as_i64(get(w, "calls"))).sum();
        assert_eq!(week_calls, 3);

        let month = usage_aggregate(&lines, "{\"tz\":480,\"bucket\":\"month\",\"seg\":2}");
        let mv = parse_json(&month).unwrap();
        assert_eq!(as_i64(get(&mv, "calls")), 1);
        let by_src = match get(&mv, "bySource") {
            Some(JVal::Arr(a)) => a.clone(),
            _ => vec![],
        };
        assert_eq!(by_src.len(), 1);
        assert_eq!(as_str(get(&by_src[0], "source")), "router");
    }

    #[test]
    fn detail_cursor_and_archive() {
        let t = 1_797_415_200_000i64;
        let mut lines = String::new();
        for i in 1..=3 {
            lines.push_str(&usage_line(t + i * 1000, "main", i, 1, "local", "m", 1, 2, 0, 0, 0.0, "CNY"));
            lines.push('\n');
        }
        let page1 = usage_detail(&lines, "{\"limit\":2}");
        let v = parse_json(&page1).unwrap();
        let e = match get(&v, "entries") {
            Some(JVal::Arr(a)) => a.clone(),
            _ => vec![],
        };
        assert_eq!(e.len(), 2);
        assert_eq!(as_i64(get(&e[0], "t")), t + 3000);
        let cur = as_str(get(&v, "nextCursor"));
        assert!(!cur.is_empty());
        let page2 = usage_detail(&lines, &format!("{{\"limit\":2,\"cursor\":\"{}\"}}", cur));
        let v2 = parse_json(&page2).unwrap();
        let e2 = match get(&v2, "entries") {
            Some(JVal::Arr(a)) => a.clone(),
            _ => vec![],
        };
        assert_eq!(e2.len(), 1);
        assert_eq!(as_i64(get(&e2[0], "t")), t + 1000);

        let arch = usage_archive(&lines, "{\"tz\":480}");
        assert_eq!(arch.lines().count(), 1);
        let av = parse_json(arch.lines().next().unwrap()).unwrap();
        assert_eq!(as_i64(get(&av, "calls")), 3);
        assert!(as_str(get(&av, "day")).starts_with("2026-12-"));
    }

    #[test]
    fn retention_plan_deletes_old_and_over_cap() {
        let files = "[{\"path\":\"logs/main-2026-12-01.jsonl\",\"kind\":\"log\",\"size\":10,\"rows\":1},\
{\"path\":\"logs/main-2026-12-17.jsonl\",\"kind\":\"log\",\"size\":1000,\"rows\":1},\
{\"path\":\"logs/main-2026-12-18.jsonl\",\"kind\":\"log\",\"size\":2000,\"rows\":1},\
{\"path\":\"usage/main-2026-09.jsonl\",\"kind\":\"usage\",\"size\":10,\"rows\":5},\
{\"path\":\"daily/2025-01.jsonl\",\"kind\":\"daily\",\"size\":10,\"rows\":1}]";
        let now = 1_797_422_400_000i64;
        let out = retention_plan(
            files,
            &format!(
                "{{\"now\":{},\"tz\":480,\"logsDays\":7,\"logsMaxBytes\":2500,\"usageDays\":90,\"dailyDays\":366}}",
                now
            ),
        );
        let v = parse_json(&out).unwrap();
        let del = match get(&v, "delete") {
            Some(JVal::Arr(a)) => a.clone(),
            _ => vec![],
        };
        let paths: Vec<String> = del.iter().map(|d| as_str(get(d, "path"))).collect();
        assert!(paths.contains(&"logs/main-2026-12-01.jsonl".to_string()));
        assert!(paths.contains(&"logs/main-2026-12-17.jsonl".to_string()));
        assert!(paths.contains(&"daily/2025-01.jsonl".to_string()));
        assert!(paths.contains(&"usage/main-2026-09.jsonl".to_string()));
        assert!(!paths.contains(&"logs/main-2026-12-18.jsonl".to_string()));
        for d in &del {
            if as_str(get(d, "kind")) == "usage" {
                assert_eq!(as_bool(get(d, "archive")), true);
            }
        }
    }

    #[test]
    fn export_markdown_contains_sections_and_redaction() {
        let logs = log_line(1_797_415_200_000, "main", 1, "I", "api_key=sekret ok");
        let usage = usage_aggregate(
            &usage_line(1_797_415_200_000, "main", 1, 1, "local", "m", 10, 20, 0, 0, 0.5, "CNY"),
            "{\"tz\":480}",
        );
        let md = export_markdown(&logs, &usage, "{\"title\":\"t\",\"tz\":480,\"app\":\"1.0.8\"}");
        assert!(md.contains("## 1. 环境"));
        assert!(md.contains("## 2. 用量汇总"));
        assert!(md.contains("## 3. 运行日志"));
        assert!(md.contains("api_key=***"));
        assert!(!md.contains("sekret"));
    }
}
