# 记录：日志、用量与统计（持久化方案）

> 状态：已实现（SDK 0.6.0 / 应用 1.0.9，2026-12-18）。R1–R4 均已落地：内核 `records.rs`、`RecordStore`/`RecordGlue`、`xiaoai_logs`/`xiaoai_usage`/`xiaoai_records`、用量可视化与日志页增强、导出含记录。
> 口径与方案来自 `docs/ROADMAP.md`、`PLAN.md` 与产品策划结论；纯逻辑落在 `rust/xiaoi-core/src/records.rs`，I/O 留在 Java。

## 1. 已拍板的决定

| 项 | 决定 |
|---|---|
| 内核落地时机 | 纯逻辑从 R1 起直接放 `rust/xiaoi-core`（编码/解析/脱敏/分桶/聚合/裁剪决策/导出），Java 只做 I/O 与 JNI 胶水 |
| 保留策略 | 日志 7 天 / ≤2MB；用量明细 90 天 / ≤2 万行；日汇总 366 天；上游快照 90 天 / 2000 行（均可经 `xiaoai_records` 调整） |
| 记录内容 | **不记录**对话/提示词/响应正文；只记 token 数、模型名、host、诊断日志 |
| `official` 桶 | 改名 `router`（路由层用量），旧键 `official` 保留为兼容别名；`officialDeltaEstimate` 独立标为估算 |

## 2. 存储位置与目录

`<小爱 filesDir>/xiaoi-plus/records/`（与 `config.json` 同目录；hook 与小爱同 uid 可写，App 只经 MCP 读）。

```
records/
├── meta.json                    # 保留策略、segment 表、落盘开关（原子写 tmp→fsync→rename）
├── logs/<role>-YYYY-MM-DD.jsonl # 运行日志，按进程角色 + 本地日期分片
├── usage/<role>-YYYY-MM.jsonl   # token 明细，按进程角色 + 本地月份分片
├── upstream-YYYY-MM.jsonl       # 上游账本快照
├── stats-YYYY-MM.jsonl          # MCP 工具调用记录
└── daily/YYYY-MM.jsonl          # 超期用量明细的派生日汇总（可重建）
```

- 多进程（`main` / `core` / `voice` 等）各写各的文件，读时合并按时间排序；不共享全局 seq。
- 日志在内存攒批，每 2 秒或 50 条 flush；用量逐条即时追加；追加加 `FileLock`；启动时截断文件末尾不完整行。
- `meta.json` 与回写文件用原子写（同 `ConfigStore` 做法）。

## 3. 数据格式

- 日志行：`{"v":1,"t":毫秒,"p":"main","seq":12,"lvl":"I","msg":"..."}`，`msg` 落盘前脱敏、截断到 1024 字符。
- 用量行：`{"v":1,"t":毫秒,"id":"t-role-seq","seg":1,"p":"main","source":"local|router|upstream","model":"...","prompt":0,"completion":0,"reasoning":0,"cached":0,"cost":0.0,"cur":"CNY"}`
- 上游快照：`{"v":1,"t":毫秒,"used":0.0,"remaining":0.0,"plan":"...","host":"..."}`
- 统计行：`{"v":1,"t":毫秒,"tool":"xiaoai_logs"}`
- 日汇总行：`{"v":1,"t":当日0点,"day":"YYYY-MM-DD","seg":1,"source":"local","model":"...","calls":3,"prompt":..,"completion":..,"reasoning":..,"cached":..,"cost":..,"cur":"CNY"}`
- Segment：`meta.json` 的 `segments:[{id,startAt,reason,host,model}]`。切换模型/端点不再清空旧账，而是关闭旧 segment、开新 segment。

## 4. 脱敏规则（内核 `redact`）

`sk-…`（长度 ≥ 8）、`Bearer …`、`api_key/apikey/api-key/access_token/refresh_token/token/secret/password = 或 : 值` 一律替换为 `***`；URL 只保留 `scheme://host[:port]`，路径与 query 替换为 `/***`。已脱敏占位 `已设置(N 字符)` 保留原样（它不是密钥）。导出与落盘都经过同一函数。

## 5. MCP 接口（只增不改）

- `xiaoai_logs`：新增 `scope(live|saved|all)`、`level`、`q`、`days`、`before`；返回新增 `persisted`、`hasMore`、`nextBefore`、`redacted`。不传新参数行为不变。
- `xiaoai_usage`：新增 `range(session|today|7d|30d|all)`、`from`、`to`、`groupBy(source|model|day|week|month|sourceModel)`、`bucket(day|week|month)`、`seg(current|all|数字)`、`cursor`；返回在旧字段（`local`/`router`/`official`/`upstream`/`officialDeltaEstimate`/`entries`/`note`）之上新增 `range`、`segments`、`persisted`、`schema`、`retention`、`calls`/`prompt`/`completion`/`reasoning`/`cached`/`cost`（选定范围与 segment 的聚合）、`bySource`、`breakdown`、`series`、`detail`（倒序分页，含 `entries`/`hasMore`/`nextCursor`）、`nextCursor`；`official` 为同值兼容别名 `router`。
- 新工具 `xiaoai_records`（仅完整档）：`op=status`（只读，不确认）/ `clearLogs` / `clearUsage` / `setRetention` / `setEnabled`（写操作，经 `WriteGate` 两步确认，60 秒有效、绑定参数指纹）。

## 6. 可视化（Material 3 Expressive / Tabler Icons）

- 时间范围：`SingleChoiceSegmentedButtonRow` + `SegmentedButton`。
- token 趋势柱图：官方原语组合（`SectionCard` + 等宽 `Box` 高度比例），语义色 `primary` / `tertiary` / `outlineVariant` / `surfaceContainerHighest`。
- 模型占比：水平条（标签 + 比例条 + 百分比）。
- 费用趋势：柱图，上游账本标注 `≈`。
- 图标只用 `XiaoiIcons` 的 Tabler Icons Outline 路径（现已全系切换），日志页用到 `Search`、`FilterList`、`Delete`、`CalendarMonth`。

## 7. 轮次

- R1：RecordStore + 日志持久化 + `xiaoai_logs` 扩展 + 内核 records 基础函数。
- R2：用量/统计持久化 + segment + `xiaoai_usage` 扩展 + `xiaoai_records`。
- R3：用量可视化、日志页增强、记录设置。
- R4：导出包含记录、文档同步与发布验收。
