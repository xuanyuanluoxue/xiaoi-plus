# 集成指南：把 SDK 用在自己的模块里

> 对应 SDK `0.7.0`。所有示例都在 `examples/sdk-demo` 里真跑过（`bash tests/run.sh` 会执行它）。

目标场景：你有一个 Xposed 模块（或任何跑在应用进程里的代码），想把「一个可被 MCP
客户端调用的工具服务端」和「一份单文件配置」用起来，又不想再实现一遍 HTTP、JSON-RPC、
鉴权、两步确认、档位这些东西。

## 1. 拿哪些坐标

| 坐标 | 什么时候需要 | 说明 |
|---|---|---|
| `plus.xiaoi:xiaoi-sdk-protocol` | **总是** | 契约常量、`Json`、`SdkInfo`、`ToolCatalog`；纯 JVM |
| `plus.xiaoi:xiaoi-sdk-server` | 想对外提供工具 | MCP 服务端：HTTP 监听、协议分发、工具注册表、写闸门；纯 JVM |
| `plus.xiaoi:xiaoi-sdk-client` | 想调用别人的工具 | MCP 客户端 + `HostTools` 强类型封装；纯 JVM |
| `plus.xiaoi:xiaoi-sdk-xiaoi` | 小爱宿主要管配置 | 单文件配置（`ConfigStore`）+ 安装角色协商（`Owner` / `Negotiation`）；纯 JVM |
| `plus.xiaoi:xiaoi-sdk-native` | 要用版本映射表 / 改写决策 | 内核的 JNI 入口 `XiaoiCore` + 预编译 `.so`（AAR） |

四个纯 JVM 模块可以跑在桌面 JVM 上（这也是它们能秒级单测的原因）；
只有 `sdk-native` 是 AAR，因为它要读设备 ABI 并带 `.so`。

```kotlin
dependencies {
    implementation("plus.xiaoi:xiaoi-sdk-server:0.6.0")
    // 只调用别人、不提供服务时，换成（或加上）
    implementation("plus.xiaoi:xiaoi-sdk-client:0.6.0")
}
```

## 2. 起一个工具服务端（最小可跑）

四步，全部是普通 Java 对象，不碰 Android：

```java
// ① 定义工具：名字、说明、是否只读、参数 schema、执行
final class Ping implements McpTool {
    public String name() { return "demo_ping"; }
    public String description() { return "探活"; }
    public boolean readonly() { return true; }        // 只读档可见；写类返回 false
    public Map<String, Object> inputSchema() { /* {"type":"object","properties":{…}} */ }
    public Map<String, Object> call(Context ctx, Map<String, Object> args) {
        Map<String, Object> m = Json.obj();
        m.put("pong", true);
        return m;                                      // 会被包进 content[].text
    }
}

// ② 登记（顺序 = tools/list 顺序，重名直接抛）
ToolRegistry registry = ToolRegistry.of(new Ping(), new Echo());

// ③ 服务端级信息（探活、说明、/logs、/stats）
Host host = new MyHost();      // serverName / serverVersion / hooksActive / writable …
                               // instructions(full) / extraHealth() / logs() / stats()

// ④ 起端口
McpBridge bridge = new McpBridge(registry, host, new StatsCounter(), "my-token");
int port = new BridgeServer(bridge, null, msg -> { }, 8771).start();
```

跑起来之后：`GET /health`（纯文本 `k=v`，客户端用它探活）、`POST /mcp`（JSON-RPC）、
`GET /logs`、`GET /stats`；全部要求 `Authorization: Bearer <token>`，空令牌一律拒绝。

现成的可运行示例（真起端口、真发请求、自带断言）：

```bash
bash tests/run.sh              # 最后一段会跑 examples/sdk-demo 并打印 OK
# 或者单独跑
java -cp tests/.build plus.xiaoi.example.DemoServer
```

## 3. 参数校验与写操作

- **校验失败**：抛 `McpTool.ParamException("说人话的原因")` → 协议层回 `-32602`。
- **工具炸了**：其它异常 → `-32603`，服务不跟着倒。
- **写操作两步确认**（示例见 `XiaoiToolSet` 的 `MemoryTool`）：

```java
String given = Json.optString(args, "confirmToken", "");
if (given.length() == 0) {
    // 签发令牌：绑定「参数指纹」，参数一变令牌作废
    return ctx.confirm(ctx.gate.issue(action, payload, now), preview);
}
if (ctx.gate.redeem(given, action, payload, now) == null) {
    throw new McpTool.ParamException("确认令牌无效、已过期或参数已改变");
}
// 真正执行 + 留审计
ctx.gate.audit(action, ok ? "executed" : "failed", payload);
```

## 4. 配置与「谁来做主」

`ConfigStore` 管一个 JSON 文件（原子写、`.bak`、0600/0700、损坏回默认、从旧 prefs 迁移）；
`Owner` / `Negotiation` 管「同一个进程里谁来提供能力」：

```java
// 只影响「装不装 hook」：先看本来该不该装，只有会装的进程才去抢 owner
Negotiation.Role role = Negotiation.decide(supported, enabledByUser, true);
if (role == Negotiation.Role.PROVIDER) {
    role = Negotiation.decide(supported, enabledByUser, Owner.claim(packageName));
}
if (Negotiation.installsHook(role)) { installMyHooks(); }

// MCP 的起停单独判断：主进程 + 配好了 + 端口没被占
if (Negotiation.startsBridge(bridgeConfigured, isMainProcess, portTaken)) { startServer(); }
```

**顺序不能反**：先协商、后启动 MCP 服务。反过来的话，自己刚起的端口会被「端口已占」探测到，
把自己判成 CLIENT，hook 永远装不上（本项目真机上踩过）。

## 5. 必须知道的硬约束

| 约束 | 原因 |
|---|---|
| 纯 JVM 模块只能是 **Java 8 字节码、零第三方依赖** | 要同时跑 Android `minSdk 26` 与桌面 JVM；引 OkHttp / Gson 会让体积从 10 KB 涨到几百 KB 并造成类冲突 |
| 公开 API **不抛异常**，客户端方法返回 `Result` | `code` 语义固定：`0` 连接失败 / 正数 HTTP 状态码 / 负数 JSON-RPC 错误码 |
| 包名不能叫 `...sdk.native` | `native` 是 Java 关键字，AGP 会拒绝 |
| JNI 类名改了就**必须**改 Rust 导出符号 | `Java_<包>_<类>_<方法>` 逐字符对应，不一致时同样是 `No implementation found`，症状和「库没加载」一模一样 |
| 内核调用一律走 `XiaoiCore`，不要自己 `System.loadLibrary` | 模块跑在宿主进程里，库不在宿主的搜索路径；`XiaoiCore.load()` 会从 APK 里取对应 ABI 的 `.so` |
| 工具的「开关 / 令牌」不要做成工具能写的配置项 | 通道的开关不能放在通道后面：第一次关掉就再没人能打开 |

## 6. 检查表

提交前逐条过：

- [ ] 只依赖需要的模块；纯 JVM 模块没引入第三方库
- [ ] `tools/list` 在只读档只出现只读工具（`?profile=full` 才出现写类）
- [ ] 写类工具两步确认：不带令牌只返回预览，参数一变令牌作废
- [ ] `/health` 的 `tools=` 数与 `tools/list` 一致
- [ ] 令牌为空时服务端**不启动**（宁可起不来，也不要开无鉴权端口）
- [ ] 工具异常不会带崩服务端（`-32603` 如实回报）
- [ ] 日志里留了「生效」证据（不是「装了」而是「真的改写了」）
- [ ] `docs/` 里的验证结论有真机日志或命令输出，不是「应该能行」

## 7. 本项目的现成参考

| 想看什么 | 看哪里 |
|---|---|
| 工具怎么定义 / 校验 / 两步确认 | `hook/.../bridge/XiaoiToolSet.java` |
| 宿主信息怎么填 | `hook/.../bridge/XiaoiHost.java` |
| 一个完整可运行的最小服务端 | `examples/sdk-demo/src/plus/xiaoi/example/DemoServer.java` |
| 协议层本体 | `sdk-server/src/main/java/plus/xiaoi/sdk/server/` |
| 客户端怎么调 | [sdk.md](sdk.md) §客户端 API |
| 配置与协商的设计 | [sdk-xiaoi.md](sdk-xiaoi.md) |
