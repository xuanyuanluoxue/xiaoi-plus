# 小爱plus

给小爱（超级小爱）换个模型：填上你自己的 OpenAI 兼容端点，小爱的对话请求就直接走你那儿。
底层是 **libxposed modern API 102**，实测环境是 Vector 2.2（LSPosed 官方版没试过），配一个单独的设置 App。

最新版本 **1.0.8-20261215**（versionCode 17）· SDK 0.6.0 · 内核 0.2.0
下载：[xiaoi-plus-1.0.8-20261215.apk](https://github.com/xuanyuanluoxue/xiaoi-plus/releases/download/v1.0.8-20261215/xiaoi-plus-1.0.8-20261215.apk)（10,219,709 字节）
SHA-256：`4DCE4F240BD7E799D01F325042CAFAE9F595D79C1426E99CEEFAB7D7FACAB32B`

这一版新增：超级岛（MCP 工具 `xiaoai_island` 和「超级岛测试」页）、「模型测试」页，以及新的「轩」字形应用图标。
改动明细在 [docs/release-1.0.8.md](docs/release-1.0.8.md)。

已适配的小爱版本：`8.2.65.4714`、`8.2.70.8421`、`8.2.81.10409`、`8.2.90.11316`。

> 说明一下：这个项目目前只有一台真机在测（Xiaomi M332BF / Android 17 / Vector 2.2 / 小爱 8.2.90.11316），
> 别的机型、别的框架能不能跑我没法打包票。用着好用或者不好用，都欢迎回来反馈，QQ 群：**1121057362**。

---

## 怎么装

1. 安装 APK。
2. 打开框架管理器（我用的是 Vector 2.2），模块列表里勾上「小爱plus」，作用域勾选「超级小爱」。
3. 强制停止小爱，再重新打开。

`module.prop` 里虽然写了 `staticScope=true`，但管理器那边的授权还是得手动点，脚本绕不过去，这是框架故意的。

如果你是 0.16.x 的老用户：签名证书换过了（`CN=XiaoAi Plus` → `CN=Xiaoi Plus`），覆盖安装会失败，得先卸载 0.16.x。
卸载会清掉配置和 MCP 令牌，动手前先在「关于 → 导出数据」导一份。1.0.5 到 1.0.7 与本版共用同一把钥匙，可以直接覆盖升级。

还有一个在真机上踩过两次的坑：**装完新 APK 等 5–6 秒再重启小爱**。等急了 Vector 可能还拿着旧的模块 APK 路径，
日志里会看到 `内核=unavailable（无法创建目录 …）` 或者 `NoSuchFileException …/base.apk`，再重启一次就正常了。

---

## 它能做什么

核心只有一件事：把「超级小爱」的对话请求指到你自己的 OpenAI 兼容端点。围绕它还有几样附加能力，
每一项失败都只关掉它自己，不会拖累模型重定向。

- **模型重定向**：填端点、API Key、模型名。改写的是小爱配置类的三个 getter，必须全部装成功才生效，装不全就整组回滚。
- **图片理解**：打开 `vision`，小爱就会认为当前模型支持看图。
- **请求头标识**：请求里自动带上 `X-Model-Provider-Id: xiaoi-plus`，中转站那边好认。
- **提示词注入**：往系统提示词里塞一段自己的提示词。`append`（默认）追加在末尾，`replace` 整段替换。
  支持 `{{date}}`、`{{time}}`、`{{model}}`、`{{device}}` 四个占位符，注入那一刻才渲染。
  注入块带 `<!-- xiaoi-sdk:prompt v1 -->` 标记，重复执行不会叠一遍。
- **本地 token 计数**：hook 装上就有，统计每次模型调用的 token（上游要返回 `usage` 才有数）。
- **官方 / 第三方切换**：主页一个开关。hook 一直挂着，开关只决定「这次要不要改写」。
- **超级岛**：通过 MCP 工具 `xiaoai_island`，用小爱自己的通知渠道发一条带 `miui.focus.param` 的通知，
  屏幕上真的会弹出小米超级岛。结构、模板和实测过程在 [docs/super-island.md](docs/super-island.md)。
- **MCP**：在小爱进程里开 `127.0.0.1:8771`，把自己注册成小爱的「个人 MCP 服务」。
  设置 App、curl 和小爱自己用的是同一套接口。

---

## 怎么确认真的生效

```bash
adb -s <设备> logcat -d -s "xiaoi+:*"
```

小爱的主进程、`:core`、`:voice_trigger` 三个进程都会各装一次，正常能打出这些：

```
模块已加载 api=102 framework=Vector 2.2 内核=ok v0.2.0 已适配=8.2.65.4714,…
目标版本 8.2.90.11316，开始安装
用量采集：已挂 i#access$handleUsage/4参
用量采集：已挂 i#i/3参
用量采集：已挂 i#q/3参
用量采集已挂上（本地 token 计数生效）
hook 已生效 3/3（配置类 sm.a，内核 0.2.0）+ 视觉=on 标识=on 提示词=off
```

后面这几行**只在小爱真的发起模型请求时**才出现（开关关着不会出现）：

```
生效 MODEL = DeepSeek-Flash
生效 BASE_URL = https://api.minimaxi.com      ← 只给 host，不给路径
生效 API_KEY = 已设置(125 字符)                ← 只给长度
模型标识已改走请求头 X-Model-Provider-Id=xiaoi-plus
视觉开关已改写 getSupportsVision=true
```

所以「装上了」和「生效了」是两码事：前面那批全有、后面这批没有，说明配置齐了，但当前还在走官方模型。

---

## 用下来的一些怪脾气

都是真机实测的，不是推测：

- 开关**关**掉立刻回到官方模型，不用重启小爱；开关**开**了以后，同一个进程里一直没看到「生效」日志，得重启小爱才生效。
  方向不对称，怀疑是小爱客户端把配置缓存了（记录在 [docs/v1.0.md](docs/v1.0.md) §4.3）。
- `local` 桶（第三方）要有真数，上游必须返回 `usage`；我用 MiniMax M Plan 端点（模型 id 是 `DeepSeek-Flash`）验到过。
- `official` 桶里记到的其实是路由 / 快速层的模型（`qwen35_9B_fast-miclaw-pd`），不是官方对话主模型，这个口径之后要改。
- KernelSU 上「Root 权限」显示未授权，「重启超级小爱」按钮用不了。
- 超级岛没有「到底画出来没有」的回执。系统没给这个接口，所以界面只报能力探测结果，有没有弹出来你自己看屏幕。
- 头像缓存遇到中文名会退化成 `____.png`，贡献者多了会互相覆盖，待修。

其他限制（只绑回环地址、小爱退出 MCP 就没了、记忆写入没加锁之类）见 [docs/bridge.md](docs/bridge.md)。

---

## 代码结构

```
sdk-protocol     契约常量 / ToolCatalog / TargetConfig / Json（Java 8，Apache-2.0，零依赖）
sdk-client       MCP 客户端 + HostTools（Java 8，Apache-2.0，只依赖 sdk-protocol）
sdk-xiaoi        小爱宿主适配：XiaoiConfig / ConfigStore / Owner / Negotiation / UsageLedger / UsageProbe
sdk-server       MCP 服务端：HTTP + JSON-RPC 分发 + 工具注册表 + 写闸门
sdk-native       内核的 JNI 入口 XiaoiCore + .so（构建时从 rust/ 交叉编译，仓库里不放产物；3 个 ABI）
rust/xiaoi-core  版本映射 + 改写决策 + 提示词 + 超级岛参数（纯逻辑，cargo test；入口见 rust/README.md）
rust/xiaoi-jni   JNI 桥 → libxiaoi_jni.so
hook             libxposed 实现 + MCP 工具集 + 用量采集（GPL-3.0）
app              Compose 设置界面（GPL-3.0）
tests            纯 JVM 断言（没有 JUnit）+ 可运行示例
```

依赖方向：

```
sdk-protocol ← sdk-client ← sdk-xiaoi
sdk-protocol ← sdk-server
sdk-native（只带 .so 和 XiaoiCore，不依赖别的模块）
hook → sdk-protocol + sdk-client + sdk-native + sdk-server + sdk-xiaoi
app  → sdk-protocol + sdk-client + sdk-native + hook
```

`app` 依赖 `hook` 只是为了打包：Xposed 入口必须在 APK 里，`app` 的代码不 import 它。

版本映射、改写决策、提示词和超级岛参数这些纯逻辑都在 Rust 里，`cargo test` 秒级跑完；
Java 只做框架强制要求的部分（`XposedModule` 子类、`hook().intercept()`）。
`sdk-protocol` 和 `sdk-client` 是 Apache-2.0 的独立模块，第三方可以只引这两个；其余是 GPL-3.0。

小爱每个版本都会重新混淆，同一个类在不同版本里名字不一样。映射表在 `rust/xiaoi-core/src/version.rs`，
加一个版本就是加一条 `Profile`，不用改 Java：

```rust
Profile::new("8.2.90.11316", "模型重定向 / 视觉开关 / 请求头标识 / 系统提示词", [
    "sm.a",     // Config
    "sm.f",     // Vision
    "qm.i",     // RequestBuilder
    // …Facade / AgentDefinition / CliService
])
```

版本判定靠类名指纹，不看版本号字符串（compileSdk 37 起 `ApplicationInfo` 已经没有 `versionName` 了）。

---

## MCP 工具

服务开在 `127.0.0.1:8771`，注册进小爱的「个人 MCP 服务」。档位由 `?profile=` 决定，默认只读；
写操作要两步确认（令牌带参数指纹，一次性，60 秒过期）。

只读档（6 个）：

- `xiaoai_status`：内核版本、hook 有没有真的生效、配置能不能写、MCP 端口、已适配版本
- `xiaoai_config`：当前配置（端点只给 host，密钥只给长度；full 档才带明文用于回填）
- `xiaoai_logs`：进程内的环形日志（最多 300 条，按 `seq` 增量拉）
- `xiaoai_stats`：**MCP 工具**的调用统计（不是模型请求数）
- `xiaoai_prompt`：提示词模式、正文、占位符、出口数、命中次数
- `xiaoai_usage`：`local` / `official` / `upstream` / `officialDeltaEstimate` 四份数

完整档再加 4 个：

- `xiaoai_memory`：按 `##` 小节读写 `MEMORY.md` / `outline.md`
- `xiaoai_test_model`：真发一次最小的 chat 请求，看看这套端点 / 密钥 / 模型现在能不能对话；不写配置，会花一点点额度
- `xiaoai_switch_model`：写配置并热更新（预览里的 API Key 只给长度）
- `xiaoai_island`：超级岛，`probe` 探能力、`show` 投递或更新、`clear` 收起

细节在 [docs/bridge.md](docs/bridge.md) 和 [docs/super-island.md](docs/super-island.md)。

---

## 界面

底栏三页，外加若干二级页：

- **主页**：系统信息和核心状态（生效横幅、当前模型、端点、MCP、开关、调用量）、帮助与反馈、贡献人员。只有一个「使用第三方模型」开关。
- **增强**：第三方大模型、模型测试、记忆、MCP、用量、超级岛测试；Skill 和更多 Agent 能力还在「规划中」。
- **关于**：APK 版本、SDK 版本、MCP 端口、MCP 协议四行，加上已适配的小爱版本、导出数据、作者与许可、支持。

二级页有：第三方大模型、模型测试、超级岛测试、记忆、MCP、日志、用量、设置、支持。
界面读数据和外部工具走的是同一套 MCP 接口，读不到就直说读不到，不摆假数据。细节在 [docs/ui.md](docs/ui.md)。

---

## 构建和测试

```bash
./gradlew :app:assembleRelease   # → app/build/outputs/apk/release/app-release.apk
./gradlew :sdk-protocol:jar :sdk-client:jar   # 只要 SDK，不用 NDK

cargo test --manifest-path rust/Cargo.toml    # 46 项（core 41 + jni 5）
bash tests/run.sh                             # 478 项 + 一个可运行示例
```

1.0.8 这次：`assembleRelease` BUILD SUCCESSFUL；`tests/run.sh` **478 通过 / 0 失败**
（Contract 37、ConfigPort 41、Bridge 163、ConfigStore 57、MemoryDoc 32、Usage 59、SdkClient 89）；`cargo test` **46 通过**。

`tests/run.sh` 直接按源码编译 `sdk-protocol`、`sdk-client`、MCP 的纯逻辑和测试，不用 Gradle；
它把 `hook/…/bridge/` 也一起编译，所以编译通过了本身就说明这些类没碰 Android。

环境要求：

- JDK 21（目标字节码 17）
- Rust stable + 3 个 Android target（编内核）
- Android NDK 27.2（交叉编译用）
- Windows 上还需要 mingw-w64 当链接器

Rust 默认不在 PATH 里，Windows 上用 `$env:USERPROFILE\.cargo\bin\cargo.exe`。怎么装见 [docs/rust-integration.md](docs/rust-integration.md)。

---

## 安全和边界

- 端点保存前会预检，连不上给个提醒，但还是允许保存（内网端点和受限网关会误报）。
- 三个配置 getter 原子安装：要么全装上，要么全回滚。视觉、标识、提示词、用量这些附加能力各自降级，不拖累重定向。
- 凭据只打长度：日志、`xiaoai_config`、`xiaoai_switch_model` 的预览和审计都不出现密钥明文，端点只打 host。
- 配置记着目标版本，小爱升级后映射过期就默认拒绝安装（可以手动开「未适配版本手动安装」）。
- `bridge` / `token` 存在 App 侧的 SharedPreferences 里，MCP 写不了——通道的开关不能放在通道后面。
- MCP 用 Bearer 令牌，空令牌不启动，只绑 `127.0.0.1`。

还没做 / 没验证的：

- 开关「开」方向的热生效和根因
- `official` 桶的语义
- 头像缓存文件名对中文名退化
- 用量只在内存里，重启清零
- 通知 / 开应用 / 打电话这类非幂等写操作要先补幂等键
- 只在 Vector 2.2 上验证过，LSPosed 官方版没试

路线和依赖关系在 [docs/ROADMAP.md](docs/ROADMAP.md)。

---

## 参与贡献、交流和赞助

**QQ 交流群：1121057362**。用着有问题、想催更、想提建议，或者只是来闲聊，都欢迎。
提问时顺手带上这几样，排查快很多：

- 小爱版本（关于页里「已适配的小爱版本」那一行，或者系统应用信息）
- 手机型号和系统版本
- 用的框架（Vector / LSPosed 等）和版本
- `adb logcat -d -s "xiaoi+:*"` 的日志（贴之前先把密钥擦掉）

想动手的话，这些地方都欢迎：

- **适配新的小爱版本**：小爱一升级，类名映射就失效。改 `rust/xiaoi-core/src/version.rs`，加一条 `Profile` 再跑 `cargo test`；不过熟悉代码的话，也可以把新版本的类名映射发出来，我来接。
- **报 bug / 提建议**：直接开 [Issue](https://github.com/xuanyuanluoxue/xiaoi-plus/issues/new)，能带日志和复现步骤最好。
- **提 PR**：界面、文档、测试、工具都欢迎。动手前先看 [AGENTS.md](AGENTS.md) 和 [docs/architecture.md](docs/architecture.md)，分层和禁区都写在里面。
- **实机验证**：目前只有一台设备（Xiaomi M332BF / Android 17），别的机型、别的小爱版本跑通了或者跑挂了，都是很有用的信息。

如果觉得这东西能省点事，也可以支持一下：

- 爱发电：https://afdian.com/a/chatxavier
- App 里的「关于 → 支持」页还能看到微信收款码

赞助纯属自愿，不解锁任何功能，也不影响更新。

---

## 文档

- [docs/v1.0.md](docs/v1.0.md)：当前实现总览 + 真机证据 + 限制清单（想了解实现先看这份）
- [docs/architecture.md](docs/architecture.md)：模块分层、依赖方向、数据流、禁区
- [docs/bridge.md](docs/bridge.md)：MCP 的档位、工具、写闸门、注册机制和限制
- [docs/ui.md](docs/ui.md)：页面结构、数据来源、M3 Expressive 约束
- [docs/super-island.md](docs/super-island.md)：超级岛专题：官方 `param_v2` 结构、模板、真机证据
- [docs/sdk.md](docs/sdk.md)：SDK 使用手册（坐标、API、错误码）
- [docs/sdk-xiaoi.md](docs/sdk-xiaoi.md)：配置与协商层设计
- [docs/sdk-integration.md](docs/sdk-integration.md)：集成指南
- [docs/rust-integration.md](docs/rust-integration.md)：内核集成与 JNI 踩坑
- [docs/ROADMAP.md](docs/ROADMAP.md)：路线图与已知风险
- [docs/release-1.0.8.md](docs/release-1.0.8.md)：本版发布说明
- [docs/README.md](docs/README.md)：文档索引（含历史版本说明和早期验收记录）

---

## 版本号

- 对外版本只有 `sdkVersion`（`SdkInfo.VERSION`，当前 0.6.0）：协议层、内核和宿主适配层一起发版。界面「关于」页那四行里只有 SDK 是引擎版本。
- APK 只是壳，`versionName` / `versionCode` 独立走，写在 `app/build.gradle.kts`；当前是 `1.0.8-20261215` / `17`。
- 改版本号只改两处：`gradle.properties` 的 `sdkVersion`（同时同步 `SdkInfo.VERSION`）和 `app/build.gradle.kts`。
