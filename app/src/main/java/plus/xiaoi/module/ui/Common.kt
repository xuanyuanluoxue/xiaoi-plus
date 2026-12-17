/* SPDX-License-Identifier: GPL-3.0 */
package plus.xiaoi.module.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * 界面通用积木，严格按 Material 3 / md3e 规范走：
 *
 * - 分组卡用 `shapes.medium`（12dp）+ `surfaceContainerHighest` + 16dp 内边距；页内模块间距 8dp
 * - 列表行按官方分段形状排（`ListItemDefaults.segmentedShapes` + `SegmentedGap`），
 *   不手写圆角；底色仍用 `surfaceContainer` 以便和页面分开。
 *   `SegmentedRow` 自排 Row 而不是官方 `SegmentedListItem`：官方组件在说明折两行时
 *   会把左侧图标钉在标题行不居中——这是有记录的偏离；日志页仍用官方 `SegmentedListItem`
 * - 行标题 `titleMedium`(16) + Medium，说明 `bodyMedium`(14) + `onSurfaceVariant`
 * - 信息行是「标题 + 值」上下排，不是左标签右数值的表格
 * - 提示用带图标的圆角横幅（tonal 底），不用纯文本
 * - 空态是「大圆 + 图标 + 标题 + 说明」，整块居中
 */

/**
 * 分组卡片。
 *
 * 规格按官方 filled card 走（m3.material.io/components/cards/specs）：
 * 圆角 `shapes.medium`(12dp)、容器 `surfaceContainerHighest`、内边距 16dp。
 * 之前用的是 28dp + `surfaceContainer`，那是照抄系统设置页的观感，不是官方的值。
 */
@Composable
fun SectionCard(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    tone: CardTone = CardTone.Neutral,
    content: @Composable () -> Unit,
) {
    val colors = when (tone) {
        CardTone.Neutral -> CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        )
        CardTone.Warn -> CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
        )
        CardTone.Ok -> CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        )
    }
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = colors,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                if (subtitle != null) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            content()
        }
    }
}

enum class CardTone { Neutral, Warn, Ok }

/**
 * 带开关的一行（放在 `SectionCard` 内部用，不是列表行）。
 *
 * 三件事都交给官方 `ListItem`：
 * 1. 用 `checked + onCheckedChange` 重载，整行自带 toggleable 语义与热区；
 * 2. `Switch` 的 `onCheckedChange` 传 null —— 点击由整行处理，避免双触发；
 * 3. `ContentPadding` 左右清零：`ListItem` 默认 16dp 会和卡片的内边距叠加。
 *
 * ⚠️ 颜色必须把 `selected*` 也压成透明：`checked` 重载内部把 checked 当成 **selected**，
 * 开关一开，组件就会给整行涂 `selectedContainerColor`（`secondaryContainer`），
 * 在卡片里看起来像一块莫名的高亮底（真机踩过）。我们只是「开/关」，不是「选中」。
 */
@Composable
fun SwitchRow(
    headline: String,
    supporting: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    val scheme = MaterialTheme.colorScheme
    ListItem(
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        content = {
            // 官方 ItemLabelTextFont = bodyLarge
            Text(headline, style = MaterialTheme.typography.bodyLarge)
        },
        supportingContent = {
            Text(supporting, style = MaterialTheme.typography.bodyMedium)
        },
        trailingContent = { Switch(checked = checked, onCheckedChange = null, enabled = enabled) },
        colors = ListItemDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = scheme.onSurface,
            supportingContentColor = scheme.onSurfaceVariant,
            leadingContentColor = scheme.onSurfaceVariant,
            trailingContentColor = scheme.onSurfaceVariant,
            // 不画「选中」态：开关不是选中
            selectedContainerColor = Color.Transparent,
            selectedContentColor = scheme.onSurface,
            selectedSupportingContentColor = scheme.onSurfaceVariant,
            selectedLeadingContentColor = scheme.onSurfaceVariant,
            selectedTrailingContentColor = scheme.onSurfaceVariant,
            disabledContainerColor = Color.Transparent,
        ),
        contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp),
    )
}

/** 圆角提示横幅（tonal 底 + 前置图标）。 */
@Composable
fun InfoBanner(text: String, icon: ImageVector, warn: Boolean = false) {
    val container = if (warn) MaterialTheme.colorScheme.errorContainer
    else MaterialTheme.colorScheme.surfaceContainerHighest
    val content = if (warn) MaterialTheme.colorScheme.onErrorContainer
    else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(container, MaterialTheme.shapes.large)
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(20.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = content)
    }
}

/** 整块空态：大圆 + 图标 + 标题 + 说明（可带动作按钮）。 */
@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    body: String,
    action: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(
            modifier = Modifier
                .size(96.dp)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(40.dp),
            )
        }
        Text(
            title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
        Text(
            body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (action != null) action()
    }
}

/** 状态圆点 + 文案。 */
@Composable
fun StatusPill(on: Boolean, onText: String, offText: String, warnOnFalse: Boolean = true) {
    val color = when {
        on -> MaterialTheme.colorScheme.primary
        warnOnFalse -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Surface(color = color, shape = CircleShape, modifier = Modifier.size(10.dp)) {}
        Text(if (on) onText else offText, style = MaterialTheme.typography.titleSmall, color = color)
    }
}

/** 等宽小字，用于原始 JSON / 日志正文 / 命令。 */
@Composable
fun MonoText(text: String, modifier: Modifier = Modifier, color: Color? = null) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
        color = color ?: MaterialTheme.colorScheme.onSurface,
        modifier = modifier,
    )
}

/** 紧凑的一行键值（用于工具数、字符数这类密集信息）。 */
@Composable
fun KeyValueRow(label: String, value: String, mono: Boolean = false) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
                fontWeight = FontWeight.Medium,
            ),
        )
    }
}

/** 行内空态说明。 */
@Composable
fun EmptyHint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

// ------------------------------------------------------- 行（官方 segmented list）
//
// 用 material3 1.5.0 的 `SegmentedListItem`，不再手写圆角：
//
// - 形状交给 `ListItemDefaults.segmentedShapes(index, count)`：首/末行外侧 16dp、
//   中间行 4dp，按压/选中时还会自己变形（这些都由官方 token 决定）
// - 行间缝隙用 `ListItemDefaults.SegmentedGap`（2dp）
//
// 早先我们按 28/6dp 手搓过一版，那是 HyperOS 那类系统设置页的观感，**不是 Google 的值**
// （官方就是 16/4）。既然官方有 stable 组件，就别自己维护一套几何。

/** 行组容器：行间缝隙取官方 `SegmentedGap`（2dp）。 */
@Composable
fun RowGroup(content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        content()
    }
}

/**
 * 所有行卡片的统一外壳：形状仍取官方 `ListItemDefaults.segmentedShapes`，
 * 内部自己排 Row —— 官方 `SegmentedListItem` 在说明文字折成两行时会把图标钉在标题行，
 * 看起来偏高、不居中；这里用 `verticalAlignment = CenterVertically` 让图标始终与整行居中对齐。
 * 底色仍用 `surfaceContainer`（官方默认 `surface` 会和页面糊成一片，2dp 缝隙看不出来）。
 */
@Composable
internal fun SegmentedRow(
    index: Int,
    count: Int,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    headline: @Composable () -> Unit,
    supporting: (@Composable () -> Unit)? = null,
) {
    val shape = ListItemDefaults.segmentedShapes(index = index, count = count).shape
    val scheme = MaterialTheme.colorScheme
    val row: @Composable () -> Unit = {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // 图标自身按 24dp 画框（RowIcon）；这里不再固定 24dp，否则贡献者头像等大 leading 会被压小。
            leading?.let {
                Box(contentAlignment = Alignment.Center) { it() }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                headline()
                supporting?.invoke()
            }
            trailing?.let {
                Box(contentAlignment = Alignment.Center) { it() }
            }
        }
    }
    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier.fillMaxWidth(),
            shape = shape,
            color = scheme.surfaceContainer,
            contentColor = scheme.onSurface,
        ) { row() }
    } else {
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = shape,
            color = scheme.surfaceContainer,
            contentColor = scheme.onSurface,
        ) { row() }
    }
}

@Composable
private fun RowIcon(icon: ImageVector) {
    // 统一 24dp 画框：Tabler 图标内容约占 16–18 单位，视觉高度与相邻图标一致
    Icon(
        icon,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(24.dp),
    )
}

@Composable
private fun RowTitle(text: String) {
    // 行标题按项目 md3e 规范：titleMedium(16) + Medium（官方 bodyLarge 字重偏轻）
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Medium,
    )
}

/**
 * 行的说明文字。
 *
 * `maxLines` 默认 1：**带开关的行必须只有一行**。官方 `SegmentedListItem` 把 trailing
 * 内容对齐到标题行，行一旦被两行说明撑高（实测三行行高 96dp），开关就顶到标题那一行去，
 * 和同组其它开关行对不齐——真机实测同一组两个开关中心差了 20dp。
 * 说明写不下时截断加省略号，完整内容放二级页。
 */
@Composable
private fun RowSupporting(text: String, maxLines: Int = 1) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

/** 卡外的分组小标题。 */
@Composable
fun SectionLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 8.dp, top = 12.dp, bottom = 2.dp),
    )
}

/** 统一的展开/收起按钮：所有折叠区都用它，不再用 SwitchRow 充当展开开关。 */
@Composable
fun ExpandButton(
    expanded: Boolean,
    onToggle: () -> Unit,
    expandText: String,
    collapseText: String,
    modifier: Modifier = Modifier,
) {
    TextButton(
        onClick = onToggle,
        modifier = modifier.fillMaxWidth(),
    ) {
        Text(if (expanded) collapseText else expandText)
    }
}

/** 信息行：标题在上、值在下（长值要能换行，所以不做左右分栏）。只读信息行不带图标。 */
@Composable
fun InfoCard(index: Int, count: Int, title: String, value: String) {
    SegmentedRow(
        index = index,
        count = count,
        headline = { RowTitle(title) },
        // 信息行的值是正文而非辅助说明，允许折行（规划中那些长描述靠它）
        supporting = { RowSupporting(value, maxLines = 2) },
    )
}

/** 可点进行详情的行。 */
@Composable
fun EntryCard(
    index: Int,
    count: Int,
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    SegmentedRow(
        index = index,
        count = count,
        onClick = onClick,
        leading = { RowIcon(icon) },
        trailing = {
            Icon(
                XiaoiIcons.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp),
            )
        },
        headline = { RowTitle(title) },
        supporting = { RowSupporting(subtitle, maxLines = 2) },
    )
}

/**
 * 带开关的行：**开关自己消费点击，其余整行点进二级页**。
 *
 * 尾部同时给「开关 + 箭头」：开关是主控件，箭头负责告诉用户「这一行还能点进去」。
 * 只放开关不给箭头时，用户不知道点文字区能进二级页（实测反馈：以为点了没反应）；
 * 只放箭头不给开关时，又得进二级页才能开关。两个都放才符合这行的双动作语义。
 *
 * 顺序是 [开关][箭头]：箭头在最右侧，点它 = 点整行（进详情），不会被误当成开关的一部分。
 */
@Composable
fun SwitchEntryCard(
    index: Int,
    count: Int,
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onOpen: () -> Unit,
) {
    SegmentedRow(
        index = index,
        count = count,
        onClick = onOpen,
        leading = { RowIcon(icon) },
        trailing = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Switch(checked = checked, onCheckedChange = onCheckedChange)
                Icon(
                    XiaoiIcons.ChevronRight,
                    // 整行已经带「可点击」语义，箭头只是视觉提示，不重复朗读
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(24.dp),
                )
            }
        },
        headline = { RowTitle(title) },
        // 开关行锁死一行：两行说明会把行撑到三行高，开关随之上移、与同组对不齐
        supporting = { RowSupporting(subtitle, maxLines = 1) },
    )
}

/**
 * 只有开关、没有二级页的行（主页的「使用第三方模型」）。
 *
 * 为什么不再是裸 `SwitchRow` 浮在页面背景上：那样它既没有行底色，也没有按压时的形状变形，
 * 和上下的行组不是一套东西（真机上第一眼就不对）。这里复用同一套 `SegmentedRow`：
 * 整行可点即切换，尾部只放开关——没有二级页就不放箭头。
 */
@Composable
fun ToggleCard(
    index: Int,
    count: Int,
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    SegmentedRow(
        index = index,
        count = count,
        onClick = if (enabled) { { onCheckedChange(!checked) } } else null,
        trailing = { Switch(checked = checked, onCheckedChange = null, enabled = enabled) },
        headline = { RowTitle(title) },
        supporting = { RowSupporting(subtitle, maxLines = 1) },
    )
}

/**
 * 读不到模块配置时的说明卡。
 *
 * 为什么不再用整屏「等待…」挡住：作用域没勾、刚装完没重启、框架服务没起来，
 * 这些情况下用户仍然该能进来看看版本、适配列表。挡住整页只会让人以为模块坏了。
 * 这里只说原因和下一步，界面其余部分照常可用。
 */
@Composable
fun ServiceMissingCard() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Icon(
                XiaoiIcons.Error,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(28.dp),
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    "读不到模块配置 · 模块不可运行",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.error,
                )
                Text(
                    "多半是 Vector / LSPosed 里还没给本模块勾选「超级小爱」作用域，" +
                        "或刚安装/更新完还没重启。勾选并重启小爱后这里会自动恢复。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
