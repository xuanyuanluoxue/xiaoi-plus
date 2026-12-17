# 提交前检查表

按顺序过一遍，任何一条「否」都不要提交。

## 颜色与主题

- [ ] 没有任何 `Color(0x…)` 硬编码（主题种子色除外）
- [ ] 文字用 `onSurface` / `onSurfaceVariant`，没用纯黑纯白
- [ ] 容器用 `surfaceContainer*` 分层，越靠前越高
- [ ] 列表行之间用 2dp 缝隙，不用分割线；只有卡内长列表（如日志逐条）才用 `outlineVariant` 分隔
- [ ] 深色/浅色、动态取色下都能看清（真机切一次系统深色模式）

## 排版

- [ ] 只用 `MaterialTheme.typography.*`，没有 `fontSize` / `lineHeight` 手写值
- [ ] 一级页用 `MediumFlexibleTopAppBar`（滚动折叠），**没有**把 `displaySmall` 塞进 64dp 单行顶栏
- [ ] 卡片内标题（`titleMedium`）与说明（`bodyMedium`）差一档，且说明用次要色
- [ ] 卡外分组标题用 `titleSmall` + `onSurfaceVariant`

## 形状与间距

- [ ] 分组卡用 `shapes.medium`（12dp）+ `surfaceContainerHighest` + 16dp 内边距；行用 `SegmentedListItem`
- [ ] 页面左右 20dp；卡片内 16dp；卡片之间 8dp；间距落在 M3 spacing scale 上
- [ ] 同一卡组内 2dp 缝隙（`SegmentedGap`），页内模块间距 8dp（`SectionLabel` 自带 12dp 上边距）
- [ ] 页面底部留白，最后一张卡不贴底栏
- [ ] 行卡片**没有手写圆角**：用的是 `segmentedShapes(index, count)`

## 组件

- [ ] 顶栏：一级页 flexible（大标题可折叠），二级页单行 + 返回箭头且**无底栏**
- [ ] 底栏：3–5 项，`ShortNavigationBar`，选中项有胶囊
- [ ] 行：24dp 图标 + `titleMedium` + `bodyMedium` 说明 + 尾部箭头/开关
- [ ] 带开关的行：开关左侧整行可点，且尾部有箭头提示可以进二级页
- [ ] `ListItem` 若用在卡片里，容器色已改透明
- [ ] 行是 `SegmentedListItem`（首末 16 / 相接 4 / 缝隙 2dp），不是「一张卡 + 分割线」
- [ ] 行标题 `titleMedium`(16) + Medium，说明 `bodyMedium`(14) 次要色
- [ ] 按钮高度 40dp；危险操作 `error` 色且不是主按钮
- [ ] 开关都配了说明文字
- [ ] 用到 `LoadingIndicator` / `ContainedLoadingIndicator` / `MaterialShapes` 的地方都有
      `@OptIn(ExperimentalMaterial3ExpressiveApi::class)`（其余 Expressive 组件 1.5.0 已 stable）
- [ ] 芯片只用于卡片内的紧凑动作（M3E 不再推荐 assist/suggestion chip，新页面优先 XS button）；`FilterChip` 圆角 8–12dp，不是全圆角

## 状态与可读性

- [ ] 空数据有明确说明（不说「空白」而说「为什么空、怎么才会出现」）
- [ ] 异常有原因 + 下一步动作
- [ ] 不显示假数据（读不到就显示「读取失败」）
- [ ] 长文本会换行，不溢出屏幕（真机看一遍）
- [ ] 中文、英文、数字混排不挤（title 里带英文尤其要试）

## 交互

- [ ] 所有可点区域 ≥ 48dp
- [ ] 二级页系统返回键能回一级
- [ ] 滚动时顶栏换 `scrolledContainerColor`
- [ ] 危险操作有确认（对话框或二次确认）
- [ ] 结果有反馈（Snackbar），不是静默成功

## 真机

- [ ] `./gradlew :app:assembleDebug` 通过
- [ ] 装上后逐页截图，与参考稿并排看一遍
- [ ] 切换深色/浅色各看一遍
