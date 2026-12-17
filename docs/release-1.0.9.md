# 1.0.9-20261218（当前发布）

> **当前发布**：APK `versionName=1.0.9-20261218` / `versionCode=18` · SDK 0.6.0 · 内核 0.2.0
> 与 1.0.5 – 1.0.8 同一把签名钥匙，可直接 `install -r` 覆盖；0.16.x（`CN=XiaoAi Plus`）仍需先卸载。
> 产物 `artifacts/2026-12-18/releases/xiaoi-plus-1.0.9-20261218.apk`（10,678,701 字节），SHA-256
> `B3EC2FF13430ECED908C67BF265AB2DEFAC2CA27DE47BF27A181DEBABEB9C267`。

1.0.9 的主线是「记录落盘 + 界面统一」：R1–R4 记录持久化与用量/日志页增强、设置二级页并入配置页、全应用反馈统一走超级岛、Root 检查入口行、MCP 页与关于页重排，以及全仓提示短句化。协议版本与配置格式与 1.0.8 兼容，覆盖安装即可。

## 一、记录持久化（R1–R4）

- **存储**：新增 `<小爱 filesDir>/xiaoi-plus/records/`，日志（`logs/`）、用量明细（`usage/`）、上游账本快照（`upstream-*.jsonl`）、工具调用记录（`stats-*.jsonl`）与超期用量日汇总（`daily/`）分文件落盘；`meta.json` 记录保留策略、segment 表与落盘开关。多进程各写各的文件、读时按时间合并；日志内存攒批（2 秒 / 50 条）flush，用量即时追加并加 `FileLock`，启动时截断末尾不完整行，元数据原子写。
- **内核**：新增 `rust/xiaoi-core/src/records.rs`，编码/解析/脱敏/`redact`/过滤/`usage_aggregate`/保留裁剪/导出等纯逻辑放内核，Java 只留 I/O 与 JNI 胶水（`sdk-xiaoi/RecordStore`、`hook/RecordGlue`）。
- **不记正文**：只记 token 数、模型名、host、诊断日志，不记录对话 / 提示词 / 响应正文；落盘与导出统一脱敏（`sk-…`、Bearer、常见 token/password 键、URL 路径与 query）。
- **保留策略**：日志 7 天 / ≤ 2MB；用量明细 90 天 / ≤ 2 万行；日汇总 366 天；上游快照 90 天 / 2000 行（均可经 `xiaoai_records` 调整）。
- **新工具 `xiaoai_records`**（仅完整档，第 11 个工具）：`op=status` 只读查看状态；`clearLogs` / `clearUsage` / `setRetention` / `setEnabled` 为写操作，走 `WriteGate` 两步确认（60 秒有效、绑定参数指纹）。
- **旧工具扩展（只增不改）**：
  - `xiaoai_logs` 新增 `scope(live|saved|all)`、`level`、`q`、`days`、`before`，返回新增 `persisted` / `redacted` / `hasMore` / `nextBefore`；不传新参数且带 `since>0` 时行为与旧版一致。
  - `xiaoai_usage` 新增 `range`、`from`、`to`、`groupBy`、`bucket`、`seg`、`cursor`，返回新增聚合、`bySource` / `breakdown` / `series` / `detail`（倒序分页）、`segments` / `retention` / `persisted` / `schema` 等字段。
  - `official` 桶改名 `router`（路由层用量），旧键 `official` 保留为同值兼容别名；`officialDeltaEstimate` 独立标为估算。
- **Segment**：切换模型 / 端点不再清空旧账，而是关闭旧 segment、开启新 segment。

## 二、可视化与导出

- **用量页**：时间范围切换（`SingleChoiceSegmentedButtonRow`）、总览 token 构成、按天 token 趋势柱图、模型占比水平条、按来源、费用趋势、明细分页、记录设置与保留策略。
- **日志页**：范围 / 级别 / 关键字 / 天数过滤、游标向前翻页、清空落盘、自动刷新；数据来自内存环 + 落盘记录合并。
- **导出**：数据导出包含记录（经同一脱敏函数）。

## 三、界面统一（Material 3 Expressive）

- **设置页并入配置页**：删除独立的 `SettingsScreen`。配置页底部只保留一行「检查 Root」入口行（`ShieldCheck` 图标，摘要动态显示结果）；点击整行先置忙碌，再检查并写回摘要（失败原因短句映射），结果走统一超级岛反馈。重启超级小爱留在右上角顶栏。
- **关于页**：删除项目 / 作者许可 / MCP 协议行；版本卡片精简为 APK 版本 / SDK 版本 / MCP 端口三行，小爱版本适配压成置底紧凑卡片（一行状态 + 一行等宽版本号）。
- **主页**：去掉「去配置页」跳转（底栏就是入口）；刷新成功提示缩短为「已刷新」；开关文案按实测口径。
- **导航**：底栏三项点击切换改为 M3 fade-through 常驻页，消除切换卡顿；二级页与一级页保持顶栏返回。
- **四个二级页重排**：大模型配置（基础 → 高级 → 连通性测试 → 提示词 → 保存 → 危险操作）、MCP（开关与端口 → 令牌 → 连接状态折叠 → 接入包 → 超级岛折叠板块）、用量（范围 → 图表 → 明细 → 记录设置）、日志（过滤 → 列表 → 分页与清空）。
- **超级岛并入 MCP 页**：不再单独占二级页，作为默认收起的「超级岛」折叠板块，展开后显示设备能力 / 投递测试 / 结果 / 高级 JSON / 官方说明。
- **组件规范**：图标全系切到 Tabler Icons Outline（26 个，`XiaoiIcons`）；行标题统一 `titleMedium + FontWeight.Medium`；危险操作改用 `OutlinedButton` + `error` 色；`SegmentedRow` 保留自排 Row（日志页仍用官方 `SegmentedListItem`），偏离记入 `.opencode/skills/md3e/`。
- **提示短句化**：`MainActivity.showHint` 与各页面提示统一缩短（如「已刷新」「已重启小爱」「先开启 MCP」等），适配超级岛单行标题。

## 四、超级岛反馈与布局

- **应用内反馈统一走超级岛**：固定 `id=xiaoi-plus`，标题即消息本身（`✅ ` 前缀，按 22 字上限截断加 `…`，无正文行），3 秒后 `op=clear` 自动收起；投递失败时先尽力清旧岛再回落 Snackbar。新提示取消旧收起任务，避免误清。
- **图标**：`IslandNotifier.iconBitmap()` 从宿主小爱应用图标取图并转成 96×96 位图，作为通知 `smallIcon` 与 `miui.focus.pics`；取图失败才回落自绘蓝圆。
- **默认轻通知**：`rust/xiaoi-core/src/island.rs` 固定输出 `enableFloat=false`、`islandFirstFloat=false`，首次与更新都不自动展开大岛。
- **A/B 区布局**：大岛 A 区（摄像头左）只放 `imageTextInfoLeft.picInfo` 图标，B 区（摄像头右）放 `textInfo{title,content}`，提示文字不再挤在左侧。
- 官方说明 `spec` 更新为 1718 字；`sample()` 不变。

## 五、文档

- 新增 [records.md](records.md)（记录存储、格式、脱敏、MCP 接口、可视化、R1–R4 轮次）。
- 同步 [bridge.md](bridge.md)（11 个工具、`xiaoai_logs` / `xiaoai_usage` / `xiaoai_records` 参数与返回、宿主图标、轻通知字段、A/B 区）、
  [super-island.md](super-island.md)（轻通知、A/B 区、宿主图标、`showHint` 反馈通道）、
  [ui.md](ui.md)（三页结构与二级页、Root 行、MCP 页超级岛板块、已知待收口）、
  [architecture.md](architecture.md)、[ROADMAP.md](ROADMAP.md)、[PLAN.md](../PLAN.md)、[README.md](../README.md)、[AGENTS.md](../AGENTS.md)。
- `.opencode/skills/md3e/` 校准：827 处行间距检查改 8dp、组件白名单补 `SegmentedRow` 偏离说明、Expressive 文档按实际实现描述。

## 六、验证

- **构建**：`:app:assembleRelease` BUILD SUCCESSFUL（含 `lintVitalRelease`）；
  `aapt2 dump badging` 确认 `versionCode='18'` / `versionName='1.0.9-20261218'` / `minSdk 26` / `targetSdk 34`。
- **签名**：V2 合法，`CN=Xiaoi Plus, OU=Personal, O=Xiaoi Plus, L=Guangzhou, ST=Guangdong, C=CN`，
  证书 SHA-256 `7c9343cd1907522c9c48af580477f7bc781b192c4d6e7eee13434d36bb6d1713`（与 1.0.5–1.0.8 同一把）。
- **APK**：10,678,701 字节（1.0.8 为 10,219,709，+458,992），SHA-256
  `B3EC2FF13430ECED908C67BF265AB2DEFAC2CA27DE47BF27A181DEBABEB9C267`。
- **单测**：`bash tests/run.sh` **544 通过 / 0 失败** + `examples/sdk-demo` OK
  （Contract 51 / ConfigPort 41 / Bridge 163 / ConfigStore 57 / RecordStore 52 / MemoryDoc 32 / Usage 59 / SdkClient 89）。
- **Rust**：`cargo test --workspace` **55 通过**（core 50 + jni 5）。
- **真机**：界面与交互改动采用同一份代码的 **debug 包** 装到 M332BF（Android 17 / 小爱 8.2.90.11316）复核，截图保存在本地 `tmp/verify-round-ui*`（不入库）。
  **发布包没有在真机上覆盖安装复测**（设备上此前装的是 debug 包，签名不同不能直接覆盖）。

## 七、已知

- 发布包未真机覆盖安装；从 1.0.8 及更早正式版升级可直接覆盖，从开发包（debug 签名）切换需先卸载。
- 超级岛没有「是否真的显示」的系统回执，`visible` 恒为 `unknown`；岛上按钮（`miui.focus.actions`）未做。
- 前几版遗留：开关「开」方向热生效未通（需重启小爱）、`router`（旧 `official`）桶仍记到路由层用量、头像缓存对中文名退化成 `____.png`、老版本小爱（8.2.65 / 70 / 81）用量采集未验证。列表见 [ROADMAP.md](ROADMAP.md)。
