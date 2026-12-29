# 1.0.10-20261226（当前发布）

> **当前发布**：APK `versionName=1.0.10-20261226` / `versionCode=19` · SDK 0.7.0 · 内核 0.2.0
> 与 1.0.0 – 1.0.9 同一把签名钥匙（证书 SHA-256 `7c9343cd…d1713`），可直接 `install -r` 覆盖。
> 产物 `artifacts/2026-12-26/releases/xiaoi-plus-1.0.10-20261226.apk`（10,681,533 字节），SHA-256
> `8F563ED5E847E6D2A303BC10A59EFF77FFA93F69102B00F572BB8ABFC053743B`（含 App 回前台刷新修复后重建）。

本版三件事：**仓库迁回 `xiaoi-plus`**、**适配小爱 8.4.30.1022 + 运行时类名指纹版本检测**，以及 **App 回前台自动刷新状态**（修复小爱侧已装好仍显示「模型重定向未安装」的旧快照问题）。

## 一、仓库迁移（xiaoi-sdk → xiaoi-plus）

- 开发仓库统一为 `C:/code/Android/xiaoi-plus`：1.0.0–1.0.9 的完整提交历史与标签已并入，
  旧 0.16.x 实现完整保留在本地分支 `legacy/0.16.5-8.4.30`。
- 签名密钥库与口令（`.secrets/`，不入库）、`local.properties`、`artifacts/` 发布产物已迁入；
  本仓库独立执行 `:app:assembleRelease` 产出与手机已装 1.0.9 同签名的 APK，`xiaoi-sdk` 可直接删除。
- 旧的 `xiaoi-sdk` 仓库目录不再作为开发入口；文档与构建脚本里的仓库路径已改为 `xiaoi-plus`。

## 二、小爱 8.4.30.1022 适配

版本表新增 `8.4.30.1022` Profile（`rust/xiaoi-core/src/version.rs`），并扩展了「每个版本可声明多个模型配置目标」的能力：

- **模型配置（8.4.x 两处都挂）**：
  - 未混淆的 `com.aios.osbot.llm.router.ModelConfig`：`getBaseUrl` / `getApiKey` / `getModelName` / `getModelProviderId`
  - 解析后的 `n9.a`：`d()`=baseUrl、`c()`=apiKey、`i()`=model、`j()`=providerId、`o()`=systemPrompt
  - 每个目标内部三个 getter 仍然原子安装（失败整组回滚），两个目标互不拖累；至少一个目标完整生效才算 3/3。
- **视觉开关**：`n9.f#d()`（旧版 `sm.f#getSupportsVision`）。
- **请求头标识**：`ModelConfig#getModelProviderId` 与 `n9.a#j()`。
- **系统提示词**：`n9.a#o()`、`AgentDefinition#getSystemPrompt()` 与 `AgentDefinition.systemPrompt` 字段。
- **请求构造 / 客户端（8.4.30 静态核对）**：`l9.g#x`（OpenAI）/ `l9.h#B`（Responses）/ `l9.b#s`（Anthropic）；
  客户端 `l9.g` / `l9.h` / `l9.b` / `p9.i` 的 `a(List, List, n9.a, Continuation)`。
- **用量采集**：哈希映射的请求槽位指向 `l9.g`，按既有的「JsonObject + Continuation」形状挂只读入口，失败自动降级。

## 三、版本检测（不锁固定版本）

- **运行时检测顺序**：已安装版本精确匹配 → 前三段宽松匹配（如 `8.4.30.x`）→ **类名指纹**（宿主 ClassLoader 里能否加载该 Profile 的任一配置目标类）。
  版本号读不到、或版本号相似但配置类不存在时，都改用类名指纹重新判定，不再只看版本号字符串。
- **界面 / 保存门禁**：`XiaoiCore.safeMatches()` 接受精确命中或前三段命中；完全未知的版本默认拒绝保存与安装。
- **强行生效**：高级选项「未适配版本手动安装」保持原语义——未知版本下仍用最新一条 Profile 兜底尝试；
  每个目标类/方法缺失只跳过该项并记日志，不会崩宿主。
- **SDK 0.7.0 新增 JNI**：`nativeConfigTargetCount` / `nativeConfigTargetClass` / `nativeConfigTargetMethod(kind: 0=baseUrl,1=apiKey,2=model,3=providerId)` / `nativeVisionMethod`。

## 四、验证

- **构建**：`:app:assembleRelease` BUILD SUCCESSFUL（JDK 21 + Rust stable + NDK 27.2）。
- **APK**：`aapt2 dump badging` 确认 `versionCode='19'` / `versionName='1.0.10-20261226'` / `minSdk 26` / `targetSdk 34`。
- **签名**：V2 合法，DN `CN=Xiaoi Plus, OU=Personal, O=Xiaoi Plus, L=Guangzhou, ST=Guangdong, C=CN`，
  SHA-256 `7c9343cd1907522c9c48af580477f7bc781b192c4d6e7eee13434d36bb6d1713`（与手机已装 1.0.9 一致，可覆盖安装）。
- **单测**：`bash tests/run.sh` **544 通过 / 0 失败** + `examples/sdk-demo` OK；`cargo test` **57 通过**（core 52 + jni 5）。
- **真机（M332BF / Android 17 / 超级小爱 8.4.30.1022，versionCode 508004030）**：
  - 覆盖安装 `adb install -r` 成功（与 1.0.9 同签名），`dumpsys package` 显示 versionCode 19 / versionName 1.0.10-20261226。
  - 重启小爱后，logcat 与持久化日志（`records/logs/main-2026-12-26.jsonl`）均可见：
    - 版本判定：`版本号读不到或映射类不匹配（），按类名指纹判定映射表：8.4.30.1022`；`已适配=…,8.4.30.1022`
    - 配置目标：`配置目标已挂钩 com.aios.osbot.llm.router.ModelConfig（getBaseUrl/getApiKey/getModelName）`、`配置目标已挂钩 n9.a（d/c/i）`
    - `hook 已生效 3/3（配置类 com.aios.osbot.llm.router.ModelConfig,n9.a，内核 0.2.0）+ 视觉=on 标识=on 提示词=off`（提示词未配置）
    - `生效 MODEL = DeepSeek-Flash`
    - `MCP 已监听 127.0.0.1:8771`；`/health` → `ok port=8771 auth=token tools=6 profile=readonly agent=down hooks=on prefs=rw version=0.7.0`
  - 关于页显示：`当前 8.4.30.1022 已适配 · 共 5 个`；主页显示「模型重定向已生效」。
  - **App 回前台刷新修复**：此前页面常驻不重建，离开再回到 App 会一直显示旧快照（小爱侧已装 3/3 仍显示「模型重定向未安装」）。已在 `MainActivity.onResume` 递增 `foregroundTick` 并并入各页 `reloadKey`；实测从桌面切回后 MCP 工具调用统计 +3（`xiaoai_config` / `xiaoai_prompt` / `xiaoai_usage`），状态即时更新。
  - **日志持久化 + MCP 读取实测**：日志落盘到 `/data/user/0/com.miui.voiceassist/files/xiaoi-plus/records/logs/<role>-YYYY-MM-DD.jsonl`（当前 11 个文件 / 2227 行 / 205,321 字节，横跨 12-23～12-26）；清 logcat 不影响；MCP 只读工具 `xiaoai_logs`（`scope=saved|all|live`、`level`、`q`、`days`、`before`、`limit`）返回 `persisted:{enabled:true,rows:2227,files:11}`，`q=生效` 可查回 `hook 已生效 3/3` 与 `生效 MODEL = DeepSeek-Flash`。
  - **尚待真实对话确认**：只在启动链路观察到 `生效 MODEL`；发过一条文字对话后落盘日志尚未出现 `生效 BASE_URL` / `生效 API_KEY`。视觉改写（`d()=true`）、请求头标识、提示词注入与用量落账同样需要一次真实 LLM 请求来最终确认。

## 五、已知

- 8.4.30.1022 的类名与方法映射来自 `artifacts/reverse/xiaoi-8.4.30.1022/` 的静态方法表核对；真机已确认 hook 安装 3/3、视觉/标识挂载成功、MODEL 取值生效；`BASE_URL` / `API_KEY` 改写在真实对话链路上尚未观察到（待确认请求是否走到被 hook 的方法）。
- 用量采集在 8.4.30 上只挂了 `l9.g` 的 JSON 处理入口（`g#A/3参`、`g#I/3参`），是否覆盖 Responses / Anthropic 链路待真机确认。
- 前几版遗留问题（开关「开」方向不热生效、头像缓存文件名、KernelSU 授权判定等）仍在 [ROADMAP.md](ROADMAP.md)。
