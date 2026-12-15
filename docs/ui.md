# 界面

> **UI 与动效一律遵循 `.opencode/skills/md3e/`（Material 3 Expressive）**，改界面前先读。
> 本文只写「有哪些页面、数据从哪来、哪些还没对齐」；组件白名单、尺寸、动效、检查表都在 skill 里。
> 当前发布：**APK 1.0.8-20261215（versionCode 17）+ SDK 0.6.0**。

## 页面结构

```
一级（底栏三项，可左右滑动）
├─ 主页  三板块
│   ① 系统信息与核心状态：生效横幅 / 当前模型 / 端点 / MCP / 「使用第三方模型」开关 / 调用量
│   ② 帮助与反馈：项目主页（仓库）/ 问题反馈（新建 Issue）
│   ③ 贡献人员：作者卡片（头像 + 名字 + 角色 + GitHub 用户名）+ 「参与贡献」
├─ 增强  第三方大模型 · 模型测试 · 记忆 · MCP · 用量 · 超级岛测试；「规划中」三项只读
│        规划中：Skill、更多 Agent 能力、设备动作
└─ 关于  APK 版本 / SDK 版本 / MCP 端口 / MCP 协议（四行）
         + 已适配的小爱版本 + 导出数据 + 作者与许可 + 支持

二级（顶栏返回箭头，无底栏）
├─ 第三方大模型（端点 / 密钥 / 模型名 / 标识 / 连通性测试 / 提示词 / 危险操作）
├─ 模型测试（只测不存：改端点 / 换模型名连点几次都不会写进配置）
├─ 超级岛测试（设备能力探测 / 投递·更新·收起 / 自定义 miui.focus.param）
├─ 记忆（小节浏览 + 追加 / 整段替换）
├─ MCP（令牌、端口、工具、连接示例）
├─ 日志（自动刷新、清空、运行记录）
├─ 用量（本地 token / 中转站账本 / 官方估算，三份数分开）
├─ 设置（root 检测、重启小爱）
└─ 支持（爱发电 / 微信收款码）

右上角（一级页恒定）：⚙ 设置 · ↻ 重启小爱
```

一级页只有三个路由，见 `Dest.kt`；二级页见 `Detail.kt`。

### 模型测试（二级页）

「增强 → 模型测试」。与「第三方大模型」里那张连通性卡**同源**（都走 MCP 的
`xiaoai_test_model`），但**不写配置**：它是「拿这套参数试一次」的独立台面。
留空即用当前保存的值；点一次真发一次 `max_tokens=8` 的请求，结果卡给
`ok / status / ms / reply / error`，失败还摊上游原话。

为什么单独开一页：改端点、换模型名、连点几次都不该动已保存的配置——想存就回上一页存。
一页一个动作，不掺「顺手保存」。

### 超级岛测试（二级页）

「增强 → 超级岛测试」。三段式：

| 段 | 做什么 |
|---|---|
| 设备能力 | `xiaoai_island op=probe`：系统开没开岛、焦点通知协议版本与含义、**焦点通知权限**、小爱有没有 `super_island` 渠道、通知是否被关 |
| 投递 | `op=show` / `op=clear`；同一个幂等键 `id` 再点是更新那一条，不叠加 |
| 高级 | `miui.focus.param` 原文**已用内核生成的官方样例预填**，改完点「用这段 JSON 触发」即可；另有「恢复官方样例」 |
| 官方说明 | 文档地址 + 折叠的官方 JSON 说明（1550 字，与 MCP 工具描述同一份文本，来自内核） |

预填这一段是刻意的：**用户不该为了看一条岛去手写 JSON**。样例来自 `xiaoai_island op=probe` 的
`sampleParam`，只在第一次填写、不覆盖用户改过的内容。

界面**不说「成功显示」**：工具返回的 `visible` 永远是 `unknown`。看见了岛是看见了，
没看见就是没看见——界面不替系统下结论，只把「投递了什么」摊开给你看。

### 支持（赞助）页

关于页底部一行「支持小爱plus」进来，两个渠道：

| 渠道 | 形态 | 地址 / 资源 |
|---|---|---|
| 爱发电 | 跳系统浏览器 | `Links.AFDIAN` = `afdian.com/a/chatxavier` |
| 微信收款码 | **页内直接铺图**，不跳转、不用先存图 | `res/drawable-nodpi/sponsor_wechat.png`（1325×1806 的收款海报） |

> 曾有第三行 GitHub Sponsors，1.0.7 去掉了：该账号没开通赞助计划，`github.com/sponsors/<user>`
> 会把未登录访客 302 回个人主页，点进去到不了付款页。`Links.SPONSORS` 常量留着，开通后加回一行即可。

- 收款图按原图比例给高度（`aspectRatio(1325f / 1806f)`）。少这一句时 `Image` 会按像素内禀
  尺寸量高，一张图撑满整屏；宽度用 `widthIn(max = 260.dp)` 封顶，平板上不会铺成一整块。
- 本页和设置页一样**不读模块配置**（`Detail.needsConfig = false`）：模块没加载时照样能进来。
- 跳转失败**不再静默**：`Links.openUrl` 返回布尔，失败时 Snackbar 给出原地址，用户还能自己复制。
  关于页的仓库 / Issue 链接仍按静默处理（那里失败不影响任何操作）。
- 赞助不解锁功能，页面底部有一句明说——避免「捐了才有 X」的误解。

## 主页为什么是这三块

主页只回答「现在是什么状态」，除了一个热切换开关不带任何写操作，所以可以随便点开。

- **系统信息**：生效横幅（已生效 / 已切回官方 / 未配置）、当前模型、端点、MCP、开关、调用量。
  横幅左侧固定显示品牌图形「轩」（`XiaoiIcons.Xuan`，32×32 视口双色路径，`tint = Color.Unspecified` 保留原色），
  状态好坏靠标题色与卡片底色区分，不再用 CheckCircle / Error 图标
- **帮助与反馈**：两个外链，都用系统浏览器打开（不做内置 WebView，不为此加权限）
- **贡献人员**：头像 + 名字 + 角色，整行可点；下面是「参与贡献」→ 仓库首页

## 调用量怎么显示

两张卡：**第三方模型**（`local` 桶）与**官方模型**（`official` 桶）。
没有数据时显示「暂无记录」，不显示 0、不用估算值冒充实测。

数字格式走 `Numbers`（`app/…/ui/Numbers.kt`）：

| 量级 | 显示 |
|---|---|
| < 1000 | 原样，如 `864` |
| ≥ 1 000 | `1.2K` |
| ≥ 1 000 000 | `12.3M` |
| ≥ 1 000 000 000 | `1.5B` |

一位小数，整数不补 `.0`；金额单独用 `%.4f 元`（中转站单价常在 0.001 量级）。

> 口径提示：`official` 桶当前记到的是小爱**路由/快速层**的调用
> （本机为 `qwen35_9B_fast-miclaw-pd`），不是「官方对话主模型」。分桶语义待修正，
> 见 `docs/v1.0.md`。

## 贡献卡片头像

- 来源：GitHub 头像（`Links.GITHUB_AVATAR` = `https://github.com/<user>.png?size=120`）
- 缓存：`cacheDir/avatars/<key>.png`，先读盘再联网；下载上限 1MB，先写 `.tmp` 再改名；
  失败返回 `null`，界面回落「首字母圆标」，不会空白
- 不引第三方图片库（Coil / Glide 会让 APK 涨几百 KB，而这个项目一直零图片库）
- 清理策略：交给系统清 `cacheDir`，没有主动清理

**已知缺陷**：`AvatarCache.safeName` 把非 `[A-Za-z0-9._-]` 的字符逐个换成 `_`，
中文贡献者名会退化成 `____.png`（真机实测 `/data/data/plus.xiaoi.module/cache/avatars/____.png`），
两个 4 字中文名会互相覆盖头像。待改成哈希前缀。

## 数据从哪来

设置页跑在模块自己的进程，读不到小爱进程里的 hook 状态、日志环、注入计数。
只读数据全部走 **MCP HTTP（8771）**——和外部客户端同一套，界面 / curl / 小爱 catalog 三处永远一致。

```
Compose 页 → BridgeRepo → sdk-client（McpClient）→ 127.0.0.1:8771 → 小爱进程内的 Bridge
```

写配置同样经 MCP 落到小爱侧 `config.json`（hook 与小爱同 uid，直接写文件），
设置页进程没起来也不影响写。

例外只有两个键：`bridge` / `token`（通道自身的开关与凭据）存在 App 自己的 prefs，
从 MCP 里改它们会被拒绝——否则第一次关掉 MCP 就再没人能打开。

**版本只有一个**：`SDK 版本` 直接读 `SdkInfo.VERSION`（与 `gradle.properties` 由 `ContractTest` 保证一致）。
SDK 就是内核——协议层、内核与宿主适配层一起发版，所以「关于」页**不单列内核版本**；
内核在不在，看「已适配的小爱版本」能否读出来，或导出报告里的 `coreVersion` / `coreError`。

## 失败态

| 情况 | 界面 |
|---|---|
| MCP 没开 / 没令牌 | 「需要先打开「MCP」」+ 跳转 |
| MCP 不可达 | 「MCP 不可达」+ 原因，不显示上一次的假数据 |
| 用量为空 | 「暂无记录」 |
| 头像下载失败 | 首字母圆标（不占位、不闪烁） |

## 规范要点（细节见 skill）

- **只用官方组件**：`Scaffold` / `MediumFlexibleTopAppBar`（一级，可折叠）/ `TopAppBar`（二级，固定）/
  `ShortNavigationBar` / `HorizontalPager` / `Card` / `SegmentedListItem` / `ListItem` /
  `OutlinedTextField` / `Button` / `AlertDialog` / `SnackbarHost` / `LoadingIndicator` / `ContainedLoadingIndicator`
- **只用语义 token**：`colorScheme.*` / `typography.*` / `shapes.*`；不写 hex、不写 `fontSize`、不手写圆角
- **动效走 MotionScheme**：一级页常驻、二级页覆盖其上；进入 / 退出由同一条进度驱动，
  时长取 `defaultEffectsSpec`（300ms；`fastEffectsSpec` 150ms 在真机上偏硬）
- **每层自带顶栏 / 底栏**：Scaffold 不出 `topBar` / `bottomBar`；一级层 = 折叠大标题 + 分页 + 底栏，
  二级层 = 小顶栏 + 内容。栏放进各自的层，才谈得上「整层一起动」；放进 Scaffold 会出两种错：
  顶栏压在另一层上面、返回提交时底栏突然出现让内容跳一下
- **预测性返回按 Google「全屏表面」规范**：退出面（二级页）100% → 90% 缩放 + 淡出，
  进入面（一级页）110% → 100% 缩放 + 淡入；两者透明度在 **35% 处 fade-through**
  （35% 时退出面已全透明，进入面才刚开始），所以任意一帧只有一层可见，不会出现两层文字叠加。
  全屏表面**不做水平位移**，位移只属于共享元素转场；插值器 `(.1, .1, 0, 1)` 与 SystemUI 一致。
  进度只写进 `graphicsLayer`（Draw 阶段读状态），不触发重组
- **下拉刷新**：主页用官方 `PullToRefreshBox`，指示器换成 M3 Expressive 的 `ContainedLoadingIndicator`
  （几何体不断形变，官方推荐它替代不确定进度圈并可用于下拉刷新）；下拉只重读 MCP 数据，不写配置。
  只有手动下拉才去打上游账本（`xiaoai_usage refresh=true`），且至少兜 600ms 再收起，
  否则本地几十毫秒就读完、动画一闪而过；收尾必给提示
  （`已刷新 · 端口 8771 · 只读档 6 个工具` / `刷新失败：…`）
- 官方没有组件的呈现（横幅 / 空态 / 数字卡 / 状态文字 / 键值行）只允许由官方原语组合成
  **pattern**，全项目只有 5 个，不许再加

## 图标

- 统一走 `XiaoiIcons`（`app/…/ui/Icons.kt`），路径数据来自 **Google Material Symbols（Outlined）**，
  Apache-2.0；零依赖、零资源，每个图标几百字节到 1 KB
- 语义对照：增强 `tune` / 第三方大模型 `psychology` / 记忆 `database` / MCP `hub` /
  用量 `bar_chart` / 日志 `receipt_long` / 导出 `file_download` / 外链 `link` /
  反馈 `bug_report` / 状态 `check_circle`·`error` / 不可达 `link_off` / 重启小爱 `restart_alt` /
  支持 `volunteer_activism` / 爱发电 `bolt`
- 不引第三方图标库；也不引 `material-icons-extended`——Google 已声明停止维护，
  且本项目 `isMinifyEnabled = false`，它会整包进 APK（涨几十 MB）

## 连通性测试（二级页）

「第三方大模型」页里有一张「发一次最小请求」卡片：按当前填的端点 / 密钥 / 模型名
真发一次 `max_tokens=8` 的 chat 请求，返回 `ok` / HTTP 状态 / 耗时 / 回复片段 / 失败原因。

- 走 MCP 的 `xiaoai_test_model`（完整档）：与小爱真实对话同一个出口，设置页自己不拼 HTTP
- **测不过也能保存**：预检（`EndpointProbe`）失败只回一条警示，不再拦保存——
  中转站抖动、内网端点、不支持 `/models` 的网关都会误报，拦住保存等于让人没处可去
- 失败文案按状态码写成人话：401/403 密钥被拒、404 没有 `/chat/completions`、
  429 限流或额度用尽、400 模型名不是该 API 认的 id、5xx 服务端未就绪

## 已知待收口

| 位置 | 现状 | 计划 |
|---|---|---|
| 调用量「官方模型」卡 | 实际记的是路由层用量 | 改名或改分桶 |
| 贡献卡片头像缓存名 | 中文名退化成 `____` | 换哈希前缀 |
| 设置页 Root 检测 | KernelSU 设备显示「未授权 / 没有可用的 su」 | 按管理器分别探测 |
| 令牌两个动作 | `AssistChip` | 换官方 XS `Button` |
| API Key / 令牌 | `OutlinedTextField` + 密码变换 | `OutlinedSecureTextField` |
| 行容器色 | `surfaceContainer`（官方是 `surface`） | 有意覆盖：同色会让 2dp 缝隙看不见 |

### 本版已收口

图标语义（「增强」扳手 → `tune`、顶栏「刷新」→ `restart_alt`）、关于页新增「支持」入口（爱发电 + 微信收款码二级页；GitHub 赞助行 1.0.7 去掉）、增强页两个开关行高低不齐
（说明折行把行撑到三行高）、主页开关裸行、主页下拉刷新、预测性返回缺上一级页面预览、
关于页单列内核版本。真机复测记录见 `docs/v1.0.md`。

---

相关：[`docs/architecture.md`](architecture.md) · [`docs/bridge.md`](bridge.md) ·
[`.opencode/skills/md3e/`](../.opencode/skills/md3e/)（UI 规范）
