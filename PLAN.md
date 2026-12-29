# PLAN — 交接

> 更新 2026-12-18 · 分支 `feat/sdk-xiaoi` · 当前发布 **APK 1.0.9-20261218（versionCode 18）+ SDK 0.6.0**
> 记录方案见 [docs/records.md](docs/records.md)，超级岛专题见 [docs/super-island.md](docs/super-island.md)。

## 0. 本轮（1.0.9-20261218：记录持久化 + 界面统一）

| 项 | 状态 |
|---|---|
| R1–R4 记录持久化：`rust/xiaoi-core/src/records.rs`、`RecordStore`、`RecordGlue`，`records/` 目录落盘 | ✅ 单测 RecordStoreTest 52 通过 |
| MCP 第 11 个工具 `xiaoai_records`（`status` / `clearLogs` / `clearUsage` / `setRetention` / `setEnabled`） | ✅ 6 只读 + 5 完整；写操作两步确认 |
| `xiaoai_logs` / `xiaoai_usage` 扩展（范围、过滤、分页、聚合、segment、`official`→`router` 别名） | ✅ ContractTest / UsageTest 通过 |
| 用量页可视化 / 日志页增强 / 导出含记录 | ✅ 开发包真机截图复核（本地 `tmp/verify-round-ui*`） |
| 设置二级页并入配置页；配置页底部「检查 Root」入口行；重启小爱留顶栏 | ✅ 开发包真机复核 |
| 关于页精简（版本三行 + 小爱版本适配紧凑卡片）；主页去跳转；底栏 fade-through | ✅ 开发包真机复核 |
| 超级岛反馈统一（`showHint`，3 秒自动收起，失败回落 Snackbar）+ 宿主图标 + A/B 区 + 轻通知 | ✅ 开发包真机截图复核 |
| 界面规范：Tabler Outline 图标 26 个、行标题/危险按钮统一、提示短句化 | ✅ md3e 验收复核通过 |
| 文档：新增 `docs/records.md`，同步 bridge / super-island / ui / architecture / ROADMAP / README / AGENTS / 本文件 | ✅ |
| `bash tests/run.sh` | ✅ 544 通过 / 0 失败 + 示例 OK |
| `cargo test --workspace` | ✅ 55 通过（core 50 + jni 5） |
| 发布构建 | ✅ `:app:assembleRelease` BUILD SUCCESSFUL（含 `lintVitalRelease`）；APK 10,678,701 字节，SHA-256 `B3EC2FF13430ECED908C67BF265AB2DEFAC2CA27DE47BF27A181DEBABEB9C267` |
| 版本号 | 发布 `versionName=1.0.9-20261218` / `versionCode=18` | ✅ |
| Release | tag `v1.0.9-20261218` + GitHub Release（APK + `.sha256`），说明见 `docs/release-1.0.9.md` | ✅ 随本次提交打 tag 并推送 |

## 1. 上一轮（1.0.8-20261215：超级岛进内核 + 增强页两个入口）

| 项 | 状态 |
|---|---|
| 增强页新增「模型测试」「超级岛测试」两个二级页 | ✅ 真机截图复核 |
| MCP 第 10 个工具 `xiaoai_island`（probe / show / clear） | ✅ `tools/list` 返 10 个，末尾是它 |
| 按小米官方文档修正 `miui.focus.param`（`param_v2` + 必传 `business`） | ✅ 屏幕上真的出现岛（收起态胶囊 + 展开态卡片） |
| 参数结构 / 预填样例 / 官方说明编进内核 `rust/xiaoi-core/src/island.rs` | ✅ `cargo test` 46 通过 |
| JNI 四个符号 + `XiaoiCore.safeIsland*` 安全包装 | ✅ 真机 `coreReady=true`，`sampleParam` 可解析 |
| MCP 工具描述内嵌官方 JSON 说明（由 `Bridge` 注入，保持 bridge 纯 JVM） | ✅ 描述 1875 字 |
| 测试页预填 JSON + 「用这段 JSON 触发」 | ✅ 点一下即上岛 |
| `bash tests/run.sh` | ✅ 478 通过 / 0 失败 |
| debug 包 + `adb install -r -d` 强制安装 | ✅ `flags=[ DEBUGGABLE … ]` |
| 版本号 | 发布 `versionName=1.0.8-20261215` / `versionCode=17`（开发期曾沿用 1.0.5-20261214 / 16） | ✅ |
| 图标 | 应用图标换成「轩」字形（自适应 + 单色）；主页横幅左侧改用 `XiaoiIcons.Xuan` | ✅ 真机截图在 `artifacts/icon/` |
| 发布 | `:app:assembleRelease` → `artifacts/xiaoi-plus-1.0.8-20261215.apk`（10,219,709 字节）+ `.sha256`；真机复核 `versionCode=17` / `1.0.8-20261215` | ✅ |
| Release | tag `v1.0.8-20261215` + GitHub Release（APK + `.sha256`），说明见 `docs/release-1.0.8.md` | ✅ |

## 2. 上一轮（1.0.6 / 1.0.7-20261214）

| 项 | 状态 |
|---|---|
| 关于页「支持」二级页（爱发电 + 微信收款码） | ✅ 真机截图在 `artifacts/ui/review/2026-12-14/` |
| 1.0.6 的 GitHub 赞助行是死链（账号未开通），1.0.7 删除 | ✅ |
| 版本号：`versionName=1.0.7-20261214` / `versionCode=14` | ✅ |
| `:app:assembleRelease` | ✅ BUILD SUCCESSFUL |
| `bash tests/run.sh` | ✅ 475 通过 / 0 失败 + 示例 OK（`cargo test` 本版未重跑：`rust/` 没动） |
| APK 落地 `artifacts/xiaoi-plus-1.0.7-20261214.apk` + `.sha256` | ✅ 10,163,089 字节 |
| tag `v1.0.6-20261214` / `v1.0.7-20261214` + GitHub Release | ✅ 已推远端 `xuanyuanluoxue/xiaoi-plus` |

### 2.1 上一轮（1.0.5-20261214）

| 项 | 状态 |
|---|---|
| 版本号：`versionName=1.0.5-20261214` / `versionCode=12` | ✅ |
| 文档重写：`README.md`、`AGENTS.md`、`docs/` 全部 21 篇 | ✅ |
| tag `v1.0.5-20261214` + GitHub Release | ✅ 已推远端 |

## 3. 上一轮（1.0.5 之后）的能力改动

| 项 | 状态 |
|---|---|
| `UsageHook` 重写（按参数形状找入口、同对象去重） | ✅ 真机通过，`local` 桶有数 |
| `xiaoai_test_model`（完整档第 3 个工具） | ✅ 真机 `tools/list` 返 9 个 |
| `xiaoai_switch_model` 预览 / 审计脱敏 API Key | ✅ 单测通过 |
| 主页三板块 / 关于页四行 / 图标语义 / 开关行对齐 | ✅ |
| 预测性返回按 Google「全屏表面」规范重做 | ✅ 连拍验证 |
| 主页下拉刷新（`PullToRefreshBox` + `ContainedLoadingIndicator`） | ✅ 真机验证 |
| 全仓术语「能力桥/桥」→ MCP | ✅ |

## 4. 遗留（下一版必须处理）

### P0-1 开关「开」方向不热生效

| 动作 | 结果 |
|---|---|
| MCP 写 `enabled=false`（`hotReloaded=true`） | 下一条消息官方作答，无 `生效` 日志 ✅ |
| MCP 写 `enabled=true` | 连续三条消息都没有 `生效` 日志，也没有新 usage 记录 ❌ |
| 强制停止 + 重开小爱 | 第一条消息就 `生效 BASE_URL = …` ✅ |

判定方向：`enabled=false` 时**不该**有 `生效` 日志这一点成立，说明 getter 确实被调过，
更可能是「客户端缓存了配置」，而不是走了别的路径。下一步：找客户端缓存的创建点。

### P0-2 `official` 桶语义（已处理）

1.0.9 已把 `official` 改名为 `router`（保留同值兼容别名），记录的是路由 / 快速层用量；
`officialDeltaEstimate` 独立标为估算。桶内是否再拆分留给后续。

### P1

- 头像缓存文件名：`AvatarCache.safeName` 让中文名退化成 `____`，改成哈希前缀
- 用量落盘：1.0.9 已完成（`docs/records.md`）

### P2

- KernelSU 上 `Root 权限` 显示未授权 → 「重启超级小爱」不可用
- 老版本（8.2.65 / 70 / 81）是否同构支持用量采集
- 令牌两个动作 `AssistChip` → 官方 XS `Button`；`OutlinedTextField` → `OutlinedSecureTextField`

## 5. 验证速查

```powershell
$env:JAVA_HOME='C:\Program Files\Eclipse Adoptium\jdk-21.0.10.7-hotspot'
.\gradlew.bat :app:assembleRelease
adb -s <dev> install -r app/build/outputs/apk/release/app-release.apk
# 等 5–6 秒再重启，避免 Vector 拿着旧 APK 路径
adb -s <dev> shell "su -c 'am force-stop com.miui.voiceassist'"
adb -s <dev> shell "am start -n com.miui.voiceassist/com.xiaomi.voiceassistant.TabHostMainActivity"
adb -s <dev> logcat -d -s "xiaoi+:*"
```

- MCP：`adb forward tcp:18771 tcp:8771`，`POST http://127.0.0.1:18771/mcp?profile=full`，
  `Authorization: Bearer <token>`（令牌在设备 `/data/data/com.miui.voiceassist/files/xiaoi-plus/config.json`
  的 `bridge.token`，同时以 App prefs 为准）
- 单测：`bash -lc "cd /mnt/c/code/Android/xiaoi-plus && bash tests/run.sh"`
- **输入中文必须用 ADB 键盘**，用完切回微信输入法：
  `settings put secure default_input_method com.android.adbkeyboard/.AdbIME` →
  `am broadcast -a ADB_INPUT_TEXT --es msg '…'` →
  `settings put secure default_input_method com.tencent.wetype/.plugin.hld.WxHldService`
- 聊天页坐标（1280×2772）：输入框 (563,2574)、发送 (1127,2575)、新话题 (1013,242)
- **用户正在用手机时不要动**（先看 `adb shell dumpsys power`）

## 6. 凭据（不写具体位置）

本仓库是**公开仓库**，所以这里只写规则，不写任何凭据的存放位置与内容：

- 中转 Key、验证用端点密钥、MCP 令牌、keystore 口令一律不进仓库；
  本地放在 `.secrets/`（已 gitignore）与密码库里，设备侧在 `config.json`（与 App prefs 同步）。
- 文档、提交信息、日志里只允许出现「已设置 / 长度 / host」这类派生信息，不出现密钥本体。
- 验证用端点的 host 是 `api.minimaxi.com`，模型 id 只认 `DeepSeek-Flash`（写错会 400）。
