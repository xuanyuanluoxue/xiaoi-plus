# 界面

> **UI 与动效一律遵循 `.opencode/skills/md3e/`（Material 3 Expressive）**，改界面前先读。
> 本文只写「有哪些页面、数据从哪来、哪些还没对齐」；组件白名单、尺寸、动效、检查表都在 skill 里。
> 当前发布：**APK 1.0.9-20261218（versionCode 18）+ SDK 0.6.0**。

## 页面结构

```
一级（底栏三项，点按直接切换；M3 fade-through，不配横向滑动）
├─ 主页  三板块
│   ① 系统信息与核心状态：生效横幅 / 「使用第三方模型」开关（置顶）/ 当前模型 / 端点 / MCP / 调用量
│   ② 帮助与反馈：项目主页（仓库）/ 问题反馈（新建 Issue）
│   ③ 贡献人员：作者卡片（头像 + 名字 + 角色 + GitHub 用户名）+ 「参与贡献」
│   （不设「去配置页」跳转按钮：底栏「配置」就是入口）
├─ 配置  第三方大模型 · MCP（两个开关行置顶）· 记忆 · 用量；「规划中」三项只读
│        + 底部一行「检查 Root」入口行（原设置二级页并入，prefs 读不到也可用；
│          点击整行检查，结果写回行摘要并走统一超级岛反馈；重启超级小爱在右上角顶栏按钮）
│        规划中：Skill、更多 Agent 能力、设备动作
└─ 关于  APK 版本 / SDK 版本 / MCP 端口（三行）
         + 日志 / 导出数据 + 支持 + 小爱版本适配（置底紧凑卡片：一行状态 + 一行等宽版本号）

二级（顶栏返回箭头，无底栏）
├─ 第三方大模型（基础配置 / 可折叠高级选项 / 连通性测试 + 「模型测试」子按钮 / 提示词字数进度条与注入预览 / 保存 / 危险操作）
├─ 模型测试（从「第三方大模型」的子按钮进入；只测不存）
├─ 记忆（小节浏览 + 追加 / 整段替换）
├─ MCP（开关与端口、令牌、连接状态（列表、默认折叠）、一键复制 MCP 配置 / Skill、超级岛折叠板块（默认收起；设备能力探测 / 投递·更新·收起 / 结果 / 高级 JSON 折叠编辑 / 官方说明））
├─ 日志（范围/级别/关键字/天数过滤、游标向前翻页、清空落盘、自动刷新）
├─ 用量（范围与刷新、总览 token 构成条、按天 token / 费用柱图、模型占比条、按来源、费用参考（中转站额度 / 官方估算）、明细分页、记录设置与保留策略）
└─ 支持（爱发电 / 微信收款码）

右上角（一级页恒定）：↻ 重启小爱（设置页已并入配置页，不再有设置二级页与齿轮入口）
```

一级页只有三个路由，见 `Dest.kt`；二级页见 `Detail.kt`。

### 模型测试（二级页）

从「配置 → 第三方大模型」里的「模型测试」按钮进入（不在配置页单独占一行）。
与「第三方大模型」里那张连通性卡**同源**（都走 MCP 的
`xiaoai_test_model`），但**不写配置**：它是「拿这套参数试一次」的独立台面。
留空即用当前保存的值；点一次真发一次 `max_tokens=8` 的请求，结果卡给
`ok / status / ms / reply / error`，失败还摊上游原话。

为什么单独开一页：改端点、换模型名、连点几次都不该动已保存的配置——想存就回上一页存。
一页一个动作，不掺「顺手保存」。

### 超级岛（MCP 页内折叠板块）

不再是独立二级页：在「配置 → MCP」末尾，作为默认收起的「超级岛」折叠板块，展开后才发起探测并渲染四张同级卡片：

| 段 | 做什么 |
|---|---|
| 设备能力 | `xiaoai_island op=probe`：先给阻塞项摘要（开关/协议/权限/渠道/通知），再逐项列能力行；状态正常用主色、阻塞项用 error 色 |
| 投递测试 | `op=show` / `op=clear`；同一个幂等键 `id` 再点是更新那一条，不叠加；标题/正文/幂等键与焦点参数开关同卡 |
| 投递结果 | 上一次投递回执（渠道、参数来源提示、焦点权限提醒、参数原文）；明确说明系统不回报是否真的显示 |
| 高级 JSON | 默认收起（统一展开按钮）；展开后可编辑 `miui.focus.param` 原文（**已用内核生成的官方样例预填**），用开关决定是否改用自定义原文，可「用这段 JSON 发送」或「恢复官方样例」 |
| 官方说明 | 文档地址 + 统一展开按钮（不是开关）展开官方 JSON 说明（与 MCP 工具描述同一份文本，来自内核） |

预填这一段是刻意的：**用户不该为了看一条岛去手写 JSON**。样例来自 `xiaoai_island op=probe` 的
`sampleParam`，只在第一次填写、不覆盖用户改过的内容。

界面**不说「成功显示」**：工具返回的 `visible` 永远是 `unknown`。看见了岛是看见了，
没看见就是没看见——界面不替系统下结论，只把「投递了什么」摊开给你看。

### MCP 页（二级页）

按外部客户端的接入顺序排：开关与端口同卡 → 访问令牌（未启用时隐藏；标准 `Button` 复制令牌 + `OutlinedButton` 重新生成）→ 连接状态（状态 pill + 默认折叠的列表：服务 / 令牌 / 内核版本 / 钩子 / 配置写入 + 只读档与完整档工具逐行 `InfoCard`）→ 给其他 Agent 的接入包（adb 转发命令 + 一键复制 MCP 配置 + 一键复制 Skill 说明）→ 超级岛折叠板块（默认收起，展开后显示设备能力 / 投递测试 / 结果 / 高级 JSON / 官方说明）。

一键复制内容：MCP 配置为 `mcpServers` JSON（HTTP 传输、`http://127.0.0.1:19001/mcp?profile=full`、Bearer 头）；Skill 为带 frontmatter 的 Markdown 说明（连接方式 + 11 个工具用途 + 两步确认注意）。令牌为空时以 `<令牌>` 占位。

### 大模型配置页（二级页）

基础配置（启用开关 / 端点 / API Key / 模型名）→ 高级选项（请求头标识、未适配版本手动安装；默认收起，摘要显示当前开关状态）→ 连通性测试（耗时/HTTP 状态/模型回复独立展示，可跳模型测试）→ 系统提示词（字数进度条 + 注入预览）→ 保存主操作 → 危险操作（停用并恢复官方模型）。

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
- 本页**不读模块配置**（`Detail.needsConfig = false`）：模块没加载时照样能进来。
- 跳转失败**不再静默**：`Links.openUrl` 返回布尔，失败时反馈给出原地址，用户还能自己复制。
  关于页的仓库 / Issue 链接仍按静默处理（那里失败不影响任何操作）。
- 赞助不解锁功能，页面底部有一句明说——避免「捐了才有 X」的误解。

## 主页为什么是这三块

主页只回答「现在是什么状态」，除了一个热切换开关不带任何写操作，所以可以随便点开。

- **系统信息**：生效横幅（已生效 / 已切回官方 / 未配置）、开关（「使用第三方模型」置顶）、当前模型、端点、MCP、调用量。
  横幅左侧固定显示品牌图形「轩」（`XiaoiIcons.Xuan`，32×32 视口双色路径，`tint = Color.Unspecified` 保留原色），
  状态好坏靠标题色与卡片底色区分，不再用 CheckCircle / Error 图标
- **帮助与反馈**：两个外链，都用系统浏览器打开（不做内置 WebView，不为此加权限）
- **贡献人员**：头像 + 名字 + 角色，整行可点；下面是「参与贡献」→ 仓库首页

## 调用量怎么显示

两张卡：**第三方模型**（`local` 桶）与**路由 / 官方模型**（`router` 桶，旧键 `official` 保留为兼容别名）。
没有数据时显示「暂无记录」，不显示 0、不用估算值冒充实测。
用量页的聚合与时间序列来自内核 `usage_aggregate`，柱子用等宽 `Box` 堆叠（本地 `primary` / 路由 `tertiary`）。

数字格式走 `Numbers`（`app/…/ui/Numbers.kt`）：

| 量级 | 显示 |
|---|---|
| < 1000 | 原样，如 `864` |
| ≥ 1 000 | `1.2K` |
| ≥ 1 000 000 | `12.3M` |
| ≥ 1 000 000 000 | `1.5B` |

一位小数，整数不补 `.0`；金额单独用 `%.4f 元`（中转站单价常在 0.001 量级）。

> 口径提示：`router` 桶（旧键 `official`）当前记到的是小爱**路由/快速层**的调用
> （本机为 `qwen35_9B_fast-miclaw-pd`），不是「官方对话主模型」；`officialDeltaEstimate`
> 仍是账本差值估算，不是精确账单。分桶语义待修正，见 `docs/v1.0.md` 与 `docs/records.md`。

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
| MCP 没开 / 没令牌 | 提示到「配置 → MCP」打开并填令牌，不设跳转按钮 |
| MCP 不可达 | 「MCP 不可达」+ 原因，不显示上一次的假数据 |
| 用量为空 | 「暂无记录」 |
| 头像下载失败 | 首字母圆标（不占位、不闪烁） |

## 规范要点（细节见 skill）

- **只用官方组件**：`Scaffold` / `MediumFlexibleTopAppBar`（一级，可折叠）/ `TopAppBar`（二级，固定）/
  `ShortNavigationBar` / `Card` / `SegmentedListItem` / `ListItem` /
  `OutlinedTextField` / `Button` / `OutlinedButton` / `AlertDialog` / `SnackbarHost` / `LoadingIndicator` / `ContainedLoadingIndicator`
- **按钮统一**：主操作 `Button`、次操作 `OutlinedButton`、危险次操作 `OutlinedButton`（error 色）、
  折叠与弹窗文字按钮 `TextButton`；全部用 M3 默认 40dp 胶囊高度，不再用 `AssistChip` / `FilledTonalButton` /
  `ButtonDefaults.ExtraSmall*`。折叠区一律用公共 `ExpandButton`，不用 `SwitchRow` 充当展开控件
- **一级切页**：按官方 Compose 导航栏示例在 `onClick` 里直接更新选中页（不用 `HorizontalPager`，
  底栏也不配横向滑动）；切换动效是 M3 fade-through（300ms：旧页淡出 90ms，新页 92%→100% + 淡入 210ms）。
  已访问页面常驻组合树，切回不重新请求/不重建；选中变化只写 `graphicsLayer`（Draw 阶段），不触发页面重组
- **只用语义 token**：`colorScheme.*` / `typography.*` / `shapes.*`；不写 hex、不写 `fontSize`、不手写圆角
- **动效走 MotionScheme**：一级页常驻、二级页覆盖其上；进入 / 退出由同一条进度驱动，
  时长取 `defaultEffectsSpec`（300ms；`fastEffectsSpec` 150ms 在真机上偏硬）
- **每层自带顶栏 / 底栏**：Scaffold 不出 `topBar` / `bottomBar`；一级层 = 折叠大标题 + 页面容器 + 底栏，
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
  （`已刷新` / `刷新失败：…`）
- **所有应用反馈统一走超级岛**：`MainActivity` 的 `showHint` 经 `xiaoai_island op=show` 投递，
  固定 `id=xiaoi-plus`，**标题（岛上右侧大字）就是反馈消息本身**（带 `✅` 前缀，
  超过契约建议上限 22 字截断加省略号，不设正文行），不再硬编码岛文案；停留 3 秒后
  `op=clear` 收起；同 id 更新同一条岛，连续操作不叠通知。配置已保存、主页刷新等全部走这一条通道。
  岛图标（通知小图标 + `miui.focus.pics`）取宿主小爱的应用图标，左侧显示图标、右侧显示消息。
  提示文案保持短句，只报结果（如「已刷新」「已保存」「已复制 MCP 配置」），不堆端口、数量等细节。
  内核 `island::param` 默认把 `enableFloat` / `islandFirstFloat` 置 `false`：首次出现与更新都
  不自动展开成大岛，只以状态栏小岛 / 轻通知呈现（点按才展开），用户不被打扰
  只有投递失败（MCP 未开 / 小爱未起 / 没有令牌）才回落 Snackbar（1.5 秒 `HintDurationMs`），避免错误提示静默丢失；
  回落时一级页按 `ShortNavigationBar` 实测高度抬到底栏上方，二级页留在底部
- 官方没有组件的呈现（横幅 / 空态 / 数字卡 / 状态文字 / 键值行、用量页图表条、超级岛能力行）
  只允许由官方原语组合成 **pattern**；新 pattern 优先收敛到 `Common.kt` 公共组件，单页私有
  的图表几何只在该页维护，不再无限新增
- **行实现的已知偏离**：通用列表行用 `Common.kt` 的 `SegmentedRow`（`segmentedShapes` 形状 +
  自排 `Row`，让图标与两行说明垂直居中；官方 `SegmentedListItem` 会把它钉在标题行）。
  日志页逐条列表仍直接用官方 `SegmentedListItem`

## 图标

- 全系图标改为 **Tabler Icons（Outline，MIT）**：统一走 `XiaoiIcons`（`app/…/ui/Icons.kt`），
  路径数据取自 `@tabler/icons` 3.59.0 的 `icons/outline/<name>.svg` 原文；零依赖、零资源
- 24×24 视口、纯描边（`fill = null` + 线宽 2 + 圆头圆角），颜色由 `Icon(tint = …)` 决定；
  底栏 / 顶栏 / 返回箭头 / 行尾箭头也统一用 `XiaoiIcons`（不再用 `Icons.Filled.*`）
- 语义对照（全库仅保留 26 个，够用即可，不堆图标）：主页 `home` / 关于 `info-circle` / Root `shield-check` /
  返回 `arrow-left` / 行尾 `chevron-right` / 配置 `adjustments-horizontal` /
  第三方大模型 `brain` / 记忆 `database` / MCP `plug-connected` / 用量 `chart-bar` /
  日志 `file-text` / 导出 `download` / 外链 `link` / 反馈 `bug` /
  状态 `circle-check`·`alert-circle` / 不可达 `unlink` / 重启小爱 `reload` /
  支持 `heart-handshake` / 爱发电 `bolt` / JSON 原文 `braces` /
  搜索 `search` / 筛选 `filter` / 日期 `calendar` / 删除 `trash`
- **图标克制原则**：只有入口 / 可操作行（`EntryCard` / `SwitchEntryCard`）保留左侧图标；
  只读信息行（`InfoCard`：主页状态与用量统计、版本号、规划中、MCP 连接状态与工具清单）、
  能力行、适配版本列表、开关行都不带图标——避免「图标太多」和同组重复图标
  （如主页第三方模型/官方模型曾共用同一个柱状图）。贡献者行用头像作视觉引导。
  入口行图标统一 24dp 画框并随整行垂直居中。日志图标用 `file-text`——原先的 `logs` 路径内容只占
  12/24 高度，视觉偏矮（真机反馈的「关于页-日志图标」高度 bug 即此）
- 唯一例外是品牌图形「轩」（`Xuan`，32×32 双色矢量）
- 不引 `material-icons-extended`，也不再引入运行时图标库依赖——本项目 `isMinifyEnabled = false`，
  AAR 会整包进 APK

## 连通性测试（二级页）

「第三方大模型」页里有一张「发一次最小请求」卡片：按当前填的端点 / 密钥 / 模型名
真发一次 `max_tokens=8` 的 chat 请求，返回 `ok` / HTTP 状态 / 耗时 / 回复片段 / 失败原因。

- 走 MCP 的 `xiaoai_test_model`（完整档）：与小爱真实对话同一个出口，界面自己不拼 HTTP
- **测不过也能保存**：预检（`EndpointProbe`）失败只回一条警示，不再拦保存——
  中转站抖动、内网端点、不支持 `/models` 的网关都会误报，拦住保存等于让人没处可去
- 失败文案按状态码写成人话：401/403 密钥被拒、404 没有 `/chat/completions`、
  429 限流或额度用尽、400 模型名不是该 API 认的 id、5xx 服务端未就绪

## 已知待收口

| 位置 | 现状 | 计划 |
|---|---|---|
| 调用量「官方模型」卡 | 实际记的是路由层用量 | 改名或改分桶 |
| 贡献卡片头像缓存名 | 中文名退化成 `____` | 换哈希前缀 |
| 配置页 Root 检测 | KernelSU 设备显示「未授权 / 没有可用的 su」 | 按管理器分别探测 |
| 反馈岛自动收起 | 真机上 `op=clear` 后通知仍有残留；已把 3 秒定时与收起挪到 IO 线程 | 待真机复测确认 |
| API Key / 令牌 | `OutlinedTextField` + 密码变换 | `OutlinedSecureTextField` |
| 行容器色 | `surfaceContainer`（官方是 `surface`） | 有意覆盖：同色会让 2dp 缝隙看不见 |

### 本版已收口

图标语义（「增强」扳手 → `tune`、顶栏「刷新」→ `restart_alt`）、关于页新增「支持」入口（爱发电 + 微信收款码二级页；GitHub 赞助行 1.0.7 去掉）、增强页两个开关行高低不齐
（说明折行把行撑到三行高）、主页开关裸行、主页下拉刷新、预测性返回缺上一级页面预览、
关于页单列内核版本、令牌按钮 `AssistChip` → 统一按钮、日志图标高度、列表行图标对齐、MCP 页重写与一键复制、
设置二级页并入配置页（Root 检测 / 重启超级小爱）、图标精简为 26 个（入口行带图标、只读信息行不带）、
应用反馈统一走超级岛（标题为传入的提示消息本身，失败才回落 Snackbar）、配置页 Root 精简为一行「检查 Root」入口行
（左侧 `shield-check` 图标，结果写回摘要并上岛；重启超级小爱留顶栏）、关于页「小爱版本适配」精简为一行状态 + 一行等宽版本号、
超级岛默认不自动展开（`enableFloat` / `islandFirstFloat` 为 false，轻通知形态）、岛左侧改用宿主的应用图标。
真机复测记录见 `docs/v1.0.md`。

---

相关：[`docs/architecture.md`](architecture.md) · [`docs/bridge.md`](bridge.md) ·
[`.opencode/skills/md3e/`](../.opencode/skills/md3e/)（UI 规范）
