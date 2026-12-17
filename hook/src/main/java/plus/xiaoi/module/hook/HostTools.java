/* SPDX-License-Identifier: GPL-3.0 */
package plus.xiaoi.module.hook;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;

import io.github.libxposed.api.XposedModule;
import plus.xiaoi.module.Json;
import plus.xiaoi.module.core.Contract;
import plus.xiaoi.module.core.config.ModelPreferences;
import plus.xiaoi.module.core.config.TargetConfig;
import plus.xiaoi.module.hook.bridge.BridgeLog;
import plus.xiaoi.module.hook.bridge.ConfigWrite;
import plus.xiaoi.sdk.server.LogRing;
import plus.xiaoi.module.hook.bridge.MemoryDoc;
import plus.xiaoi.sdk.xiaoi.XiaoiConfig;
import plus.xiaoi.sdk.server.StatsCounter;
import plus.xiaoi.sdk.kernel.XiaoiCore;

/**
 * 工具的数据来源：把「模块自己知道的事」整理成 JSON。
 *
 * <p>读配置走 <b>实时</b> {@code RemotePreferences}，不是启动时的快照——
 * 否则用户在设置页改了模型，MCP 还在报旧值，等于骗人。</p>
 *
 * <p>脱敏规则（沿用全局约定）：端点只给 host，密钥只给长度。工具输出会被
 * 模型看到，也可能被日志留下，任何一处泄露都是不可逆的。</p>
 */
final class HostTools implements plus.xiaoi.module.hook.bridge.XiaoiTools {

    private final XposedModule module;
    private final TargetConfig fallback;
    private final StatsCounter stats;
    private final ConfigPort port;

    HostTools(XposedModule module, TargetConfig fallback, StatsCounter stats, ConfigPort port) {
        this.module = module;
        this.fallback = fallback;
        this.stats = stats;
        this.port = port;
    }

    /**
     * 实时配置：**配置文件优先**（SDK 管的 {@code config.json}），目录不可用才退回启动快照。
     *
     * <p>旧 {@code RemotePreferences} 只在「文件还不存在」时被读取一次做迁移——
     * 之后唯一真相就是那个文件，工具、界面、hook 三边看到的必然是同一份。</p>
     */
    private TargetConfig live() {
        try {
            return ConfigFile.toTarget(ConfigFile.load(legacyFields()));
        } catch (Throwable t) {
            return fallback;
        }
    }

    /** 旧 prefs 全量键值（只给迁移用）。 */
    private Map<String, ?> legacyFields() {
        try {
            return module.getRemotePreferences(ModelPreferences.GROUP).getAll();
        } catch (Throwable t) {
            return null;
        }
    }

    @Override
    public boolean hooksActive() {
        return HookInstaller.coreActive();
    }

    @Override
    public boolean prefsWritable() {
        return port != null && port.writable();
    }

    @Override
    public Map<String, Object> status() {
        TargetConfig c = live();
        Map<String, Object> m = Json.obj();
        String core = XiaoiCore.version();
        m.put("coreVersion", core.length() == 0 ? "unavailable" : core);
        m.put("coreError", core.length() == 0 ? XiaoiCore.loadError() : "");
        m.put("hooksActive", HookInstaller.coreActive());
        m.put("prefsWritable", prefsWritable());
        m.put("prefsError", port == null ? "MCP 未启动" : port.error());
        m.put("redirectActive", XiaoiCore.safeIsActive(c.enabled, c.baseUrl, c.model));
        m.put("enabled", c.enabled);
        m.put("supportedVersions", XiaoiCore.safeSupportedList());
        m.put("bridgePort", Bridge.port());
        m.put("bridgeRunning", Bridge.running());
        boolean hookOn = HookInstaller.coreActive();
        boolean redirect = XiaoiCore.safeIsActive(c.enabled, c.baseUrl, c.model);
        m.put("note", hookOn
                ? (redirect
                        ? "模型重定向已生效"
                        : "hook 已安装，当前走官方模型（可热切换，无需重启小爱）")
                : "重定向未安装（配置不完整、版本未适配，或内核不可用）");
        return m;
    }

    @Override
    public Map<String, Object> testModel(String baseUrl, String apiKey, String model) {
        // 真正的 I/O 在 ModelProbe：这里只做委托，保持 HostTools 只负责「取数据」。
        return ModelProbe.test(baseUrl, apiKey, model);
    }

    /**
     * 超级岛：真正的投递在 {@link IslandNotifier}，这里只做分派。
     *
     * <p>放在 hook 侧而不是 Rust 内核：它要 NotificationManager 与宿主 Context，
     * 内核只管版本映射/策略/提示词，不该碰 Android。</p>
     */
    @Override
    public Map<String, Object> island(String op, String id, String title, String text,
                                      String rawParam, String style) {
        String o = op == null ? "" : op.trim().toLowerCase(java.util.Locale.ROOT);
        if (plus.xiaoi.module.core.ToolCatalog.OP_CLEAR.equals(o)) {
            return IslandNotifier.clear(id);
        }
        if (plus.xiaoi.module.core.ToolCatalog.OP_SHOW.equals(o)) {
            return IslandNotifier.show(id, title, text, rawParam, style);
        }
        return IslandNotifier.probe();
    }

    @Override
    public Map<String, Object> usage(boolean refresh, int limit) {
        TargetConfig c = live();
        return UsageStore.snapshot(c.baseUrl, c.apiKey, refresh, limit);
    }

    /**
     * 记录版用量查询：旧字段（local/router/upstream/entries）原样保留，再叠上
     * 内核聚合（bySource / breakdown / series）、明细分页与保留策略。
     */
    @Override
    public Map<String, Object> usageQuery(Map<String, Object> args) {
        TargetConfig c = live();
        long now = System.currentTimeMillis();
        long tz = TimeZone.getDefault().getOffset(now) / 60000L;
        boolean refresh = boolArg(args, "refresh", false);
        int limit = (int) Math.max(0L, Math.min(Contract.LOGS_LIMIT_MAX, longArg(args, "limit", 0L)));
        Map<String, Object> m = new LinkedHashMap<String, Object>(
                UsageStore.snapshot(c.baseUrl, c.apiKey, refresh, limit));

        String range = strArg(args, "range", "session");
        long from = longArg(args, "from", 0L);
        long to = longArg(args, "to", 0L);
        if (from <= 0L) {
            if ("today".equals(range)) {
                long local = now + tz * 60000L;
                from = local - Math.floorMod(local, 86400000L) - tz * 60000L;
            } else if ("7d".equals(range)) {
                from = now - 7L * 86400000L;
            } else if ("30d".equals(range)) {
                from = now - 30L * 86400000L;
            }
        }

        String seg = strArg(args, "seg", "");
        if (seg.length() == 0 && "session".equals(range)) seg = "current";
        Long segVal = null;
        if ("all".equals(seg)) {
            segVal = null;
        } else if ("current".equals(seg) || seg.length() == 0) {
            segVal = Long.valueOf(RecordGlue.currentSegId());
        } else {
            try {
                segVal = Long.valueOf(Long.parseLong(seg));
            } catch (Throwable ignored) {
                segVal = null;
            }
        }

        Map<String, Object> opts = Json.obj();
        opts.put("from", Long.valueOf(from));
        opts.put("to", Long.valueOf(to));
        opts.put("tz", Long.valueOf(tz));
        opts.put("bucket", strArg(args, "bucket", "day"));
        opts.put("groupBy", strArg(args, "groupBy", "sourceModel"));
        if (segVal != null) opts.put("seg", segVal);
        Map<String, Object> agg = readMap(RecordGlue.usageAggregate(Json.write(opts)));
        if (agg != null) {
            m.putAll(agg);
        } else {
            m.put("calls", Long.valueOf(0L));
            m.put("prompt", Long.valueOf(0L));
            m.put("completion", Long.valueOf(0L));
            m.put("reasoning", Long.valueOf(0L));
            m.put("cached", Long.valueOf(0L));
            m.put("cost", Double.valueOf(0d));
            m.put("bySource", Json.arr());
            m.put("breakdown", Json.arr());
            m.put("series", Json.arr());
        }

        Map<String, Object> detail = Json.obj();
        if (limit > 0) {
            Map<String, Object> dopts = Json.obj();
            dopts.put("from", Long.valueOf(from));
            dopts.put("to", Long.valueOf(to));
            dopts.put("limit", Long.valueOf(limit));
            String cursor = strArg(args, "cursor", "");
            if (cursor.length() > 0) dopts.put("cursor", cursor);
            if (segVal != null) dopts.put("seg", segVal);
            Map<String, Object> d = readMap(RecordGlue.usageDetail(Json.write(dopts)));
            if (d != null) detail.putAll(d);
        }
        if (!detail.containsKey("entries")) detail.put("entries", Json.arr());
        if (!detail.containsKey("hasMore")) detail.put("hasMore", Boolean.FALSE);
        if (!detail.containsKey("nextCursor")) detail.put("nextCursor", "");

        m.put("range", range);
        m.put("schema", Long.valueOf(Contract.RECORD_SCHEMA));
        m.put("retention", RecordGlue.retention());
        m.put("detail", detail);
        m.put("nextCursor", detail.get("nextCursor"));
        return m;
    }

    @Override
    public Map<String, Object> config(boolean full) {
        TargetConfig c = live();
        XiaoiConfig raw = ConfigFile.load(legacyFields());
        Map<String, Object> m = Json.obj();
        m.put("enabled", c.enabled);
        m.put("endpointHost", hostOf(c.baseUrl));
        m.put("apiKeySet", c.apiKey.length() > 0);
        m.put("apiKeyChars", c.apiKey.length());
        m.put("model", c.model.length() == 0 ? "" : c.model);
        m.put("marker", c.marker);
        m.put("promptMode", c.promptMode);
        m.put("promptChars", c.promptText.length());
        m.put("promptHasPlaceholders", c.promptText.indexOf("{{") >= 0);
        m.put("bridgeEnabled", c.bridge);
        // 「可编辑的完整值」：界面要把这些回填进输入框。只有本机完整档能拿到
        // （只读档的 config 工具不返回这一段），密钥在这里是明文——它是本机进程内
        // 的调用，与 App 自己在输入框里显示明文是同一信任级别。
        if (full) m.put("editable", editable(raw, c));
        return m;
    }

    /** 界面回填用：完整值 + 两个不在 TargetConfig 里的项（vision / 手动安装）。 */
    private static Map<String, Object> editable(XiaoiConfig raw, TargetConfig c) {
        Map<String, Object> e = Json.obj();
        e.put("baseUrl", c.baseUrl);
        e.put("apiKey", c.apiKey);
        e.put("model", c.model);
        e.put("enabled", c.enabled);
        e.put("marker", c.marker);
        e.put("vision", raw == null || raw.vision);
        e.put("forceUnsupported", raw != null && raw.forceUnsupported);
        e.put("promptText", c.promptText);
        e.put("promptMode", c.promptMode);
        return e;
    }

    @Override
    public Map<String, Object> logs(int limit, long since) {
        Map<String, Object> m = Json.obj();
        List<LogRing.Entry> entries = BridgeLog.ring().snapshot(limit, since);
        List<Object> list = Json.arr();
        long maxSeq = since;
        for (LogRing.Entry e : entries) {
            Map<String, Object> row = Json.obj();
            row.put("seq", e.seq);
            row.put("t", e.t);
            row.put("level", e.level);
            row.put("msg", e.msg);
            list.add(row);
            if (e.seq > maxSeq) maxSeq = e.seq;
        }
        m.put("count", entries.size());
        m.put("entries", list);
        m.put("lastSeq", maxSeq);
        m.put("capacity", BridgeLog.ring().capacity());
        return m;
    }

    /** 记录版日志：落盘（+ 可选内存环）→ 内核过滤/分页。 */
    @Override
    public Map<String, Object> logsQuery(int limit, String level, String q, int days,
                                         String before, String scope) {
        String sc = scope == null ? "" : scope.trim().toLowerCase(java.util.Locale.ROOT);
        if ("live".equals(sc)) {
            Map<String, Object> m = logs(limit, 0L);
            m.put("redacted", Boolean.TRUE);
            return m;
        }
        boolean includeLive = !"saved".equals(sc);
        return RecordGlue.queryLogs(limit, level, q, days, before, includeLive);
    }

    @Override
    public Map<String, Object> records(String op, Map<String, Object> args) {
        return RecordGlue.records(op, args);
    }

    private static Map<String, Object> readMap(String json) {
        if (json == null || json.length() == 0) return null;
        try {
            Object parsed = Json.read(json);
            if (parsed instanceof Map) {
                Map<String, Object> out = new LinkedHashMap<String, Object>();
                for (Map.Entry<?, ?> e : ((Map<?, ?>) parsed).entrySet()) {
                    out.put(String.valueOf(e.getKey()), e.getValue());
                }
                return out;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static boolean boolArg(Map<String, Object> args, String key, boolean fallback) {
        if (args == null) return fallback;
        Object v = args.get(key);
        return v instanceof Boolean ? ((Boolean) v).booleanValue() : fallback;
    }

    private static long longArg(Map<String, Object> args, String key, long fallback) {
        if (args == null) return fallback;
        Object v = args.get(key);
        return v instanceof Number ? ((Number) v).longValue() : fallback;
    }

    private static String strArg(Map<String, Object> args, String key, String fallback) {
        if (args == null) return fallback;
        Object v = args.get(key);
        if (v == null) return fallback;
        String s = String.valueOf(v).trim();
        return s.length() == 0 ? fallback : s;
    }

    @Override
    public Map<String, Object> stats(int days) {
        Map<String, Object> m = Json.obj();
        m.put("summary", stats.summary());
        m.put("days", stats.snapshot(days, System.currentTimeMillis()));
        m.put("note", "统计的是 MCP tools/call 次数，不是小爱的模型请求次数");
        return m;
    }

    // ------------------------------------------------------------- 提示词

    @Override
    public Map<String, Object> prompt() {
        TargetConfig c = live();
        String text = c.promptText == null ? "" : c.promptText;
        Map<String, Object> m = Json.obj();
        m.put("mode", c.promptMode);
        m.put("replaceMode", "replace".equalsIgnoreCase(c.promptMode));
        m.put("chars", text.length());
        m.put("maxChars", Contract.PROMPT_TEXT_MAX);
        m.put("hasPlaceholders", text.contains("{{"));
        m.put("placeholders", placeholdersOf(text));
        m.put("text", text);
        m.put("exitsInstalled", HookInstaller.promptExits());
        m.put("injectionHits", HookInstaller.promptHits());
        m.put("lastHitAt", HookInstaller.promptLastHitMs());
        m.put("note", text.length() == 0
                ? "未配置提示词，不会发生注入"
                : (HookInstaller.promptExits() == 0
                        ? "已配置，但没有任何出口挂上（版本映射可能不匹配）"
                        : (HookInstaller.promptHits() == 0
                                ? "已挂上出口，尚未命中（还没发起过对话）"
                                : "")));
        return m;
    }

    private static List<Object> placeholdersOf(String text) {
        List<Object> out = Json.arr();
        String[] names = {"{{date}}", "{{time}}", "{{model}}", "{{device}}"};
        for (String n : names) {
            if (text.contains(n)) out.add(n);
        }
        return out;
    }

    // ------------------------------------------------------------- 记忆

    @Override
    public Map<String, Object> memoryRead(String file, String section, int limit) {
        String md = MemoryFiles.read(file);
        List<String> all = MemoryDoc.sections(md);
        Map<String, Object> m = Json.obj();
        m.put("file", file);
        m.put("chars", md.length());
        m.put("available", MemoryFiles.file(file) != null);
        List<Object> secs = Json.arr();
        for (String s : all) secs.add(s);
        m.put("sections", secs);

        if (section == null || section.length() == 0) {
            // 不指定小节：给概览（每个小节前 3 条），避免一次吐出 16 KB
            List<Object> preview = Json.arr();
            for (String s : all) {
                Map<String, Object> row = Json.obj();
                row.put("section", s);
                row.put("text", MemoryDoc.readSection(md, s, 3));
                preview.add(row);
            }
            m.put("preview", preview);
            return m;
        }
        m.put("section", section);
        m.put("found", all.contains(section));
        m.put("text", MemoryDoc.readSection(md, section, limit));
        return m;
    }

    @Override
    public Map<String, Object> memoryAppend(String file, String section, String text) {
        return writeMemory(file, section, text, true);
    }

    @Override
    public Map<String, Object> memoryReplace(String file, String section, String text) {
        return writeMemory(file, section, text, false);
    }

    // ------------------------------------------------------------- 配置写

    @Override
    public Map<String, Object> configWrite(List<ConfigWrite.Op> ops) {
        Map<String, Object> m = Json.obj();

        // 直接写配置文件：我们与小爱同 uid，不再需要 App 进程的 relay。
        XiaoiConfig after = ConfigFile.apply(ConfigFile.load(legacyFields()), ops);
        String error = ConfigFile.save(after);
        if (error != null) {
            m.put("ok", Boolean.FALSE);
            m.put("error", error);
            return m;
        }

        // 热更新已由 ConfigFile.save 内部完成（写文件 → HookInstaller.setConfig），
        // 这里只把结果摊平给调用方。
        List<Object> applied = Json.arr();
        for (ConfigWrite.Op op : ops) {
            applied.add(op.key);
        }

        m.put("ok", Boolean.TRUE);
        m.put("applied", applied);
        m.put("model", after.model);
        m.put("marker", Boolean.valueOf(after.marker));
        m.put("enabled", Boolean.valueOf(after.enabled));
        m.put("hotReloaded", Boolean.valueOf(HookInstaller.coreActive()));
        m.put("note", HookInstaller.coreActive()
                ? "已写入配置文件并热更新，无需重启小爱"
                : "已写入配置文件；重定向当前未安装（下次启动时生效）");
        Bridge.log("配置已写入：" + applied + "（hook " +
                (HookInstaller.coreActive() ? "已生效" : "未安装") + "）");
        return m;
    }

    private Map<String, Object> writeMemory(String file, String section, String text,
                                            boolean append) {        String md = MemoryFiles.read(file);
        String next = append
                ? MemoryDoc.append(md, section, text)
                : MemoryDoc.replace(md, section, text);

        Map<String, Object> m = Json.obj();
        m.put("file", file);
        m.put("section", section);
        if (next.equals(md)) {
            m.put("ok", Boolean.TRUE);
            m.put("changed", Boolean.FALSE);
            m.put("note", "内容已存在，未重复写入");
            return m;
        }
        String error = MemoryFiles.write(file, next);
        if (error != null) {
            m.put("ok", Boolean.FALSE);
            m.put("error", error);
            return m;
        }
        m.put("ok", Boolean.TRUE);
        m.put("changed", Boolean.TRUE);
        m.put("charsBefore", md.length());
        m.put("charsAfter", next.length());
        return m;
    }

    /** 只取 host（含协议与端口），不泄露路径与查询参数。 */
    static String hostOf(String url) {
        if (url == null || url.length() == 0) return "";
        int scheme = url.indexOf("://");
        int start = scheme >= 0 ? scheme + 3 : 0;
        int end = url.indexOf('/', start);
        return end > 0 ? url.substring(0, end) : url;
    }
}
