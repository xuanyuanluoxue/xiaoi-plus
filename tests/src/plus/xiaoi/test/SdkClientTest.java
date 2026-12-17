/* SPDX-License-Identifier: Apache-2.0 */
package plus.xiaoi.test;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import plus.xiaoi.module.Json;
import plus.xiaoi.module.core.ToolCatalog;
import plus.xiaoi.sdk.BridgeClient;
import plus.xiaoi.sdk.xiaoi.UsageProbe;
import plus.xiaoi.sdk.HostTools;
import plus.xiaoi.sdk.HttpTransport;
import plus.xiaoi.sdk.McpClient;

/**
 * sdk-client 的端到端测试：起真实 HTTP 服务端，走完整 JSON-RPC 链路。
 *
 * <p>覆盖：正常响应、JSON-RPC error、鉴权头、连接失败、HTTP 错误码、
 * 参数本地校验、以及「不抛异常」这条契约。</p>
 */
public final class SdkClientTest {

    private SdkClientTest() {}

    public static int run() throws Exception {
        final AtomicReference<String> lastAuth = new AtomicReference<String>();
        final AtomicReference<String> lastBody = new AtomicReference<String>();
        final AtomicReference<String> lastPath = new AtomicReference<String>();
        final java.util.concurrent.atomic.AtomicInteger switchCalls =
                new java.util.concurrent.atomic.AtomicInteger();
        final AtomicReference<String> lastConfig = new AtomicReference<String>();
        final AtomicInteger memoryCalls = new AtomicInteger();

        HttpServer srv = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);

        srv.createContext("/mcp", new HttpHandler() {
            public void handle(HttpExchange e) {
                lastAuth.set(e.getRequestHeaders().getFirst("Authorization"));
                String q = e.getRequestURI().getQuery();
                lastPath.set(e.getRequestURI().getPath() + (q == null ? "" : "?" + q));
                String req = new String(readAll(e), StandardCharsets.UTF_8);
                lastBody.set(req);

                Object parsed = Json.read(req);
                Map<?, ?> m = parsed instanceof Map ? (Map<?, ?>) parsed : null;
                String method = m == null ? "" : Json.optString(m, "method", "");
                Object id = m == null ? null : m.get("id");
                Map<?, ?> params = m == null || !(m.get("params") instanceof Map)
                        ? null : (Map<?, ?>) m.get("params");
                String tool = params == null ? "" : Json.optString(params, "name", "");

                if ("initialize".equals(method)) {
                    send(e, 200, result(id, "{\"protocolVersion\":\"2025-03-26\","
                            + "\"serverInfo\":{\"name\":\"xiaoi-plus\"}}"));
                    return;
                }
                if ("ping".equals(method)) {
                    send(e, 200, result(id, "{}"));
                    return;
                }
                if ("tools/list".equals(method)) {
                    send(e, 200, result(id, "{\"tools\":["
                            + "{\"name\":\"xiaoai_status\"},"
                            + "{\"name\":\"xiaoai_action\"}]}"));
                    return;
                }
                if ("tools/call".equals(method)) {
                    if ("xiaoai_status".equals(tool)) {
                        send(e, 200, result(id, "{\"content\":[{\"type\":\"text\","
                                + "\"text\":\"facade=true\"}],\"isError\":false}"));
                        return;
                    }
                    if ("xiaoai_memory".equals(tool)) {
                        memoryCalls.incrementAndGet();
                        Map<?, ?> args = params == null || !(params.get("arguments") instanceof Map)
                                ? null : (Map<?, ?>) params.get("arguments");
                        boolean confirmed = args != null && args.get("confirmToken") != null;
                        String payload = confirmed ? "{\"ok\":true}" : "{\"confirmToken\":\"ct-1\"}";
                        send(e, 200, result(id, "{\"content\":[{\"type\":\"text\",\"text\":"
                                + Json.write(payload) + "}],\"isError\":false}"));
                        return;
                    }
                    if ("xiaoai_switch_model".equals(tool)) {
                        switchCalls.incrementAndGet();
                        Map<?, ?> args = params == null || !(params.get("arguments") instanceof Map)
                                ? null : (Map<?, ?>) params.get("arguments");
                        if (args == null || args.isEmpty()) {
                            send(e, 200, "{\"jsonrpc\":\"2.0\",\"id\":" + jsonId(id)
                                    + ",\"error\":{\"code\":-32602,\"message\":\"没有要写入的字段\"}}");
                            return;
                        }
                        boolean confirmed = args.get("confirmToken") != null;
                        lastConfig.set(String.valueOf(args.get("model")) + "|" + confirmed);
                        String payload = confirmed ? "{\"ok\":true,\"model\":\"m2\"}"
                                : "{\"confirmToken\":\"ct-cfg\"}";
                        send(e, 200, result(id, "{\"content\":[{\"type\":\"text\",\"text\":"
                                + Json.write(payload) + "}],\"isError\":false}"));
                        return;
                    }
                    if ("boom".equals(tool)) {
                        send(e, 200, "{\"jsonrpc\":\"2.0\",\"id\":" + jsonId(id)
                                + ",\"error\":{\"code\":-32602,\"message\":\"invalid params\"}}");
                        return;
                    }
                }
                // 未知方法 → 标准 JSON-RPC error
                send(e, 200, "{\"jsonrpc\":\"2.0\",\"id\":" + jsonId(id)
                        + ",\"error\":{\"code\":-32601,\"message\":\"method not found\"}}");
            }
        });

        // 固定返回 500，用于验证 HTTP 错误路径
        srv.createContext("/boom", new HttpHandler() {
            public void handle(HttpExchange e) {
                send(e, 500, "server exploded");
            }
        });

        // /health：正常返回 k=v 串；带错误 token 时 401
        srv.createContext("/health", new HttpHandler() {
            public void handle(HttpExchange e) {
                String auth = e.getRequestHeaders().getFirst("Authorization");
                if (!"Bearer good-token".equals(auth)) {
                    send(e, 401, "unauthorized");
                    return;
                }
                send(e, 200, "ok facade=true port=8771 auth=token tools=24 agent=ipc hooks=on prefs=rw profile=full version=0.2.0");
            }
        });

        // /logs：回显 limit / since，便于断言查询串拼装
        srv.createContext("/logs", new HttpHandler() {
            public void handle(HttpExchange e) {
                send(e, 200, "{\"count\":1,\"query\":\"" + e.getRequestURI().getQuery() + "\"}");
            }
        });

        // /stats：回显 days
        srv.createContext("/stats", new HttpHandler() {
            public void handle(HttpExchange e) {
                send(e, 200, "{\"days\":\"" + e.getRequestURI().getQuery() + "\"}");
            }
        });

        // /v1/usage：模拟网关账本。尾斜杠必须 404 —— 这正是 UsageProbe 真机上踩到的坑。
        srv.createContext("/v1/usage/", new HttpHandler() {
            public void handle(HttpExchange e) {
                send(e, 404, "{\"error\":\"gateway does not implement /v1/usage/\"}");
            }
        });
        srv.createContext("/v1/usage", new HttpHandler() {
            public void handle(HttpExchange e) {
                send(e, 200, "{\"isValid\":true,\"planName\":\"Mock\","
                        + "\"quota\":{\"limit\":0,\"unit\":\"CNY\",\"used\":1.25},"
                        + "\"remaining\":8.75,\"unit\":\"CNY\",\"used\":1.25}");
            }
        });

        srv.start();
        int port = srv.getAddress().getPort();

        try {
            String base = "http://127.0.0.1:" + port;
            McpClient c = McpClient.of("127.0.0.1", port, "good-token");

            // ------------------------------------------------------ initialize
            McpClient.Result init = c.initialize();
            T.eq("initialize ok", Boolean.TRUE, init.ok);
            T.eq("initialize protocolVersion", "2025-03-26", init.str("protocolVersion"));
            T.eq("initialize 带 Bearer", "Bearer good-token", lastAuth.get());
            T.ok("initialize 请求体含 jsonrpc 2.0", lastBody.get().contains("\"jsonrpc\":\"2.0\""));

            // ------------------------------------------------------ ping
            McpClient.Result ping = c.ping();
            T.eq("ping ok", Boolean.TRUE, ping.ok);

            // ------------------------------------------------------ tools/list
            McpClient.Result list = c.toolsList();
            T.eq("tools/list ok", Boolean.TRUE, list.ok);
            Object tools = list.result.get("tools");
            T.eq("tools/list 数量", Integer.valueOf(2),
                    tools instanceof java.util.List ? ((java.util.List<?>) tools).size() : -1);

            // ------------------------------------------------------ tools/call 成功
            McpClient.Result call = c.toolsCall("xiaoai_status", "{}");
            T.eq("tools/call ok", Boolean.TRUE, call.ok);
            T.eq("tools/call 有 content", Boolean.TRUE, call.result.containsKey("content"));

            // ------------------------------------------------------ JSON-RPC error
            McpClient.Result err = c.toolsCall("boom", "{}");
            T.eq("JSON-RPC error 不算 ok", Boolean.FALSE, err.ok);
            T.eq("JSON-RPC error 保留负数错误码", Integer.valueOf(-32602), err.code);
            T.eq("JSON-RPC error 带消息", "invalid params", err.error);
            T.eq("error 时 result 为 null", null, err.result);

            // ------------------------------------------------------ 未知方法
            McpClient.Result unknown = c.call("no/such/method", null);
            T.eq("未知方法不算 ok", Boolean.FALSE, unknown.ok);
            T.eq("未知方法错误码", Integer.valueOf(-32601), unknown.code);

            // ------------------------------------------------------ 参数本地校验
            McpClient.Result blank = c.toolsCall("   ", "{}");
            T.eq("空工具名本地拒绝", Boolean.FALSE, blank.ok);
            T.ok("空工具名提示", blank.error.contains("missing tool name"));

            McpClient.Result badJson = c.toolsCall("x", "{not json");
            T.eq("非法 JSON 本地拒绝", Boolean.FALSE, badJson.ok);
            T.ok("非法 JSON 提示", badJson.error.contains("not valid JSON"));

            McpClient.Result notObj = c.toolsCall("x", "[1,2]");
            T.eq("数组参数被拒绝", Boolean.FALSE, notObj.ok);

            McpClient.Result noMethod = c.call("", null);
            T.eq("空方法名本地拒绝", Boolean.FALSE, noMethod.ok);

            // ------------------------------------------------------ 档位 / toolPayload / HostTools
            T.eq("mcpPath 默认", "/mcp", ToolCatalog.mcpPath(null));
            T.eq("mcpPath full", "/mcp?profile=full", ToolCatalog.mcpPath("full"));

            c.toolsCall("xiaoai_status", "{}", ToolCatalog.PROFILE_FULL);
            T.ok("full 档 tools/call 带 ?profile=full", lastPath.get().contains("?profile=full"));
            c.toolsList(ToolCatalog.PROFILE_FULL);
            T.ok("full 档 tools/list 带 ?profile=full", lastPath.get().contains("?profile=full"));

            McpClient.Result mem = c.toolsCall("xiaoai_memory", "{}");
            T.eq("toolPayload 解析 content 文本", "ct-1",
                    (String) mem.toolPayload().get("confirmToken"));
            T.eq("非 JSON 的 content → toolPayload 为 null", null, call.toolPayload());

            memoryCalls.set(0);
            HostTools ht = new HostTools(c);
            McpClient.Result append = ht.memoryAppend("MEMORY", "A", "- 一行");
            T.eq("memoryAppend ok", Boolean.TRUE, append.ok);
            T.eq("两步确认共调两次", Integer.valueOf(2), memoryCalls.get());
            T.eq("第二步返回 ok=true", Boolean.TRUE, append.toolPayload().get("ok"));

            // 配置写：与记忆同一套两步确认，字段透传
            switchCalls.set(0);
            Map<String, Object> fields = new java.util.LinkedHashMap<String, Object>();
            fields.put("model", "m2");
            fields.put("promptMode", "append");
            McpClient.Result wrote = ht.writeConfig(fields);
            T.eq("writeConfig ok", Boolean.TRUE, Boolean.valueOf(wrote.ok));
            T.eq("writeConfig 两步共调两次", Integer.valueOf(2), switchCalls.get());
            T.eq("writeConfig 第二步带令牌", "m2|true", lastConfig.get());
            T.eq("writeConfig 返回 ok", Boolean.TRUE, wrote.toolPayload().get("ok"));
            T.eq("空字段本地拒绝", Boolean.FALSE, Boolean.valueOf(ht.writeConfig(null).ok));
            T.eq("空 map 本地拒绝", Boolean.FALSE,
                    Boolean.valueOf(ht.writeConfig(new java.util.LinkedHashMap<String, Object>()).ok));

            T.eq("只读档工数", Integer.valueOf(6), ToolCatalog.READONLY.size());
            T.eq("写类额外工数（记忆/模型测试/写配置/记录管理/超级岛）", Integer.valueOf(5),
                    ToolCatalog.WRITE_EXTRA.size());
            T.ok("超级岛在写类档位里", ToolCatalog.WRITE_EXTRA.contains(ToolCatalog.ISLAND));
            T.ok("超级岛不在只读档位里", !ToolCatalog.READONLY.contains(ToolCatalog.ISLAND));
            T.eq("工具前缀", "svc__xiaoai_status",
                    ToolCatalog.withPrefix("svc__", ToolCatalog.STATUS));

            // ------------------------------------------------------ 上游账本（真实 socket）
            UsageProbe.Snapshot snap = UsageProbe.fetch(
                    "http://127.0.0.1:" + port + "/v1", "good-token");
            T.ok("UsageProbe 能拉到账本（不能拼成尾斜杠）", snap != null);
            if (snap != null) {
                T.eq("账本已用", Double.valueOf(1.25), Double.valueOf(snap.used));
                T.eq("账本剩余", Double.valueOf(8.75), Double.valueOf(snap.remaining));
                T.eq("账本套餐", "Mock", snap.plan);
            }
            T.eq("账本不可达返回 null", null, UsageProbe.fetch(
                    "http://127.0.0.1:" + port + "/nope", "k"));
            T.eq("空 key 不发请求", null, UsageProbe.fetch(
                    "http://127.0.0.1:" + port + "/v1", ""));

            // ------------------------------------------------------ 连接失败'
            McpClient dead = McpClient.of("127.0.0.1", 1, "t");
            McpClient.Result deadR = dead.ping();
            T.eq("连不上不算 ok", Boolean.FALSE, deadR.ok);
            T.eq("连不上 code=0", Integer.valueOf(0), deadR.code);
            T.ok("连不上标记 unreachable", deadR.error.contains("unreachable"));

            // ------------------------------------------------------ HTTP 错误
            HttpTransport boom = new HttpTransport(base, "t");
            HttpTransport.Response r500 = boom.get("/boom");
            T.eq("HTTP 500 不算 ok", Boolean.FALSE, r500.ok());
            T.eq("HTTP 500 保留状态码", Integer.valueOf(500), r500.code);
            T.eq("HTTP 500 带响应体", "server exploded", r500.body);

            HttpTransport.Response r404 = boom.get("/nope");
            T.eq("HTTP 404 不算 ok", Boolean.FALSE, r404.ok());

            // ------------------------------------------------------ 传输层边界
            T.eq("baseUrl 去尾斜杠", base,
                    new HttpTransport(base + "///", "t").baseUrl());
            T.throwsIt("空 baseUrl 被拒绝", new Runnable() {
                public void run() {
                    new HttpTransport("", "t");
                }
            });

            // 空 token 不应带 Authorization
            lastAuth.set("sentinel");
            new McpClient(new HttpTransport(base, "")).ping();
            T.eq("空 token 不带 Authorization", null, lastAuth.get());

            // ------------------------------------------------------ BridgeClient：health
            BridgeClient b = BridgeClient.of("127.0.0.1", port, "good-token");
            BridgeClient.Health h = b.health();
            T.eq("health reachable", Boolean.TRUE, h.reachable);
            T.eq("health code", Integer.valueOf(200), h.code);
            T.eq("health facade", Boolean.TRUE, h.facade);
            T.eq("health port", Integer.valueOf(8771), h.port);
            T.eq("health tools", Integer.valueOf(24), h.tools);
            T.eq("health agent", "ipc", h.agent);
            T.eq("health version", "0.2.0", h.version);
            T.eq("health hooks", "on", h.hooks);
            T.eq("health prefs", "rw", h.prefs);
            T.eq("health profile", "full", h.profile);
            T.eq("health auth", "token", h.auth);
            T.eq("health device actions", Boolean.TRUE, h.deviceActionsAvailable());
            T.eq("deviceActionsAvailable 复用 health", Boolean.TRUE, b.deviceActionsAvailable());

            // token 不对 → 401，不算 reachable
            BridgeClient.Health h401 = BridgeClient.of("127.0.0.1", port, "bad").health();
            T.eq("health 401 不算 reachable", Boolean.FALSE, h401.reachable);
            T.eq("health 401 保留状态码", Integer.valueOf(401), h401.code);
            T.eq("health 401 error 带响应体", "unauthorized", h401.error);
            T.eq("health 401 device actions false", Boolean.FALSE, h401.deviceActionsAvailable());

            // 连不上
            BridgeClient.Health hDead = BridgeClient.of("127.0.0.1", 1, "t").health();
            T.eq("health 连不上 reachable=false", Boolean.FALSE, hDead.reachable);
            T.eq("health 连不上 code=0", Integer.valueOf(0), hDead.code);
            T.ok("health 连不上 error 非空", hDead.error.length() > 0);

            // health 键值解析边界
            Map<String, String> kv = BridgeClient.Health.parseKeyValue(
                    "ok facade=false port=0 auth=none tools=0 agent=down version=?");
            T.eq("解析 agent=down", "down", kv.get("agent"));
            T.eq("解析 tools=0", "0", kv.get("tools"));
            T.eq("裸标记记成 true", "true", kv.get("ok"));
            T.eq("空串解析为空表", Integer.valueOf(0),
                    BridgeClient.Health.parseKeyValue("").size());
            T.eq("null 解析为空表", Integer.valueOf(0),
                    BridgeClient.Health.parseKeyValue(null).size());

            // ------------------------------------------------------ BridgeClient：logs / stats
            String logs = b.logs(50, 123);
            T.ok("logs 带上 limit 与 since", logs != null
                    && logs.contains("limit=50") && logs.contains("since=123"));
            T.ok("logs since=0 时不拼 since",
                    b.logs(10, 0).contains("limit=10") && !b.logs(10, 0).contains("since"));
            T.ok("logFile 走 source=file", b.logFile(20).contains("source=file"));
            T.ok("stats 带上 days", b.stats(7).contains("days=7"));

            // ------------------------------------------------------ BridgeClient：toolNames
            java.util.List<String> names = b.toolNames();
            T.eq("toolNames 取自 tools/list", Integer.valueOf(2), names.size());
            T.eq("toolNames 首个", "xiaoai_status", names.get(0));
            T.eq("连不上时 toolNames 为空",
                    Integer.valueOf(0),
                    BridgeClient.of("127.0.0.1", 1, "t").toolNames().size());
        } finally {
            srv.stop(0);
        }

        return T.report("SdkClientTest");
    }

    // ---------------------------------------------------------------- 工具

    private static String result(Object id, String resultJson) {
        return "{\"jsonrpc\":\"2.0\",\"id\":" + jsonId(id) + ",\"result\":" + resultJson + "}";
    }

    private static String jsonId(Object id) {
        if (id instanceof Number) return String.valueOf(id);
        if (id == null) return "null";
        return "\"" + id + "\"";
    }

    private static byte[] readAll(HttpExchange e) {
        try {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] b = new byte[4096];
            int n;
            while ((n = e.getRequestBody().read(b)) > 0) out.write(b, 0, n);
            return out.toByteArray();
        } catch (Throwable t) {
            return new byte[0];
        }
    }

    private static void send(HttpExchange e, int code, String body) {
        try {
            byte[] data = body.getBytes(StandardCharsets.UTF_8);
            e.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
            e.sendResponseHeaders(code, data.length);
            OutputStream os = e.getResponseBody();
            os.write(data);
            os.close();
        } catch (Throwable ignored) {
        }
    }
}
