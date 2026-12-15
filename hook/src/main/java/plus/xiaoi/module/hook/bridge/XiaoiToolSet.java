/* SPDX-License-Identifier: GPL-3.0 */
package plus.xiaoi.module.hook.bridge;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import plus.xiaoi.module.Json;
import plus.xiaoi.module.core.Contract;
import plus.xiaoi.sdk.server.McpTool;
import plus.xiaoi.sdk.server.ToolRegistry;
import plus.xiaoi.sdk.server.WriteGate;

/**
 * 小爱这套工具的定义（名字 / 描述 / 参数校验 / 执行）。
 *
 * <p>协议层（{@code sdk-server}）只认 {@link McpTool}，所以这里把原来写死在
 * {@code McpBridge} 里的七个工具搬出来：只读五个（status / config / logs / stats / prompt）
 * + 完整档两个（memory / switch_model）。搬出来之后协议层一个工具名都不认识，
 * 第三方抄一套工具就能直接用同一个服务端。</p>
 *
 * <p>两步确认仍在工具里：没带 {@code confirmToken} 就签发令牌并返回预览，
 * 带了就兑换（参数指纹不匹配即作废）后执行。</p>
 */
public final class XiaoiToolSet {

    public static final String T_STATUS = "xiaoai_status";
    public static final String T_CONFIG = "xiaoai_config";
    public static final String T_LOGS = "xiaoai_logs";
    public static final String T_STATS = "xiaoai_stats";
    public static final String T_PROMPT = "xiaoai_prompt";
    /** token 消耗与官方消耗计数。只读档也给：这是诊断能力，不是写操作。 */
    public static final String T_USAGE = "xiaoai_usage";
    public static final String T_MEMORY = "xiaoai_memory";
    /** 模型连通性测试。不是只读（会消耗一次极小额度），所以只在完整档。 */
    public static final String T_TEST_MODEL = "xiaoai_test_model";
    public static final String T_SWITCH_MODEL = "xiaoai_switch_model";
    /** 超级岛：探活 / 投递 / 收起。跑在小爱进程里，用小爱自己的岛渠道。 */
    public static final String T_ISLAND = "xiaoai_island";

    private XiaoiToolSet() {}

    /** 构建整套工具（顺序即 {@code tools/list} 的顺序）。 */
    public static ToolRegistry build(XiaoiTools tools) {
        return build(tools, "");
    }

    /**
     * 构建整套工具，并把「官方 JSON 说明」塞进超级岛工具的描述里。
     *
     * <p>说明文本由调用方注入而不是在这里 import 内核：本包（{@code hook.bridge}）
     * 在 {@code tests/run.sh} 里是**纯 JVM** 编译的，import {@code sdk-native}
     * （依赖 {@code android.os.Build}）会直接把那条不变量打破。说明的来源只有一个：
     * 内核的 {@code safeIslandSpec()}，由 {@code Bridge} 取来传进来。</p>
     */
    public static ToolRegistry build(XiaoiTools tools, String islandSpec) {
        if (tools == null) throw new IllegalArgumentException("tools 不能为空");
        return ToolRegistry.of(
                new StatusTool(tools),
                new ConfigTool(tools),
                new LogsTool(tools),
                new StatsTool(tools),
                new PromptTool(tools),
                new UsageTool(tools),
                new MemoryTool(tools),
                new TestModelTool(tools),
                new SwitchModelTool(tools),
                new IslandTool(tools, islandSpec));
    }

    // ------------------------------------------------------------- 只读工具

    private static final class StatusTool implements McpTool {
        private final XiaoiTools t;

        StatusTool(XiaoiTools t) {
            this.t = t;
        }

        @Override
        public String name() {
            return T_STATUS;
        }

        @Override
        public String description() {
            return "探活：返回模块内核版本、hook 是否生效、配置是否可写、MCP 端口、鉴权与已适配版本。"
                    + "排查「模块到底装上了没」时第一个调它。";
        }

        @Override
        public boolean readonly() {
            return true;
        }

        @Override
        public Map<String, Object> inputSchema() {
            return Schemas.empty();
        }

        @Override
        public Map<String, Object> call(Context ctx, Map<String, Object> args) {
            return t.status();
        }
    }

    private static final class ConfigTool implements McpTool {
        private final XiaoiTools t;

        ConfigTool(XiaoiTools t) {
            this.t = t;
        }

        @Override
        public String name() {
            return T_CONFIG;
        }

        @Override
        public String description() {
            return "读取当前生效配置：端点（只给 host）、API Key 是否已设置及长度、模型名、请求头标识、"
                    + "提示词模式与长度。密钥永不返回明文。";
        }

        @Override
        public boolean readonly() {
            return true;
        }

        @Override
        public Map<String, Object> inputSchema() {
            return Schemas.empty();
        }

        @Override
        public Map<String, Object> call(Context ctx, Map<String, Object> args) {
            // 只读档只给脱敏摘要；完整档额外带 editable（界面回填要用明文与两个策略位）
            return t.config(ctx.full);
        }
    }

    private static final class LogsTool implements McpTool {
        private final XiaoiTools t;

        LogsTool(XiaoiTools t) {
            this.t = t;
        }

        @Override
        public String name() {
            return T_LOGS;
        }

        @Override
        public String description() {
            return "读取模块运行日志（进程内环形缓冲，最多 300 条）。since 传上次的最大 seq 可增量拉取。";
        }

        @Override
        public boolean readonly() {
            return true;
        }

        @Override
        public Map<String, Object> inputSchema() {
            Map<String, Object> s = Schemas.empty();
            Map<String, Object> props = Json.obj();
            props.put("limit", Schemas.intProp(1, Contract.LOGS_LIMIT_MAX,
                    "条数上限，默认 " + Contract.LOGS_LIMIT_DEFAULT));
            props.put("since", Schemas.intProp(0, Long.MAX_VALUE, "只返回 seq 比它大的日志，0 表示不限"));
            s.put("properties", props);
            return s;
        }

        @Override
        public Map<String, Object> call(Context ctx, Map<String, Object> args) {
            int limit = (int) Schemas.clamp(Json.optLong(args, "limit", Contract.LOGS_LIMIT_DEFAULT),
                    1, Contract.LOGS_LIMIT_MAX);
            long since = Math.max(0L, Json.optLong(args, "since", 0L));
            return t.logs(limit, since);
        }
    }

    private static final class StatsTool implements McpTool {
        private final XiaoiTools t;

        StatsTool(XiaoiTools t) {
            this.t = t;
        }

        @Override
        public String name() {
            return T_STATS;
        }

        @Override
        public String description() {
            return "MCP 自身调用统计：按天聚合、按工具分桶。这是「工具被调用次数」，不是模型请求次数。";
        }

        @Override
        public boolean readonly() {
            return true;
        }

        @Override
        public Map<String, Object> inputSchema() {
            Map<String, Object> s = Schemas.empty();
            Map<String, Object> props = Json.obj();
            props.put("days", Schemas.intProp(1, Contract.STATS_DAYS_MAX,
                    "统计天数，默认 " + Contract.STATS_DAYS_DEFAULT));
            s.put("properties", props);
            return s;
        }

        @Override
        public Map<String, Object> call(Context ctx, Map<String, Object> args) {
            int days = (int) Schemas.clamp(Json.optLong(args, "days", Contract.STATS_DAYS_DEFAULT),
                    1, Contract.STATS_DAYS_MAX);
            return t.stats(days);
        }
    }

    private static final class PromptTool implements McpTool {
        private final XiaoiTools t;

        PromptTool(XiaoiTools t) {
            this.t = t;
        }

        @Override
        public String name() {
            return T_PROMPT;
        }

        @Override
        public String description() {
            return "系统提示词现状：模式（append/replace）、正文、长度、占位符、已挂上的注入出口数、"
                    + "实际注入命中次数与最近一次时间。修改提示词只能在手机 App 里做。";
        }

        @Override
        public boolean readonly() {
            return true;
        }

        @Override
        public Map<String, Object> inputSchema() {
            return Schemas.empty();
        }

        @Override
        public Map<String, Object> call(Context ctx, Map<String, Object> args) {
            return t.prompt();
        }
    }

    /** token 消耗计数：本地用量、上游账本、官方差值。只读。 */
    private static final class UsageTool implements McpTool {
        private final XiaoiTools t;

        UsageTool(XiaoiTools t) {
            this.t = t;
        }

        @Override
        public String name() {
            return T_USAGE;
        }

        @Override
        public String description() {
            return "token 消耗计数：按来源分开给三份数——"
                    + "local（我们数到的请求/响应 token，含 reasoning 与 cached）、"
                    + "upstream（中转站账本，最权威，含官方价）、"
                    + "officialDelta（官方模型消耗，由账本差值反推，只有总量）。"
                    + "refresh=true 会先去拉一次上游账本（较慢，需要端点可达）。";
        }

        @Override
        public boolean readonly() {
            return true;
        }

        @Override
        public Map<String, Object> inputSchema() {
            Map<String, Object> s = Schemas.empty();
            Map<String, Object> props = Json.obj();
            props.put("refresh", Schemas.boolProp(
                    "是否先拉一次上游账本（GET /v1/usage）；默认 false 用缓存"));
            props.put("limit", Schemas.intProp(0, Contract.LOGS_LIMIT_MAX,
                    "最近多少条明细，0 = 只要汇总"));
            s.put("properties", props);
            return s;
        }

        @Override
        public Map<String, Object> call(Context ctx, Map<String, Object> args) {
            boolean refresh = Json.optBoolean(args, "refresh", false);
            int limit = (int) Schemas.clamp(Json.optLong(args, "limit", 0L),
                    0, Contract.LOGS_LIMIT_MAX);
            return t.usage(refresh, limit);
        }
    }
    // ------------------------------------------------------------- 记忆（两步确认）

    private static final class MemoryTool implements McpTool {
        private final XiaoiTools t;

        MemoryTool(XiaoiTools t) {
            this.t = t;
        }

        @Override
        public String name() {
            return T_MEMORY;
        }

        @Override
        public String description() {
            return "读写小爱的记忆文档（MEMORY.md 全文 / outline.md 摘要）。按 ## 小节操作："
                    + "op=get 读、op=append 追加（同文字不重复写）、op=replace 整段替换。"
                    + "写操作需要两步：先不带 confirmToken 调用拿令牌，再带令牌执行。";
        }

        @Override
        public boolean readonly() {
            return false;
        }

        @Override
        public Map<String, Object> inputSchema() {
            Map<String, Object> s = Schemas.empty();
            Map<String, Object> props = Json.obj();
            props.put("file", Schemas.enumProp(
                    "MEMORY=完整记忆（MEMORY.md），OUTLINE=注入用摘要（outline.md）",
                    "MEMORY", "OUTLINE"));
            props.put("op", Schemas.enumProp("get=读（默认），append=追加，replace=整段替换",
                    "get", "append", "replace"));
            props.put("section", Schemas.strProp("小节名，例如「基本信息」；op=get 时不填则返回小节列表"));
            props.put("text", Schemas.strProp("要写入的内容（append/replace 必填，上限 "
                    + Contract.MEMORY_APPEND_MAX_BYTES + " 字节）"));
            props.put("limit", Schemas.intProp(1, Contract.MEMORY_GET_LIMIT_MAX,
                    "op=get 时每个小节最多返回多少条，默认 " + Contract.MEMORY_GET_LIMIT_DEFAULT));
            props.put("confirmToken", Schemas.strProp("写操作的确认令牌（第一次调用返回，第二次带回）"));
            s.put("properties", props);
            s.put("required", Json.arr());
            return s;
        }

        @Override
        public Map<String, Object> call(Context ctx, Map<String, Object> args) {
            String file = MemoryDoc.normalizeFile(Json.optString(args, "file", "MEMORY"));
            if (file == null) {
                throw new McpTool.ParamException("file 只能是 MEMORY 或 OUTLINE");
            }
            String op = Json.optString(args, "op", "get").trim().toLowerCase(Locale.ROOT);
            String section = Json.optString(args, "section", "").trim();
            if (section.length() > Contract.MEMORY_SECTION_MAX) {
                throw new McpTool.ParamException("小节名超过 " + Contract.MEMORY_SECTION_MAX + " 字");
            }

            if ("get".equals(op) || op.length() == 0) {
                int limit = (int) Schemas.clamp(
                        Json.optLong(args, "limit", Contract.MEMORY_GET_LIMIT_DEFAULT),
                        1, Contract.MEMORY_GET_LIMIT_MAX);
                return t.memoryRead(file, section, limit);
            }

            boolean append = "append".equals(op);
            if (!append && !"replace".equals(op)) {
                throw new McpTool.ParamException("op 只能是 get / append / replace");
            }
            if (section.length() == 0) {
                throw new McpTool.ParamException("写记忆必须指定 section");
            }
            String text = Json.optString(args, "text", "");
            if (text.trim().length() == 0) {
                throw new McpTool.ParamException("text 不能为空");
            }
            int bytes = text.getBytes(StandardCharsets.UTF_8).length;
            if (bytes > Contract.MEMORY_APPEND_MAX_BYTES) {
                throw new McpTool.ParamException("单次写入 " + bytes + " 字节，超过上限 "
                        + Contract.MEMORY_APPEND_MAX_BYTES);
            }

            String action = append ? "memory.append" : "memory.replace";
            String payload = file + "|" + section + "|" + text;
            long now = System.currentTimeMillis();

            String given = Json.optString(args, "confirmToken", "");
            if (given.length() == 0) {
                Map<String, Object> preview = Json.obj();
                preview.put("file", file);
                preview.put("section", section);
                preview.put("op", op);
                preview.put("bytes", bytes);
                preview.put("chars", text.length());
                return ctx.confirm(ctx.gate.issue(action, payload, now), preview);
            }
            WriteGate.Ticket ticket = ctx.gate.redeem(given, action, payload, now);
            if (ticket == null) {
                throw new McpTool.ParamException(
                        "确认令牌无效、已过期或参数已改变；请重新调用获取新令牌");
            }
            Map<String, Object> data = append
                    ? t.memoryAppend(file, section, text)
                    : t.memoryReplace(file, section, text);
            boolean ok = !Boolean.FALSE.equals(data.get("ok"));
            ctx.gate.audit(action, ok ? "executed" : "failed",
                    file + " / " + section + " / " + bytes + " 字节");
            return data;
        }
    }

    // ------------------------------------------------------------- 模型测试

    /**
     * 发一次最小 chat 请求，回答「这套端点 / 密钥 / 模型名现在真的能对话吗」。
     *
     * <p>为什么不是只读档：它会让上游产生一次极小的计费，语义上不是纯读取。
     * 但它**不改任何配置**，所以不需要两步确认。</p>
     */
    private static final class TestModelTool implements McpTool {
        private final XiaoiTools t;

        TestModelTool(XiaoiTools t) {
            this.t = t;
        }

        @Override
        public String name() {
            return T_TEST_MODEL;
        }

        @Override
        public String description() {
            return "模型连通性测试：按给定（或当前保存的）端点 / 密钥 / 模型名真发一次最小 chat 请求，"
                    + "返回 ok、HTTP 状态、耗时、回复片段与失败原因。"
                    + "不写配置、不改开关；会消耗一次极小额度（max_tokens=8）。"
                    + "端点与密钥只在请求头里用，返回值只给 host 与长度。";
        }

        @Override
        public boolean readonly() {
            return false;
        }

        @Override
        public Map<String, Object> inputSchema() {
            Map<String, Object> s = Schemas.empty();
            Map<String, Object> props = Json.obj();
            props.put("endpoint", Schemas.strProp("要测的端点（https，OpenAI 兼容）；不填用当前保存的"));
            props.put("apiKey", Schemas.strProp("要测的密钥；不填用当前保存的"));
            props.put("model", Schemas.strProp("要测的模型名；不填用当前保存的"));
            s.put("properties", props);
            return s;
        }

        @Override
        public Map<String, Object> call(Context ctx, Map<String, Object> args) {
            String endpoint = Json.optString(args, "endpoint", "");
            String apiKey = Json.optString(args, "apiKey", "");
            String model = Json.optString(args, "model", "");
            if (endpoint.length() == 0 || apiKey.length() == 0 || model.length() == 0) {
                // 缺哪项补哪项。注意明文（端点 / 密钥）在 `editable` 子段里，
                // 顶层只有 endpointHost 与 apiKeyChars——直接读顶层会永远「端点未配置」（真机踩过）。
                Map<String, Object> cur = t.config(true);
                Object editable = cur == null ? null : cur.get("editable");
                Map<?, ?> src = editable instanceof Map ? (Map<?, ?>) editable : cur;
                if (endpoint.length() == 0) endpoint = text(src, "baseUrl");
                if (apiKey.length() == 0) apiKey = text(src, "apiKey");
                if (model.length() == 0) model = text(src, "model");
            }
            return t.testModel(endpoint, apiKey, model);
        }

        private static String text(Map<?, ?> m, String key) {
            if (m == null) return "";
            Object v = m.get(key);
            return v == null ? "" : String.valueOf(v);
        }
    }

    // ------------------------------------------------------------- 写配置（两步确认）

    private static final class SwitchModelTool implements McpTool {
        private final XiaoiTools t;

        SwitchModelTool(XiaoiTools t) {
            this.t = t;
        }

        @Override
        public String name() {
            return T_SWITCH_MODEL;
        }

        @Override
        public String description() {
            return "写配置：模型 / 端点 / API Key / 开关 / 标识 / 视觉 / 提示词，只改传了的字段。"
                    + "写完立即生效（getter 每次读当前配置，不用重启小爱）。"
                    + "端点、密钥与开关只有本机完整档（?profile=full）能写；"
                    + "MCP 开关与令牌存在 App 侧，本接口不接受。"
                    + "写操作需要两步：先不带 confirmToken 调用拿令牌，再带令牌执行。";
        }

        @Override
        public boolean readonly() {
            return false;
        }

        @Override
        public Map<String, Object> inputSchema() {
            Map<String, Object> s = Schemas.empty();
            Map<String, Object> props = Json.obj();
            props.put("model", Schemas.strProp("新模型名（上限 " + Contract.MODEL_MAX + " 字）"));
            props.put("marker", Schemas.boolProp("是否在请求头标记第三方模型"));
            props.put("promptText", Schemas.strProp("新的系统提示词（上限 "
                    + Contract.PROMPT_TEXT_MAX + " 字，空串表示清空）"));
            props.put("promptMode", Schemas.enumProp("append=追加到原生提示词末尾，replace=整段覆盖",
                    "append", "replace"));
            props.put("endpoint", Schemas.strProp("新的 OpenAI 兼容端点（https，只允许本机完整档写）"));
            props.put("apiKey", Schemas.strProp("新的 API Key（只允许本机完整档写）"));
            props.put("enabled", Schemas.boolProp("重定向总开关（只允许本机完整档写）"));
            props.put("vision", Schemas.boolProp("是否让第三方模型拿到图片"));
            props.put("forceUnsupported", Schemas.boolProp("未适配的小爱版本是否仍尝试安装 hook"));
            props.put("confirmToken", Schemas.strProp("写操作的确认令牌（第一次调用返回，第二次带回）"));
            s.put("properties", props);
            return s;
        }

        @Override
        public Map<String, Object> call(Context ctx, Map<String, Object> args) {
            Map<String, Object> req = Json.obj();
            List<Object> ops = Json.arr();

            if (args != null) {
                if (Json.has(args, "model")) {
                    ops.add(Schemas.op(ConfigWrite.K_MODEL, Json.optString(args, "model", "")));
                }
                if (Json.has(args, "marker")) {
                    ops.add(Schemas.boolOp(ConfigWrite.K_MARKER,
                            Json.optBoolean(args, "marker", false)));
                }
                if (Json.has(args, "promptText")) {
                    ops.add(Schemas.op(ConfigWrite.K_PROMPT_TEXT,
                            Json.optString(args, "promptText", "")));
                }
                if (Json.has(args, "promptMode")) {
                    ops.add(Schemas.op(ConfigWrite.K_PROMPT_MODE,
                            Json.optString(args, "promptMode", "")));
                }
                // 敏感项只有本机 full 档能写，见 ConfigWrite 里的 SENSITIVE 与 allowSensitive。
                if (Json.has(args, "endpoint")) {
                    ops.add(Schemas.op(ConfigWrite.K_BASE_URL, Json.optString(args, "endpoint", "")));
                }
                if (Json.has(args, "apiKey")) {
                    ops.add(Schemas.op(ConfigWrite.K_API_KEY, Json.optString(args, "apiKey", "")));
                }
                if (Json.has(args, "enabled")) {
                    ops.add(Schemas.boolOp(ConfigWrite.K_ENABLED,
                            Json.optBoolean(args, "enabled", false)));
                }
                if (Json.has(args, "vision")) {
                    ops.add(Schemas.boolOp(ConfigWrite.K_VISION,
                            Json.optBoolean(args, "vision", true)));
                }
                if (Json.has(args, "forceUnsupported")) {
                    ops.add(Schemas.boolOp(ConfigWrite.K_FORCE,
                            Json.optBoolean(args, "forceUnsupported", false)));
                }
            }
            if (ops.isEmpty()) {
                // 通道自身的开关/凭据：不是「忘了参数」，而是刻意拒绝——说清楚，别让人以为是拼错。
                if (Json.has(args, "bridge") || Json.has(args, "token")) {
                    throw new McpTool.ParamException(
                            "MCP 开关与令牌存在 App 侧 prefs，不能从 MCP 改"
                                    + "（从通道里改通道本身，第一次关掉就再没人能打开）");
                }
                throw new McpTool.ParamException(
                        "至少提供一个字段：model / endpoint / apiKey / enabled / vision / "
                                + "forceUnsupported / marker / promptText / promptMode");
            }

            req.put("ops", ops);
            // full 档 = 本机可信调用方：允许写端点/密钥/开关
            ConfigWrite.Plan plan = ConfigWrite.parseObject(req, true);
            if (!plan.ok) {
                throw new McpTool.ParamException(plan.error);
            }

            String action = "config.write";
            // 令牌绑定用真值；展示与审计用脱敏值——凭据不进日志、不回给模型
            String payload = fingerprint(plan.ops);
            String shown = masked(plan.ops);
            long now = System.currentTimeMillis();

            String given = Json.optString(args, "confirmToken", "");
            if (given.length() == 0) {
                Map<String, Object> preview = Json.obj();
                List<Object> keys = Json.arr();
                for (ConfigWrite.Op op : plan.ops) {
                    keys.add(op.key);
                }
                preview.put("keys", keys);
                preview.put("payload", shown);
                preview.put("note", "端点 / API Key / 开关只有本机完整档能改；"
                        + "MCP 开关与令牌存在 App 侧，不能从 MCP 改");
                return ctx.confirm(ctx.gate.issue(action, payload, now), preview);
            }
            if (ctx.gate.redeem(given, action, payload, now) == null) {
                throw new McpTool.ParamException(
                        "确认令牌无效、已过期或参数已改变；请重新调用获取新令牌");
            }

            Map<String, Object> data = t.configWrite(plan.ops);
            boolean ok = !Boolean.FALSE.equals(data.get("ok"));
            ctx.gate.audit(action, ok ? "executed" : "failed", shown);
            return data;
        }

        /**
         * 脱敏后的键值串：API Key 只留长度。
         *
         * <p>预览与审计都走这个——凭据会被模型看到，也会落进日志环。
         * （真机实测过：直接把 {@code fingerprint} 回给调用方，API Key 会明文出现在预览里。）</p>
         */
        private static String masked(List<ConfigWrite.Op> ops) {
            StringBuilder sb = new StringBuilder();
            for (ConfigWrite.Op op : ops) {
                if (sb.length() > 0) sb.append(';');
                if (ConfigWrite.K_API_KEY.equals(op.key) && !op.isBool()) {
                    sb.append(op.key).append("=已设置(")
                            .append(op.stringValue == null ? 0 : op.stringValue.length())
                            .append(" 字符)");
                } else {
                    sb.append(op.fingerprint());
                }
            }
            return sb.toString();
        }

        /** 参数指纹：确认令牌绑定的一组键值，参数一变就作废。 */
        private static String fingerprint(List<ConfigWrite.Op> ops) {
            StringBuilder sb = new StringBuilder();
            for (ConfigWrite.Op op : ops) {
                if (sb.length() > 0) sb.append(';');
                sb.append(op.fingerprint());
            }
            return sb.toString();
        }
    }

    // ------------------------------------------------------------- 超级岛

    /**
     * 超级岛：{@code probe} 看能力，{@code show} 投递，{@code clear} 收起。
     *
     * <p>为什么不做两步确认：它不是破坏性动作，而且「MCP 触发超级岛」如果每弹一次都要
     * 先换一次确认令牌，等于不能触发。真正需要闸门的是设备控制类动作（关机、改设置），
     * 不是「在屏上显示一行字」。幂等键由 {@code id} 承担：同一个 id 重复 show 是更新。</p>
     *
     * <p>为什么不在只读档：它有副作用（会在通知栏和岛上留下一条），
     * 与记忆写、模型测试同属完整档。</p>
     */
    private static final class IslandTool implements McpTool {
        private final XiaoiTools t;
        /** 官方 JSON 调用说明；空串表示没拿到（内核不可用时）。 */
        private final String islandSpec;

        IslandTool(XiaoiTools t, String islandSpec) {
            this.t = t;
            this.islandSpec = islandSpec == null ? "" : islandSpec;
        }

        @Override
        public String name() {
            return T_ISLAND;
        }

        @Override
        public String description() {
            return "超级岛：用小爱自己的「小米超级岛」通知渠道投递/更新/收起一条岛。"
                    + "op=probe 只看能力（系统是否开岛、焦点通知协议与权限、渠道是否存在、"
                    + "通知是否被关），不投递；"
                    + "op=show 投递，同 id 重复调用是更新同一条；op=clear 收起。"
                    + "不填 rawParam 时参数由内核按小米官方 param_v2 结构构造；"
                    + "想换模板就用 rawParam 传整段 JSON，原样投递。"
                    + "返回里 delivered 只代表「通知已交给系统」，visible 一律 unknown。"
                    + "op=probe 还会带回 spec（官方 JSON 说明）与 sampleParam（可直接用的样例）。"
                    + (islandSpec.length() == 0
                            ? ""
                            : "\n\n【小米开发者文档 · miui.focus.param 调用说明】\n" + islandSpec);
        }

        @Override
        public boolean readonly() {
            return false;
        }

        @Override
        public Map<String, Object> inputSchema() {
            Map<String, Object> s = Schemas.empty();
            Map<String, Object> props = Json.obj();
            props.put("op", Schemas.enumProp("probe=只探能力，show=投递/更新，clear=收起",
                    "probe", "show", "clear"));
            props.put("id", Schemas.strProp("幂等键；同一个 id 重复 show 是更新同一条，默认 default"));
            props.put("title", Schemas.strProp("岛上的大字（上限 "
                    + Contract.NOTIFY_ISLAND_TITLE_MAX + " 字）"));
            props.put("text", Schemas.strProp("岛上的正文（上限 "
                    + Contract.NOTIFY_ISLAND_MAX + " 字）"));
            props.put("rawParam", Schemas.strProp("直接作为 miui.focus.param 的 JSON 原文；"
                    + "给了就原样投递，用于换模板 / 校准字段"));
            props.put("style", Schemas.enumProp(
                    "plain=普通通知（只靠 super_island 渠道），focus=带 miui.focus.param；默认 focus",
                    "plain", "focus"));
            s.put("properties", props);
            s.put("required", Json.arr());
            return s;
        }

        @Override
        public Map<String, Object> call(Context ctx, Map<String, Object> args) {
            String op = Json.optString(args, "op", "probe").trim().toLowerCase(Locale.ROOT);
            String id = Json.optString(args, "id", "");
            String title = Json.optString(args, "title", "");
            String text = Json.optString(args, "text", "");
            String raw = Json.optString(args, "rawParam", "");
            String style = Json.optString(args, "style", "focus").trim().toLowerCase(Locale.ROOT);
            if (op.length() == 0) op = "probe";
            if (!"probe".equals(op) && !"show".equals(op) && !"clear".equals(op)) {
                throw new McpTool.ParamException("op 只能是 probe / show / clear");
            }
            if (id.length() > 64) {
                throw new McpTool.ParamException("id 超过 64 字");
            }
            if (raw.length() > 8 * 1024) {
                throw new McpTool.ParamException("rawParam 超过 8 KB");
            }
            if (!"plain".equals(style) && !"focus".equals(style)) {
                throw new McpTool.ParamException("style 只能是 plain / focus");
            }
            if ("show".equals(op) && title.length() > Contract.NOTIFY_ISLAND_TITLE_MAX) {
                // 不直接拒：岛上大字超长会被裁得很难看，截断比报错更实用（返回里带原长）
                title = title.substring(0, Contract.NOTIFY_ISLAND_TITLE_MAX);
            }
            return t.island(op, id, title, text, raw, style);
        }
    }

    // ------------------------------------------------------------- 小工具

    /** schema 与数值工具的公共构造，避免每个工具各写一遍。 */
    private static final class Schemas {

        private Schemas() {}

        static Map<String, Object> empty() {
            Map<String, Object> s = Json.obj();
            s.put("type", "object");
            s.put("properties", Json.obj());
            return s;
        }

        static Map<String, Object> boolProp(String desc) {
            Map<String, Object> p = Json.obj();
            p.put("type", "boolean");
            p.put("description", desc);
            return p;
        }

        static Map<String, Object> intProp(long min, long max, String desc) {
            Map<String, Object> p = Json.obj();
            p.put("type", "integer");
            p.put("minimum", Long.valueOf(min));
            p.put("maximum", Long.valueOf(max));
            p.put("description", desc);
            return p;
        }

        static Map<String, Object> strProp(String desc) {
            Map<String, Object> p = Json.obj();
            p.put("type", "string");
            p.put("description", desc);
            return p;
        }

        static Map<String, Object> enumProp(String desc, String... values) {
            Map<String, Object> p = strProp(desc);
            List<Object> list = Json.arr();
            if (values != null) {
                for (String v : values) list.add(v);
            }
            p.put("enum", list);
            return p;
        }

        static Map<String, Object> op(String key, String value) {
            Map<String, Object> row = Json.obj();
            row.put("key", key);
            row.put("value", value);
            return row;
        }

        static Map<String, Object> boolOp(String key, boolean value) {
            Map<String, Object> row = Json.obj();
            row.put("key", key);
            row.put("value", Boolean.valueOf(value));
            return row;
        }

        static long clamp(long v, long min, long max) {
            return v < min ? min : (v > max ? max : v);
        }
    }
}
