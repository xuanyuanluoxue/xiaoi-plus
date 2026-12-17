# Material 3 Expressive

> 官方原文：<https://m3.material.io/blog/building-with-m3-expressive>（2026-12 核对）
> 组件稳定性基准：Compose Material3 **1.5.0** 发布说明。

## 它是什么

M3E **不是 M4**，而是 M3 的一次大版本增强。官方措辞是「**a set of new features, updated components,
and design tactics**」，官方给出的量级是 **14 个新增/更新组件**、vibrant 配色方案、
**emphasized 字体样式**、**springs 动效**、**10 档形状**。

**旧版 skill 的错话**：「同样的组件、同样的语义色」——语义色确实沿用，但组件与字体是实打实扩了。

## 官方 7 条 design tactics

旧版 skill 的「四条原则（Emphasis / Springy / Shapes / Adaptive）」是二手归纳，**不是官方说法**，
而且漏掉了颜色、containment、hero moment。官方原文是 7 条：

| # | Tactic | 要点 |
|---|---|---|
| 1 | **Use a variety of shapes** | 混用形状与圆角半径制造张力或统一感；有形状库 + 新圆角档位 |
| 2 | **Apply rich and nuanced colors** | 用 surface 色调建层级，用 primary/secondary/tertiary 拉开对比 |
| 3 | **Guide attention with typography** | 用 emphasized 样式：更重字重、更大字号、颜色、间距 |
| 4 | **Contain content for emphasis** | 把内容分成逻辑分组/容器，容器用最亮的 surface 映射 |
| 5 | **Add fluid and natural motion** | 形状变形、surface 效果、expressive motion springs |
| 6 | **Leverage component flexibility** | 按上下文自适应：折叠屏/大屏用 canonical layouts 重排 |
| 7 | **Combine tactics to create hero moments** | 一个产品只留 1–2 个 hero moment，多了反而淹没 |

**本项目实际只用其中 3 条**：形状（胶囊导航 + 分段行卡片）、字体（flexible 大标题 + titleMedium/bodyMedium 阶梯）、
内容分区（卡外标题 + 卡组）。其余不硬上——设置页的主角是信息本身。

## 列表：官方到底怎么规定的

这是最容易搞混、也最容易把「项目选型」误当成「Google 规范」的一条。

### 官方的两套列表样式

> "The **standard** and **segmented** styles are a visual choice, and don't affect a list's behavior."
> "An expressive list has a segmented style and round corners."
> — m3.material.io/components/lists/specs

所以官方讲的是**同一套 expressive list 里的两个 style**，不是「经典 M3 = 分割线、Expressive = 分段圆角」。
baseline list 也确实有「不加 divider、靠间距分组」的写法。

### 官方的 segmented 数值（本项目已采用）

| 项 | 官方 = 本项目 |
|---|---|
| 缝隙 | 2dp（`ListItemDefaults.SegmentedGap`） |
| 首/末行外侧圆角 | **16dp** |
| 中间行圆角 | **4dp** |
| 选中态 | **16dp** |
| 交互 | pressed/focused/dragged/selected 变形到 16dp，hovered 12dp |

本项目**只覆盖两项**：行底色用 `surfaceContainer`（官方 `surface` 会和页面糊成一片）、
行标题用 `titleMedium`（官方 `bodyLarge` 层级不够）。几何一个数都没改。

> 历史：曾经按 28/6dp 手搓过一版（对齐 HyperOS 观感），后来发现官方 1.5.0 有 stable 的
> `SegmentedListItem`，已经整批换掉。**别再手写圆角**——那版丢掉了按压/选中的形状变形。

### 用法

```kotlin
RowGroup {                                   // spacedBy(ListItemDefaults.SegmentedGap)
    items.forEachIndexed { i, item ->
        SegmentedListItem(
            onClick = { … },
            shapes = ListItemDefaults.segmentedShapes(index = i, count = items.size),
            content = { Text(item.title) },  // 标题槽位叫 content
            supportingContent = { Text(item.subtitle) },
        )
    }
}
```

## Compose 1.5.0 里可用的 Expressive 组件（**带稳定性**）

⚠️ 旧版 skill 的表没有稳定性列，照它去用 `MaterialShapes` 会**编译失败**。

| 组件 | 稳定性 | 备注 |
|---|---|---|
| `MaterialExpressiveTheme` | **stable**（1.5.0 已 graduate） | 本项目在用；`@OptIn` 已冗余，不报错 |
| `MotionScheme.expressive()` | **stable** | 本项目在用；`LocalMotionScheme` 已弃用，用 `MaterialTheme.motionScheme` |
| `ShortNavigationBar` / `ShortNavigationBarItem` | **stable** | 本项目在用；`@OptIn` 冗余 |
| `SegmentedListItem` + `ListItemDefaults.segmentedShapes()` / `SegmentedGap` | **stable**（1.5.0 新增） | 本项目在用：日志页直接用 `SegmentedListItem`；`Common.kt` 的 `RowGroup` 用 `SegmentedGap`，`SegmentedRow` 用 `segmentedShapes` 形状但自排 `Row`（官方组件在说明折行时图标不居中） |
| `ButtonGroup` / `SplitButton` | **stable** | 未用（本项目没有并列动作） |
| `FloatingToolbar` / `HorizontalFloatingToolbar` | **stable** | 未用（设置页不适合） |
| `ToggleButton` 家族 | **stable** | 未用 |
| `LoadingIndicator` / `ContainedLoadingIndicator` | **`@ExperimentalMaterial3ExpressiveApi`** | ⚠️ 1.5.0 明确 "Revert promotions to stable"，**必须 `@OptIn`**；本项目已在用且加了 |
| `MaterialShapes` + `toShape` / `toPath` | **`@ExperimentalMaterial3ExpressiveApi`** | ⚠️ 35 个预置形状（Cookie、Clover…），**必须 `@OptIn`**；本项目未用 |
| `AppBarWithSearch`、`Modifier.carouselParallaxScrollEffect`、static `BottomSheet` | experimental | 未用 |

**判断规则**：1.5.0 发布说明的 *Remaining experimental APIs* 名单之外的 Expressive 组件都是 stable。

**不要为了「看起来很 Expressive」硬塞组件。** 设置页的主角是信息本身；
`ButtonGroup` / `FloatingToolbar` 在没有对应交互需求时加上去只会更乱。

## 转场（一级 ↔ 二级）

Material 的空间转场靠**位移**表达层级，不靠缩放。一级（列表/概览）→ 二级（详情）用
**shared axis X**：新页从右侧滑入约 30% 并淡入，旧页向左退 15% 并淡出；返回时反向。

| 项 | 规则 | 为什么 |
|---|---|---|
| 转场类型 | shared axis X（`slideInHorizontally` + `fadeIn`） | M3 的 top-level → detail 就是同一根轴上的位移 |
| 缩放 | **不要**对整屏做 `scaleIn`/`scaleOut` | 整屏缩放会生成离屏层，GPU 成本高，且不是 M3 的空间隐喻 |
| 时长 | **fast spec**（`MotionScheme.fastSpatialSpec()` / `fastEffectsSpec()`，约 150–250ms） | `default`（Expressive 默认弹簧）实测一次转场 ≈0.7s，偏拖；M3 medium 档是 250–400ms |
| spec 取值位置 | 在组合期取一次，通过闭包传进 `transitionSpec` | `transitionSpec` 不是 `@Composable`，里面读不了 `MaterialTheme` |
| 预测性返回 | `PredictiveBackHandler` 驱动同一条轴（右移 + 淡出），进度只在 `graphicsLayer` 里读 | 手势方向和转场方向必须一致，否则松手会「跳一下」 |
| 手势取消 | 进度归零（不能停在中间） | 初值/复位写错会让页面静止时也「半退出」（发灰、右移、被裁）——踩过 |

## 用 Expressive 时的红线

- 动效可以弹，但**用户触发的转场别超过 600ms**（600–1000ms 只留给 ambient 动效）。
- 圆角可以大，但**同一页只用两套角色**：分组卡 12dp（`medium`，官方 card）、行 16/4dp（segmented）。
  别再混第三种量级。
- 颜色可以鲜，但**语义不能变**：error 永远是 error，别为了好看把告警涂成主色。
- 形状变形只用于加载/状态切换/按压反馈，**不要给静态内容加呼吸动画**。

## 与本项目参考稿（InstallerX 等系统应用）的关系

系统应用的观感来自三件事，而不是某个特效：

1. **分组**：卡外小标题 + 一组行容器（分段圆角、缝隙 2dp），板块之间靠留白隔开
2. **留白**：行内边距 16dp 横 / 10dp 竖（官方 `ContentPadding`）、卡片内边距 16dp、页面左右 20dp
3. **层级**：页标题 36sp、行标题 16sp、说明 14sp 次要色

Expressive 只是让这些在动效与圆角上更「软」一点。**先把这三件事做对，再谈动效。**
