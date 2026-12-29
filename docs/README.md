# 文档索引

> 写作约定：**只写现在是什么样**，版本沿革交给 `git log` 与 `docs/release-*`；
> 每个「已验证」必须附日志 / 命令输出 / 截图，未验证的写进「未验证」，不写成肯定句。
> 涉及设备行为的注明机型 / 小爱版本 / 框架版本。
>
> 当前发布：**APK 1.0.10-20261226（versionCode 19）· SDK 0.7.0 · 内核 0.2.0**

## 先看这三份

| 文档 | 内容 |
|---|---|
| [v1.0.md](v1.0.md) | **当前实现总览 + 真机证据 + 限制清单** |
| [architecture.md](architecture.md) | 模块分层、依赖方向、数据流、分层禁区 |
| [bridge.md](bridge.md) | MCP 服务端（8771）：档位、10 个工具、写闸门、注册机制、超级岛、限制 |

## 行为与界面

| 文档 | 内容 |
|---|---|
| [ui.md](ui.md) | 页面结构、数据来源、M3 Expressive 约束、已知待收口 |
| [ROADMAP.md](ROADMAP.md) | 现状、下一版必解项、已知风险 |
| [super-island.md](super-island.md) | 超级岛：官方 `param_v2` 结构、模板选择、真机证据、边界 |

## SDK（对外契约，Apache-2.0）

| 文档 | 内容 |
|---|---|
| [sdk.md](sdk.md) | SDK 使用手册：坐标、客户端 API、错误码、兼容约定 |
| [sdk-xiaoi.md](sdk-xiaoi.md) | 配置与协商层设计：单文件配置、安装协商、Rust/Java 分工 |
| [sdk-integration.md](sdk-integration.md) | 集成指南：拿哪些坐标、怎么起服务端、两步确认、检查表 |
| [rust-integration.md](rust-integration.md) | 内核结构、JNI 映射、工具链安装与新版本接入 |
| [../rust/README.md](../rust/README.md) | 内核源码目录（`rust/`）的入口说明：构建链、两套版本号、边界 |

## 发布说明（按版本）

| 文档 | 内容 |
|---|---|
| [release-1.0.10.md](release-1.0.10.md) | 最近一次发布：适配小爱 8.4.30.1022、类名指纹版本检测、仓库迁回 xiaoi-plus |
| [release-1.0.9.md](release-1.0.9.md) | 上一版：记录持久化（R1–R4）与用量/日志页增强、设置页并入配置、超级岛反馈与轻通知 |
| [release-1.0.8.md](release-1.0.8.md) | 超级岛（`xiaoai_island`）+ 超级岛测试页、模型测试页、轩图标（已被 1.0.9 取代） |
| [release-1.0.7.md](release-1.0.7.md) | 去掉到不了付款页的 GitHub 赞助行，支持页只剩爱发电 + 微信收款码（已被 1.0.8 取代） |
| [release-1.0.6.md](release-1.0.6.md) | 关于页新增「支持」二级页（已被 1.0.7 取代） |
| [release-1.0.5.md](release-1.0.5.md) | 1.0.5 修「未配置」；1.0.5-20261214 加本地计数、MCP 9 工具、动效与下拉刷新 |
| [release-1.0.4.md](release-1.0.4.md) | 1.0.4：`sdk-server` 抽出、安装协商、集成指南与示例 |
| [release-1.0.3.md](release-1.0.3.md) | 1.0.3：内核抽成 `sdk-native`（AAR） |
| [release-1.0.2.md](release-1.0.2.md) | 1.0.2：配置落单文件（relay 删除）、类名指纹版本判定 |
| [release-1.0.1.md](release-1.0.1.md) | 1.0.1：8.2.90 适配、未适配版本手动安装、数据导出 |
| [release-1.0.0.md](release-1.0.0.md) | 1.0.0：首个 modern API 版本、正式签名 |

## 早期验收记录（历史，**不代表当前行为**）

| 文档 | 内容 |
|---|---|
| [v0.1-verification.md](v0.1-verification.md) | v0.1：hook 是否真的改写；环境实测与 4 个坑 |
| [v0.2-verification.md](v0.2-verification.md) | v0.2：视觉 / 标识 / 提示词与 8.2.81 全槽位核对 |
| [v0.3-verification.md](v0.3-verification.md) | v0.3：提示词占位符、MCP 首次真机、小爱真的调用了我们的工具 |
| [v0.4-verification.md](v0.4-verification.md) | v0.4：配置写探针（hook 侧 prefs 只读）、profile 隔离、记忆读写 |
| [v0.5-verification.md](v0.5-verification.md) | v0.5：配置落单文件、relay 删除、类名指纹判定 |

这几份保留当时的日志与结论；里面的类名、端口、工具数量可能已经变了
（例如 v0.3 的 4 个工具、v0.4 的 8772 relay 都已不存在）。
