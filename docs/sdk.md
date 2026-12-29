# SDK 使用手册

> 对应 `0.7.0`（当前发布）。
> 版本沿革：0.3.0 起有 `HostTools` / 工具档位 / `toolPayload()` / `ToolCatalog`；
> 0.4.0 起配置落到小爱侧单文件 `config.json`；0.5.0 起 `sdk-server` 单独发布；
> 0.6.0 新增 `UsageRecord` / `UsageLedger` / `UsageProbe` 与 `HostTools.usage()`；
> 0.7.0 内核版本表支持多配置目标（8.4.x）与按版本的 getter/视觉方法名，`XiaoiCore` 新增对应 JNI 包装与 `safeMatches()`。

五个可发布模块，全部 **Apache-2.0**；除 `sdk-native` 是 AAR（里面装 `.so`）外都是纯 JVM：

| 坐标 | 内容 | 体积 |
|---|---|---|
| `plus.xiaoi:xiaoi-sdk-protocol:0.6.0` | 契约常量、`ToolCatalog`（工具名 / 参数 / 档位）、配置端口、JSON、错误目录、`SdkInfo`、`UsageRecord` | ~17 KB |
| `plus.xiaoi:xiaoi-sdk-client:0.6.0` | MCP JSON-RPC 客户端 + `HostTools`（10 个工具的强类型封装） | ~18 KB |
| `plus.xiaoi:xiaoi-sdk-server:0.6.0` | MCP 服务端：HTTP 监听、JSON-RPC 分发、工具注册表、写操作确认闸门 | ~30 KB |
| `plus.xiaoi:xiaoi-sdk-xiaoi:0.6.0` | 小爱宿主适配层：单文件配置（`XiaoiConfig` / `ConfigStore`）+ 安装角色协商（`Owner` / `Negotiation`）+ 用量账本（`UsageLedger` / `UsageProbe`） | ~12 KB |
| `plus.xiaoi:xiaoi-sdk-native:0.6.0` | 内核的 JNI 入口 `plus.xiaoi.sdk.kernel.XiaoiCore` + 预编译 `libxiaoi_jni.so`（3 个 ABI） | ~0.4 MB |

- `xiaoi-sdk-client` 传递依赖 `xiaoi-sdk-protocol`，只用客户端时引一个就够。
- `sdk-xiaoi` 是「宿主怎么存配置、多个模块谁做主」那一层，自己写宿主时可以照抄或直接用。
- `sdk-native` **自带 `.so`，集成方不需要 NDK**；只有改本仓库 Rust 时才要。

## 版本约定：SDK 就是引擎

五个模块一起发**一个**版本号：`gradle.properties` 的 `sdkVersion`，运行时读 `SdkInfo.VERSION`
（`ContractTest` 保证两者一致）。内核（`libxiaoi_jni.so`）跟着 SDK 一起发，
它的 crate 版本只在诊断输出里出现，**不作为对外版本、也不单独展示**——否则集成方会以为
有两样东西要分别升级。

## 引入

```kotlin
repositories {
    // 本地验证用
    maven { url = uri("<本项目>/build/repo") }
    // 将来接 Maven Central / GitHub Packages 时换成对应地址
}

dependencies {
    implementation("plus.xiaoi:xiaoi-sdk-client:0.6.0")
}
```

发布到本地仓库：

```bash
./gradlew :sdk-protocol:publish :sdk-client:publish
# 产物在 build/repo/
```

同时产出 `-sources.jar` 与 `-javadoc.jar`，IDE 里能直接跳源码。

## 客户端 API

三个类，按「通用 / 宿主专属 / 工具封装」分开：

| 类 | 用途 |
|---|---|
| `McpClient` | **通用 MCP**（JSON-RPC 2.0），任何兼容端点都能用；支持工具档位（`?profile=`） |
| `BridgeClient` | 在通用之上加**本项目的宿主端点**：`/health`、`/logs`、`/stats`，以及「工具名列表」「设备动作是否可用」 |
| `HostTools` | **10 个 MCP 工具**的强类型封装，写类自动走 full 档并代做两步确认 |

### 最小用法

```java
// 通用：只做 MCP
McpClient c = McpClient.of("127.0.0.1", 8771, token);
McpClient.Result r = c.ping();
if (!r.ok) {
    // code == 0 表示连不上（服务没起 / 端口不对）
    System.out.println("不可达：" + r.error);
}

// 宿主专属：探活 + 查工具 + 调工具
BridgeClient b = BridgeClient.loopback(token);
BridgeClient.Health h = b.health();
if (!h.reachable) {
    System.out.println("不可达：" + h.error);
} else {
    System.out.println("端口 " + h.port + "，工具 " + h.tools + " 个"
            + "，设备动作 " + (h.deviceActionsAvailable() ? "可用" : "不可用"));
}

java.util.List<String> names = b.toolNames();
McpClient.Result call = b.mcp().toolsCall("xiaoai_status", "{}");
```

### `McpClient`（通用）

| 方法 | 对应 MCP 方法 | 说明 |
|---|---|---|
| `initialize()` | `initialize` | 协议握手，返回 `protocolVersion` |
| `ping()` | `ping` | 探活 |
| `toolsList()` / `toolsList(profile)` | `tools/list` | 返回 `tools` 数组；传 `ToolCatalog.PROFILE_FULL` 走完整档 |
| `toolsCall(name, Map)` / `toolsCall(name, json)` / `…(…, profile)` | `tools/call` | 执行工具；写类工具只在 `full` 档存在 |
| `call(method, params)` / `call(…, profile)` | 任意 | 原始调用，返回含 `raw` 的 `Result` |
| `Result.toolPayload()` | — | 把 `content[0].text` 解析成 JSON 对象（失败返回 null，不抛异常） |

版本号：`plus.xiaoi.module.core.SdkInfo.VERSION`（当前 `0.6.0`），`SdkInfo.display()` 给 `xiaoi-sdk 0.6.0`。
界面与导出都读它，**不要在调用方写死版本号**；`SdkInfo.VERSION` 与 `gradle.properties` 的
`sdkVersion` 不一致时，`ContractTest` 会直接失败。

### `HostTools`（10 个工具）

```java
HostTools t = HostTools.loopback(token);          // 或 HostTools.of(host, port, token)

McpClient.Result s = t.status();                  // 只读档
Map<String, Object> data = s.toolPayload();       // {"hooksActive":true,...}

t.logs(80, 0);                                    // limit / since
t.memoryOverview("MEMORY");                       // 小节列表 + 每节预览
t.memorySection("MEMORY", "基本信息", 200);        // 单节全文
t.memoryAppend("MEMORY", "基本信息", "- 一行");     // 内部两步确认（full 档）
t.memoryReplace("MEMORY", "基本信息", "- 整段");
t.usage(false, 5);                                // 用量：local / official / upstream
t.testModel("", "", "");                          // 连通性测试：三个参数留空 = 全用当前配置
t.switchModel("deepseek-chat");                   // 写 config.json 并热更新
```

| 工具 | 档位 | `HostTools` 方法 |
|---|---|---|
| `xiaoai_status` | 只读 | `status()` |
| `xiaoai_config` | 只读 | `config()` / `configEditable()`（后者需 full 档） |
| `xiaoai_logs` | 只读 | `logs(limit, since)` |
| `xiaoai_stats` | 只读 | `stats(days)` |
| `xiaoai_prompt` | 只读 | `prompt()` |
| `xiaoai_usage` | 只读 | `usage(refresh, limit)` |
| `xiaoai_memory` | 完整 | `memoryOverview` / `memorySection` / `memoryAppend` / `memoryReplace` |
| `xiaoai_test_model` | 完整 | `testModel(endpoint, apiKey, model)`（空串表示用当前配置） |
| `xiaoai_switch_model` | 完整 | `switchModel(...)` |
| `xiaoai_island` | 完整 | `island(op, id, title, text, rawParam, style)` / `islandProbe()`；`probe` 另带回 `spec` / `sampleParam` / `docUrl` |

- 名字、参数、档位都在 `ToolCatalog`（`sdk-protocol`）里，不要在调用方手写字符串。
- 写类工具需要 `?profile=full`：`HostTools` 自动选档，直接用 `McpClient` 时必须显式传。
- 记忆写是**两步确认**：先拿 `confirmToken`，再带令牌重放。`HostTools` 已代做，服务端闸门照旧生效。
- 工具名前缀（小爱注册时会加 `服务名__`）：`new HostTools(mcp, "svc__")` 或 `ToolCatalog.withPrefix`。

### `BridgeClient`（宿主专属）

| 方法 | 端点 | 失败时 |
|---|---|---|
| `health()` | `GET /health` | 返回 `Health{reachable=false}` |
| `logs(limit, since)` | `GET /logs?limit=&since=` | `null` |
| `logFile(limit)` | `GET /logs?source=file` | `null` |
| `stats(days)` | `GET /stats?days=` | `null` |
| `toolNames()` | `tools/list` | 空列表 |
| `deviceActionsAvailable()` | 读 `health().agent == "ipc"` | `false` |
| `mcp()` | — | 取出底层 `McpClient` |

`Health` 字段：`reachable` / `code` / `error` / `facade` / `cli` / `port` /
`auth` / `tools` / `agent` / `version` / `raw`。
`/health` 返回的是纯文本 `k=v` 串，用 `Health.parseKeyValue()` 可单独解析。

> 服务端实现在模块侧（`sdk-server` + `hook/.../bridge/`），工具与注册机制见
> [bridge.md](bridge.md)。`BridgeClient` 只是客户端；SDK 发布的是**服务端框架**，
> 具体工具集由宿主提供。

### 不抛异常

所有方法都返回 `Result`，失败用 `ok=false` 表示。这是刻意设计——
网络不通是常态（服务未启动、端口变了），调用方应当用 `if` 降级而不是在每个调用点包 `try/catch`。

```java
McpClient.Result r = c.toolsCall("xiaoai_status", "{}");
if (r.ok) {
    System.out.println(r.result.get("content"));
} else {
    // r.code 的含义：
    //   0       连接失败
    //   正数     HTTP 状态码（401 / 404 / 500 …）
    //   负数     JSON-RPC 错误码（-32601 方法不存在 …）
    System.out.println("code=" + r.code + " " + r.error);
}
```

### 超时

```java
HttpTransport http = new HttpTransport("http://127.0.0.1:8771", token,
        2000,   // 连接超时 ms
        15000); // 读超时 ms
McpClient c = new McpClient(http);
```

`tools/call` 可能要等小爱思考几十秒，读超时不要设太短。

## 协议层

```java
import plus.xiaoi.module.core.Contract;

int port = Contract.BRIDGE_PORT;      // 8771
String proto = Contract.MCP_PROTOCOL; // 2025-03-26
int maxBody = Contract.MAX_BODY_BYTES; // 64 KiB
```

配置相关：

```java
import plus.xiaoi.module.core.config.ModelPreferences;

// 与设置页/服务端共用的键名，避免两边字符串漂移
String group = ModelPreferences.GROUP;
```

## 兼容性约定

| 项 | 约定 |
|---|---|
| 版本号 | 语义化；`0.x` 期间 API 可能变，`1.0.0` 起冻结 |
| 协议版本 | `McpClient.PROTOCOL` / `Contract.MCP_PROTOCOL`（`2025-03-26`）；服务端会回显它支持的版本 |
| 服务端端口 | 默认 8771，**不要写死**——服务端可能顺延，先 `ping()` 或看 `/health` |
| JDK | 编译目标 Java 8，Android `minSdk 26` 可用 |
| 第三方依赖 | **零**。只用 `java.net.HttpURLConnection` 与自写 JSON |

## 不包含什么

- **不包含 Android 依赖**：四个纯 JVM jar 都能在桌面环境跑（`sdk-native` 例外，它要读设备 ABI）
- **不包含 Xposed**：hook 逻辑在模块内，不在 SDK
- **不包含具体工具集**：SDK 提供的是 MCP 服务端框架 + 客户端，`xiaoai_*` 这些工具由宿主登记

## 何时不该用这个 SDK

如果你要的是「在自己的 App 里 hook 小爱」，SDK 帮不上——那必须装 LSPosed 模块，
SDK 只能**连接**一个已经在跑的服务端，或者在你自己进程里**起**一个。

## 本地验证

```bash
bash tests/run.sh      # 467 条断言 + examples/sdk-demo
cargo test --manifest-path rust/Cargo.toml   # 40 条
```

`SdkClientTest`（87 条）用真实 `com.sun.net.httpserver` 起服务端，覆盖正常响应、
JSON-RPC 错误、鉴权头、连接失败、HTTP 错误码、参数本地校验。

独立消费者验证（临时目录，不入库）：

```bash
cd tmp/consumer
../../gradlew run
# ping ok=false code=0
# baseUrl=McpClient(http://127.0.0.1:1)
# port=8771
# protocol=2025-03-26
```

---

相关：[`docs/sdk-integration.md`](sdk-integration.md)（怎么接到自己的模块里）·
[`docs/sdk-xiaoi.md`](sdk-xiaoi.md)（配置与协商的设计）·
[`docs/bridge.md`](bridge.md)（本模块 8771 的工具与闸门）
