//! xiaoi-core 的 JNI 桥。
//!
//! # 为什么存在
//!
//! libxposed 要求 hook 入口是 `XposedModule` 的 JVM 子类，所以 hook 本身必须留在
//! Java。但「版本映射表 + 改写决策」这类纯逻辑不需要 JVM，放这里可以用
//! `cargo test` 秒级验证。
//!
//! Java 侧只做三件事：调 `nativeClassFor` 拿类名、`Class.forName`、`hook()`。
//! 判断逻辑全在本 crate，改了映射表不需要重新设计 Java 代码。
//!
//! # 边界设计
//!
//! 所有函数都是**无状态**的：不缓存、不持有 JVM 引用、不做 I/O。
//! 这样 JNI 调用可以安全地发生在任意线程，也不需要处理 `GlobalRef` 生命周期。
//!
//! 字符串一律走 `JString` 进出，避免 Java 侧维护额外的数据结构；
//! 这些调用频率极低（每个进程启动时几次），跨语言开销可以忽略。

use jni::objects::{JClass, JString};
use jni::sys::{jboolean, jdouble, jint, jlong, jstring, JNI_FALSE, JNI_TRUE};
use jni::JNIEnv;

/// 把 Rust 字符串转成 Java String；失败时返回 null（Java 侧需判空）。
fn to_jstring(env: &mut JNIEnv, value: &str) -> jstring {
    match env.new_string(value) {
        Ok(s) => s.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

/// 读 Java String；null 或非法时返回 None。
fn from_jstring(env: &mut JNIEnv, value: &JString) -> Option<String> {
    if value.is_null() {
        return None;
    }
    env.get_string(value).ok().map(|s| s.into())
}

/// `nativeVersion(): String`
///
/// 返回 core 的语义版本，供 Java 侧核对 .so 与 Java 代码是否配套。
#[no_mangle]
pub extern "system" fn Java_plus_xiaoi_sdk_kernel_XiaoiCore_nativeVersion(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    to_jstring(&mut env, xiaoi_core::VERSION)
}

/// `nativeSupportedList(): String`
///
/// 逗号分隔的已适配版本，用于日志与界面展示。
#[no_mangle]
pub extern "system" fn Java_plus_xiaoi_sdk_kernel_XiaoiCore_nativeSupportedList(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    to_jstring(&mut env, &xiaoi_core::supported_list())
}

/// `nativeIsSupported(versionName: String): boolean`
///
/// 精确匹配（含小版本号）。未知版本返回 false，Java 侧应据此放弃安装 hook。
#[no_mangle]
pub extern "system" fn Java_plus_xiaoi_sdk_kernel_XiaoiCore_nativeIsSupported(
    mut env: JNIEnv,
    _class: JClass,
    version: JString,
) -> jboolean {
    match from_jstring(&mut env, &version) {
        Some(v) if xiaoi_core::is_supported(&v) => JNI_TRUE,
        _ => JNI_FALSE,
    }
}

/// `nativeClassFor(versionName: String, slot: Int): String`
///
/// 取某个版本下某个槽位的混淆名；未知版本或越界返回空串。
///
/// `slot` 的取值见 `xiaoi_core::Slot`：0=Config, 1=SystemPrompt, 2=Vision,
/// 3=RequestBuilder, 4=LlmClient, 5=Facade, 6=AgentDefinition, 7=CliService。
#[no_mangle]
pub extern "system" fn Java_plus_xiaoi_sdk_kernel_XiaoiCore_nativeClassFor(
    mut env: JNIEnv,
    _class: JClass,
    version: JString,
    slot: jint,
) -> jstring {
    let name = from_jstring(&mut env, &version)
        .and_then(|v| xiaoi_core::match_exact(&v))
        .map(|p| p.name_by_index(slot as usize))
        .unwrap_or("");
    to_jstring(&mut env, name)
}

/// `nativeConfigTargetCount(versionName: String): Int`
///
/// 模型配置目标数量；旧版约定下为 1，8.4.x 为 2（ModelConfig + n9.a）。
#[no_mangle]
pub extern "system" fn Java_plus_xiaoi_sdk_kernel_XiaoiCore_nativeConfigTargetCount(
    mut env: JNIEnv,
    _class: JClass,
    version: JString,
) -> jint {
    profile(&mut env, &version)
        .map(|p| p.config_target_count() as jint)
        .unwrap_or(0)
}

/// `nativeConfigTargetClass(versionName: String, index: Int): String`
#[no_mangle]
pub extern "system" fn Java_plus_xiaoi_sdk_kernel_XiaoiCore_nativeConfigTargetClass(
    mut env: JNIEnv,
    _class: JClass,
    version: JString,
    index: jint,
) -> jstring {
    let name = if index < 0 {
        ""
    } else {
        profile(&mut env, &version)
            .map(|p| p.config_target_class(index as usize))
            .unwrap_or("")
    };
    to_jstring(&mut env, name)
}

/// `nativeConfigTargetMethod(versionName: String, index: Int, kind: Int): String`
///
/// kind: 0=baseUrl, 1=apiKey, 2=model, 3=providerId。
#[no_mangle]
pub extern "system" fn Java_plus_xiaoi_sdk_kernel_XiaoiCore_nativeConfigTargetMethod(
    mut env: JNIEnv,
    _class: JClass,
    version: JString,
    index: jint,
    kind: jint,
) -> jstring {
    let name = if index < 0 || kind < 0 {
        ""
    } else {
        profile(&mut env, &version)
            .map(|p| p.config_target_method(index as usize, kind as usize))
            .unwrap_or("")
    };
    to_jstring(&mut env, name)
}

/// `nativeVisionMethod(versionName: String): String`
#[no_mangle]
pub extern "system" fn Java_plus_xiaoi_sdk_kernel_XiaoiCore_nativeVisionMethod(
    mut env: JNIEnv,
    _class: JClass,
    version: JString,
) -> jstring {
    let name = profile(&mut env, &version)
        .map(|p| p.vision_method())
        .unwrap_or("");
    to_jstring(&mut env, name)
}

/// `nativeEnsureVersion(versionName: String): String`
///
/// 返回「用于匹配的版本名」：精确命中则回原值，宽松命中回表中的版本名，
/// 都不命中返回空串。让 Java 侧能区分「精确适配」与「仅前缀相似」。
#[no_mangle]
pub extern "system" fn Java_plus_xiaoi_sdk_kernel_XiaoiCore_nativeEnsureVersion(
    mut env: JNIEnv,
    _class: JClass,
    version: JString,
) -> jstring {
    let resolved = from_jstring(&mut env, &version)
        .and_then(|v| {
            xiaoi_core::match_exact(&v)
                .or_else(|| xiaoi_core::match_major_minor(&v))
                .map(|p| p.version_name)
        })
        .unwrap_or("");
    to_jstring(&mut env, resolved)
}

/// `nativeOverride(enabled: Boolean, configured: String): String`
///
/// 决定某个 getter 是否改写：返回目标值，或 null 表示不改写。
///
/// 这是「暂停不等于清空」和「空值不覆盖」两条规则的唯一实现点。
#[no_mangle]
pub extern "system" fn Java_plus_xiaoi_sdk_kernel_XiaoiCore_nativeOverride(
    mut env: JNIEnv,
    _class: JClass,
    enabled: jboolean,
    configured: JString,
) -> jstring {
    let value = from_jstring(&mut env, &configured);
    match xiaoi_core::override_value(enabled != JNI_FALSE, value.as_deref()) {
        Some(v) => to_jstring(&mut env, v),
        None => std::ptr::null_mut(),
    }
}

/// `nativeIsActive(enabled: Boolean, baseUrl: String, model: String): Boolean`
///
/// 整体是否生效：显式开启且端点、模型齐全。
#[no_mangle]
pub extern "system" fn Java_plus_xiaoi_sdk_kernel_XiaoiCore_nativeIsActive(
    mut env: JNIEnv,
    _class: JClass,
    enabled: jboolean,
    base_url: JString,
    model: JString,
) -> jboolean {
    let b = from_jstring(&mut env, &base_url);
    let m = from_jstring(&mut env, &model);
    if xiaoi_core::is_active(enabled != JNI_FALSE, b.as_deref(), m.as_deref()) {
        JNI_TRUE
    } else {
        JNI_FALSE
    }
}

/// `nativeSlotCount(): Int`
///
/// 槽位总数，让 Java 侧不用硬编码 8。
#[no_mangle]
pub extern "system" fn Java_plus_xiaoi_sdk_kernel_XiaoiCore_nativeSlotCount(
    _env: JNIEnv,
    _class: JClass,
) -> jint {
    xiaoi_core::Slot::COUNT as jint
}

/// `nativeSupportsVision(enabled: Boolean): Boolean`
///
/// 第三方模型是否支持看图。暂停态返回 false，让小爱保留它自己的判断。
#[no_mangle]
pub extern "system" fn Java_plus_xiaoi_sdk_kernel_XiaoiCore_nativeSupportsVision(
    _env: JNIEnv,
    _class: JClass,
    enabled: jboolean,
) -> jboolean {
    if xiaoi_core::supports_vision(enabled != JNI_FALSE) {
        JNI_TRUE
    } else {
        JNI_FALSE
    }
}

/// `nativeProviderId(enabled: Boolean, marker: Boolean, id: String): String`
///
/// 请求头 `X-Model-Provider-Id` 的取值；null 表示不改写。
#[no_mangle]
pub extern "system" fn Java_plus_xiaoi_sdk_kernel_XiaoiCore_nativeProviderId(
    mut env: JNIEnv,
    _class: JClass,
    enabled: jboolean,
    marker: jboolean,
    id: JString,
) -> jstring {
    let id = from_jstring(&mut env, &id);
    match xiaoi_core::provider_id(
        enabled != JNI_FALSE,
        marker != JNI_FALSE,
        id.as_deref(),
    ) {
        Some(v) => to_jstring(&mut env, v),
        None => std::ptr::null_mut(),
    }
}

/// `nativePromptMerge(current: String, addition: String, mode: String): String`
///
/// 幂等合并系统提示词；原样返回时 Java 侧可直接跳过 setResult。
#[no_mangle]
pub extern "system" fn Java_plus_xiaoi_sdk_kernel_XiaoiCore_nativePromptMerge(
    mut env: JNIEnv,
    _class: JClass,
    current: JString,
    addition: JString,
    mode: JString,
) -> jstring {
    let current = from_jstring(&mut env, &current).unwrap_or_default();
    let addition = from_jstring(&mut env, &addition).unwrap_or_default();
    let mode = from_jstring(&mut env, &mode).unwrap_or_default();
    let merged = xiaoi_core::prompt_merge(&current, &addition, &mode);
    to_jstring(&mut env, &merged)
}

/// `nativePromptRender(text, date, time, model, device): String`
///
/// 渲染提示词模板里的 `{{date}}/{{time}}/{{model}}/{{device}}`。
/// 一次性扫描，未知占位符原样保留。
#[no_mangle]
pub extern "system" fn Java_plus_xiaoi_sdk_kernel_XiaoiCore_nativePromptRender(
    mut env: JNIEnv,
    _class: JClass,
    text: JString,
    date: JString,
    time: JString,
    model: JString,
    device: JString,
) -> jstring {
    let text = from_jstring(&mut env, &text).unwrap_or_default();
    let date = from_jstring(&mut env, &date).unwrap_or_default();
    let time = from_jstring(&mut env, &time).unwrap_or_default();
    let model = from_jstring(&mut env, &model).unwrap_or_default();
    let device = from_jstring(&mut env, &device).unwrap_or_default();
    let vars = xiaoi_core::PromptVars {
        date: &date,
        time: &time,
        model: &model,
        device: &device,
    };
    to_jstring(&mut env, &xiaoi_core::prompt_render(&text, &vars))
}

/// `nativePromptExitCount(versionName: String): Int`
///
/// 该版本的系统提示词注入出口数量；未知版本返回 0。
#[no_mangle]
pub extern "system" fn Java_plus_xiaoi_sdk_kernel_XiaoiCore_nativePromptExitCount(
    mut env: JNIEnv,
    _class: JClass,
    version: JString,
) -> jint {
    profile(&mut env, &version)
        .map(|p| p.prompt_exits().len() as jint)
        .unwrap_or(0)
}

/// `nativePromptExitClass(versionName: String, index: Int): String`
///
/// 第 `index` 个出口的类名；越界或未知版本返回空串。
#[no_mangle]
pub extern "system" fn Java_plus_xiaoi_sdk_kernel_XiaoiCore_nativePromptExitClass(
    mut env: JNIEnv,
    _class: JClass,
    version: JString,
    index: jint,
) -> jstring {
    let name = prompt_exit(&mut env, &version, index)
        .map(|(class, _)| class)
        .unwrap_or("");
    to_jstring(&mut env, name)
}

/// `nativePromptExitMethod(versionName: String, index: Int): String`
///
/// 第 `index` 个出口的方法名；越界或未知版本返回空串。
#[no_mangle]
pub extern "system" fn Java_plus_xiaoi_sdk_kernel_XiaoiCore_nativePromptExitMethod(
    mut env: JNIEnv,
    _class: JClass,
    version: JString,
    index: jint,
) -> jstring {
    let name = prompt_exit(&mut env, &version, index)
        .map(|(_, method)| method)
        .unwrap_or("");
    to_jstring(&mut env, name)
}

/// nativeIslandParam(title, content): String
///
/// 构造官方 param_v2 参数（超级岛）。JSON 的知识全在 core，Java 侧只负责投递。
#[no_mangle]
pub extern "system" fn Java_plus_xiaoi_sdk_kernel_XiaoiCore_nativeIslandParam(
    mut env: JNIEnv,
    _class: JClass,
    title: JString,
    content: JString,
) -> jstring {
    let t = from_jstring(&mut env, &title).unwrap_or_default();
    let c = from_jstring(&mut env, &content).unwrap_or_default();
    to_jstring(&mut env, &xiaoi_core::island_param(&t, &c))
}

/// nativeIslandSample(): String
///
/// 预填样例——界面「高级」里那段 JSON、op=probe 里的 sampleParam 都用它。
#[no_mangle]
pub extern "system" fn Java_plus_xiaoi_sdk_kernel_XiaoiCore_nativeIslandSample(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    to_jstring(&mut env, &xiaoi_core::island_sample())
}

/// nativeIslandSpec(): String
///
/// 官方 JSON 调用说明：MCP 工具描述与界面共用同一份文本。
#[no_mangle]
pub extern "system" fn Java_plus_xiaoi_sdk_kernel_XiaoiCore_nativeIslandSpec(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    to_jstring(&mut env, xiaoi_core::island_spec())
}

/// nativeIslandDocUrl(): String
///
/// 官方文档地址；界面直接展示，避免两处写死不同 URL。
#[no_mangle]
pub extern "system" fn Java_plus_xiaoi_sdk_kernel_XiaoiCore_nativeIslandDocUrl(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    to_jstring(&mut env, xiaoi_core::ISLAND_DOC_URL)
}


// ============================================================ 记录（日志 / 用量 / 导出）

/// nativeRedact(input: String): String
///
/// 统一的脱敏函数：密钥、Bearer、URL 路径与 query 替换为 ***，只留 host。
#[no_mangle]
pub extern "system" fn Java_plus_xiaoi_sdk_kernel_XiaoiCore_nativeRedact(
    mut env: JNIEnv,
    _class: JClass,
    input: JString,
) -> jstring {
    let s = from_jstring(&mut env, &input).unwrap_or_default();
    to_jstring(&mut env, &xiaoi_core::redact(&s))
}

/// nativeLogLine(t, role, seq, level, msg): String
///
/// 编码一条日志 JSONL 行（先脱敏、截断到 1024 字符）。
#[no_mangle]
pub extern "system" fn Java_plus_xiaoi_sdk_kernel_XiaoiCore_nativeLogLine(
    mut env: JNIEnv,
    _class: JClass,
    t: jlong,
    role: JString,
    seq: jlong,
    level: JString,
    msg: JString,
) -> jstring {
    let role = from_jstring(&mut env, &role).unwrap_or_default();
    let level = from_jstring(&mut env, &level).unwrap_or_default();
    let msg = from_jstring(&mut env, &msg).unwrap_or_default();
    to_jstring(&mut env, &xiaoi_core::log_line(t, &role, seq, &level, &msg))
}

/// nativeLogFilter(lines, level, q, sinceMs, untilMs, beforeId, limit): String
#[no_mangle]
pub extern "system" fn Java_plus_xiaoi_sdk_kernel_XiaoiCore_nativeLogFilter(
    mut env: JNIEnv,
    _class: JClass,
    lines: JString,
    level: JString,
    q: JString,
    since_ms: jlong,
    until_ms: jlong,
    before_id: JString,
    limit: jint,
) -> jstring {
    let lines = from_jstring(&mut env, &lines).unwrap_or_default();
    let level = from_jstring(&mut env, &level).unwrap_or_default();
    let q = from_jstring(&mut env, &q).unwrap_or_default();
    let before = from_jstring(&mut env, &before_id).unwrap_or_default();
    let out = xiaoi_core::log_filter(
        &lines,
        &level,
        &q,
        since_ms,
        until_ms,
        &before,
        if limit < 0 { 0 } else { limit as usize },
    );
    to_jstring(&mut env, &out)
}

/// nativeUsageLine(...): String
#[no_mangle]
#[allow(clippy::too_many_arguments)]
pub extern "system" fn Java_plus_xiaoi_sdk_kernel_XiaoiCore_nativeUsageLine(
    mut env: JNIEnv,
    _class: JClass,
    t: jlong,
    role: JString,
    seq: jlong,
    seg: jlong,
    source: JString,
    model: JString,
    prompt: jlong,
    completion: jlong,
    reasoning: jlong,
    cached: jlong,
    cost: jdouble,
    cur: JString,
) -> jstring {
    let role = from_jstring(&mut env, &role).unwrap_or_default();
    let source = from_jstring(&mut env, &source).unwrap_or_default();
    let model = from_jstring(&mut env, &model).unwrap_or_default();
    let cur = from_jstring(&mut env, &cur).unwrap_or_default();
    let out = xiaoi_core::usage_line(
        t, &role, seq, seg, &source, &model, prompt, completion, reasoning, cached, cost, &cur,
    );
    to_jstring(&mut env, &out)
}

/// nativeUsageAggregate(lines, optsJson): String
#[no_mangle]
pub extern "system" fn Java_plus_xiaoi_sdk_kernel_XiaoiCore_nativeUsageAggregate(
    mut env: JNIEnv,
    _class: JClass,
    lines: JString,
    opts: JString,
) -> jstring {
    let lines = from_jstring(&mut env, &lines).unwrap_or_default();
    let opts = from_jstring(&mut env, &opts).unwrap_or_default();
    to_jstring(&mut env, &xiaoi_core::usage_aggregate(&lines, &opts))
}

/// nativeUsageDetail(lines, optsJson): String
#[no_mangle]
pub extern "system" fn Java_plus_xiaoi_sdk_kernel_XiaoiCore_nativeUsageDetail(
    mut env: JNIEnv,
    _class: JClass,
    lines: JString,
    opts: JString,
) -> jstring {
    let lines = from_jstring(&mut env, &lines).unwrap_or_default();
    let opts = from_jstring(&mut env, &opts).unwrap_or_default();
    to_jstring(&mut env, &xiaoi_core::usage_detail(&lines, &opts))
}

/// nativeUsageArchive(lines, optsJson): String
#[no_mangle]
pub extern "system" fn Java_plus_xiaoi_sdk_kernel_XiaoiCore_nativeUsageArchive(
    mut env: JNIEnv,
    _class: JClass,
    lines: JString,
    opts: JString,
) -> jstring {
    let lines = from_jstring(&mut env, &lines).unwrap_or_default();
    let opts = from_jstring(&mut env, &opts).unwrap_or_default();
    to_jstring(&mut env, &xiaoi_core::usage_archive(&lines, &opts))
}

/// nativeUpstreamLine(t, used, remaining, plan, host): String
#[no_mangle]
pub extern "system" fn Java_plus_xiaoi_sdk_kernel_XiaoiCore_nativeUpstreamLine(
    mut env: JNIEnv,
    _class: JClass,
    t: jlong,
    used: jdouble,
    remaining: jdouble,
    plan: JString,
    host: JString,
) -> jstring {
    let plan = from_jstring(&mut env, &plan).unwrap_or_default();
    let host = from_jstring(&mut env, &host).unwrap_or_default();
    to_jstring(
        &mut env,
        &xiaoi_core::upstream_line(t, used, remaining, &plan, &host),
    )
}

/// nativeStatLine(t, tool): String
#[no_mangle]
pub extern "system" fn Java_plus_xiaoi_sdk_kernel_XiaoiCore_nativeStatLine(
    mut env: JNIEnv,
    _class: JClass,
    t: jlong,
    tool: JString,
) -> jstring {
    let tool = from_jstring(&mut env, &tool).unwrap_or_default();
    to_jstring(&mut env, &xiaoi_core::stat_line(t, &tool))
}

/// nativeRetentionPlan(filesJson, optsJson): String
#[no_mangle]
pub extern "system" fn Java_plus_xiaoi_sdk_kernel_XiaoiCore_nativeRetentionPlan(
    mut env: JNIEnv,
    _class: JClass,
    files: JString,
    opts: JString,
) -> jstring {
    let files = from_jstring(&mut env, &files).unwrap_or_default();
    let opts = from_jstring(&mut env, &opts).unwrap_or_default();
    to_jstring(&mut env, &xiaoi_core::retention_plan(&files, &opts))
}

/// nativeExportMarkdown(logJsonl, usageJson, metaJson): String
#[no_mangle]
pub extern "system" fn Java_plus_xiaoi_sdk_kernel_XiaoiCore_nativeExportMarkdown(
    mut env: JNIEnv,
    _class: JClass,
    logs: JString,
    usage: JString,
    meta: JString,
) -> jstring {
    let logs = from_jstring(&mut env, &logs).unwrap_or_default();
    let usage = from_jstring(&mut env, &usage).unwrap_or_default();
    let meta = from_jstring(&mut env, &meta).unwrap_or_default();
    to_jstring(&mut env, &xiaoi_core::export_markdown(&logs, &usage, &meta))
}

fn profile(env: &mut JNIEnv, version: &JString) -> Option<&'static xiaoi_core::Profile> {
    from_jstring(env, version).and_then(|v| xiaoi_core::match_exact(&v))
}

fn prompt_exit(
    env: &mut JNIEnv,
    version: &JString,
    index: jint,
) -> Option<(&'static str, &'static str)> {
    if index < 0 {
        return None;
    }
    profile(env, version)
        .and_then(|p| p.prompt_exits().get(index as usize).copied())
}

#[cfg(test)]
mod tests {
    // JNI 函数本身依赖 JVM 环境，桌面单测只验证 core 的行为一致。
    // 真正的 JNI 往返在 Android 真机上验证（见 docs/）。

    #[test]
    fn override_matches_core_semantics() {
        assert_eq!(xiaoi_core::override_value(false, Some("x")), None);
        assert_eq!(xiaoi_core::override_value(true, Some("")), None);
        assert_eq!(xiaoi_core::override_value(true, Some("x")), Some("x"));
    }

    #[test]
    fn slot_count_is_stable() {
        assert_eq!(xiaoi_core::Slot::COUNT, 8);
    }

    #[test]
    fn prompt_merge_matches_core() {
        let once = xiaoi_core::prompt_merge("原生", "补充", "append");
        let twice = xiaoi_core::prompt_merge(&once, "补充", "append");
        assert_eq!(once, twice);
        assert_eq!(xiaoi_core::prompt_merge("原生", "", "append"), "原生");
    }

    #[test]
    fn island_param_matches_core() {
        let p = xiaoi_core::island_param("标题", "正文");
        assert!(p.contains("\"param_v2\""));
        assert!(p.contains("标题"));
        assert!(!xiaoi_core::island_sample().is_empty());
    }

    #[test]
    fn prompt_exits_are_reachable() {
        let p = xiaoi_core::match_exact("8.2.81.10409").unwrap();
        assert_eq!(p.prompt_exits().len(), 4);
        let m = xiaoi_core::match_exact("8.4.30.1022").unwrap();
        assert_eq!(m.prompt_exits().len(), 2);
    }
}
