---
name: Material Design 3 Expressive
description: Google Material 3 Expressive（M3E）规范速查与本项目落地清单，已对照 Google 官方文档与 Compose Material3 1.5.0 核对。写或改 app 模块 Compose 界面时使用：列表行用官方 SegmentedListItem（外侧 16dp / 相接 4dp / 缝隙 2dp）、配色角色、字号阶梯、形状 10 档、间距 scale、组件（顶栏/短导航栏/卡片/列表/开关/对话框）与 experimental API 清单、页面结构与提交前检查表。
---

# Material Design 3 Expressive（项目级）

本项目设置页按 **M3 Expressive** 实现。官方 expressive list 有 standard / segmented 两种 style：

> **本项目用 segmented：一行一个 `SegmentedListItem`，靠 2dp 缝隙 + 分段圆角分区，不用分割线。**
> 几何（外侧 16dp / 相接 4dp / 缝隙 2dp）直接用官方默认值，**不手写圆角**。

**标注纪律**：凡是官方没写、由项目选定的值都标【自定义】。目前只剩两处：
行底色用 `surfaceContainer`（官方 `surface`）、行标题用 `titleMedium`（官方 `bodyLarge`）。

## 什么时候加载

- 新增或修改 `app/src/main/java/plus/xiaoi/module/ui/**` 里的任何界面
- 用户说「UI 不规范」「不像 MD3 / 不像参考稿」
- 需要判断某个尺寸/字号/颜色/组件该用哪个 token

## 铁律

1. **只用官方组件**：界面上每个视觉单元必须是 Compose Material3 官方组件
   （白名单与禁止清单见 `docs/ui.md` §1/§2）。官方没有对应组件的呈现（横幅 / 空态 / 数字卡 /
   状态文字 / 键值行）只能由官方原语组合成 **pattern**，且不许新增第 6 个。
2. **只用语义 token**：`MaterialTheme.colorScheme.*` / `typography.*` / `shapes.*`。
   不写 hex、不写 `fontSize = 17.sp`、不写 `RoundedCornerShape(20.dp)`。
3. **列表行用官方 `SegmentedListItem`**：形状传 `ListItemDefaults.segmentedShapes(index, count)`，
   行间用 `Arrangement.spacedBy(ListItemDefaults.SegmentedGap)`。不手写圆角、不用分割线。
4. **行内排版是「标题在上、值在下」**，不是左标签右数值。
5. **间距取 M3 spacing scale**（`space100 = 8dp`，低端 2/4/6 可用）；页面左右 **20dp**【自定义取值】。
   没有「M3 下限 16dp」这条官方规定。
6. **最小触控 48×48dp**。
7. **一页一个主操作**；危险操作用 `error` 语义色，永不做成最显眼的按钮。
8. **实验性 API 必须 `@OptIn`**：`LoadingIndicator`、`ContainedLoadingIndicator`、`MaterialShapes`
   在 1.5.0 **仍是** `@ExperimentalMaterial3ExpressiveApi`；其余 Expressive 组件已 stable。
9. **图标全系统一用 Tabler Icons（Outline，MIT）**：统一从 `XiaoiIcons`（`app/…/ui/Icons.kt`）取，
   路径数据抄自 `@tabler/icons` 的 `icons/outline/<name>.svg`（24×24 纯描边，线宽 2、圆头圆角）。
   底栏、顶栏、返回箭头、行尾箭头也用 `XiaoiIcons`，不再用 `Icons.Filled.*`；
   **不引 `material-icons-extended`**，也不引运行时图标库依赖（本项目不开 R8，会让 APK 变大）。
10. **带开关的行，说明必须一行**：官方 `SegmentedListItem` 把 trailing 对齐到标题行，
    说明折行会把行撑到三行高、开关顶上去，与同组对不齐（真机实测差 20dp）。写不下就省略号，完整内容进二级页。
11. **动效只用官方组件给的**：下拉刷新 `PullToRefreshBox`（容器式加载圈，不自己画）；
    返回手势 `PredictiveBackHandler` + 「一级页常驻 / 二级页覆盖 Surface」双层结构，
    手势进度同时驱动二级页右移与一级页缩放归位——**预测性返回必须能看见上一级页面**。

## 一行的规格（官方 segmented list）

一行就是一个 `SegmentedListItem`：**首末行外侧 16dp、相接边 4dp、行间缝隙 2dp**。
几何全部由官方 token 决定，**不要手写圆角**。

```
┌──────────────────┐  ← 16dp（首行顶，CornerLarge）
│ 首行              │
└──────────────────┘  ← 4dp（CornerExtraSmall）
      ↕ 2dp（SegmentedGap）
┌──────────────────┐  ← 4dp
│ 中间行            │
└──────────────────┘  ← 4dp
      ↕ 2dp
┌──────────────────┐  ← 4dp
│ 末行              │
└──────────────────┘  ← 16dp
```

| 位置 | 上圆角 | 下圆角 |
|---|---|---|
| 首行 | 16dp | 4dp |
| 中间行 | 4dp | 4dp |
| 末行 | 4dp | 16dp |
| 只有一行 | 16dp | 16dp |
| 按压 / 选中 | 16dp | 16dp（组件自动变形） |

| 项 | 值 | 来源 |
|---|---|---|
| 行内边距 | 16dp 横 / 10dp 竖（`ListItemDefaults.ContentPadding`） | 官方 |
| 行间缝隙 | 2dp（`ListItemDefaults.SegmentedGap`） | 官方 |
| 行高 | 56 / 72 / 88dp（1/2/3 行） | 官方 |
| 图标 | 24dp，`onSurfaceVariant` | 官方 expressive 是 20dp，本项目取 24 |
| 标题 | `titleMedium`(16) + Medium | 官方是 `bodyLarge`，本项目用 titleMedium 强调 |
| 说明/值 | `bodyMedium`(14) + `onSurfaceVariant` | 官方 |
| 尾部 | `KeyboardArrowRight`（20dp）或 `Switch`；两者并存时 = 开关 + 箭头 | 官方 |
| 底色 | `surfaceContainer` | **本项目**（官方默认 `surface`，会和页面糊成一片，缝隙就看不出来了） |

带开关的行：**开关自己消费点击，其余整行点进二级页**
（`SegmentedListItem(onClick = …)` + `trailingContent = { Switch(…) }`，点开关不会冒泡成跳转）。

```kotlin
RowGroup {                        // = Column(spacedBy(ListItemDefaults.SegmentedGap))
    EntryCard(index = 0, count = 3, icon = Icons.Filled.List, title = …, subtitle = …, onClick = …)
    SwitchEntryCard(index = 1, count = 3, icon = …, title = …, subtitle = …,
        checked = …, onCheckedChange = …, onOpen = …)
    InfoCard(index = 2, count = 3, title = "MCP 端口", value = "8771")
}
```

> 调用方只传 `index` / `count`，圆角由 `ListItemDefaults.segmentedShapes(index, count)` 算。
> **不要**退回「手写 `RoundedCornerShape` + 按位置算圆角」的老写法——那条路已经废弃过一版，
> 代价是丢掉按压/选中的形状变形。

## 文件索引

| 文件 | 内容 |
|---|---|
| `references/foundations.md` | 配色角色、字号阶梯、形状阶梯、高程/色调、状态层、动效、间距 |
| `references/components.md` | 顶栏、短导航栏、卡片、**行卡片**、开关、按钮、对话框、Snackbar、输入框 |
| `references/patterns.md` | 页面骨架、行卡片列表、状态横幅、数字卡、空态、二级页表单、Do/Don't |
| `references/expressive.md` | M3E 的原则、可用组件、红线、与参考稿的关系 |
| `references/checklist.md` | 提交前逐项检查表 |

## 本项目既定结构

- 一级：**主页 / 增强 / 关于**，底栏 `ShortNavigationBar`（Expressive）
- 二级：从「增强」的行点进去（模型参数 / 记忆 / MCP），顶栏带返回箭头、**无底栏**；
  关于页底部的「支持」也是二级页（赞助渠道，靠 `Detail.needsConfig = false` 不读配置）
- 列表一律「卡外小标题 + 分段圆角的行卡片组（缝隙 2dp）」
- 详情页是表单，允许更密的卡片分组；但字段组标题字号要与行卡片对齐
