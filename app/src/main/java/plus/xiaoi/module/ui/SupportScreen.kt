/* SPDX-License-Identifier: GPL-3.0 */
package plus.xiaoi.module.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import plus.xiaoi.module.R

/**
 * 支持（二级页）：两个赞助渠道 —— 爱发电、微信收款码。
 *
 * <p>为什么没有 GitHub Sponsors：本仓库那个账号没开通赞助计划，
 * `github.com/sponsors/&lt;user&gt;` 会把访客 302 回个人主页——那一行只会点出一堵墙，
 * 1.0.7 去掉了。哪天开通了，加回一行 `EntryCard` 即可（`Links.SPONSORS` 的常量还留着）。
 *
 * <p>为什么单开一页而不是在关于页塞三行：赞助是「用户主动想给」的行为，进来的人愿意多看
 * 一眼说明；而三行常驻关于页会把版本、数据这些常用信息挤到下面去。</p>
 *
 * <p>微信收款码直接铺在页内（不跳转、不让人先存图）：另一台手机对着屏幕就能扫。图是微信
 * 支付导出的收款海报，按原图比例给高度——否则 {@code Image} 会按像素内禀尺寸量高
 * （1325×1806 会量出一屏都放不下的高度）。</p>
 *
 * <p>本页不读模块配置（和设置页一样），模块没加载时也能进来看。</p>
 */
@Composable
fun SupportScreen(
    modifier: Modifier = Modifier,
    onMessage: (String) -> Unit = {},
) {
    val context = LocalContext.current

    // 跳转失败时说清楚是「链接打不开」而不是「赞助没成功」：把地址一起放出来，
    // 用户还能自己复制到浏览器（电脑上打开也一样）。
    fun open(url: String) {
        if (!Links.openUrl(context, url)) onMessage("打不开浏览器：$url")
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        InfoBanner(
            "小爱plus 完全免费、没有广告、不收集数据，维护靠业余时间。" +
                "如果它帮到了你，下面任一种方式都是支持。",
            XiaoiIcons.VolunteerActivism,
        )

        SectionLabel("在线赞助")
        RowGroup {
            EntryCard(
                index = 0,
                count = 1,
                icon = XiaoiIcons.ElectricBolt,
                title = "爱发电",
                subtitle = "afdian.com/a/chatxavier",
                onClick = { open(Links.AFDIAN) },
            )
        }

        SectionLabel("微信")
        SectionCard(
            title = "微信收款码",
            subtitle = "用另一台设备扫码，金额随意；备注里可以写你的 GitHub ID。",
        ) {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(R.drawable.sponsor_wechat),
                    contentDescription = "微信收款二维码",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .widthIn(max = 260.dp)
                        .fillMaxWidth()
                        // 原图 1325×1806，按原比例给高度：不写这一句就会被内禀尺寸撑满整屏
                        .aspectRatio(1325f / 1806f)
                        .clip(MaterialTheme.shapes.large),
                )
            }
        }

        InfoBanner(
            "赞助纯属自愿，也不解锁任何功能：所有人的模块能力完全一致。",
            XiaoiIcons.CheckCircle,
        )
    }
}
