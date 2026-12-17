/* SPDX-License-Identifier: GPL-3.0 */
package plus.xiaoi.test;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import plus.xiaoi.module.Json;
import plus.xiaoi.module.core.Contract;
import plus.xiaoi.module.hook.bridge.InboundRegistration;
import plus.xiaoi.module.hook.bridge.ConfigWrite;
import plus.xiaoi.module.hook.bridge.MemoryDoc;
import plus.xiaoi.module.hook.bridge.XiaoiHost;
import plus.xiaoi.module.hook.bridge.XiaoiToolSet;
import plus.xiaoi.sdk.server.BridgeServer;
import plus.xiaoi.sdk.server.LogRing;
import plus.xiaoi.sdk.server.McpBridge;
import plus.xiaoi.sdk.server.ToolProfile;
import plus.xiaoi.sdk.server.WriteGate;
import plus.xiaoi.sdk.server.StatsCounter;
import plus.xiaoi.sdk.BridgeClient;

/**
 * MCP 的纯 JVM 测试：日志缓冲、统计、小爱配置合并、协议分发、HTTP 传输。
 *
 * <p>这些类跑在小爱进程里，真机上出问题时日志很难看。所以把能脱离设备验证的
 * 部分全部压到桌面 JVM 上跑，真机只负责最后那一次「装上了没有」。</p>
 */
public final class BridgeTest {

    private BridgeTest() {}

    private static final String TOKEN = "t0ken-test";

    public static int run() {
        logRing();
        stats();
        inbound();
        protocol();
        profileAndMemory();
        configWrite();
        transport();
        return T.report("BridgeTest");
    }

    // ------------------------------------------------------------- LogRing

    private static void logRing() {
        LogRing ring = new LogRing(4);
        for (int i = 1; i <= 6; i++) {
            ring.record("I", "msg" + i, i);
        }
        T.eq("环形缓冲按容量淘汰", Integer.valueOf(4), ring.size());
        T.eq("最新 seq", 6L, ring.lastSeq());

        List<LogRing.Entry> all = ring.snapshot(0, 0);
        T.eq("快照只有容量内条目", Integer.valueOf(4), all.size());
        T.eq("最旧的是被保留的那条", "msg3", all.get(0).msg);
        T.eq("最新在末尾", "msg6", all.get(3).msg);

        T.eq("since 过滤", Integer.valueOf(1), ring.snapshot(0, 5).size());
        T.eq("since 取最新", "msg6", ring.snapshot(0, 5).get(0).msg);
        T.eq("limit 取尾部", "msg6", ring.snapshot(2, 0).get(1).msg);
        T.eq("limit=0 不限", Integer.valueOf(4), ring.snapshot(0, 0).size());
        T.eq("空缓冲 lastSeq=0", 0L, new LogRing(4).lastSeq());
    }

    // ------------------------------------------------------------- Stats

    private static void stats() {
        StatsCounter s = new StatsCounter();
        long now = 1_800_000_000_000L;
        s.record("xiaoai_status", now);
        s.record("xiaoai_status", now);
        s.record("xiaoai_logs", now);

        Map<String, Object> summary = s.summary();
        T.eq("总调用数", 3L, summary.get("total"));

        List<Map<String, Object>> days = s.snapshot(3, now);
        T.eq("按天返回 3 行", Integer.valueOf(3), days.size());
        Map<String, Object> today = days.get(2);
        T.eq("今天总数", 3, today.get("total"));
        Map<?, ?> tools = (Map<?, ?>) today.get("tools");
        T.eq("按工具分桶 status", 2, tools.get("xiaoai_status"));
        T.eq("按工具分桶 logs", 1, tools.get("xiaoai_logs"));
        T.eq("前一天为空", 0, days.get(1).get("total"));
        T.eq("days<=0 被夹到 1", Integer.valueOf(1), s.snapshot(0, now).size());
    }

    // ------------------------------------------------------------- 注册合并

    private static void inbound() {
        // 空文件 → 新建
        String fresh = InboundRegistration.upsert("", InboundRegistration.NAME,
                "http://127.0.0.1:8771/mcp", TOKEN);
        T.ok("空内容也能生成", fresh != null && fresh.contains("xiaoi-plus"));
        Map<?, ?> root = (Map<?, ?>) Json.read(fresh);
        List<?> servers = (List<?>) root.get("servers");
        T.eq("新建后一个条目", Integer.valueOf(1), servers.size());
        Map<?, ?> entry = (Map<?, ?>) servers.get(0);
        T.eq("写入 url", "http://127.0.0.1:8771/mcp", entry.get("url"));
        T.eq("写入 enabled", Boolean.TRUE, entry.get("enabled"));
        T.eq("写入 Bearer 头", "Bearer " + TOKEN,
                ((Map<?, ?>) entry.get("headers")).get("Authorization"));

        // 保留别人的条目
        String existing = "{\"servers\":[{\"name\":\"other\",\"url\":\"http://x/mcp\","
                + "\"headers\":{\"Authorization\":\"Bearer k\"}}]}";
        String merged = InboundRegistration.upsert(existing, InboundRegistration.NAME,
                "http://127.0.0.1:8772/mcp", TOKEN);
        T.ok("别人的条目仍在", merged.contains("\"name\":\"other\""));
        T.ok("新端口已写入", merged.contains("127.0.0.1:8772"));
        T.eq("两条条目", Integer.valueOf(2),
                ((List<?>) ((Map<?, ?>) Json.read(merged)).get("servers")).size());

        // 重复 upsert 幂等
        String again = InboundRegistration.upsert(merged, InboundRegistration.NAME,
                "http://127.0.0.1:8772/mcp", TOKEN);
        T.eq("内容没变返回原串", merged, again);

        // 换令牌 → 更新
        String rotated = InboundRegistration.upsert(again, InboundRegistration.NAME,
                "http://127.0.0.1:8772/mcp", "new-token");
        T.ok("令牌已更新", rotated.contains("Bearer new-token") && !rotated.contains(TOKEN));

        // 移除
        String removed = InboundRegistration.remove(rotated, InboundRegistration.NAME);
        T.ok("移除后不含我们的条目", !removed.contains("xiaoi-plus"));
        T.ok("移除后别人的还在", removed.contains("\"name\":\"other\""));
        T.eq("移除不存在的条目返回原串", removed,
                InboundRegistration.remove(removed, InboundRegistration.NAME));

        // 坏 JSON 一律不动
        T.eq("坏 JSON 返回 null", null,
                InboundRegistration.upsert("{oops", InboundRegistration.NAME, "u", TOKEN));
        T.eq("坏 JSON 移除也返回 null", null,
                InboundRegistration.remove("{oops", InboundRegistration.NAME));
        T.eq("servers 类型不对返回 null", null,
                InboundRegistration.upsert("{\"servers\":1}", InboundRegistration.NAME, "u", TOKEN));

        T.eq("names 列出全部", Integer.valueOf(2),
                InboundRegistration.names(merged).size());
    }

    // ------------------------------------------------------------- MCP 协议

    private static void protocol() {
        StatsCounter stats = new StatsCounter();
        McpBridge bridge = bridge(new FakeTools(), stats, TOKEN, "0.4.0-test");

        // initialize
        Map<?, ?> init = (Map<?, ?>) Json.read(bridge.handle(
                "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\"}"));
        Map<?, ?> result = (Map<?, ?>) init.get("result");
        T.eq("initialize 回协议版本", "2025-03-26", result.get("protocolVersion"));
        T.eq("initialize 服务名", "xiaoi-plus",
                ((Map<?, ?>) result.get("serverInfo")).get("name"));
        T.ok("initialize 带 instructions", result.get("instructions").toString().length() > 0);

        // ping
        Map<?, ?> ping = (Map<?, ?>) Json.read(bridge.handle(
                "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"ping\"}"));
        T.ok("ping 有 result", ping.containsKey("result"));
        T.eq("ping id 回显", 2L, ping.get("id"));

        // tools/list
        Map<?, ?> list = (Map<?, ?>) Json.read(bridge.handle(
                "{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"tools/list\"}"));
        List<?> tools = (List<?>) ((Map<?, ?>) list.get("result")).get("tools");
        T.eq("只读档六个工具（含 usage）", Integer.valueOf(6), tools.size());
        T.eq("工具顺序固定", "xiaoai_status",
                ((Map<?, ?>) tools.get(0)).get("name"));
        T.eq("每个工具都有 inputSchema", true,
                ((Map<?, ?>) tools.get(3)).containsKey("inputSchema"));

        // tools/call：四个都要能跑
        String[] names = {"xiaoai_status", "xiaoai_config", "xiaoai_logs", "xiaoai_stats", "xiaoai_prompt"};
        for (String name : names) {
            String resp = bridge.handle("{\"jsonrpc\":\"2.0\",\"id\":4,\"method\":\"tools/call\","
                    + "\"params\":{\"name\":\"" + name + "\",\"arguments\":{}}}");
            Map<?, ?> r = (Map<?, ?>) Json.read(resp);
            Map<?, ?> res = (Map<?, ?>) r.get("result");
            T.ok(name + " 有 content", res != null && res.get("content") instanceof List);
            List<?> content = (List<?>) res.get("content");
            Map<?, ?> first = (Map<?, ?>) content.get(0);
            T.eq(name + " 内容类型 text", "text", first.get("type"));
            T.ok(name + " 内容是合法 JSON", parseOrNull((String) first.get("text")) != null);
        }
        T.eq("五次调用都记了统计", 5L, stats.summary().get("total"));

        // 未知方法 / 未知工具
        Map<?, ?> unknownMethod = (Map<?, ?>) Json.read(bridge.handle(
                "{\"jsonrpc\":\"2.0\",\"id\":5,\"method\":\"resources/list\"}"));
        T.eq("未知方法错误码", -32601L,
                ((Map<?, ?>) unknownMethod.get("error")).get("code"));
        Map<?, ?> unknownTool = (Map<?, ?>) Json.read(bridge.handle(
                "{\"jsonrpc\":\"2.0\",\"id\":6,\"method\":\"tools/call\","
                        + "\"params\":{\"name\":\"rm -rf\"}}"));
        T.eq("未知工具错误码", -32602L, ((Map<?, ?>) unknownTool.get("error")).get("code"));

        // 通知（无 id）不产生响应
        T.eq("通知返回 null", null, bridge.handle(
                "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}"));
        // 坏 JSON
        Map<?, ?> bad = (Map<?, ?>) Json.read(bridge.handle("{"));
        T.eq("坏 JSON 解析错误码", -32700L, ((Map<?, ?>) bad.get("error")).get("code"));

        // 鉴权
        T.eq("正确令牌通过", true, bridge.authorized("Bearer " + TOKEN));
        T.eq("错误令牌拒绝", false, bridge.authorized("Bearer nope"));
        T.eq("缺头拒绝", false, bridge.authorized(null));
        T.eq("空令牌一律拒绝", false,
                bridge(new FakeTools(), null, "", "x").authorized("Bearer "));

        // /health 与 SDK 的解析器兼容
        Map<String, String> kv = BridgeClient.Health.parseKeyValue(
                bridge.healthString(8771, ToolProfile.READONLY_PROFILE));
        T.eq("health port", "8771", kv.get("port"));
        T.eq("health tools（只读档）", "6", kv.get("tools"));
        T.eq("health profile", "readonly", kv.get("profile"));
        T.eq("health auth", "token", kv.get("auth"));
        T.eq("health 未实现设备动作", "down", kv.get("agent"));
        T.eq("health hooks", "on", kv.get("hooks"));
        T.eq("health prefs", "rw", kv.get("prefs"));
    }

    // ------------------------------------------------------------- profile 与写闸门

    private static void profileAndMemory() {
        // 只有明确写 full 才给完整档，其它一律只读
        T.eq("profile=null → readonly", "readonly", ToolProfile.parse(null).name());
        T.eq("profile=空 → readonly", "readonly", ToolProfile.parse("").name());
        T.eq("profile=乱写 → readonly", "readonly", ToolProfile.parse("everything").name());
        T.eq("profile=FULL 大小写/空白容忍", "full", ToolProfile.parse(" FULL ").name());

        WriteGate gate = new WriteGate(8);
        FakeTools fake = new FakeTools();
        McpBridge full = withGate(fake, gate);
        McpBridge ro = withGate(fake, gate);

        T.eq("只读档工具数", 6, ro.toolCount(ToolProfile.READONLY_PROFILE));
        // 6 只读 + 记忆 / 模型测试 / 写配置 / 记录管理 / 超级岛
        T.eq("完整档工具数", 11, full.toolCount(ToolProfile.FULL_PROFILE));

        Map<?, ?> list = (Map<?, ?>) Json.read(full.handle(
                "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\"}",
                ToolProfile.FULL_PROFILE));
        List<?> tools = (List<?>) ((Map<?, ?>) list.get("result")).get("tools");
        T.eq("完整档末尾是 xiaoai_island", "xiaoai_island",
                ((Map<?, ?>) tools.get(tools.size() - 1)).get("name"));

        // 官方 JSON 说明由上层注入（bridge 包本身不 import 内核，保持纯 JVM 可测）
        McpBridge withSpec = new McpBridge(
                XiaoiToolSet.build(fake, "SPEC-MARKER"), new XiaoiHost(fake, "0.4.0-test"),
                new StatsCounter(), gate, TOKEN);
        Map<?, ?> specList = (Map<?, ?>) Json.read(withSpec.handle(
                "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/list\"}",
                ToolProfile.FULL_PROFILE));
        List<?> specTools = (List<?>) ((Map<?, ?>) specList.get("result")).get("tools");
        String islandDesc = String.valueOf(
                ((Map<?, ?>) specTools.get(specTools.size() - 1)).get("description"));
        T.ok("工具描述带注入的官方说明", islandDesc.contains("SPEC-MARKER"));
        T.ok("说明有小标题", islandDesc.contains("miui.focus.param 调用说明"));
        // 只读档调记忆 → 拒绝
        Map<?, ?> denied = (Map<?, ?>) Json.read(ro.handle(call("xiaoai_memory", Json.obj()),
                ToolProfile.READONLY_PROFILE));
        T.ok("只读档拒绝记忆工具", denied.get("error") != null);

        // ---------------------------------------------------------- 超级岛
        // 只读档没有它；完整档能调；op 只认三值；幂等键与正文原样到宿主
        Map<?, ?> noIsland = (Map<?, ?>) Json.read(ro.handle(call("xiaoai_island", Json.obj()),
                ToolProfile.READONLY_PROFILE));
        T.ok("只读档拒绝超级岛", noIsland.get("error") != null);

        Map<String, Object> show = Json.obj();
        show.put("op", "show");
        show.put("id", "t1");
        show.put("title", "标题");
        show.put("text", "正文");
        Map<?, ?> shown = ok(full, call("xiaoai_island", show));
        T.eq("超级岛 show 回显 op", "show", shown.get("op"));
        T.eq("超级岛 delivered", Boolean.TRUE, shown.get("delivered"));
        T.eq("超级岛参数到达宿主", "show|t1|标题|正文||focus", FakeTools.LAST_ISLAND.get());

        Map<String, Object> plain = Json.obj();
        plain.put("op", "show");
        plain.put("style", "plain");
        ok(full, call("xiaoai_island", plain));
        T.eq("超级岛 style=plain 透传", "show|||||plain", FakeTools.LAST_ISLAND.get());

        Map<String, Object> badOp = Json.obj();
        badOp.put("op", "boom");
        Map<?, ?> rejectedOp = (Map<?, ?>) Json.read(full.handle(call("xiaoai_island", badOp),
                ToolProfile.FULL_PROFILE));
        T.ok("超级岛 op 只认三值", rejectedOp.get("error") != null);

        Map<?, ?> probed = ok(full, call("xiaoai_island", Json.obj()));
        T.eq("超级岛不填 op 默认 probe", "probe", probed.get("op"));

        // 读
        Map<String, Object> get = Json.obj();
        get.put("op", "get");
        get.put("section", "基本信息");
        Map<?, ?> read = ok(full, call("xiaoai_memory", get));
        T.eq("记忆读回 file", "MEMORY.md", read.get("file"));

        // 写：第一次不带令牌 → 要确认
        Map<String, Object> append = Json.obj();
        append.put("op", "append");
        append.put("section", "兴趣爱好");
        append.put("text", "- 新条目");
        Map<?, ?> need = ok(full, call("xiaoai_memory", append));
        T.eq("写操作要求确认", Boolean.TRUE, need.get("needsConfirmation"));
        String token = (String) need.get("confirmToken");
        T.ok("确认令牌非空", token != null && token.length() >= 16);
        T.eq("确认前没有真正落盘", null, FakeTools.LAST_WRITE.get());
        T.eq("待确认凭证数 1", 1, gate.pendingCount());

        // 带令牌 → 执行
        append.put("confirmToken", token);
        Map<?, ?> done = ok(full, call("xiaoai_memory", append));
        T.eq("执行后 ok=true", Boolean.TRUE, done.get("ok"));
        T.eq("内容到达宿主", "- 新条目", FakeTools.LAST_WRITE.get());
        T.eq("令牌已消费", 0, gate.pendingCount());

        // 令牌复用 → 拒绝
        Map<?, ?> replay = (Map<?, ?>) Json.read(full.handle(call("xiaoai_memory", append),
                ToolProfile.FULL_PROFILE));
        T.ok("令牌一次性", replay.get("error") != null);

        // 参数变了 → 令牌失效
        Map<String, Object> t2 = Json.obj();
        t2.put("op", "append");
        t2.put("section", "兴趣爱好");
        t2.put("text", "- 原参数");
        Map<?, ?> need2 = ok(full, call("xiaoai_memory", t2));
        t2.put("confirmToken", need2.get("confirmToken"));
        t2.put("text", "- 换成另一段");
        Map<?, ?> changed = (Map<?, ?>) Json.read(full.handle(call("xiaoai_memory", t2),
                ToolProfile.FULL_PROFILE));
        T.ok("参数变了令牌失效", changed.get("error") != null);

        // 参数校验
        Map<String, Object> badFile = Json.obj();
        badFile.put("file", "PASSWORD");
        T.ok("未知 file 被拒", err(full, call("xiaoai_memory", badFile)));
        Map<String, Object> noSection = Json.obj();
        noSection.put("op", "append");
        noSection.put("text", "x");
        T.ok("写记忆缺 section 被拒", err(full, call("xiaoai_memory", noSection)));
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < 5000; i++) big.append('x');
        Map<String, Object> tooBig = Json.obj();
        tooBig.put("op", "append");
        tooBig.put("section", "x");
        tooBig.put("text", big.toString());
        T.ok("超长写入被拒", err(full, call("xiaoai_memory", tooBig)));

        T.ok("审计有记录", gate.auditRecent(20).size() >= 4);
        T.eq("审计最新一条在首位", true,
                Json.read(Json.write(gate.auditRecent(20))).toString().contains("memory."));
    }

    /** 错误文案（没有错误时返回空串）。 */
    private static String errText(McpBridge bridge, String body) {
        Map<?, ?> resp = (Map<?, ?>) Json.read(bridge.handle(body, ToolProfile.FULL_PROFILE));
        Object e = resp.get("error");
        if (e instanceof String) return (String) e;
        if (e instanceof Map) {
            Object msg = ((Map<?, ?>) e).get("message");
            return msg instanceof String ? (String) msg : "";
        }
        return "";
    }

    private static boolean err(McpBridge bridge, String body) {
        Map<?, ?> resp = (Map<?, ?>) Json.read(bridge.handle(body, ToolProfile.FULL_PROFILE));
        return resp.get("error") != null;
    }

    /** 构造一条 tools/call 请求体。 */
    private static String call(String tool, Map<String, Object> args) {
        Map<String, Object> params = Json.obj();
        params.put("name", tool);
        params.put("arguments", args);
        Map<String, Object> req = Json.obj();
        req.put("jsonrpc", "2.0");
        req.put("id", 7);
        req.put("method", "tools/call");
        req.put("params", params);
        return Json.write(req);
    }

    /** 断言调用成功并取出工具返回的 JSON。 */
    private static Map<?, ?> ok(McpBridge bridge, String body) {
        Map<?, ?> resp = (Map<?, ?>) Json.read(bridge.handle(body, ToolProfile.FULL_PROFILE));
        Object error = resp.get("error");
        if (error != null) throw new IllegalStateException("工具调用失败：" + Json.write(error));
        Map<?, ?> result = (Map<?, ?>) resp.get("result");
        List<?> content = (List<?>) result.get("content");
        String text = (String) ((Map<?, ?>) content.get(0)).get("text");
        return (Map<?, ?>) Json.read(text);
    }

    // ------------------------------------------------------------- 配置写

    private static void configWrite() {
        // 白名单与取值校验
        T.ok("允许 model", ConfigWrite.parse("{\"key\":\"model\",\"value\":\"m\"}").ok);
        T.ok("允许 marker", ConfigWrite.parse("{\"key\":\"marker\",\"value\":true}").ok);
        T.ok("拒绝 base_url",
                !ConfigWrite.parse("{\"key\":\"base_url\",\"value\":\"https://evil\"}").ok);
        T.ok("拒绝 api_key", !ConfigWrite.parse("{\"key\":\"api_key\",\"value\":\"sk\"}").ok);
        T.ok("拒绝 enabled", !ConfigWrite.parse("{\"key\":\"enabled\",\"value\":false}").ok);
        T.ok("拒绝 token", !ConfigWrite.parse("{\"key\":\"token\",\"value\":\"x\"}").ok);
        T.ok("拒绝未知键", !ConfigWrite.parse("{\"key\":\"whatever\",\"value\":1}").ok);
        T.ok("拒绝空 model", !ConfigWrite.parse("{\"key\":\"model\",\"value\":\"  \"}").ok);
        T.ok("拒绝坏 prompt_mode",
                !ConfigWrite.parse("{\"key\":\"prompt_mode\",\"value\":\"x\"}").ok);
        T.ok("拒绝超长 model", !ConfigWrite.parse("{\"key\":\"model\",\"value\":\""
                + repeat('x', Contract.MODEL_MAX + 1) + "\"}").ok);
        T.ok("拒绝坏 JSON", !ConfigWrite.parse("{oops").ok);
        T.ok("拒绝空请求", !ConfigWrite.parse("{}").ok);

        ConfigWrite.Plan batch = ConfigWrite.parse(
                "{\"ops\":[{\"key\":\"model\",\"value\":\"a\"},{\"key\":\"model\",\"value\":\"b\"}]}");
        T.eq("同批重复键后者生效", "b", batch.ops.get(0).stringValue);
        T.eq("同批去重后一条", 1, batch.ops.size());

        // 工具路径：两步确认
        WriteGate gate = new WriteGate(8);
        FakeTools fake = new FakeTools();
        McpBridge full = withGate(fake, gate);

        Map<String, Object> args = Json.obj();
        args.put("model", "deepseek-chat");
        args.put("marker", true);
        Map<?, ?> need = ok(full, call("xiaoai_switch_model", args));
        T.eq("配置写要求确认", Boolean.TRUE, need.get("needsConfirmation"));
        T.eq("确认动作名", "config.write", need.get("action"));
        T.eq("确认前没有写", null, FakeTools.LAST_CONFIG.get());

        args.put("confirmToken", need.get("confirmToken"));
        Map<?, ?> done = ok(full, call("xiaoai_switch_model", args));
        T.eq("配置写 ok", Boolean.TRUE, done.get("ok"));
        T.ok("写到达宿主", FakeTools.LAST_CONFIG.get() != null
                && FakeTools.LAST_CONFIG.get().size() == 2);
        T.eq("第一个键是 model", "model", FakeTools.LAST_CONFIG.get().get(0).key);

        // 参数变了 → 令牌失效
        Map<String, Object> changed = Json.obj();
        changed.put("model", "m1");
        Map<?, ?> n2 = ok(full, call("xiaoai_switch_model", changed));
        changed.put("confirmToken", n2.get("confirmToken"));
        changed.put("model", "m2");
        T.ok("改了 model 令牌失效", err(full, call("xiaoai_switch_model", changed)));

        T.ok("什么都不提供被拒", err(full, call("xiaoai_switch_model", Json.obj())));

        // 通道自身的开关与凭据：一律拒绝，且要说清是「刻意」而不是「拼错」
        Map<String, Object> tokenOnly = Json.obj();
        tokenOnly.put("token", "hijack");
        String tokenErr = errText(full, call("xiaoai_switch_model", tokenOnly));
        T.ok("写 token 被拒", tokenErr.length() > 0);
        T.ok("写 token 的拒绝文案提到通道", tokenErr.contains("通道"));
        Map<String, Object> bridgeOnly = Json.obj();
        bridgeOnly.put("bridge", Boolean.FALSE);
        T.ok("写 bridge 被拒", err(full, call("xiaoai_switch_model", bridgeOnly)));

        // 只读档：看不到也调不了
        McpBridge ro = withGate(fake, gate);
        Map<?, ?> denied = (Map<?, ?>) Json.read(ro.handle(
                call("xiaoai_switch_model", Json.obj()), ToolProfile.READONLY_PROFILE));
        T.ok("只读档拒绝配置写", denied.get("error") != null);

        // xiaoai_config 的敏感段：只读档没有 editable，完整档才有
        Map<?, ?> roCfg = (Map<?, ?>) Json.read(withGate(fake, gate).handle(
                call("xiaoai_config", Json.obj()), ToolProfile.READONLY_PROFILE));
        String roText = (String) ((Map<?, ?>) ((List<?>) ((Map<?, ?>) roCfg.get("result"))
                .get("content")).get(0)).get("text");
        T.ok("只读档 config 不含 editable", !roText.contains("editable"));
        Map<?, ?> fullCfg = (Map<?, ?>) Json.read(withGate(fake, gate).handle(
                call("xiaoai_config", Json.obj()), ToolProfile.FULL_PROFILE));
        String fullText = (String) ((Map<?, ?>) ((List<?>) ((Map<?, ?>) fullCfg.get("result"))
                .get("content")).get(0)).get("text");
        T.ok("完整档 config 带 editable", fullText.contains("editable"));

        // xiaoai_usage：只读档也可见（诊断能力），且三份数分开给
        String listBody = "{\"jsonrpc\":\"2.0\",\"id\":99,\"method\":\"tools/list\"}";
        Map<?, ?> listResp = (Map<?, ?>) Json.read(
                withGate(fake, gate).handle(listBody, ToolProfile.READONLY_PROFILE));
        List<?> usageTools = (List<?>) ((Map<?, ?>) listResp.get("result")).get("tools");
        boolean hasUsage = false;
        for (Object o : usageTools) {
            if ("xiaoai_usage".equals(((Map<?, ?>) o).get("name"))) hasUsage = true;
        }
        T.ok("只读档能看到 xiaoai_usage", hasUsage);
        Map<?, ?> usageResp = (Map<?, ?>) Json.read(withGate(fake, gate).handle(
                call("xiaoai_usage", Json.obj()), ToolProfile.READONLY_PROFILE));
        T.ok("usage 有 local 段", usageResp.toString().contains("local"));

        trustGate();
    }

    /**
     * 写配置的信任边界。
     *
     * <p>relay 已删除：写配置由小爱侧直接落 {@code config.json}。原来 relay 守的
     * 「谁能改端点」现在由 {@link ConfigWrite} 的 allowSensitive 守——只有本机
     * full 档调用方才放行，其余一律按旧口径拒绝。</p>
     */
    private static void trustGate() {
        String endpoint = "{\"key\":\"base_url\",\"value\":\"https://evil.example\"}";
        ConfigWrite.Plan refused = ConfigWrite.parse(endpoint, false);
        T.eq("非可信方写端点被拒", Boolean.FALSE, Boolean.valueOf(refused.ok));
        T.ok("拒绝文案仍提到端点", refused.error.contains("端点"));

        ConfigWrite.Plan allowed = ConfigWrite.parse(endpoint, true);
        T.eq("可信方可以写端点", Boolean.TRUE, Boolean.valueOf(allowed.ok));
        T.eq("端点值原样带出", "https://evil.example", allowed.ops.get(0).stringValue);

        T.eq("非可信方写开关被拒", Boolean.FALSE,
                Boolean.valueOf(ConfigWrite.parse("{\"key\":\"enabled\",\"value\":false}", false).ok));
        T.eq("可信方可以写开关", Boolean.TRUE,
                Boolean.valueOf(ConfigWrite.parse("{\"key\":\"enabled\",\"value\":false}", true).ok));

        T.eq("端点必须是 https", Boolean.FALSE,
                Boolean.valueOf(ConfigWrite.parse(
                        "{\"key\":\"base_url\",\"value\":\"http://x.example\"}", true).ok));
        T.eq("端点可以清空", Boolean.TRUE,
                Boolean.valueOf(ConfigWrite.parse("{\"key\":\"base_url\",\"value\":\"\"}", true).ok));
        T.eq("开关必须是布尔", Boolean.FALSE,
                Boolean.valueOf(ConfigWrite.parse("{\"key\":\"enabled\",\"value\":\"yes\"}", true).ok));
        T.eq("未知键仍被拒", Boolean.FALSE,
                Boolean.valueOf(ConfigWrite.parse("{\"key\":\"surprise\",\"value\":1}", true).ok));
        T.eq("旧的口径：target_version 仍禁", Boolean.FALSE,
                Boolean.valueOf(ConfigWrite.parse(
                        "{\"key\":\"target_version\",\"value\":\"8.2.90\"}", true).ok));
    }

    private static String repeat(char c, int n) {
        StringBuilder sb = new StringBuilder(n);
        for (int i = 0; i < n; i++) sb.append(c);
        return sb.toString();
    }

    // ------------------------------------------------------------- HTTP

    private static void transport() {
        int base = 18771;
        McpBridge bridge = bridge(new FakeTools(), new StatsCounter(), TOKEN, "0.4.0-test");
        BridgeServer server = new BridgeServer(bridge, new LogRing(8), null, base);
        int port = server.start();
        T.ok("服务端起来了", port > 0);
        if (port <= 0) return;

        try {
            String good = "Bearer " + TOKEN;

            Resp health = get(port, "/health", good);
            T.eq("health 200", Integer.valueOf(200), health.code);
            T.ok("health 是 k=v 串", health.body.contains("port=" + port));

            Resp noAuth = get(port, "/health", null);
            T.eq("缺令牌 401", Integer.valueOf(401), noAuth.code);

            Resp badAuth = get(port, "/health", "Bearer wrong");
            T.eq("错令牌 401", Integer.valueOf(401), badAuth.code);

            Resp logs = get(port, "/logs?limit=5&since=0", good);
            T.eq("logs 200", Integer.valueOf(200), logs.code);
            T.ok("logs 是 JSON", parseOrNull(logs.body) != null);

            Resp stats = get(port, "/stats?days=3", good);
            T.eq("stats 200", Integer.valueOf(200), stats.code);

            Resp missing = get(port, "/nope", good);
            T.eq("未知路径 404", Integer.valueOf(404), missing.code);

            Resp getMcp = get(port, "/mcp", good);
            T.eq("GET /mcp 405", Integer.valueOf(405), getMcp.code);

            Resp init = post(port, "/mcp", good,
                    "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\"}");
            T.eq("POST /mcp 200", Integer.valueOf(200), init.code);
            T.ok("POST /mcp 回 JSON-RPC", init.body.contains("\"protocolVersion\""));

            Resp notify = post(port, "/mcp", good,
                    "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}");
            T.eq("通知回 202", Integer.valueOf(202), notify.code);
            T.eq("202 无正文", 0, notify.body.length());

            Resp authPost = post(port, "/mcp", null,
                    "{\"jsonrpc\":\"2.0\",\"id\":9,\"method\":\"ping\"}");
            T.eq("POST 无令牌 401", Integer.valueOf(401), authPost.code);
        } finally {
            server.stop();
        }
        T.eq("停止后不再监听", false, server.running());
        T.eq("停止后端口归零", Integer.valueOf(0), Integer.valueOf(server.port()));
    }

    // ------------------------------------------------------------- 测试替身

    /** 按小爱这套工具 + 宿主信息组装协议层（测试里唯一需要知道细节的地方）。 */
    private static McpBridge bridge(FakeTools tools, StatsCounter stats, String token,
                                    String version) {
        return new McpBridge(XiaoiToolSet.build(tools), new XiaoiHost(tools, version), stats, token);
    }

    /** 带指定写闸门（测确认令牌复用/失效时用）。 */
    private static McpBridge withGate(FakeTools tools, WriteGate gate) {
        return new McpBridge(XiaoiToolSet.build(tools), new XiaoiHost(tools, "0.4.0-test"),
                new StatsCounter(), gate, TOKEN);
    }

    private static final class FakeTools implements plus.xiaoi.module.hook.bridge.XiaoiTools {
        static final java.util.concurrent.atomic.AtomicReference<String> LAST_WRITE =
                new java.util.concurrent.atomic.AtomicReference<String>();

        @Override
        public boolean hooksActive() {
            return true;
        }

        @Override
        public boolean prefsWritable() {
            return true;
        }

        @Override
        public Map<String, Object> prompt() {
            Map<String, Object> m = Json.obj();
            m.put("mode", "append");
            m.put("chars", 12);
            return m;
        }

        @Override
        public Map<String, Object> testModel(String baseUrl, String apiKey, String model) {
            Map<String, Object> m = Json.obj();
            m.put("ok", Boolean.TRUE);
            m.put("status", Integer.valueOf(200));
            m.put("reply", "pong");
            return m;
        }

        /** 超级岛：记下最后一次参数，返回一个最小响应。 */
        static final java.util.concurrent.atomic.AtomicReference<String> LAST_ISLAND =
                new java.util.concurrent.atomic.AtomicReference<String>();

        @Override
        public Map<String, Object> island(String op, String id, String title, String text,
                                          String rawParam, String style) {
            LAST_ISLAND.set(op + "|" + id + "|" + title + "|" + text + "|" + rawParam
                    + "|" + style);
            Map<String, Object> m = Json.obj();
            m.put("ok", Boolean.TRUE);
            m.put("op", op);
            m.put("delivered", Boolean.valueOf("show".equals(op)));
            return m;
        }

        @Override
        public Map<String, Object> memoryRead(String file, String section, int limit) {
            Map<String, Object> m = Json.obj();
            m.put("file", file);
            m.put("section", section);
            m.put("text", "- 假记忆条目");
            m.put("sections", Json.arr());
            return m;
        }

        @Override
        public Map<String, Object> memoryAppend(String file, String section, String text) {
            return memWrite(file, section, text);
        }

        @Override
        public Map<String, Object> memoryReplace(String file, String section, String text) {
            return memWrite(file, section, text);
        }

        private Map<String, Object> memWrite(String file, String section, String text) {
            LAST_WRITE.set(text);
            Map<String, Object> m = Json.obj();
            m.put("ok", Boolean.TRUE);
            m.put("changed", Boolean.TRUE);
            m.put("file", file);
            m.put("section", section);
            return m;
        }

        static final java.util.concurrent.atomic.AtomicReference<java.util.List<ConfigWrite.Op>>
                LAST_CONFIG = new java.util.concurrent.atomic.AtomicReference<java.util.List<ConfigWrite.Op>>();

        @Override
        public Map<String, Object> configWrite(java.util.List<ConfigWrite.Op> ops) {
            LAST_CONFIG.set(ops);
            Map<String, Object> m = Json.obj();
            m.put("ok", Boolean.TRUE);
            List<Object> applied = Json.arr();
            for (ConfigWrite.Op op : ops) {
                applied.add(op.key);
            }
            m.put("applied", applied);
            return m;
        }

        @Override
        public Map<String, Object> status() {
            Map<String, Object> m = Json.obj();
            m.put("hooksActive", Boolean.TRUE);
            return m;
        }

        @Override
        public Map<String, Object> usage(boolean refresh, int limit) {
            Map<String, Object> m = Json.obj();
            List<Object> local = Json.arr();
            Map<String, Object> row = Json.obj();
            row.put("source", "local");
            row.put("model", "m");
            row.put("totalTokens", Long.valueOf(65));
            local.add(row);
            m.put("local", local);
            m.put("officialDeltaEstimate", Double.valueOf(0.02));
            return m;
        }

        @Override
        public Map<String, Object> config(boolean full) {
            Map<String, Object> m = Json.obj();
            m.put("model", "test-model");
            if (full) {
                Map<String, Object> e = Json.obj();
                e.put("apiKey", "sk-test-plain");
                m.put("editable", e);
            }
            return m;
        }

        @Override
        public Map<String, Object> logs(int limit, long since) {
            Map<String, Object> m = Json.obj();
            m.put("count", 0);
            m.put("entries", Json.arr());
            return m;
        }

        @Override
        public Map<String, Object> stats(int days) {
            Map<String, Object> m = Json.obj();
            m.put("days", Json.arr());
            return m;
        }
    }

    private static final class Resp {
        final int code;
        final String body;

        Resp(int code, String body) {
            this.code = code;
            this.body = body;
        }
    }

    private static Resp get(int port, String path, String auth) {
        return request("GET", port, path, auth, null);
    }

    private static Resp post(int port, String path, String auth, String body) {
        return request("POST", port, path, auth, body);
    }

    private static Resp request(String method, int port, String path, String auth, String body) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL("http://127.0.0.1:" + port + path).openConnection();
            c.setRequestMethod(method);
            c.setConnectTimeout(2000);
            c.setReadTimeout(4000);
            if (auth != null) c.setRequestProperty("Authorization", auth);
            if (body != null) {
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json");
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                c.setRequestProperty("Content-Length", String.valueOf(bytes.length));
                OutputStream out = c.getOutputStream();
                out.write(bytes);
                out.flush();
                out.close();
            }
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            return new Resp(code, readAll(in));
        } catch (Throwable t) {
            return new Resp(-1, String.valueOf(t));
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static String readAll(InputStream in) {
        if (in == null) return "";
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (Throwable t) {
            return "";
        } finally {
            try {
                in.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private static Object parseOrNull(String s) {
        try {
            return Json.read(s);
        } catch (Throwable t) {
            return null;
        }
    }
}
