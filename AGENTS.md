# AGENTS.md

**产品名：小爱plus。** 仓库目录是 `xiaoi-plus`，模块叫 `sdk-protocol` / `sdk-client`，
都只是历史与模块命名——`sdk` 是内核/协议组件之一，不是产品名。改文案时别再写成「小爱 SDK」。

本仓库是小爱plus：一个基于 **libxposed modern API 102** 的 Xposed 模块（`plus.xiaoi.module`）
+ 设置 App，核心逻辑用 Rust 实现。

协议与客户端（`sdk-protocol` / `sdk-client` / `sdk-xiaoi` / `sdk-server` / `sdk-native`）
也在本仓库，但保持**独立可发布**：第三方可以只依赖这几个模块的产物，不必拉整个模块。

## 当前状态

| 项 | 值 |
|---|---|
| APK | `versionName = "1.0.10-20261226"` / `versionCode = 19`（`app/build.gradle.kts`；code 只能增不能减） |
| SDK | `sdkVersion = 0.7.0`（`gradle.properties` + `SdkInfo.VERSION`） |
| 内核 | `0.2.0`（`XiaoiCore.version()`，不对外单列） |
| 测试 | `bash tests/run.sh` → 544；`cargo test` → 57 |

## 构建与测试

```bash
# 完整构建（会调 cargo 交叉编译内核，需要 NDK 27.2）
./gradlew :app:assembleRelease      # → app/build/outputs/apk/release/app-release.apk
./gradlew :app:assembleDebug        # → app/build/outputs/apk/debug/app-debug.apk

# 只出 SDK（不需要 NDK，第三方引用的就是这几个）
./gradlew :sdk-protocol:jar :sdk-client:jar
./gradlew :sdk-protocol:publish :sdk-client:publish   # → build/repo
./gradlew :sdk-protocol:publishToMavenLocal           # → ~/.m2

# 测试
cargo test --manifest-path rust/Cargo.toml   # 46 项，内核
bash tests/run.sh                            # 544 项 + examples/sdk-demo
```

Windows 本机（当前主环境）：

```powershell
$env:JAVA_HOME='C:\Program Files\Eclipse Adoptium\jdk-21.0.10.7-hotspot'
.\gradlew.bat :app:assembleRelease
bash -lc "cd /mnt/c/code/Android/xiaoi-plus && bash tests/run.sh"
```

### 环境要求

| 依赖 | 用途 | 缺失时 |
|---|---|---|
| JDK 21 | 构建（字节码目标 17） | 编不过 |
| Rust stable + 3 个 Android target | 编译内核 | `:sdk-native:buildRust` 报错 |
| Android NDK 27.2.12479018 | 交叉编译链接器 | 同上 |
| mingw-w64 | Windows 上的 Rust 宿主链接器 | 编不过 |

Rust 不在默认 PATH：`$env:USERPROFILE\.cargo\bin\cargo.exe`。装法见
[docs/rust-integration.md](docs/rust-integration.md)。

## 模块

```
sdk-protocol   Java 8 jar  契约常量 / ToolCatalog / TargetConfig / ModelPreferences / Json / SdkInfo / UsageRecord（Apache-2.0）
sdk-client     Java 8 jar  McpClient / BridgeClient / HttpTransport / HostTools / ClientConfig（Apache-2.0，零第三方依赖）
sdk-xiaoi      Java 8 jar  XiaoiConfig / ConfigStore（单文件配置）+ Owner / Negotiation（协商）+ UsageLedger / UsageProbe（Apache-2.0，纯 JVM）
sdk-server     Java 8 jar  MCP 服务端：HttpServer / HttpIo / McpBridge / ToolRegistry / WriteGate / LogRing / StatsCounter（Apache-2.0，纯 JVM）
sdk-native     AAR         内核 JNI 入口 XiaoiCore + .so（构建时从 rust/ 交叉编译，仓库不入产物；3 个 ABI）（Apache-2.0）
rust/xiaoi-core            version.rs 版本映射 + policy.rs 改写决策 + prompt.rs 提示词 + island.rs 超级岛参数（纯逻辑，零依赖；入口见 rust/README.md）
rust/xiaoi-jni             JNI 导出符号 → libxiaoi_jni.so（cdylib）
hook           Java 17     libxposed 实现 + 小爱工具集（XiaoiToolSet / XiaoiHost）+ UsageHook（GPL-3.0）
app            Kotlin      Compose 设置界面（Material 3 Expressive）（GPL-3.0）
tests          纯 JVM      bash tests/run.sh 的 544 条断言（无 JUnit）
examples/sdk-demo          第三方用 SDK 起 MCP 服务端的最小可运行示例
baselineprofile            profile 采集模块，不进 APK
```

依赖方向（各模块 `build.gradle.kts` 实测）：

```
sdk-client : api(sdk-protocol)
sdk-server : api(sdk-protocol)
sdk-xiaoi  : api(sdk-protocol) + implementation(sdk-client)
sdk-native : 无模块依赖（只带 XiaoiCore 与 .so）
hook       : api(sdk-protocol) + implementation(sdk-client, sdk-native, sdk-server, sdk-xiaoi)
app        : implementation(sdk-protocol, sdk-client, sdk-native, hook) + Compose
```

> `app` 依赖 `hook` **只为打包**：Xposed 入口必须是 APK 里的类（`META-INF/xposed/java_init.list`），
> 代码里不 import 它。

**没有 `:core` 模块**——它曾承载 Java 版版本表与策略，已整体迁到 Rust 后删除。
不要在 Java 侧重新引入版本表或策略实现，那会产生两份真相。

## 改动约定

### 版本号只有两处

- APK：`app/build.gradle.kts` 的 `versionName` / `versionCode`
- SDK：`gradle.properties` 的 `sdkVersion`（同时同步 `SdkInfo.VERSION`，`ContractTest` 会校验）

**对外版本只有 `sdkVersion`**：协议层 + 内核 + 宿主适配层一起发版，界面「关于」页只显示
「SDK 版本」一行，**不要再单列内核版本**——那会让用户以为有两样东西要分别升级。
内核在不在，看「已适配的小爱版本」能否读出来，或导出报告里的 `coreVersion` / `coreError`
（诊断信息，不进界面主字段）。

### SDK 模块（Apache-2.0 的那几个）

它们是**对外契约**，改动比业务代码更保守：

- **Java 8 字节码**：`options.release.set(8)` 不要动。SDK 要同时跑 Android `minSdk 26` 与桌面 JVM
- **零第三方依赖**：只用 `java.net.HttpURLConnection` 与自写 JSON。不要引入 OkHttp / Gson /
  Jackson / kotlinx-serialization——体积会从 10 KB 涨到几百 KB，并给 Android 消费者带来类冲突
- **公开 API 不抛异常**：客户端方法返回 `Result`（`ok` / `code` / `error` / `result`）。
  `code` 语义固定：`0` 连接失败 / 正数 HTTP 状态码 / 负数 JSON-RPC 错误码
- **不依赖 Android**：加 Android 依赖会让桌面端与第三方无法使用
- **工具名 / 参数名 / 档位只写在 `ToolCatalog`**：只增不改，真要改名就留别名

### 版本映射表

只改 `rust/xiaoi-core/src/version.rs`。新增小爱版本 = 加一条 `Profile`，不改 Java。改完必须 `cargo test`。

**只声明已验证的能力**：`Profile.verified` 里写「模型重定向 / 视觉开关 / 请求头标识 /
系统提示词（全槽位已核对）」这类精确描述，不要写没有证据的功能。
提示词出口列表在 `Profile.prompt_exits`，新版本必须重新扫描核对。

### JNI

- Java 的 `native` 方法名必须与 Rust 导出符号逐字符对应：
  Java `plus.xiaoi.sdk.kernel.XiaoiCore.nativeVersion()` ↔ Rust
  `Java_plus_xiaoi_sdk_kernel_XiaoiCore_nativeVersion`
- 包名不能叫 `...sdk.native`：`native` 是 Java 关键字，实际用 `plus.xiaoi.sdk.kernel`
- Rust 交叉编译在 `:sdk-native`：改 `.so` 相关配置（`rust/.cargo/config.toml`）后必须让
  `:sdk-native:buildRust` 重跑，否则缓存会跳过
- 任何 native 调用失败都要**安全降级**，不能崩宿主
- `.so` 释放目录用模块自己的 `ApplicationInfo.dataDir` / cache，不要用 `/data/local/tmp`

### 安全

- 核心 hook（三个配置 getter）必须**原子**：装不全就全部卸掉；
  视觉 / 标识 / 提示词是附加能力，失败只关闭该能力，不能拖累重定向
- 必须留「生效」日志，否则无法区分「装上了」和「生效了」
- 输出用户凭据前脱敏（API Key 只记长度，端点只记 host）。`xiaoai_switch_model` 的
  **预览与审计**同样只给长度——踩过：预览里一度把 Key 明文回给调用方
- 新功能必须有失效保护（参考端点预检 / 一键停用）
- 通道的开关不能放在通道后面：`bridge` / `token` 存在 App 侧 prefs，从 MCP 里写一律拒绝

### 语言分工：内核纯逻辑用 Rust，协议与 I/O 用 Java，界面用 Kotlin

- **新增纯逻辑默认先想 Rust**：版本映射、改写决策、提示词合并、判定阈值这类「算出来是什么」的逻辑
  写进 `rust/xiaoi-core`，并配 `cargo test`。Java 侧不要再复制一份判断——两份真相必然走散。
- **I/O 与协议留在 Java**：`sdk-*` 要同时跑桌面 JVM 与 Android，且零第三方依赖；
  Rust 侧一旦崩会带走小爱进程，所以 HTTP、JSON、JNI 胶水不放进去。
- **Kotlin 只做界面**：`app` 里不写业务判断，判断来自 SDK 或 MCP；界面自己不拼 HTTP、不解析 JSON。

### MCP 优先

新增能力**先做成 MCP 工具**（完整档 + 写闸门），界面只调用它。

理由：`curl`、小爱自己的工具目录、第三方 Agent 与设置页必须看到同一套能力，并且行为一致；
为界面另造一条通道，等于让「界面显示正常」不再证明「MCP 可用」。新工具的登记位置：
`ToolCatalog`（名字与档位）→ `XiaoiToolSet`（描述 / 参数 / 执行）→ `HostTools`（强类型封装）→
`BridgeRepo`（界面唯一数据入口）。

### 界面：强制 Material 3 Expressive

- 每个视觉单元必须是 Compose Material3 **官方**组件；尺寸、字号、颜色只取语义 token。
  白名单、几何与检查表见 `.opencode/skills/md3e/`，**改界面前先读**。
- 图标只用 **Google Material Symbols（Outlined）**：把用到的图形路径数据放进
  `app/…/ui/Icons.kt` 的 `XiaoiIcons`。不引第三方图标库；也不引 `material-icons-extended`
  ——Google 已声明该工件停止维护，且本项目 `isMinifyEnabled = false`，它会让 APK 涨几十 MB。
- 交互只用官方动效：下拉刷新 `PullToRefreshBox` + `ContainedLoadingIndicator`、
  返回手势 `PredictiveBackHandler` + 「一级页常驻 / 二级页覆盖」双层结构
  （预测性返回要能看见上一级页面，全屏表面只缩放淡出、不做位移）。
- **带开关的行，说明文字必须一行**：说明折行会把行撑到三行高，`SegmentedListItem` 的 trailing
  随之顶到标题行，与同组其它开关行对不齐（真机实测差 20dp）。
- 界面数据一律经 `BridgeRepo` → `sdk-client`；读不到就显示原因，不显示假数据。

### Android 侧

- 资源走 `R.*`，禁止 `getIdentifier`
- 后台 IO 走 `withContext(Dispatchers.IO)` 或 `rememberCoroutineScope`，禁止裸 `new Thread`
- 提示走 Compose `SnackbarHost`，禁止系统 Toast
- hook 层禁 Compose / Material / 界面代码
- **用量采集挂点的形状**：小爱 LLM 客户端读的是 `kotlinx.serialization.json.JsonObject`
  （不是 `org.json.JSONObject`），入口是 `(模型, JsonObject, Continuation)` 这种三参形态；
  `access$handleUsage` 这个 synthetic 访问器在 8.2.90.11316 里**没有调用点**。
  改 `UsageHook` 时按形状匹配 + 同对象去重，别按名字或 org.json 匹配（踩过：三条进程都「未挂上」）

## 产物与临时文件

| 内容 | 位置 |
|---|---|
| 构建产物、APK | `app/build/`；发布用的 APK 与 `.sha256` 放 `artifacts/`（如 `artifacts/2026-12-18/releases/xiaoi-plus-1.0.9-20261218.apk`） |
| Maven 发布产物 | `build/repo/` 或 `~/.m2` |
| Rust 构建 | `rust/target/`（已 gitignore） |
| 一次性脚本、截图、中间文件 | `tmp/`（已 gitignore） |
| 凭据（密钥库、口令、令牌） | `.secrets/`（**绝不入库**） |

- 根目录只放：`README.md` / `AGENTS.md` / `PLAN.md`（交接）/ 构建入口 / 固定目录。
  不要在根目录新建 `*.md` / `*.sh` / `test.*` / `notes.*`——文档进 `docs/`，脚本进 `tmp/` 或 `scripts/`。
- 手机端只放临时文件（`/data/local/tmp` 或用完即删的 `/sdcard` 目录）；
  截图 / 配置用 `adb exec-out` / `adb pull` 直接落到仓库内，不在手机留产物。
- 含 `apiKey` / `token` 的配置与备份用完即删，凭据不打印、不进文档、不进提交。

## 文档

改动行为时同步更新：

| 文档 | 什么时候改 |
|---|---|
| `README.md` | 面向使用者：能做什么、怎么装、怎么确认生效 |
| `docs/v1.0.md` | **当前实现总览 + 真机证据 + 限制**，每个「已验证」必须附证据 |
| `docs/architecture.md` | 分层（模块、依赖方向、数据流、禁区）；改代码前先看 |
| `docs/bridge.md` | MCP 8771：档位、工具、写闸门、注册、限制 |
| `docs/ui.md` | 页面结构与数据来源、失败态、待收口 |
| `docs/ROADMAP.md` | 现状、下一版必解项、风险 |
| `docs/sdk.md` | SDK 手册（坐标、API、错误码、兼容） |
| `docs/sdk-xiaoi.md` | 配置与协商设计 |
| `docs/sdk-integration.md` | 集成指南（接线、两步确认、检查表） |
| `docs/rust-integration.md` | 内核结构、JNI、工具链、新版本接入 |
| `docs/release-1.0.x.md` | 各版本发布说明（历史 + 当前） |
| `docs/v0.x-verification.md` | 早期验收记录（历史，不代表当前行为） |
| `docs/README.md` | 文档索引，新增/改名文档时同步 |
| `PLAN.md` | 根目录交接计划：本轮闭合项、遗留 P0/P1 |

规范类（改界面必读）：`.opencode/skills/md3e/`（M3 Expressive 组件规格与检查表）、
`.opencode/skills/perf-compose/`（改界面/查卡顿：先按 `references/measure.md` 用 gfxinfo 实测，
同一构建类型前后对比，结论用 release）。

## 已知边界

- **hook 入口必须是 Java**：libxposed 用 `Class.forName` 加载 `META-INF/xposed/java_init.list`
  里的类，Rust 无法提供
- **API 102 禁止 legacy API**：不能用 `XSharedPreferences`，只能用 `RemotePreferences`（hook 侧只读）
- **小爱每个版本重新混淆**：升级后映射表失效，类名指纹探测会判定「都不命中」而拒绝安装
  （安全但功能停摆，必须补映射；也可让用户手动开「未适配版本手动安装」）
- **配置只有一个真相**：`<小爱 filesDir>/xiaoi-plus/config.json`（hook 与小爱同 uid，直接写）。
  例外是两个键：`bridge` / `token` 存在 App 侧 prefs（hook 经 `RemotePreferences` 只读），
  读取时由 `ConfigChannel.overlay` 覆盖文件值
- **配置目录要早定**：`onPackageReady` 早于 `Application`，必须用
  `param.getApplicationInfo().dataDir` 定位，等 `ActivityThread.currentApplication()` 会读不到配置
- **compileSdk 37 的 `ApplicationInfo` 没有 `versionName`**：版本只在 `PackageInfo` 里（需要 Context），
  所以「当前版本是哪个」靠类名探测，不靠版本号字符串
- **壳不再碰 hook 层**：`app` 里没有任何 `plus.xiaoi.module.hook.*` 引用，内核能力统一走
  `plus.xiaoi.sdk.kernel.XiaoiCore`
- **热切换只验证了「关」方向**：置 `false` 立即生效；置 `true` 在同一进程内没观察到「生效」日志，
  重启小爱后生效。改动这块前先看 `docs/v1.0.md` §4.3
- **只有一台测试设备**（Xiaomi M332BF / Android 17 / Vector 2.2 / KernelSU）；
  LSPosed 官方版未验证
- **装完新 APK 后等几秒再重启小爱**，Vector 偶尔还拿着旧的模块 APK 路径，日志会出现
  `内核=unavailable（无法创建目录 …）`，再重启一次即可
