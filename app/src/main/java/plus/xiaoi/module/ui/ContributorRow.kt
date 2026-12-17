/* SPDX-License-Identifier: GPL-3.0 */
package plus.xiaoi.module.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 贡献人员一行：头像 + 名字 + 角色，整行可点（跳到个人主页）。
 *
 * <p>头像来自 GitHub（[Links.GITHUB_AVATAR]），下载一次后缓存在本地
 * （[AvatarCache]，cacheDir/avatars/），离线优先用缓存；下载失败或正在加载时
 * 回落成首字母圆标，界面不会出现空白。</p>
 */
@Composable
fun ContributorRow(
    index: Int,
    count: Int,
    name: String,
    role: String,
    url: String,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    var avatar by remember(name) { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(name) {
        val bitmap = withContext(Dispatchers.IO) {
            AvatarCache.load(context, name, Links.GITHUB_AVATAR)
        }
        avatar = bitmap?.asImageBitmap()
    }

    SegmentedRow(
        index = index,
        count = count,
        onClick = onClick,
        leading = { Avatar(name, avatar) },
        headline = {
            Text(
                name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium,
            )
        },
        supporting = {
            Text(
                role,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        trailing = {
            Text(
                url.substringAfter("github.com/"),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
    )
}

/** 头像：有缓存的 GitHub 图就用图，没有就画首字母圆标。 */
@Composable
private fun Avatar(name: String, bitmap: ImageBitmap?) {
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = "$name 的头像",
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape),
        )
        return
    }
    Box(
        modifier = Modifier
            .size(40.dp)
            .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = name.take(1),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
    }
}
