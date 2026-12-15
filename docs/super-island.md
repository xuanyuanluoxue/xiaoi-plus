# 超级岛（`xiaoai_island`）

> 主题文档，不是版本说明。实现散在 `:hook`（投递）、`:sdk-protocol`（工具名/档位/上限）、
> `:app`（超级岛测试页）。真机证据见第五节。

## 一、结论先行

1. **不需要任何「岛 API」**：真正的岛就是一条**普通原生通知**，外加通知 extras 里的一段
   `miui.focus.param` JSON。设备上的 `miui.dynamicisland.IDynamicIslandService` 只做任务延展
   动画（`setWillStartFreeFormAnim` / `clearDynamicIslandInfo` / 元素转场监听），调它画不出卡片。
2. **不需要开发者白名单**：`super_island`（渠道名「小米超级岛」、importance 4）是**小爱自己**
   注册的渠道；本模块的代码跑在小爱进程里、投递用的是小爱的 uid，出去的通知天然是「小爱发的」。
   这是整条链路能成立的前提。
3. **结构必须按官方文档**：`param_v2` 是外层，`param_island` 嵌在里面，`business` 必传。
   结构不对时系统照样收下并标成 `focusType=PARAMS`，但**不画岛**——这是本仓库早前
   「投递成功却看不见」的唯一原因。

## 二、官方文档在哪

| 内容 | 链接 |
|---|---|
| 开发指南（字段全表 + 示例 + 查询接口） | `https://dev.mi.com/xiaomihyperos/documentation/detail?pId=2131` |
| 接入流程 | `pId=2132` |
| 常见 Q&A | `pId=2146` |
| 《小米超级岛通知模板库》（内层组件字段） | 开发指南里给的 PDF，可读出文本 |

要注意的一处出入：开发指南的模版示例里 `textInfo` 写的是 `useHighLight`，模板库里叫
`showHighlightColor`；**以模板库为准**。

## 三、`miui.focus.param` 的权威结构

```
{ "param_v2": {
    "protocol": 1,                       // OS2/OS3 协议
    "business": "xiaoi",                 // 必传：运营场景
    "enableFloat": true,                 // 更新时是否自动展开
    "updatable": true,
    "islandFirstFloat": true,            // 首次出现是否直接展开态
    "ticker": "…", "aodTitle": "…",      // 状态栏 / 息屏文案
    "param_island": {                    // 必传
      "islandProperty": 1,               // 1=信息展示为主，2=操作为主
      "highlightColor": "#3482FF",
      "bigIslandArea":  { … },           // 必传：大岛
      "smallIslandArea": { … } },        // 必传：小岛
    "baseInfo": { "type": 1, "title": "…", "content": "…", "colorTitle": "…" }
  } }
```

投递方式（官方「客户端实现」）：

```java
Notification n = new Notification.Builder(ctx, "super_island") … .build();
n.extras.putString("miui.focus.param", islandParams);
n.extras.putBundle("miui.focus.pics", pics);   // param 里的 picInfo.pic 在这里找
nm.notify(tag, id, n);
```

清除就是 `NotificationManager.cancel`。

## 四、参数在内核里，模板只此一套

这段 JSON **编译在内核**里：`rust/xiaoi-core/src/island.rs` 提供
`param(title, content)` / `sample()` / `spec()`；`rust/xiaoi-jni` 导出四个符号
（`nativeIslandParam` / `nativeIslandSample` / `nativeIslandSpec` / `nativeIslandDocUrl`），
`sdk-native` 的 `XiaoiCore.safeIsland*` 是安全包装。

| 层 | 负责 | 为什么在这 |
|---|---|---|
| `rust/xiaoi-core` | 参数结构、预填样例、官方说明文本 | 纯计算，`cargo test` 秒级验证；属于「知识资产」 |
| `sdk-native` | JNI 入口与安全包装 | 内核的 Android 侧门面 |
| `hook/IslandNotifier` | 用小爱 uid 发通知、能力探测 | 发通知要 `Context`，进不了纯 Rust |
| `hook/bridge/XiaoiToolSet` | MCP 工具定义（描述里内嵌官方说明） | 说明由 `Bridge` 注入，保持该包纯 JVM 可测 |
| `app/IslandTestScreen` | 预填 JSON + 一键触发 + 折叠说明 | 界面不该要求用户手写 JSON |

**Java 侧不留第二份 JSON**：内核不可用时 `op=show` 直接报错不投递，而不是悄悄换成一份
Java 版结构——两份结构一定会各自漂移。

输入只有一行标题 + 一行正文，所以挑「只要文字」的组合：

| 位置 | 组件 | 字段 |
|---|---|---|
| 大岛 A 区 | `imageTextInfoLeft`（图文组件1，`type=1`） | `picInfo{type:1,pic}` + `textInfo{title,content,showHighlightColor}` |
| 小岛 | `picInfo`（图标组件） | `{type:1,pic}` |
| 焦点通知 / 展开态 | `baseInfo.type=1`（文本组件1） | `title` / `content` / `colorTitle` |

`picInfo.pic` 填的是 `miui.focus.pics` 这个 `Bundle` 里的 key，模块现画一个位图放进去
（`miui.focus.pic_xiaoi`）。**不用资源 id**：`setSmallIcon(int)` / `Icon.createWithResource`
的资源 id 是按**发通知的包**解析的，指向 `android` 包在小爱包里会落空。

**没选**的东西：`hintInfo`（要配 `miui.focus.actions` 里的 Action，指过去没有就会空）、
`extraInfo`（车型字段，与语义无关）、`miui.focus.rv`（自定义 RemoteViews，等于自己画 UI，
本模块不做）。`style=plain` 时干脆一个 `miui.focus.*` 都不带，只有渠道——那是普通通知。

## 五、真机验证（M332BF / Android 17 / OS 4.0.11.0.XHPCNXM）

```
op=probe  → deviceIslandEnabled=true            deviceFeatureIsland=true
            focusProtocol=3 (OS3 超级岛)         focusPermission=granted
            channelExists=true (super_island, importance 4)
            notificationsEnabled=true            app=com.miui.voiceassist
op=show   → ok=true  delivered=true  visible=unknown
            channel=super_island  paramSource=official  focusPermission=granted
dumpsys   → NotificationRecord(... pkg=com.miui.voiceassist ... channel=super_island ...
                                ... focusType=PARAMS)
屏幕       → 状态栏左上角出现「圆图标 + 小爱plus」胶囊（收起态）
             点开后展开成大岛卡片：前置小字「超级岛测试」+ 蓝色大字「小爱plus」
对照       → 同样内容用 style=plain 重投：只有状态栏小图标，不上岛

二次验证（参数改由内核构造、debug 包 + adb install -r -d）
op=probe  → coreReady=true  docUrl=https://dev.mi.com/…?pId=2131  spec 1550 字
            sampleParam 可被 JSON.parse 通过
tools/list → xiaoai_island.description 1875 字，含「miui.focus.param 调用说明」与 showHighlightColor
op=show   → ok=true  paramSource=official  屏幕出现「内核投递」岛（正文「参数来自 rust/xiaoi-core」）
界面       → 高级卡里 JSON 已预填；点「用这段 JSON 触发」后回桌面，状态栏出现「小爱plus」胶囊
rawParam  → 传一段自定义 JSON（title=RAWOK、highlightColor=#FF6600、不传 title/text 参数）：
            paramSource=raw、param 与原文逐字相同，屏幕上出现橙色「RAWOK」岛
```

`focusType=PARAMS` 全机只有小爱这一条，其它 App 一律 `null`——渠道与 extras 键都对。
对照实验是关键：`focus` 上岛、`plain` 不上岛，说明起作用的确实是 `miui.focus.param`，
不是「投到 super_island 渠道就会上岛」。

## 六、能力探测用哪几个官方接口

| 问题 | 接口 | probe 字段 |
|---|---|---|
| 这个 OS 支不支持岛 | `SystemProperties.getBoolean("persist.sys.feature.island")` | `deviceFeatureIsland` |
| 焦点通知协议版本 | `Settings.System.getInt(cr,"notification_focus_protocol",0)`，1=OS1 / 2=OS2 / 3=OS3 | `focusProtocol` + `focusProtocolMeaning` |
| 本应用焦点通知权限 | `ContentResolver.call(content://miui.statusbar.notification.public, "canShowFocus", …)` → `bundle.getBoolean("canShowFocus")` | `focusPermission` = `granted`/`denied`/`unknown` |
| 系统岛开关 | `Settings.Global.getString(cr,"support_dynamic_island")` | `deviceIslandEnabled` |
| 小爱有没有岛渠道 | `NotificationManager.getNotificationChannel("super_island")` | `channelExists` / `channelImportance` |

权限查询是三态：`unknown`（provider 不可用 / 被拒 / 异常）**不等于** `denied`。
官方注明 `canShowFocus` 是耗时操作，所以只放在 `probe` 与 `show` 里各调一次。

## 七、边界

- **没有「已显示」回执**：官方没有画没画出来的接口，返回 `visible` 恒为 `unknown`。
  界面因此不说「成功显示」，只给能力数据 + 让人自己看屏幕。
- `business` / `protocol` 文档只说明用途、没给枚举，本实现取 `xiaoi` / `1`。
- 不走两步确认：不是破坏性动作，且每弹一次换一次确认令牌等于不能触发；幂等键由 `id` 承担。
- 换模板不必改代码：`rawParam` 原样投递整段 JSON（返回 `paramSource=raw`）。

## 八、版本口径

超级岛随 **1.0.8-20261215**（`versionCode=17`）发布。SDK 仍是 `0.6.0`、内核仍是 `0.2.0` 线：
`island` 模块属于 0.2.0 内的能力追加——`.so` 随 APK 一起打包，不存在「旧库配新 Java」的错配窗口，
所以没有动 SDK 与内核的版本号。

## 九、下一步（想做才做）

1. 用 `rawParam` 试 `imageTextInfoRight`（type 2/6）、`progressTextInfo`、`fixedWidthDigitInfo`，
   给「下载进度」「倒计时」这类场景配模板；
2. 打通 `miui.focus.actions` + `hintInfo`，让岛上能带按钮（需要一条广播出口 + 幂等键）；
3. 若哪天拿到正式权限要脱离小爱进程，得按官方「接入流程」走开放平台与场景审核。
