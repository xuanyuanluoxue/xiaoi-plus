/* SPDX-License-Identifier: GPL-3.0 */
package plus.xiaoi.module.ui

import androidx.compose.ui.graphics.vector.ImageVector

/**
 * 三个一级页面。
 *
 * 划分依据是「用户来这儿想干什么」，不是功能清单：
 * - 主页：只读。看现在是什么状态
 * - 配置：主动改动。换模型、改记忆、接 MCP / Skill / Agent
 * - 关于：日志与元信息
 */
enum class Dest(val label: String, val icon: ImageVector) {
    Home("主页", XiaoiIcons.Home),
    // 扳手（build）意为「施工/修东西」，与「调参数、接能力」不是一回事；
    // 用 Tabler 的 adjustments-horizontal（滑杆）才对应「调整」。
    Enhance("配置", XiaoiIcons.Tune),
    About("关于", XiaoiIcons.InfoCircle),
}
