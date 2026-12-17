# 1.0.8-20261215

> **上一版**（当前版本见 [release-1.0.9](release-1.0.9.md)）：APK `versionName=1.0.8-20261215` / `versionCode=17` · SDK 0.6.0 · 内核 0.2.0
> 与 1.0.5 / 1.0.6 / 1.0.7 同一把签名钥匙，可直接 `install -r` 覆盖；0.16.x（`CN=XiaoAi Plus`）仍需先卸载。
> 产物 `artifacts/xiaoi-plus-1.0.8-20261215.apk`（10,219,709 字节），SHA-256
> `4DCE4F240BD7E799D01F325042CAFAE9F595D79C1426E99CEEFAB7D7FACAB32B`。

1.0.8 攒了三件事：超级岛进了内核并开成 MCP 工具、增强页多了「模型测试」和「超级岛测试」两个入口、应用图标换成「轩」字形。
协议版本和配置格式与 1.0.7 一致，覆盖安装即可；1.0.7 的支持页原样保留。

## 一、超级岛：`xiaoai_island`

- **工具**：`xiaoai_island`（完整档，第 10 个工具），三个动作：`probe` 探设备能力、`show` 投递或更新、`clear` 收起。
  工具描述里内嵌了官方 `miui.focus.param` 调用说明（由 `Bridge` 注入，`hook/…/bridge/` 继续按纯 JVM 编译）。
- **内核**：新增 `rust/xiaoi-core/src/island.rs`，`param(title, content)` / `sample()` / `spec()` / `DOC_URL` 都在这里，
  参数结构只留这一份。`rust/xiaoi-jni` 导出 4 个符号，`sdk-native` 的 `XiaoiCore.safeIsland*` 做安全包装；
  内核不可用时 `show` 直接报错，不投递。
- **投递**：`hook/IslandNotifier` 用小爱的 uid，往小爱自己注册的 `super_island` 渠道发一条普通通知，
  把 `miui.focus.param` 和 `miui.focus.pics` 塞进 extras。
- **界面**：增强页新增「超级岛测试」二级页。能力探测、投递 / 更新 / 收起、预填的样例 JSON 都能直接点；也能改 `rawParam` 原样投。
- **真机**（M332BF / Android 17 / 小爱 8.2.90.11316）：`probe` 返回 `focusProtocol=3`、`channelExists=true`；
  `show` 后屏幕左上角出现「小爱plus」胶囊，点开是大岛卡片；同样内容 `style=plain` 重投不上岛；
  自定义 `rawParam` 的橙色「RAWOK」岛也正常出现。细节与边界见 [super-island.md](super-island.md)。
- **边界**：系统没有「已显示」回执，`visible` 恒为 `unknown`；岛上带按钮（`miui.focus.actions`）还没做；
  `business` / `protocol` 取 `xiaoi` / `1`。

## 二、增强页两个新入口

- **模型测试**：独立的测试台。回填当前保存的配置，但在这里改端点、换模型名都不会写回，连点几次也不影响已有配置。
  点测试会经小爱的 MCP 工具 `xiaoai_test_model` 发一次 `max_tokens=8` 的最小 chat 请求（与真实对话同一个出口），
  告诉你这套参数现在能不能对话；会消耗一次极小额度。
- **超级岛测试**：见上。

增强页的行序顺带调成：第三方大模型、模型测试、记忆、MCP、用量、超级岛测试。

## 三、图标换成「轩」字形

- **应用图标**：白底 + 青紫双色的「轩」字形，按 32×32 网格还原成矢量。
  自适应图标（`ic_launcher_background` / `foreground` / `monochrome`），`AndroidManifest.xml` 挂上 `@mipmap/ic_launcher`。
- **App 内**：`XiaoiIcons.Xuan`（32×32 viewport 的 `ImageVector`）；主页状态横幅左侧图标改用「轩」，
  不再用对勾 / 感叹号区分成功失败，状态看标题和卡片底色。
- 独立矢量图 `xuan.svg` 与真机截图放本地 `artifacts/icon/`（不入库）。

## 四、文档

- 新增 [super-island.md](super-island.md)（超级岛专题）与 [rust/README.md](../rust/README.md)（内核源码入口）。
- `README.md` 重写，补了 QQ 交流群（1121057362）、参与贡献与赞助入口；
  `AGENTS.md`、`PLAN.md`、`docs/{README,architecture,ui,ROADMAP,v1.0,rust-integration}.md` 同步到 1.0.8。

## 五、验证

- `:app:assembleRelease` BUILD SUCCESSFUL；APK 落到 `artifacts/xiaoi-plus-1.0.8-20261215.apk`，同目录生成 `.sha256`。
- 装到 M332BF（Android 17 / 520dpi）后 `dumpsys package` 复核 `versionCode=17` / `versionName=1.0.8-20261215`；
  `aapt2 dump badging` 显示 `application-label:'小爱plus'`，源码资源里 `drawable/ic_launcher_{background,foreground,monochrome}`、
  `mipmap-anydpi-v26/ic_launcher.xml`、`mipmap-anydpi-v33/ic_launcher.xml` 齐全。桌面图标与主页横幅在开发包（同一份代码）上截图复核（本地 `artifacts/icon/`，不入库）。
- `bash tests/run.sh` **478 通过 / 0 失败** + `examples/sdk-demo` OK
  （Contract 37 / ConfigPort 41 / Bridge 163 / ConfigStore 57 / MemoryDoc 32 / Usage 59 / SdkClient 89；
  BridgeTest 加了 `xiaoai_island` 的档位、参数透传、`style=plain`、非法 `op` 与工具描述注入断言）。
- `cargo test` **46 通过**（core 41 + jni 5；`island.rs` 新增 5 条，JNI 新增 1 条）。

## 六、已知

- 超级岛没有「是否显示」的回执，这是系统限制。
- 前几版就有的问题仍在：开关「开」方向热生效未通（需重启小爱）、`official` 桶语义偏了、
  头像缓存对中文名退化成 `____.png`、用量只在内存里。列表见 [ROADMAP.md](ROADMAP.md)。
- APK 从 10,163,089 字节（1.0.7）涨到 10,219,709 字节：新图标、两个新页面和超级岛的内核 / 工具占的。
