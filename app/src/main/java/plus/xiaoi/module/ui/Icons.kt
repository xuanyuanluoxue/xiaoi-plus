/* SPDX-License-Identifier: GPL-3.0 */
package plus.xiaoi.module.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * 项目自带的图标：**Tabler Icons（Outline）**，MIT 许可。
 *
 * <p>为什么要自建而不用 `material-icons-extended`：Google 已声明该工件「不再维护、不建议使用」，
 * 且本项目 `isMinifyEnabled = false`（模块要靠反射拿类名，不能混淆），R8 不会裁掉未使用的图标，
 * 那个 AAR 会让 APK 直接涨几十 MB。这里只把用到的图形路径抄进来：零依赖、零资源。</p>
 *
 * <p>路径数据来自 <a href="https://github.com/tabler/tabler-icons">tabler/tabler-icons</a>
 * （MIT），取自 `@tabler/icons` 3.59.0 的 `icons/outline/&lt;name&gt;.svg` 原文：
 * 24×24 视口、`fill="none"`、`stroke="currentColor"`、线宽 2、圆头圆角。新增图标照抄同目录的
 * path 列表即可，**不要手绘、不要混用填充式 Material 图标**——线宽与光学尺寸会不一致。</p>
 *
 * <p><b>为什么是描边</b>：Tabler 是线性图标，直接用 `fill` 会变成实心块；`tabler()` 统一设置
 * `fill = null` + 描边 `SolidColor(Color.Black)`，颜色由 `Icon(tint = ...)` 的 ColorFilter 决定。
 * 官方品牌图形「轩」（[Xuan]）是唯一定制的双色矢量，不属于 Tabler。</p>
 */
object XiaoiIcons {

    /** `home`（Tabler Icons，MIT）：底栏「主页」。 */
    val Home: ImageVector by lazy {
        tabler(
            "Home",
            listOf(
                "M5 12l-2 0l9 -9l9 9l-2 0",
                "M5 12v7a2 2 0 0 0 2 2h10a2 2 0 0 0 2 -2v-7",
                "M9 21v-6a2 2 0 0 1 2 -2h2a2 2 0 0 1 2 2v6",
            ),
        )
    }

    /** `info-circle`（Tabler Icons，MIT）：底栏「关于」。 */
    val InfoCircle: ImageVector by lazy {
        tabler(
            "InfoCircle",
            listOf(
                "M3 12a9 9 0 1 0 18 0a9 9 0 0 0 -18 0",
                "M12 9h.01",
                "M11 12h1v4h1",
            ),
        )
    }

    /** `arrow-left`（Tabler Icons，MIT）：二级页返回。 */
    val ArrowLeft: ImageVector by lazy {
        tabler(
            "ArrowLeft",
            listOf(
                "M5 12l14 0",
                "M5 12l6 6",
                "M5 12l6 -6",
            ),
        )
    }

    /** `chevron-right`（Tabler Icons，MIT）：列表行尾箭头。 */
    val ChevronRight: ImageVector by lazy {
        tabler(
            "ChevronRight",
            listOf(
                "M9 6l6 6l-6 6",
            ),
        )
    }

    /** `adjustments-horizontal`（Tabler Icons，MIT）：配置（调节参数）。 */
    val Tune: ImageVector by lazy {
        tabler(
            "Tune",
            listOf(
                "M12 6a2 2 0 1 0 4 0a2 2 0 1 0 -4 0",
                "M4 6l8 0",
                "M16 6l4 0",
                "M6 12a2 2 0 1 0 4 0a2 2 0 1 0 -4 0",
                "M4 12l2 0",
                "M10 12l10 0",
                "M15 18a2 2 0 1 0 4 0a2 2 0 1 0 -4 0",
                "M4 18l11 0",
                "M19 18l1 0",
            ),
        )
    }

    /** `brain`（Tabler Icons，MIT）：第三方大模型。 */
    val Psychology: ImageVector by lazy {
        tabler(
            "Psychology",
            listOf(
                "M15.5 13a3.5 3.5 0 0 0 -3.5 3.5v1a3.5 3.5 0 0 0 7 0v-1.8",
                "M8.5 13a3.5 3.5 0 0 1 3.5 3.5v1a3.5 3.5 0 0 1 -7 0v-1.8",
                "M17.5 16a3.5 3.5 0 0 0 0 -7h-.5",
                "M19 9.3v-2.8a3.5 3.5 0 0 0 -7 0",
                "M6.5 16a3.5 3.5 0 0 1 0 -7h.5",
                "M5 9.3v-2.8a3.5 3.5 0 0 1 7 0v10",
            ),
        )
    }

    /** `database`（Tabler Icons，MIT）：记忆存储。 */
    val Database: ImageVector by lazy {
        tabler(
            "Database",
            listOf(
                "M4 6a8 3 0 1 0 16 0a8 3 0 1 0 -16 0",
                "M4 6v6a8 3 0 0 0 16 0v-6",
                "M4 12v6a8 3 0 0 0 16 0v-6",
            ),
        )
    }

    /** `plug-connected`（Tabler Icons，MIT）：MCP 连接。 */
    val Hub: ImageVector by lazy {
        tabler(
            "Hub",
            listOf(
                "M7 12l5 5l-1.5 1.5a3.536 3.536 0 1 1 -5 -5l1.5 -1.5",
                "M17 12l-5 -5l1.5 -1.5a3.536 3.536 0 1 1 5 5l-1.5 1.5",
                "M3 21l2.5 -2.5",
                "M18.5 5.5l2.5 -2.5",
                "M10 11l-2 2",
                "M13 14l-2 2",
            ),
        )
    }

    /** `shield-check`（Tabler Icons，MIT）：Root 权限检查。 */
    val ShieldCheck: ImageVector by lazy {
        tabler(
            "ShieldCheck",
            listOf(
                "M11.46 20.846a12 12 0 0 1 -7.96 -14.846a12 12 0 0 0 8.5 -3a12 12 0 0 0 8.5 3a12 12 0 0 1 -.09 7.06",
                "M15 19l2 2l4 -4",
            ),
        )
    }

    /** `chart-bar`（Tabler Icons，MIT）：用量统计。 */
    val BarChart: ImageVector by lazy {
        tabler(
            "BarChart",
            listOf(
                "M3 13a1 1 0 0 1 1 -1h4a1 1 0 0 1 1 1v6a1 1 0 0 1 -1 1h-4a1 1 0 0 1 -1 -1l0 -6",
                "M15 9a1 1 0 0 1 1 -1h4a1 1 0 0 1 1 1v10a1 1 0 0 1 -1 1h-4a1 1 0 0 1 -1 -1l0 -10",
                "M9 5a1 1 0 0 1 1 -1h4a1 1 0 0 1 1 1v14a1 1 0 0 1 -1 1h-4a1 1 0 0 1 -1 -1l0 -14",
                "M4 20h14",
            ),
        )
    }

    /** `file-text`（Tabler Icons，MIT）：日志（与导出图标同等光学高度）。 */
    val Logs: ImageVector by lazy {
        tabler(
            "Logs",
            listOf(
                "M14 3v4a1 1 0 0 0 1 1h4",
                "M17 21h-10a2 2 0 0 1 -2 -2v-14a2 2 0 0 1 2 -2h7l5 5v11a2 2 0 0 1 -2 2",
                "M9 9l1 0",
                "M9 13l6 0",
                "M9 17l6 0",
            ),
        )
    }

    /** `download`（Tabler Icons，MIT）：导出数据。 */
    val FileDownload: ImageVector by lazy {
        tabler(
            "FileDownload",
            listOf(
                "M4 17v2a2 2 0 0 0 2 2h12a2 2 0 0 0 2 -2v-2",
                "M7 11l5 5l5 -5",
                "M12 4l0 12",
            ),
        )
    }

    /** `link`（Tabler Icons，MIT）：项目主页 / 链接。 */
    val Link: ImageVector by lazy {
        tabler(
            "Link",
            listOf(
                "M9 15l6 -6",
                "M11 6l.463 -.536a5 5 0 0 1 7.071 7.072l-.534 .464",
                "M13 18l-.397 .534a5.068 5.068 0 0 1 -7.127 0a4.972 4.972 0 0 1 0 -7.071l.524 -.463",
            ),
        )
    }

    /** `bug`（Tabler Icons，MIT）：问题反馈。 */
    val BugReport: ImageVector by lazy {
        tabler(
            "BugReport",
            listOf(
                "M9 9v-1a3 3 0 0 1 6 0v1",
                "M8 9h8a6 6 0 0 1 1 3v3a5 5 0 0 1 -10 0v-3a6 6 0 0 1 1 -3",
                "M3 13l4 0",
                "M17 13l4 0",
                "M12 20l0 -6",
                "M4 19l3.35 -2",
                "M20 19l-3.35 -2",
                "M4 7l3.75 2.4",
                "M20 7l-3.75 2.4",
            ),
        )
    }

    /** `circle-check`（Tabler Icons，MIT）：成功、已通过。 */
    val CheckCircle: ImageVector by lazy {
        tabler(
            "CheckCircle",
            listOf(
                "M3 12a9 9 0 1 0 18 0a9 9 0 1 0 -18 0",
                "M9 12l2 2l4 -4",
            ),
        )
    }

    /** `alert-circle`（Tabler Icons，MIT）：错误、阻塞项。 */
    val Error: ImageVector by lazy {
        tabler(
            "Error",
            listOf(
                "M3 12a9 9 0 1 0 18 0a9 9 0 0 0 -18 0",
                "M12 8v4",
                "M12 16h.01",
            ),
        )
    }

    /** `unlink`（Tabler Icons，MIT）：未连接 / 不可达。 */
    val LinkOff: ImageVector by lazy {
        tabler(
            "LinkOff",
            listOf(
                "M17 22v-2",
                "M11 6l.463 -.536a5 5 0 0 1 7.071 7.072l-.534 .464",
                "M13 18l-.397 .534a5.068 5.068 0 0 1 -7.127 0a4.972 4.972 0 0 1 0 -7.071l.524 -.463",
                "M20 17h2",
                "M2 7h2",
                "M7 2v2",
            ),
        )
    }

    /** `reload`（Tabler Icons，MIT）：重启超级小爱。 */
    val RestartAlt: ImageVector by lazy {
        tabler(
            "RestartAlt",
            listOf(
                "M19.933 13.041a8 8 0 1 1 -9.925 -8.788c3.899 -1 7.935 1.007 9.425 4.747",
                "M20 4v5h-5",
            ),
        )
    }

    /** `heart-handshake`（Tabler Icons，MIT）：支持与赞助。 */
    val VolunteerActivism: ImageVector by lazy {
        tabler(
            "VolunteerActivism",
            listOf(
                "M19.5 12.572l-7.5 7.428l-7.5 -7.428a5 5 0 1 1 7.5 -6.566a5 5 0 1 1 7.5 6.572",
                "M12 6l-3.293 3.293a1 1 0 0 0 0 1.414l.543 .543c.69 .69 1.81 .69 2.5 0l1 -1a3.182 3.182 0 0 1 4.5 0l2.25 2.25",
                "M12.5 15.5l2 2",
                "M15 13l2 2",
            ),
        )
    }

    /** `bolt`（Tabler Icons，MIT）：爱发电。 */
    val ElectricBolt: ImageVector by lazy {
        tabler(
            "ElectricBolt",
            listOf(
                "M13 3l0 7l6 0l-8 11l0 -7l-6 0l8 -11",
            ),
        )
    }

    /** `search`（Tabler Icons，MIT）：搜索。 */
    val Search: ImageVector by lazy {
        tabler(
            "Search",
            listOf(
                "M3 10a7 7 0 1 0 14 0a7 7 0 1 0 -14 0",
                "M21 21l-6 -6",
            ),
        )
    }

    /** `filter`（Tabler Icons，MIT）：筛选。 */
    val FilterList: ImageVector by lazy {
        tabler(
            "FilterList",
            listOf(
                "M4 4h16v2.172a2 2 0 0 1 -.586 1.414l-4.414 4.414v7l-6 2v-8.5l-4.48 -4.928a2 2 0 0 1 -.52 -1.345v-2.227",
            ),
        )
    }

    /** `trash`（Tabler Icons，MIT）：删除 / 清空。 */
    val Delete: ImageVector by lazy {
        tabler(
            "Delete",
            listOf(
                "M4 7l16 0",
                "M10 11l0 6",
                "M14 11l0 6",
                "M5 7l1 12a2 2 0 0 0 2 2h8a2 2 0 0 0 2 -2l1 -12",
                "M9 7v-3a1 1 0 0 1 1 -1h4a1 1 0 0 1 1 1v3",
            ),
        )
    }

    /** `calendar`（Tabler Icons，MIT）：日期 / 天数。 */
    val CalendarMonth: ImageVector by lazy {
        tabler(
            "CalendarMonth",
            listOf(
                "M4 7a2 2 0 0 1 2 -2h12a2 2 0 0 1 2 2v12a2 2 0 0 1 -2 2h-12a2 2 0 0 1 -2 -2v-12",
                "M16 3v4",
                "M8 3v4",
                "M4 11h16",
            ),
        )
    }

    /** `braces`（Tabler Icons，MIT）：JSON 原文。 */
    val DataObject: ImageVector by lazy {
        tabler(
            "DataObject",
            listOf(
                "M7 4a2 2 0 0 0 -2 2v3a2 3 0 0 1 -2 3a2 3 0 0 1 2 3v3a2 2 0 0 0 2 2",
                "M17 4a2 2 0 0 1 2 2v3a2 3 0 0 0 2 3a2 3 0 0 0 -2 3v3a2 2 0 0 1 -2 2",
            ),
        )
    }

    /**
     * 品牌图形「轩」：像素字形矢量（用户提供的参考图 32×32 网格重建，去掉背景）。
     *
     * <p>双色扁平：底层整块剪影 `#03B5FF`（青），上层填充 `#595FB5`（紫），都用 evenOdd 挖孔，
     * 这样相邻边不会在抗锯齿时露白缝。与启动器图标前景 `ic_launcher_foreground.xml` 是同一份几何。
     * 它不是 Tabler 图标，用法要 `tint = Color.Unspecified` 保留自带两色。</p>
     */
    val Xuan: ImageVector by lazy {
        ImageVector.Builder(
            name = "Xuan",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 32f,
            viewportHeight = 32f,
        ).apply {
            addPath(
                pathData = addPathNodes("M9,0L9,3L32,3L32,9L29,9L29,11L32,11L32,17L29,17L29,32L23,32L23,17L17,17L17,19L21,19L21,25L17,25L17,32L11,32L11,25L3,25L3,19L11,19L11,17L3,17L3,9L0,9L0,3L3,3L3,0ZM9,9L9,11L11,11L11,9ZM23,11L23,9L17,9L17,11Z"),
                pathFillType = PathFillType.EvenOdd,
                fill = SolidColor(Color(0xFF03B5FF)),
            )
            addPath(
                pathData = addPathNodes("M16,31L12,31L12,24L4,24L4,20L12,20L12,16L4,16L4,8L1,8L1,4L4,4L4,1L8,1L8,4L31,4L31,8L28,8L28,12L31,12L31,16L28,16L28,31L24,31L24,16L16,16L16,20L20,20L20,24L16,24ZM24,12L24,8L16,8L16,12ZM8,12L12,12L12,8L8,8Z"),
                pathFillType = PathFillType.EvenOdd,
                fill = SolidColor(Color(0xFF595FB5)),
            )
        }.build()
    }

    /** Tabler Outline 图标：24×24 视口，纯描边（线宽 2、圆头圆角），颜色由 Icon 的 tint 决定。 */
    private fun tabler(name: String, paths: List<String>): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply {
            paths.forEach { d ->
                addPath(
                    pathData = addPathNodes(d),
                    fill = null,
                    stroke = SolidColor(Color.Black),
                    strokeLineWidth = 2f,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                )
            }
        }.build()
}
