# 架构

> 面向改代码的人。这里只写**现在**的分层、不变量与禁区，版本沿革看 `git log` 与 `docs/release-*`。
> 内容以 `settings.gradle.kts`、各模块 `build.gradle.kts` 与源码为准；当前发布为
> **APK 1.0.10-20261226（versionCode 19）+ SDK 0.7.0**。

## 1. 四条不变量

1. **版本只有一个**：对外版本是 `sdkVersion`（`SdkInfo.VERSION`，当前 `0.7.0`）。协议层 + 内核 +
   宿主适配层一起发版；APK 的 `versionName` 是壳的版本，独立演进（当前 `1.0.10-20261226`）。
2. **配置只有一个真相**：`<小爱 filesDir>/xiaoi-plus/config.json`。hook 与小爱同 uid，直接读写。
   例外只有 `bridge` / `token` 两个键——它们存在 App 侧 `SharedPreferences`，
   读取时由 `ConfigChannel.overlay` 覆盖文件值。**通道的开关不能放在通道后面。**
3. **APP 是壳**：界面只做交互与展示，配置与工具调用全部经 `BridgeRepo` → `sdk-client`。
   `app` 里不拼 HTTP、不解析 JSON、不 import `plus.xiaoi.module.hook.*`。
4. **纯逻辑先想 Rust**：版本映射、改写决策、提示词合并、**超级岛参数（`param_v2`）**这类
   「算出来是什么」的逻辑在 `rust/xiaoi-core`，Java 侧不复制第二份判断；HTTP / JSON / JNI 胶水
   留在 Java。反过来：需要 `Context` 的事（发通知、读系统设置）一定不在内核里。

## 2. 模块与依赖

```
                    ┌──────────────┐
                    │ sdk-protocol │  契约：Contract / ToolCatalog / TargetConfig /
                    │  Java 8 jar  │  ModelPreferences / UsageRecord / Json
                    └──┬────┬───┬──┘
         ┌─────────────┘    │   └──────────────┐
┌────────▼────────┐ ┌──────▼────────┐ ┌───────▼────────┐
│   sdk-client    │ │  sdk-server   │ │   sdk-native   │  XiaoiCore(JNI) + 3 ABI .so
│  MCP 客户端      │ │  MCP 服务端    │ │      AAR       │
└────────┬────────┘ └───────┬───────┘ └───────┬────────┘
         │                  │                 │
┌────────▼────────┐         │                 │
│   sdk-xiaoi     │         │                 │
│ 配置/协商/账本   │         │                 │
└────────┬────────┘         │                 │
         └──────────┬───────┴─────────────────┘
                ┌───▼────────────┐
                │     hook       │  libxposed 实现 + MCP 工具集 + 用量采集
                │   Java 17      │
                └───┬────────────┘
                ┌───▼────────────┐
                │      app       │  Compose 设置界面
                └────────────────┘
```

| 模块 | 产物 / 字节码 | 许可 | 职责 | 明确不做 |
|---|---|---|---|---|
| `sdk-protocol` | Java 8 jar | Apache-2.0 | `Contract`（上限/端口/TTL）、`ToolCatalog`（工具名与档位）、`TargetConfig`、`ModelPreferences`、`UsageRecord`、`Json`、`SdkInfo` | 第三方依赖、Android、I/O |
| `sdk-client` | Java 8 jar | Apache-2.0 | `McpClient`、`HttpTransport`、`BridgeClient`、`HostTools`、`ClientConfig` | 第三方依赖、Android |
| `sdk-xiaoi` | Java 8 jar | Apache-2.0 | `ConfigStore` / `XiaoiConfig`（单文件配置）、`Owner` + `Negotiation`（安装协商）、`UsageLedger` + `UsageProbe`（用量账本与探针）、`RecordStore`（记录目录 I/O） | Android / Xposed |
| `sdk-server` | Java 8 jar | Apache-2.0 | `HttpServer` / `HttpIo`（HTTP/1.1 简化实现）、`McpBridge`（JSON-RPC 分发）、`ToolRegistry`、`WriteGate`、`LogRing`、`StatsCounter` | 认识任何小爱工具名 |
| `sdk-native` | AAR | Apache-2.0 | `plus.xiaoi.sdk.kernel.XiaoiCore` + `arm64-v8a` / `armeabi-v7a` / `x86_64` 三个 `.so` | 业务逻辑；无模块依赖 |
| `rust/xiaoi-core` | Rust crate | Apache-2.0 | `version.rs` 版本映射、`policy.rs` 改写决策、`prompt.rs` 提示词合并与渲染、`island.rs` 超级岛参数（`param_v2`）与官方 JSON 说明、`records.rs` 记录编码/脱敏/过滤/聚合/保留/导出 | I/O、Android、unsafe |
| `rust/xiaoi-jni` | Rust cdylib | Apache-2.0 | JNI 导出符号 → `libxiaoi_jni.so` | 业务逻辑 |
| `hook` | Java 17 library | GPL-3.0 | `XposedModule` 入口、`HookInstaller`、`UsageHook`、`RecordGlue`（记录落盘胶水）、`Bridge` + `bridge/*`（工具集） | 依赖 app、Compose |
| `app` | Kotlin / Compose | GPL-3.0 | 三页一级 + 七个二级页、`BridgeRepo`、导出、根权限探针 | 拼 HTTP、解析 JSON、import hook |
| `tests` | 纯 JVM | GPL-3.0 | `bash tests/run.sh` 的 544 条断言（无 JUnit） | 依赖 Android |
| `examples/sdk-demo` | 纯 JVM | Apache-2.0 | 第三方用 SDK 起一个 MCP 服务端的最小可运行示例 | — |
| `baselineprofile` | `com.android.test` | GPL-3.0 | 采集 baseline profile；不进 APK | — |

依赖方向（各模块 `build.gradle.kts` 实测）：

```
sdk-client : api(sdk-protocol)
sdk-server : api(sdk-protocol)
sdk-xiaoi  : api(sdk-protocol) + implementation(sdk-client)
sdk-native : （无模块依赖，只带 XiaoiCore 与 .so）
hook       : api(sdk-protocol) + implementation(sdk-client, sdk-native, sdk-server, sdk-xiaoi)
app        : implementation(sdk-protocol, sdk-client, sdk-native, hook) + Compose/Material3
```

> `app` 依赖 `hook` **只为打包**：Xposed 入口必须是 APK 里的类
> （`META-INF/xposed/java_init.list`），代码里不 import 它。

## 3. 运行时视图

```
小爱（com.miui.voiceassist，主进程 + :core + :voice_trigger 各装一次）
├─ onModuleLoaded → 从模块 APK 里取 .so，按绝对路径加载
├─ onPackageReady  → 定位 dataDir → 读 config.json → 协商 → 启动 MCP → 装 hook
│   ├─ HookInstaller  配置目标（每目标三个 getter 原子安装）+ 视觉 + 标识 + 提示词出口（独立降级）
│   ├─ UsageHook      只读拦下上游 usage → UsageStore
│   └─ Bridge         127.0.0.1:8771（仅主进程）
└─ 小爱自己的 LLM 客户端 → 被改写的 BASE_URL / API_KEY / MODEL

App（plus.xiaoi.module）
├─ Compose：主页 / 配置 / 关于 + 九个二级页
├─ BridgeRepo → sdk-client → HTTP(8771)
└─ 只存 bridge / token 两个 prefs 键

外部（桌面 curl、adb forward、小爱「个人 MCP 服务」）
└─ 同一个 8771，同一套工具，同一套鉴权
```

## 4. 两条主数据流

### 4.1 一次对话

```
小爱构建请求 → 8.2.x: sm.a#getBaseUrl/getApiKey/getModel
                8.4.x: ModelConfig#getModelName + n9.a#d/c/i
                │ 每次取值都读当前配置：HookInstaller.enabled() + valueFor(slot)
                ├─ enabled=false → 返回 null → 原样放行（官方模型）
                └─ enabled=true  → 返回我们的值 → 请求发往第三方
上送 → 响应 SSE 每行 → qm.i.n 解析成 JsonObject
                     ├─ qm.i.o 处理 choices
                     └─ qm.i.q 读 usage → UsageHook → UsageStore.record
```

> `enabled` 只在**构建请求那一刻**读。本机实测「关」立即生效；「开」在同一进程内没有观察到
> 生效，重启小爱后生效——原因是客户端缓存，细节与实测序列见 `docs/v1.0.md`。

### 4.2 一次配置写

```
界面 / curl → 8771（小爱进程）→ ConfigWrite 校验（白名单 + 档位）
            → ConfigStore.write(config.json) → 文件落盘 → 推给 HookInstaller
            → 下一条请求用新值
```

白名单按信任级别分三档：`model` / `marker` / `prompt_*` 任何持令牌方；
`base_url` / `api_key` / `enabled` / `vision` / `force_unsupported` 只有本机完整档；
`bridge` / `token` 一律拒绝。逐键理由见 `docs/bridge.md`。

## 5. JNI 契约

```
plus.xiaoi.sdk.kernel.XiaoiCore.nativeVersion()
↔ Java_plus_xiaoi_sdk_kernel_XiaoiCore_nativeVersion
```

- 包名不能叫 `...sdk.native`（`native` 是 Java 关键字），实际是 `plus.xiaoi.sdk.kernel`
- 任何 native 调用失败都要**安全降级**：`XiaoiCore.available() == false` → 不装 hook，绝不崩宿主
- 改 `.so` 相关配置后必须让 `:sdk-native:buildRust` 重跑（缓存会跳过），细节见 `docs/rust-integration.md`

## 6. 能力矩阵

| 小爱版本 | 配置类 | 视觉 | 标识 | 提示词 | 用量采集 | 证据 |
|---|---|---|---|---|---|---|
| `8.2.65.4714` | `sm.a` | ✅ | ✅ | ✅ | 未验证 | `docs/v0.2`–`v0.4` |
| `8.2.70.8421` | `sm.a` | ✅ | ✅ | ✅ | 未验证 | `docs/v0.4` |
| `8.2.81.10409` | `sm.a` | ✅ | ✅ | ✅ | 未验证 | `docs/v0.4` |
| `8.2.90.11316` | `sm.a` | ✅ | ✅ | ✅ | ✅（`qm.i.q`） | `docs/v1.0.md` |
| `8.4.30.1022` | 已挂 3/3（`ModelConfig` + `n9.a`，生效 MODEL） | 已挂（未实测改写） | 已挂（未实测改写） | 已挂出口（未配置） | 已挂 `g#A`/`g#I`（未实测） | `docs/release-1.0.10.md` |

「✅」= 真机看到日志或数据。用量采集是 1.0.5-20261214 才挂上的，老版本是否同构**未验证**。

## 7. 扩展点

| 要加什么 | 改哪里 | 别忘 |
|---|---|---|
| 新的小爱版本 | `rust/xiaoi-core/src/version.rs` 加一条 `Profile`（类名、配置 getter、视觉方法、提示词出口） | `cargo test`；`verified` 只写有证据的能力 |
| 新的 MCP 工具 | `ToolCatalog`（名字/档位）→ `XiaoiToolSet`（描述/参数/执行）→ `HostTools` → `BridgeRepo` | 协议层不认工具名；写操作走 `WriteGate` |
| 新的配置键 | `sdk-xiaoi`（字段）→ `ConfigWrite`（白名单 + 档位）→ `XiaoiConfig` | 敏感键要标档位，凭据只给长度 |
| 新的界面页 | 一级改 `Dest`，二级改 `Detail` | 只用官方组件；数据走 MCP |
| 新的协议能力 | `sdk-protocol` 的 `Contract` | SDK 保持 Java 8 + 零第三方依赖 |

## 8. 分层禁区

- `sdk-*` 不得出现 `android.` / `io.github.libxposed`
- `sdk-protocol` 不得出现任何第三方 import；`sdk-client` / `sdk-server` / `sdk-xiaoi` 只用 JDK
- `hook` 之外不得 import `plus.xiaoi.module.hook.*`
- `hook` 层禁 Compose / Material / 界面代码
- 后台 IO 走 `withContext(Dispatchers.IO)` 或 `rememberCoroutineScope`，禁止裸 `new Thread`
- 资源走 `R.*`，禁止 `getIdentifier`

---

相关：[`docs/bridge.md`](bridge.md)（MCP 服务端）· [`docs/ui.md`](ui.md)（界面）·
[`docs/v1.0.md`](v1.0.md)（当前实现与真机证据）· [`AGENTS.md`](../AGENTS.md)（改动约定）
