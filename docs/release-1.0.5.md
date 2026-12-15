# 1.0.5 与 1.0.5-20261214

> **更早的版本**（当前版本见 [release-1.0.8](release-1.0.8.md)）：APK `versionName=1.0.5-20261214` / `versionCode=12` · SDK 0.6.0 · 内核 0.2.0
> 与 1.0.4 同一把签名钥匙，可直接 `install -r` 覆盖。真机证据与限制全文见 [v1.0.md](v1.0.md)。

## 一、1.0.5（`versionCode 11`）：修了会把用户搞懵的 bug

**「增强 → 第三方大模型」永远显示「未配置」**，即使配置已经生效、对话确实走了第三方。
原因是半截改造：写配置走了 MCP（落到小爱侧 `config.json`），但**界面读的还是旧的 prefs**。
于是写入成功、界面空白。1.0.5 把读也切到 MCP：

- `xiaoai_config` 在完整档多返回一个 `editable` 段（端点、密钥、模型、开关、视觉、
  手动安装、提示词）。**只读档拿不到它**——把明文密钥交给「只读诊断」档没有道理。
- 「第三方大模型」页读完再回填输入框，读不到时明确说「MCP 不可达，读不到配置」并禁用保存。
- 「增强」页摘要行也改读 MCP。
- 「设置」二级页与「关于」页的版本行统一成「SDK 版本」，不再单列内核版本。

同版还给 `xiaoai_usage`（只读档第 6 个工具）铺了底：用量模型与解析（59 条断言）、
账本拉取（真连过中转站 `/v1/usage`）、聚合与工具、界面三份数分开。

修了另一个真机 bug：主进程 `onModuleLoaded` 早于 `Application` 创建，
`currentApplication()` 为 null，`.so` 提取目录回退到 `/data/local/tmp` → 写不进去 →
`内核=unavailable` → **MCP 服务起不来**。现在先用模块自己的 `ApplicationInfo.dataDir/cache`，
并在 `onPackageReady` 里失败重试一次。

## 二、1.0.5-20261214（`versionCode 12`）：本版新增

### 1. 本地 token 计数真正通了

1.0.5 的诚实说明是「拦截挂点还没接，`local` 会为空」。本版接上了，并修掉了之前的错误判断：

- 挂点参数是 `kotlinx.serialization.json.JsonObject`，**不是** `org.json.JSONObject`；
  按 `org.json` 匹配让 `install()` 一直返回 false。
- `access$handleUsage` 这个 synthetic 访问器**没有调用点**，真正被调用的是它转发到的 `qm.i.q`。
- 现在按「参数里恰好一个 JSON 对象 + 有 Continuation」的形状找入口，三个都挂上，
  再用「同一个 JsonObject 3 秒内只记一次」去重。

真机日志（三进程一致）：

```
用量采集：已挂 i#access$handleUsage/4参
用量采集：已挂 i#i/3参
用量采集：已挂 i#q/3参
用量采集已挂上（本地 token 计数生效）
hook 已生效 3/3（配置类 sm.a，内核 0.2.0）+ 视觉=on 标识=on 提示词=off
```

`local` 桶实测有数（MiniMax M Plan 端点，模型 `DeepSeek-Flash`）：两轮对话
`promptTokens 91126 / completionTokens 300 / reasoningTokens 154 / cachedTokens 44288`。
**官方桶仍只记到路由层**（`qwen35_9B_fast-miclaw-pd`），语义待修。

### 2. 界面：主页三板块、关于页四行

- 主页拆成三块：**系统信息与核心状态** / **帮助与反馈** / **贡献人员**（头像 + 名字 + 角色，
  整行可点，下面接「参与贡献」）。
- 关于页去掉「内核」行——SDK 就是内核，版本行从 5 行变 4 行。
- 图标全部换成 **Google Material Symbols（Outlined）** 的路径数据（`XiaoiIcons`，零依赖零资源）：
  「增强」的扳手换成 `tune`，顶栏那个动作是重启小爱所以用 `restart_alt`。
- 增强页两个开关行高低不齐（说明文字折行把行撑到三行高）：`RowSupporting` 支持 `maxLines`，
  开关行锁死一行；只有开关没有二级页的行改用 `ToggleCard`。

### 3. 预测性返回与下拉刷新按官方规范重做

- 返回：退出面 100%→90% 缩放 + 淡出、进入面 110%→100% 缩放 + 淡入，35% 处 fade-through，
  全屏表面不做位移；顶栏 / 底栏各自进层，Scaffold 不再出栏（修掉提交那一帧内容跳动）。
- 下拉：主页用官方 `PullToRefreshBox` + `ContainedLoadingIndicator`；只有手动下拉才去打上游账本，
  至少兜 600ms 再收起，收尾必给提示。真机松手后弹「已刷新 · 端口 8771 · 只读档 6 个工具」。

### 4. 新增 `xiaoai_test_model`（完整档第 3 个工具）

按当前端点 / 密钥 / 模型真发一次 `max_tokens=8` 的 chat 请求，回答「这套配置现在能不能对话」。
不写配置、不需要确认令牌，但会消耗一次极小额度，所以放在完整档。界面上对应
「第三方大模型 → 连通性测试」卡；预检失败也允许保存（`SaveResult.Saved(warning)`）。

### 5. 术语统一

全仓 57+ 文件把「能力桥 / 桥」统一成 **MCP**（只保留真正的「JNI 桥」），
界面文案去术语化：`hook` → 「重定向」、`内核` → 「SDK / 原生核心」。

## 三、校验与测试

```
产物    artifacts/xiaoi-plus-1.0.5-20261214.apk   10,028,209 字节
sha256  F235F539067EDC3BD2498AAD6898B19DC6722EA3FB36777DA45D0A55422BF7AB
package name='plus.xiaoi.module' versionCode='12' versionName='1.0.5-20261214'
签名    APK Signature Scheme v2 · CN=Xiaoi Plus
证书 SHA-256  7c9343cd1907522c9c48af580477f7bc781b192c4d6e7eee13434d36bb6d1713
```

| 项 | 结果 |
|---|---|
| `:app:assembleRelease` | BUILD SUCCESSFUL |
| `bash tests/run.sh` | **467 通过 / 0 失败**（Contract 37 / ConfigPort 41 / Bridge 154 / ConfigStore 57 / MemoryDoc 32 / Usage 59 / SdkClient 87）+ 示例 `OK` |
| `cargo test` | 40 通过 |
| `aapt2 dump badging` | `versionCode=12` / `versionName=1.0.5-20261214` / `minSdk 26` / `targetSdk 34` |
| `apksigner verify` | 通过（v2，证书与 1.0.0 起同一把） |

## 四、升级注意

1. 配置无需迁移（与 1.0.5 完全一致）。
2. **工具数变了**：只读档仍是 6 个，完整档 8 → **9**（新增 `xiaoai_test_model`）。
   按工具数量做校验的客户端要跟着改。
3. 装卸包后**等 5–6 秒再重启小爱**：Vector 偶尔还拿着旧的模块 APK 路径，
   会看到 `内核=unavailable（无法创建目录 …）`，再重启一次即可。

## 五、本版已知问题

| 项 | 状态 |
|---|---|
| 开关「开」方向热生效 | 未通过：同一进程内没观察到 `生效` 日志，重启小爱后生效（疑客户端缓存配置） |
| `official` 桶语义 | 记到的是路由层模型，不是官方主模型 |
| 头像缓存文件名 | 中文名退化成 `____`，多贡献者会覆盖 |
| 本版装包复跑 | 未做：真机证据与本次产物是同一份代码，只差版本号 |
| LSPosed 官方版 | 未验证（只有 Vector 2.2） |

## 六、下一版

- 查清「开」方向为什么不热生效（客户端缓存点在哪）
- 修 `official` 桶语义（改名或只保留 `officialDeltaEstimate`）
- 头像缓存名改哈希前缀
- 用量落盘（现在只在内存，重启清零）+ 「用量」页按天小图
