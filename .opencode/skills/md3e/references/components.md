# M3 组件规格与 Compose 落地

> 标注约定：**【官方】**= Google 明文；**【通行】**= 业界普遍；**【自定义】**= 本项目自定。
> 版本基准：`androidx.compose.material3:material3:1.5.0`（本项目实际版本）。

## 顶栏 Top app bar

| 变体 | 高度 | 结构 | 状态 |
|---|---|---|---|
| small | 64dp | 一行：标题 + 左侧导航（可选）+ 右侧动作 | ✅ 二级页 / 详情页用这个 |
| **medium flexible** | 112dp ↔ 64dp | 两行：动作行 + 大标题，滚动时收成单行 | ✅ **本项目一级页用这个** |
| **large flexible** | 152dp ↔ 64dp | 同上，留白更多 | ✅ 首页/顶层页可用 |
| medium / large（旧） | 112 / 152 固定 | 不随滚动收缩 | ⚠️ 官方标为 no longer recommended |

- **二级页的 small 顶栏必须用 `pinnedScrollBehavior`，不能复用一级页那个 `exitUntilCollapsed`**：
  复用会让 64dp 的 bar 被折叠状态推走，滚动后**整条顶栏（返回箭头/标题/动作）全部消失**，
  用户只剩手势返回（真机踩过）。两条 behavior 各自持有 state，`Modifier.nestedScroll`
  按当前显示的是哪条顶栏选择对应连接。
- **别把大字号塞进单行顶栏**：`TopAppBar` 容器高度是 64dp 的固定 token，塞 `displaySmall`(36sp)
  会超出规范（本项目早期就是这么干的，已改）。要大标题就用 flexible 变体，标题字号由组件按
  expanded/collapsed 自己切。
- 「large 必须有左侧导航图标」不是官方规则，官方 anatomy 里 leading button 是可选。
- 折叠需要 `TopAppBarDefaults.exitUntilCollapsedScrollBehavior()` + `Scaffold` 的
  `Modifier.nestedScroll(scrollBehavior.nestedScrollConnection)`；切页/进出二级页要手动把
  `scrollBehavior.state.heightOffset` 复位，否则会继承上一页的折叠高度。

```kotlin
val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
Scaffold(
    modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
    topBar = {
        MediumFlexibleTopAppBar(
            title = { Text("主页") },              // 字号由组件给，不要自己设 style
            actions = { IconButton(onClick = refresh) { Icon(Icons.Filled.Refresh, "刷新") } },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.surface,
                scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            ),
            scrollBehavior = scrollBehavior,
        )
    },
)
```

## 底栏 Navigation bar

| 变体 | 高度 | 说明 |
|---|---|---|
| `NavigationBar`（baseline） | **80dp** | 经典款 |
| `ShortNavigationBar`（Expressive） | **64dp** | **本项目用这个**，胶囊包住图标，文字在下方 |

- 目的地数：**3–5**（baseline KDoc）；`ShortNavigationBar` 源码注释允许中屏 3–6。本项目 3 项。
- 每项：图标 24dp + 文字 `labelMedium`；选中项有胶囊指示器。
- 高度不含系统手势区，由 insets 处理。
- 不要自己画胶囊。

```kotlin
ShortNavigationBar {
    Dest.entries.forEach { d ->
        ShortNavigationBarItem(
            selected = d == dest,
            onClick = { dest = d },
            icon = { Icon(d.icon, contentDescription = d.label) },
            label = { Text(d.label) },
        )
    }
}
```

## 卡片 Card

三种：`filled`（默认）、`elevated`、`outlined`。**官方数值**：

| 项 | 官方 |
|---|---|
| filled 容器色 | `surfaceContainerHighest` |
| 圆角 | **12dp（`shapes.medium`）** |
| 卡片之间 | **≤8dp** |
| 内容内边距 | 16dp |

**本项目已改成官方值**（`Common.kt` 的 `SectionCard`）：`shapes.medium`(12dp) +
`surfaceContainerHighest` + 内边距 16dp + 卡片之间 8dp。之前那版 28dp / `surfaceContainer` /
20dp 是照抄 HyperOS 系设置页的观感，现在是纯官方。

## 行卡片（官方 segmented list）

本项目**直接用官方组件**，不再手写圆角：

```kotlin
RowGroup {                                  // Column(spacedBy(ListItemDefaults.SegmentedGap))
    items.forEachIndexed { i, item ->
        SegmentedListItem(
            onClick = { … },
            shapes = ListItemDefaults.segmentedShapes(index = i, count = items.size),
            leadingContent = { Icon(item.icon, contentDescription = null) },
            trailingContent = { Icon(XiaoiIcons.ChevronRight, contentDescription = null) },
            supportingContent = { Text(item.subtitle) },
            content = { Text(item.title) },   // ← 1.5.0 的标题槽位叫 content，不是 headlineContent
        )
    }
}
```

⚠️ 1.5.0 的 `SegmentedListItem` 签名是
`(shapes, modifier, enabled, leadingContent, trailingContent, overlineContent, supportingContent,
verticalAlignment, colors, elevation, contentPadding, content)`；
另有 `(onClick, shapes, …)` / `(selected, onClick, shapes, …)` / `(checked, onCheckedChange, shapes, …)`
三个交互重载。**标题是最后一个 `content` 参数**，写成 `headlineContent` 会编译不过。

**官方默认值（`androidx` token 源码）**：

| 项 | 官方值 |
|---|---|
| 缝隙 | `ListItemDefaults.SegmentedGap` = **2dp** |
| 首/末行外侧圆角 | `ListTokens.ContainerShape` = `CornerLarge` = **16dp** |
| 中间行圆角 | `ItemContainerExpressiveShape` = `CornerExtraSmall` = **4dp** |
| 选中态圆角 | `CornerLarge` = **16dp** |
| 交互时形状变形 | pressed/focused/dragged/selected → 16dp，hovered → 12dp |
| 行内边距 | 上下各 **10dp**（`ItemTopSpace`/`ItemBottomSpace` = space125）、左右各 16dp |
| 行高 | 单行 56 / 双行 72 / 三行 88dp |
| 列表图标 | expressive 变体 **20dp**（经典 24dp） |
| 图标颜色 | `onSurfaceVariant` |
| 标题 / 说明 | `bodyLarge` / `bodyMedium`（`ItemLabelTextFont` / `ItemSupportingTextFont`） |
| 底色 | `surface`（`ItemSegmentedContainerColor`） |

**本项目只覆盖两项（【自定义】）**：

| 项 | 本项目 | 为什么 |
|---|---|---|
| 底色 | `surfaceContainer` | 官方 `surface` 与页面同色，2dp 缝隙会完全看不出来 |
| 行标题 | `titleMedium` + Medium | 官方 `bodyLarge` 是 400 字重，两行信息的层级不够 |

其余全部用官方默认：16/4/2dp 几何、16/10 内边距、按压/选中的形状变形。

> `ListItem`（非 segmented）默认给不透明 `surface` 底色（`ListTokens.ItemContainerColor = Surface`），
> 放进自定义卡片会画出深色方块；`SegmentedListItem` 自己带容器，没有这个问题。

## Switch

- 轨道 **52×32dp**，描边 2dp
- 滑块：未选中 **16dp**、选中 **24dp**、按下 **28dp**（带图标时 24dp）
- state layer 40dp、触控目标 48dp（Compose 的 `Switch` 已处理）
- 语义色：选中 `primary`，未选 `surfaceContainerHighest` + `outline`
- ⚠️ **别用 `ListItem(checked = …)` 的默认颜色画开关**：那个重载内部把 `checked` 当成
  **selected**，开关一开整行会被涂成 `selectedContainerColor`（`secondaryContainer`），
  在卡片里看起来像一块莫名的高亮底（真机踩过）。要么把 `selected*` 系列颜色压成
  `Color.Transparent`/正文色，要么自己拼 `Row + Switch`。
- **必须配文字**：只放开关不配说明，等于让人猜

## 按钮 Button

| 类型 | 高度 | 圆角 | 用途 |
|---|---|---|---|
| `Button`（filled，Small=默认） | 40dp | resting `full`，**按下会变形**（S 8dp） | 页面主操作 |
| `FilledTonalButton` | 40dp | 同上 | 次要操作 |
| `OutlinedButton` | 40dp | 同上 | 备选操作 |
| `TextButton` | 40dp | 同上 | 对话框按钮 |

- 1.5.0 起按钮有 **XS / S(默认) / M / L / XL** 五档尺寸，按 `Shape morph` 表按下会收小圆角
  （XS/S→8、M→12、L/XL→16）。本项目只用默认档，够用。
- 危险操作用 `error` / `onError` 作容器与内容色，**不要**和主按钮抢位置。

## Chip【注意：assist 已不推荐】

| 类型 | 高度 | 圆角 | 状态 |
|---|---|---|---|
| `FilterChip` / `InputChip` | 32dp | **baseline 8dp / Expressive 12dp（不是全圆角）** | ✅ |
| `AssistChip` / `SuggestionChip` | 32dp | — | ⚠️ M3E 起 **no longer recommended**，官方建议换 XS button |

## 对话框 / Snackbar

- 对话框【官方】：圆角 `shapes.extraLarge` 28dp、**最小宽 280dp、最大 560dp**、四边 padding 24dp、
  按钮间距 8dp、标题→正文 16dp、正文→按钮 24dp、按钮右下 `TextButton`。
- Snackbar：`inverseSurface` 底 + `inverseOnSurface` 文字（4dp 圆角属【通行】，本次未从官方测量表核实）。

## 输入框 TextField

- 两种：`OutlinedTextField`（本项目用它，边界清楚）/ `TextField`（filled）
- 单行容器高 56dp 属【通行】值（官方测量表本次未拉到，不作规范引用）
- 标签在边框上（outlined）
- 错误用 `isError` + `supportingText` 说明原因，不要只变红

## 横幅 Banner

两种语义、两种底色，**不要混用**：

| 场景 | 底色 | 内容色 |
|---|---|---|
| 行内一句话提醒（`InfoBanner(warn = true)`） | `errorContainer` | `onErrorContainer` |
| **页级状态横幅**（整卡大块） | `surfaceContainerHighest`（中性） | `error` 图标 + 标题 |

页级不要铺满 `errorContainer`：整块红会压过页面其它信息。行内单行提醒则可以用 `errorContainer`
（项目 `Common.kt` 现在就是这么分的，与规范一致）。

## 图标

- 尺寸：列表/行卡片 **24dp**（官方 expressive list 用 20dp，本项目取 24 属自定义）；
  横幅内 20dp；强调 28–40dp；空态 96dp 圆盘
- 颜色 `onSurfaceVariant`（弱）/ `primary`（强调）/ `error`（告警）
- **图标来源**：Tabler Icons（Outline，MIT），路径数据落在 `app/…/ui/Icons.kt` 的 `XiaoiIcons`。
  24×24 视口纯描边（线宽 2、圆头圆角），颜色由 `Icon(tint = …)` 决定。
  不引 `material-icons-extended`，也不引运行时图标库依赖（本项目不开 R8，会让 APK 变大）。
- 包括底栏（home / info-circle）、返回（arrow-left）、行尾箭头（chevron-right）在内，**一律用 `XiaoiIcons`**，
  不再用 `Icons.Filled.*`；品牌图形「轩」`Xuan` 是唯一定制的双色矢量。
