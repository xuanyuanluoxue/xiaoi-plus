# 小爱plus

把「超级小爱」的模型换成你自己的：填一个 OpenAI 兼容端点，小爱的对话请求就直接走你的模型。
一个基于 **libxposed modern API 102** 的 Xposed 模块（实测环境 Vector 2.2），附带独立的设置 App。

- **模型重定向**：端点、API Key、模型名都能自己填，走你自己的模型
- **附加能力**：图片理解、请求头标识、系统提示词注入、本地 token 统计、官方 / 第三方一键切换
- **MCP 服务**：本机 `127.0.0.1:8771`，设置 App、curl 和小爱共用同一套接口
- **超级岛**：可经 MCP 用小爱的通知渠道投递超级岛
- **QQ 交流群**：**1121057362**
- **下载**：[Releases](https://github.com/xuanyuanluoxue/xiaoi-plus/releases)
- **支持**：[爱发电](https://afdian.com/a/chatxavier)，或 App 内「关于 → 支持」（微信收款码）

> 目前只有一台真机在测（Xiaomi M332BF / Android 17 / Vector 2.2 / 小爱 8.2.90.11316；8.4.30.1022 映射已加入，待真机验证），别的机型、别的框架能不能用我没法保证；好用或不好用都欢迎反馈。

---

## 安装

1. 安装 APK。
2. 打开框架管理器（我用的是 Vector 2.2），模块列表里勾上「小爱plus」，作用域勾选「超级小爱」。
3. 强制停止小爱，再重新打开。

`module.prop` 里虽然写了 `staticScope=true`，但管理器那边的授权还是得手动点，脚本绕不过去，这是框架的设计。

从 0.16.x 升级要先卸载：签名证书换过了（`CN=XiaoAi Plus` → `CN=Xiaoi Plus`），覆盖安装会失败。卸载会清掉配置和 MCP 令牌，动手前先在「关于 → 导出数据」导一份；之后的版本共用同一把钥匙，可以直接覆盖。

装完新 APK 建议等几秒再重启小爱，否则框架可能还拿着旧的模块 APK 路径（日志里会出现 `内核=unavailable` 或 `NoSuchFileException`），再重启一次就好。

---

## 它能做什么

核心是把小爱的对话请求指到你自己的 OpenAI 兼容端点；其余是附加能力，某一项失败只关掉它自己，不影响重定向。

- **模型重定向**：改写小爱配置类的三个 getter；每个配置目标（8.4.x 为 `ModelConfig` 与 `n9.a`）必须全部装成功才算生效，装不全就整组回滚，目标之间互不拖累。
- **图片理解**：打开 `vision`，小爱就会认为当前模型支持看图。
- **请求头标识**：请求带上 `X-Model-Provider-Id: xiaoi-plus`。
- **提示词注入**：`append`（默认）追加在系统提示词末尾，`replace` 整段替换；支持 `{{date}}`、`{{time}}`、`{{model}}`、`{{device}}` 四个占位符，注入那一刻渲染；注入块带 `<!-- xiaoi-sdk:prompt v1 -->` 标记，重复执行不会叠加。
- **本地 token 统计**：hook 装上就有，上游返回 `usage` 才有数；落盘保存并按天/模型聚合、可视化（用量页趋势柱状图与模型占比）。
- **官方 / 第三方切换**：hook 常驻，主页开关只决定这次要不要改写。
- **超级岛**：通过 MCP 工具 `xiaoai_island`，用小爱自己的通知渠道发一条带 `miui.focus.param` 的通知，屏幕上会弹出小米超级岛。结构和实测见 [docs/super-island.md](docs/super-island.md)。
- **MCP**：在小爱进程里监听 `127.0.0.1:8771`，注册成小爱的「个人 MCP 服务」。工具分只读档和完整档，写操作需要两步确认；完整清单见 [docs/bridge.md](docs/bridge.md)。
- **记录持久化**：运行日志、token 用量、上游账本快照与工具调用统计落盘到 `<小爱 filesDir>/xiaoi-plus/records/`，默认保留策略、落盘前脱敏（不含对话/提示词/响应正文），可经 `xiaoai_records` 调整或清空；方案见 [docs/records.md](docs/records.md)。

---

## 怎么确认生效

```bash
adb -s <设备> logcat -d -s "xiaoi+:*"
```

- 「装上了」：日志里有 `模块已加载`、`hook 已生效 3/3`，小爱的主进程、`:core`、`:voice_trigger` 都会各打一次。
- 「生效了」：日志里出现 `生效 MODEL = …`、`生效 BASE_URL = …`（只打 host）、`生效 API_KEY = 已设置(N 字符)`（只打长度）。这些只在小爱真的发起模型请求时出现，开关关着不会出现。

所以「装上了」和「生效了」是两码事：只有前一批说明配置齐了，但还在走官方模型。

---

## 已知限制

- 开关关掉立刻回到官方模型，不用重启小爱；开关打开后，同一个进程里不会立刻生效，重启小爱之后才生效。怀疑是小爱客户端缓存了配置，根因还在查。
- `router` 桶（旧键 `official` 保留为兼容别名）记到的是路由 / 快速层的模型，不是官方对话主模型，口径待调整；`officialDeltaEstimate` 仍是账本差值估算，不是精确账单。
- KernelSU 上「Root 权限」显示未授权，「重启超级小爱」按钮用不了。
- 超级岛没有「是否已显示」的回执，系统没提供这个接口。
- 头像缓存遇到中文名会退化成 `____.png`，多贡献者可能互相覆盖，待修。
- 日志与用量默认落盘（日志 7 天 / ≤2MB，用量明细 90 天 / ≤2 万行，日汇总 366 天）；内核不可用或记录目录不可写时退回仅内存并在界面/工具返回原因。
- 只绑回环地址、小爱退出 MCP 就消失、记忆写入没有加锁，详见 [docs/bridge.md](docs/bridge.md)。
- 只在 Vector 2.2 上验证过，LSPosed 官方版没试。

路线图和未验证项在 [docs/ROADMAP.md](docs/ROADMAP.md)。

---

## 项目结构

```
sdk-protocol     契约常量 / ToolCatalog / TargetConfig / Json（Java 8，Apache-2.0，零依赖）
sdk-client       MCP 客户端 + HostTools（Java 8，Apache-2.0，只依赖 sdk-protocol）
sdk-xiaoi        小爱宿主适配：XiaoiConfig / ConfigStore / Owner / Negotiation / UsageLedger / UsageProbe / RecordStore
sdk-server       MCP 服务端：HTTP + JSON-RPC 分发 + 工具注册表 + 写闸门
sdk-native       内核的 JNI 入口 XiaoiCore + .so（构建时从 rust/ 交叉编译，仓库里不放产物；3 个 ABI）
rust/xiaoi-core  版本映射 + 改写决策 + 提示词 + 超级岛参数 + 记录（脱敏/过滤/聚合/保留/导出）（纯逻辑，cargo test；入口见 rust/README.md）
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

版本映射、改写决策、提示词和超级岛参数这些纯逻辑都在 Rust 里，用 `cargo test` 验证；Java 只做框架强制要求的部分（`XposedModule` 子类、`hook().intercept()`）。`sdk-protocol` 和 `sdk-client` 是 Apache-2.0 的独立模块，第三方可以只引这两个；其余是 GPL-3.0。

小爱每个版本都会重新混淆，同一个类在不同版本里名字不一样。映射表（类名、配置 getter 方法名、视觉方法名、提示词出口）在 `rust/xiaoi-core/src/version.rs`，加一个版本就是加一条 `Profile`，不用改 Java；版本判定优先看宿主里的类名指纹，不只看版本号字符串。

---

## 构建与测试

```bash
./gradlew :app:assembleRelease   # → app/build/outputs/apk/release/app-release.apk
./gradlew :sdk-protocol:jar :sdk-client:jar   # 只要 SDK，不用 NDK

cargo test --manifest-path rust/Cargo.toml    # 内核
bash tests/run.sh                             # 纯 JVM 断言 + 一个可运行示例
```

`tests/run.sh` 直接按源码编译 `sdk-protocol`、`sdk-client`、MCP 的纯逻辑和测试，不用 Gradle；它把 `hook/…/bridge/` 也一起编译，所以编译通过本身就说明这些类没碰 Android。

环境要求：

- JDK 21（目标字节码 17）
- Rust stable + 3 个 Android target（编内核）
- Android NDK 27.2（交叉编译用）
- Windows 上还需要 mingw-w64 当链接器

Rust 默认不在 PATH 里，Windows 上用 `$env:USERPROFILE\.cargo\bin\cargo.exe`。怎么装见 [docs/rust-integration.md](docs/rust-integration.md)。

---

## 安全设计

- 端点保存前会预检，连不上给个提醒，但仍允许保存（内网端点和受限网关会误报）。
- 三个配置 getter 原子安装：要么全装上，要么全回滚；视觉、标识、提示词、用量这些附加能力各自降级，不拖累重定向。
- 凭据只打长度：日志、`xiaoai_config`、`xiaoai_switch_model` 的预览和审计都不出现密钥明文，端点只打 host。
- 版本检测按「精确版本 → 前三段宽松匹配 → 宿主类名指纹」进行；完全未知的版本默认拒绝保存与安装，可在高级选项打开「未适配版本手动安装」强行用最新映射尝试。
- `bridge` / `token` 存在 App 侧的 SharedPreferences 里，MCP 写不了——通道的开关不能放在通道后面。
- MCP 用 Bearer 令牌，空令牌不启动，只绑 `127.0.0.1`。

---

## 参与贡献和反馈

- **QQ 交流群：1121057362**。有问题、想催更、想提建议，或者只是来聊聊，都欢迎。提问时最好带上小爱版本、手机型号和系统版本、框架及版本，以及 `adb logcat -d -s "xiaoi+:*"` 的日志（贴之前擦掉密钥）。
- **报 bug / 提建议**：直接开 [Issue](https://github.com/xuanyuanluoxue/xiaoi-plus/issues/new)，能带日志和复现步骤最好。
- **适配新的小爱版本**：小爱升级后类名映射会失效，改 `rust/xiaoi-core/src/version.rs` 新增一条 `Profile` 即可；不熟悉代码也可以把新版本的类名映射发出来。
- **提 PR**：界面、文档、测试、工具都欢迎；动手前先看 [AGENTS.md](AGENTS.md) 和 [docs/architecture.md](docs/architecture.md)。
- **实机验证**：别的机型或小爱版本跑通了、跑挂了都欢迎反馈，目前只有一台设备。
- **赞助**：[爱发电](https://afdian.com/a/chatxavier)，或 App 内「关于 → 支持」里的微信收款码。纯属自愿，不解锁任何功能，也不影响更新。

---

## 文档

- [docs/v1.0.md](docs/v1.0.md)：当前实现总览 + 真机证据 + 限制清单
- [docs/architecture.md](docs/architecture.md)：模块分层、依赖方向、数据流、禁区
- [docs/bridge.md](docs/bridge.md)：MCP 的档位、工具、写闸门、注册机制和限制
- [docs/ui.md](docs/ui.md)：页面结构、数据来源、M3 Expressive 约束
- [docs/super-island.md](docs/super-island.md)：超级岛专题：官方 `param_v2` 结构、模板、真机证据
- [docs/sdk.md](docs/sdk.md)：SDK 使用手册（坐标、API、错误码）
- [docs/sdk-xiaoi.md](docs/sdk-xiaoi.md)：配置与协商层设计
- [docs/sdk-integration.md](docs/sdk-integration.md)：集成指南
- [docs/rust-integration.md](docs/rust-integration.md)：内核集成与 JNI 踩坑
- [docs/ROADMAP.md](docs/ROADMAP.md)：路线图与已知风险
- [docs/README.md](docs/README.md)：文档索引（含历史版本说明和早期验收记录）

---

## 版本号

- 对外版本只有 `sdkVersion`（`SdkInfo.VERSION`）：协议层、内核和宿主适配层一起发版。
- APK 只是壳，`versionName` / `versionCode` 独立，写在 `app/build.gradle.kts`，只增不减。
- 改 SDK 版本写 `gradle.properties` 的 `sdkVersion`，同时同步 `SdkInfo.VERSION`。
