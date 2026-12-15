/* SPDX-License-Identifier: GPL-3.0 */
package plus.xiaoi.module.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * 项目自带的图标：**Google Material Symbols（Outlined）**，与 Material 3 Expressive 同一套语言。
 *
 * <p>为什么不加 `androidx.compose.material:material-icons-extended`：Google 已在官方文档里
 * 声明 Material Icons 工件「不再维护、不建议使用」，且本项目 `isMinifyEnabled = false`
 * （模块要靠反射拿类名，不能混淆），R8 不会裁掉未使用的图标，那个 AAR 会让 APK 直接涨几十 MB。
 * 这里只把用到的图形路径抄进来：零依赖、零资源、每个图标几百字节到 1 KB。</p>
 *
 * <p>路径数据来自 <a href="https://github.com/google/material-design-icons">google/material-design-icons</a>
 * （Apache-2.0），取自 `symbols/web/&lt;name&gt;/materialsymbolsoutlined/&lt;name&gt;_24px.svg`。
 * 新增图标照抄同目录的 `d` 属性即可，**不要手绘、不要引第三方图标库**。</p>
 *
 * <p><b>坐标系</b>：Material Symbols 用 `viewBox="0 -960 960 960"`（y 轴向上、原点在左上角之上）。
 * Compose 的 `ImageVector` 没有 `android:translateY` 可用（`Builder.addGroup` 在这个版本没有
 * 带 block 的重载），所以落地时把**绝对坐标的 y 统一 +960** 搬进 0..960 视口——数字是生成时
 * 算好的，改图标时照做即可，别把未偏移的数据直接放进来（会画到画布上方，界面上一片空白）。</p>
 */
object XiaoiIcons {

    /** `tune`（Material Symbols Outlined，Apache-2.0）。 */
    val Tune: ImageVector by lazy {
        vector(
            "Tune",
            960f,
            "M 440 840v -240h 80v 80h 320v 80H 520v 80h -80Zm -320 -80v -80h 240v 80H 120Zm 160 -160v -80H 120v -80h 160v -80h 80v 240h -80Zm 160 -80v -80h 400v 80H 440Zm 160 -160v -240h 80v 80h 160v 80H 680v 80h -80Zm -480 -80v -80h 400v 80H 120Z",
        )
    }

    /** `psychology`（Material Symbols Outlined，Apache-2.0）。 */
    val Psychology: ImageVector by lazy {
        vector(
            "Psychology",
            960f,
            "M 240 880v -172q -57 -52 -88.5 -121.5T 120 440q 0 -150 105 -255t 255 -105q 125 0 221.5 73.5T 827 345l 52 205q 5 19 -7 34.5T 840 600h -80v 120q 0 33 -23.5 56.5T 680 800h -80v 80h -80v -160h 160v -200h 108l -38 -155q -23 -91 -98 -148t -172 -57q -116 0 -198 81t -82 197q 0 60 24.5 114t 69.5 96l 26 24v 208h -80Zm 254 -360Zm -54 80h 80l 6 -50q 8 -3 14.5 -7t 11.5 -9l 46 20 40 -68 -40 -30q 2 -8 2 -16t -2 -16l 40 -30 -40 -68 -46 20q -5 -5 -11.5 -9t -14.5 -7l -6 -50h -80l -6 50q -8 3 -14.5 7t -11.5 9l -46 -20 -40 68 40 30q -2 8 -2 16t 2 16l -40 30 40 68 46 -20q 5 5 11.5 9t 14.5 7l 6 50Zm 40 -100q -25 0 -42.5 -17.5T 420 440q 0 -25 17.5 -42.5T 480 380q 25 0 42.5 17.5T 540 440q 0 25 -17.5 42.5T 480 500Z",
        )
    }

    /** `database`（Material Symbols Outlined，Apache-2.0）。 */
    val Database: ImageVector by lazy {
        vector(
            "Database",
            960f,
            "M 480 840q -151 0 -255.5 -46.5T 120 680v -400q 0 -66 105.5 -113T 480 120q 149 0 254.5 47T 840 280v 400q 0 67 -104.5 113.5T 480 840Zm 0 -479q 89 0 179 -25.5T 760 281q -11 -29 -100.5 -55T 480 200q -91 0 -178.5 25.5T 200 281q 14 30 101.5 55T 480 361Zm 0 199q 42 0 81 -4t 74.5 -11.5q 35.5 -7.5 67 -18.5t 57.5 -25v -120q -26 14 -57.5 25t -67 18.5Q 600 432 561 436t -81 4q -42 0 -82 -4t -75.5 -11.5Q 287 417 256 406t -56 -25v 120q 25 14 56 25t 66.5 18.5Q 358 552 398 556t 82 4Zm 0 200q 46 0 93.5 -7t 87.5 -18.5q 40 -11.5 67 -26t 32 -29.5v -98q -26 14 -57.5 25t -67 18.5Q 600 632 561 636t -81 4q -42 0 -82 -4t -75.5 -11.5Q 287 617 256 606t -56 -25v 99q 5 15 31.5 29t 66.5 25.5q 40 11.5 88 18.5t 94 7Z",
        )
    }

    /** `hub`（Material Symbols Outlined，Apache-2.0）。 */
    val Hub: ImageVector by lazy {
        vector(
            "Hub",
            960f,
            "M 240 920q -50 0 -85 -35t -35 -85q 0 -50 35 -85t 85 -35q 14 0 26 3t 23 8l 57 -71q -28 -31 -39 -70t -5 -78l -81 -27q -17 25 -43 40t -58 15q -50 0 -85 -35T 0 380q 0 -50 35 -85t 85 -35q 50 0 85 35t 35 85v 8l 81 28q 20 -36 53.5 -61t 75.5 -32v -87q -39 -11 -64.5 -42.5T 360 120q 0 -50 35 -85t 85 -35q 50 0 85 35t 35 85q 0 42 -26 73.5T 510 236v 87q 42 7 75.5 32t 53.5 61l 81 -28v -8q 0 -50 35 -85t 85 -35q 50 0 85 35t 35 85q 0 50 -35 85t -85 35q -32 0 -58.5 -15T 739 445l -81 27q 6 39 -5 77.5T 614 620l 57 70q 11 -5 23 -7.5t 26 -2.5q 50 0 85 35t 35 85q 0 50 -35 85t -85 35q -50 0 -85 -35t -35 -85q 0 -20 6.5 -38.5T 624 728l -57 -71q -41 23 -87.5 23T 392 657l -56 71q 11 15 17.5 33.5T 360 800q 0 50 -35 85t -85 35ZM 120 420q 17 0 28.5 -11.5T 160 380q 0 -17 -11.5 -28.5T 120 340q -17 0 -28.5 11.5T 80 380q 0 17 11.5 28.5T 120 420Zm 120 420q 17 0 28.5 -11.5T 280 800q 0 -17 -11.5 -28.5T 240 760q -17 0 -28.5 11.5T 200 800q 0 17 11.5 28.5T 240 840Zm 240 -680q 17 0 28.5 -11.5T 520 120q 0 -17 -11.5 -28.5T 480 80q -17 0 -28.5 11.5T 440 120q 0 17 11.5 28.5T 480 160Zm 0 440q 42 0 71 -29t 29 -71q 0 -42 -29 -71t -71 -29q -42 0 -71 29t -29 71q 0 42 29 71t 71 29Zm 240 240q 17 0 28.5 -11.5T 760 800q 0 -17 -11.5 -28.5T 720 760q -17 0 -28.5 11.5T 680 800q 0 17 11.5 28.5T 720 840Zm 120 -420q 17 0 28.5 -11.5T 880 380q 0 -17 -11.5 -28.5T 840 340q -17 0 -28.5 11.5T 800 380q 0 17 11.5 28.5T 840 420ZM 480 120ZM 120 380Zm 360 120Zm 360 -120ZM 240 800Zm 480 0Z",
        )
    }

    /** `bar_chart`（Material Symbols Outlined，Apache-2.0）。 */
    val BarChart: ImageVector by lazy {
        vector(
            "BarChart",
            960f,
            "M 640 800v -280h 160v 280H 640Zm -240 0v -640h 160v 640H 400Zm -240 0v -440h 160v 440H 160Z",
        )
    }

    /** `receipt_long`（Material Symbols Outlined，Apache-2.0）。 */
    val ReceiptLong: ImageVector by lazy {
        vector(
            "ReceiptLong",
            960f,
            "M 240 880q -50 0 -85 -35t -35 -85v -120h 120v -560l 60 60 60 -60 60 60 60 -60 60 60 60 -60 60 60 60 -60 60 60 60 -60v 680q 0 50 -35 85t -85 35H 240Zm 480 -80q 17 0 28.5 -11.5T 760 760v -560H 320v 440h 360v 120q 0 17 11.5 28.5T 720 800ZM 360 360v -80h 240v 80H 360Zm 0 120v -80h 240v 80H 360Zm 320 -120q -17 0 -28.5 -11.5T 640 320q 0 -17 11.5 -28.5T 680 280q 17 0 28.5 11.5T 720 320q 0 17 -11.5 28.5T 680 360Zm 0 120q -17 0 -28.5 -11.5T 640 440q 0 -17 11.5 -28.5T 680 400q 17 0 28.5 11.5T 720 440q 0 17 -11.5 28.5T 680 480ZM 240 800h 360v -80H 200v 40q 0 17 11.5 28.5T 240 800Zm -40 0v -80 80Z",
        )
    }

    /** `file_download`（Material Symbols Outlined，Apache-2.0）。 */
    val FileDownload: ImageVector by lazy {
        vector(
            "FileDownload",
            24f,
            "M6 20q-.825 0-1.412-.587Q4 18.825 4 18v-3h2v3h12v-3h2v3q0 .825-.587 1.413Q18.825 20 18 20Zm6-4-5-5 1.4-1.45 2.6 2.6V4h2v8.15l2.6-2.6L17 11Z",
        )
    }

    /** `link`（Material Symbols Outlined，Apache-2.0）。 */
    val Link: ImageVector by lazy {
        vector(
            "Link",
            960f,
            "M 440 680H 280q -83 0 -141.5 -58.5T 80 480q 0 -83 58.5 -141.5T 280 280h 160v 80H 280q -50 0 -85 35t -35 85q 0 50 35 85t 85 35h 160v 80ZM 320 520v -80h 320v 80H 320Zm 200 160v -80h 160q 50 0 85 -35t 35 -85q 0 -50 -35 -85t -85 -35H 520v -80h 160q 83 0 141.5 58.5T 880 480q 0 83 -58.5 141.5T 680 680H 520Z",
        )
    }

    /** `bug_report`（Material Symbols Outlined，Apache-2.0）。 */
    val BugReport: ImageVector by lazy {
        vector(
            "BugReport",
            960f,
            "M 480 760q 66 0 113 -47t 47 -113v -160q 0 -66 -47 -113t -113 -47q -66 0 -113 47t -47 113v 160q 0 66 47 113t 113 47Zm -80 -120h 160v -80H 400v 80Zm 0 -160h 160v -80H 400v 80Zm 80 40Zm 0 320q -65 0 -120.5 -32T 272 720H 160v -80h 84q -3 -20 -3.5 -40t -0.5 -40h -80v -80h 80q 0 -20 0.5 -40t 3.5 -40h -84v -80h 112q 14 -23 31.5 -43t 40.5 -35l -64 -66 56 -56 86 86q 28 -9 57 -9t 57 9l 88 -86 56 56 -66 66q 23 15 41.5 34.5T 688 320h 112v 80h -84q 3 20 3.5 40t 0.5 40h 80v 80h -80q 0 20 -0.5 40t -3.5 40h 84v 80H 688q -32 56 -87.5 88T 480 840Z",
        )
    }

    /** `check_circle`（Material Symbols Outlined，Apache-2.0）。 */
    val CheckCircle: ImageVector by lazy {
        vector(
            "CheckCircle",
            960f,
            "m 424 -296 282 -282 -56 -56 -226 226 -114 -114 -56 56 170 170Zm 56 216q -83 0 -156 -31.5T 197 763q -54 -54 -85.5 -127T 80 480q 0 -83 31.5 -156T 197 197q 54 -54 127 -85.5T 480 80q 83 0 156 31.5T 763 197q 54 54 85.5 127T 880 480q 0 83 -31.5 156T 763 763q -54 54 -127 85.5T 480 880Zm 0 -80q 134 0 227 -93t 93 -227q 0 -134 -93 -227t -227 -93q -134 0 -227 93t -93 227q 0 134 93 227t 227 93Zm 0 -320Z",
        )
    }

    /** `error`（Material Symbols Outlined，Apache-2.0）。 */
    val Error: ImageVector by lazy {
        vector(
            "Error",
            960f,
            "M 480 680q 17 0 28.5 -11.5T 520 640q 0 -17 -11.5 -28.5T 480 600q -17 0 -28.5 11.5T 440 640q 0 17 11.5 28.5T 480 680Zm -40 -160h 80v -240h -80v 240Zm 40 360q -83 0 -156 -31.5T 197 763q -54 -54 -85.5 -127T 80 480q 0 -83 31.5 -156T 197 197q 54 -54 127 -85.5T 480 80q 83 0 156 31.5T 763 197q 54 54 85.5 127T 880 480q 0 83 -31.5 156T 763 763q -54 54 -127 85.5T 480 880Zm 0 -80q 134 0 227 -93t 93 -227q 0 -134 -93 -227t -227 -93q -134 0 -227 93t -93 227q 0 134 93 227t 227 93Zm 0 -320Z",
        )
    }

    /** `link_off`（Material Symbols Outlined，Apache-2.0）。 */
    val LinkOff: ImageVector by lazy {
        vector(
            "LinkOff",
            960f,
            "m 770 -302 -60 -62q 40 -11 65 -42.5t 25 -73.5q 0 -50 -35 -85t -85 -35H 520v -80h 160q 83 0 141.5 58.5T 880 480q 0 57 -29.5 105T 770 658ZM 634 520l -80 -80h 86v 80h -6ZM 792 904 56 168l 56 -56 736 736 -56 56ZM 440 680H 280q -83 0 -141.5 -58.5T 80 480q 0 -69 42 -123t 108 -71l 74 74h -24q -50 0 -85 35t -35 85q 0 50 35 85t 85 35h 160v 80ZM 320 520v -80h 65l 79 80H 320Z",
        )
    }

    /** `restart_alt`（Material Symbols Outlined，Apache-2.0）。 */
    val RestartAlt: ImageVector by lazy {
        vector(
            "RestartAlt",
            960f,
            "M 440 838q -121 -15 -200.5 -105.5T 160 520q 0 -66 26 -126.5T 260 288l 57 57q -38 34 -57.5 79T 240 520q 0 88 56 155.5T 440 758v 80Zm 80 0v -80q 87 -16 143.5 -83T 720 520q 0 -100 -70 -170t -170 -70h -3l 44 44 -56 56 -140 -140 140 -140 56 56 -44 44h 3q 134 0 227 93t 93 227q 0 121 -79.5 211.5T 520 838Z",
        )
    }

    /** `volunteer_activism`（Material Symbols Outlined，Apache-2.0）。 */
    val VolunteerActivism: ImageVector by lazy {
        vector(
            "VolunteerActivism",
            960f,
            "M 640 520 L 474 358 q -31 -30 -52.5 -66.5 T 400 212 q 0 -55 38.5 -93.5 T 532 80 q 32 0 60 13.5 t 48 36.5 q 20 -23 48 -36.5 t 60 -13.5 q 55 0 93.5 38.5 T 880 212 q 0 43 -21 79.5 T 807 358 L 640 520 Z m 0 -112 l 109 -107 q 19 -19 35 -40.5 t 16 -48.5 q 0 -22 -15 -37 t -37 -15 q -14 0 -26.5 5.5 T 700 182 l -60 72 l -60 -72 q -9 -11 -21.5 -16.5 T 532 160 q -22 0 -37 15 t -15 37 q 0 27 16 48.5 t 35 40.5 l 109 107 Z M 280 740 l 278 76 l 238 -74 q -5 -9 -14.5 -15.5 T 760 720 H 558 q -27 0 -43 -2 t -33 -8 l -93 -31 l 22 -78 l 81 27 q 17 5 40 8 t 68 4 q 0 -11 -6.5 -21 T 578 606 l -234 -86 h -64 v 220 Z M 40 880 v -440 h 304 q 7 0 14 1.5 t 13 3.5 l 235 87 q 33 12 53.5 42 t 20.5 66 h 80 q 50 0 85 33 t 35 87 v 40 L 560 900 l -280 -78 v 58 H 40 Z m 80 -80 h 80 v -280 h -80 v 280 Z m 520 -546 Z",
        )
    }

    /** `bolt`（Material Symbols Outlined，Apache-2.0）。 */
    val Bolt: ImageVector by lazy {
        vector(
            "Bolt",
            960f,
            "M 0 960 m 422 -232 l 207 -248 H 469 l 29 -227 l -185 267 h 139 l -30 208 Z M 320 880 l 40 -280 H 160 l 360 -520 h 80 l -40 320 h 240 L 400 880 h -80 Z m 151 -390 Z",
        )
    }

    /**
     * 品牌图形「轩」：像素字形矢量（用户提供的参考图 32×32 网格重建，去掉背景）。
     *
     * <p>双色扁平：底层整块剪影 `#03B5FF`（青），上层填充 `#595FB5`（紫），都用 evenOdd 挖孔，
     * 这样相邻边不会在抗锯齿时露白缝。与启动器图标前景 `ic_launcher_foreground.xml` 是同一份几何。
     * 它不是 Material Symbols，用法要 `tint = Color.Unspecified` 保留自带两色。</p>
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

    /** 960 视口的 Symbol（所有 Material Symbols 都是这个坐标系，y 已在生成时抬到 0..960）。 */
    private fun vector(name: String, viewport: Float, pathData: String): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = viewport,
            viewportHeight = viewport,
        ).apply {
            addPath(pathData = addPathNodes(pathData), fill = SolidColor(Color.Black))
        }.build()
}
