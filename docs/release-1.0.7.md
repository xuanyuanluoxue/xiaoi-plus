# 1.0.7-20261214

> **上一版**（当前版本见 [release-1.0.8](release-1.0.8.md)）：APK `versionName=1.0.7-20261214` / `versionCode=14` · SDK 0.6.0 · 内核 0.2.0
> 与 1.0.5 / 1.0.6 同一把签名钥匙，可直接 `install -r` 覆盖；0.16.x（`CN=XiaoAi Plus`）仍需先卸载。
> 产物 `artifacts/xiaoi-plus-1.0.7-20261214.apk`（10,163,089 字节），SHA-256
> `F88CDBCBD3DBF8A962F3B9BBAB93BA6E027EBDA34ECBF7FCD2C8DE9E38084721`。

1.0.6 刚发出去就发现一处「看着能用、其实到不了」的东西，本版把它删掉。除了这一点，1.0.6 的内容原样保留。

## 一、去掉 GitHub Sponsors 那一行

1.0.6 的支持页有第三行「GitHub Sponsors → `github.com/sponsors/xuanyuanluoxue`」。
**这个账号没有开通 GitHub 赞助计划**，未登录访客访问会 302 回个人主页——点进去只有一堵墙，
到不了任何付款页。所以：

- 支持页「在线赞助」只剩**爱发电**一行；微信收款码不变。
- `Links.SPONSORS` 常量与它的注释都留着（注释改成「界面上没用到，开通后再接回」），
  哪天开通赞助计划，加回一个 `EntryCard` 就行。
- 顺带删掉只为它加的 `favorite` 图标（`volunteer_activism` / `bolt` 仍在用）。

## 二、1.0.6 的内容（不变）

关于页底部「支持」分组 → 支持二级页：爱发电跳系统浏览器、微信收款码页内直接铺图
（1325×1806 收款海报，宽 260dp 封顶、按原图比例给高度）；支持页与设置页一样不读模块配置
（`Detail.needsConfig = false`），模块没加载也能进；`Links.openUrl` 返回布尔，跳转失败时
Snackbar 给出原地址而不是静默。细节见 [release-1.0.6](release-1.0.6.md)。

## 三、验证

- `:app:assembleRelease` BUILD SUCCESSFUL；装到 M332BF（Android 17 / 520dpi）后
  `dumpsys package` 复核 `versionCode=14` / `1.0.7-20261214`。
- 真机实操：关于页底部那行副标题变成「爱发电 · 微信收款码」，点进去「在线赞助」只有爱发电一行，
  微信卡片与收款海报照常显示（截图仅本地留存，`artifacts/` 不入库）。
- `bash tests/run.sh` **本版没重跑**：本版只删了一个 `EntryCard` 与一个图标常量，
  不涉及协议 / 客户端 / 配置；1.0.6 那次是 467 通过 / 0 失败。
- 已知未验证项与 1.0.6 相同：浅色主题、`openUrl` 返回 false 的 Snackbar、`prefs == null` 进支持页。

## 四、已知

- 微信收款海报（1325×1806）原样进包，APK 从 10,028,209（1.0.5-20261214）涨到 10,163,089。
- 赞助与功能无关：页面底部明写「赞助纯属自愿，也不解锁任何功能」。
