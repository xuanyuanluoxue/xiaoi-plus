/* SPDX-License-Identifier: GPL-3.0 */
package plus.xiaoi.module.ui

/**
 * 二级页面。
 *
 * 只有「参数多、需要慢慢填 / 需要整屏看」的板块才有二级页；简单开关留在列表里一键切换。
 * 二级页顶部是返回箭头，底部不放导航栏——用户是进来改一件事的，不是来切页的。
 */
enum class Detail(val title: String, val needsConfig: Boolean = true) {
    Model("第三方大模型"),
    /** 只发一次最小请求，不写配置——与「第三方大模型」页里的连通性卡同源。 */
    ModelTest("模型测试"),
    /** 用小爱自己的岛渠道投递一条，验证「MCP 能不能触发超级岛」。 */
    IslandTest("超级岛测试"),
    Memory("记忆"),
    Mcp("MCP"),
    Logs("日志"),
    Usage("用量"),

    /** 设置与支持只读常量，不碰模块配置：模块没加载时也要能进来（root 检测 / 赞助）。 */
    Settings("设置", needsConfig = false),
    Support("支持", needsConfig = false),
}
