/* SPDX-License-Identifier: GPL-3.0 */
package plus.xiaoi.module.ui

import android.content.SharedPreferences
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import plus.xiaoi.module.core.Contract
import plus.xiaoi.module.core.ToolCatalog
import plus.xiaoi.module.core.config.ModelPreferences
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 一次拉取的条数。落盘日志可能很多，用游标按页向前翻。 */
private const val LOG_LIMIT = 150

/**
 * 一条日志的「显示态」。
 *
 * <p>时间戳与级别在**拉取时**就拼成不可变字符串：日志行会被反复复用/重组，
 * 在 item 里现做 `SimpleDateFormat.format` + 字符串拼接是纯浪费（150 行 × 每帧）。</p>
 *
 * <p>id 跨进程唯一（`t-role-seq`），用作 LazyColumn 的 key；同一进程内 seq 仍单调。</p>
 */
private data class LogRow(
    val key: String,
    val seq: Long,
    val stamp: String,
    val level: String,
    val msg: String,
    val role: String,
)

/**
 * 日志（二级页，整屏）。
 *
 * <p>数据来自小爱进程里的记录目录 + 日志环（都经 MCP）：支持只看落盘 / 只看实时 / 合并，
 * 按级别、关键字、天数过滤，并可用游标向更早翻页。落盘日志在写入前已脱敏、截断。</p>
 *
 * <p>清空分两种：旧「清空本页显示」只动界面；新「清空落盘日志」会经 `xiaoai_records`
 * 走两步确认后删除记录目录里的日志文件（服务端闸门照旧生效）。</p>
 *
 * <p>列表用 `LazyColumn`（不是 `Column` + `verticalScroll`）：后者会把 150 条全部组合+测量，
 * 跟可见与否无关；lazy 只组合视口内的那几行。所以整页必须是 lazy，不能再套外层滚动。</p>
 */
@Composable
fun LogsScreen(
    prefs: SharedPreferences?,
    modifier: Modifier = Modifier,
    onMessage: (String) -> Unit = {},
) {
    val token = prefs?.getString(ModelPreferences.TOKEN, "").orEmpty()
    val scope = rememberCoroutineScope()

    var entries by remember { mutableStateOf<List<BridgeRepo.LogEntry>>(emptyList()) }
    var hasMore by remember { mutableStateOf(false) }
    var nextBefore by remember { mutableStateOf("") }
    var persisted by remember { mutableStateOf(false) }
    var persistReason by remember { mutableStateOf("") }
    var logError by remember { mutableStateOf("") }
    // 初值为 true：首帧还没拉到数据，直接显示读条，别闪一下「还没有日志」。
    var loading by remember { mutableStateOf(true) }
    var loadingMore by remember { mutableStateOf(false) }
    var auto by remember { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }
    var confirmClear by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }

    // 过滤条件
    var scopeFilter by remember { mutableStateOf(ToolCatalog.SCOPE_ALL) }
    var levelFilter by remember { mutableStateOf("") }
    var daysFilter by remember { mutableIntStateOf(Contract.RECORDS_LOGS_DAYS_DEFAULT) }
    var queryInput by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }

    LaunchedEffect(token, tick, scopeFilter, levelFilter, query, daysFilter) {
        loading = true
        val r = BridgeRepo.logsPage(
            token = token,
            scope = if (scopeFilter == ToolCatalog.SCOPE_ALL) "" else scopeFilter,
            level = levelFilter,
            q = query,
            days = daysFilter,
            before = "",
            limit = LOG_LIMIT,
        )
        entries = r.entries
        hasMore = r.hasMore
        nextBefore = r.nextBefore
        persisted = r.persisted
        persistReason = r.persistReason
        logError = r.error
        loading = false
    }
    // 自动刷新用 tick 驱动上面那个 LaunchedEffect：循环体只负责戳一下，
    // 关掉开关时 while 自然退出，不会留下多份并发拉取。
    LaunchedEffect(auto) {
        while (auto) {
            delay(3000)
            tick++
        }
    }

    // 拉取结果 → 显示态，只算一次；滚动、重组都不再碰日期格式化。
    val rows = remember(entries) {
        entries.asReversed().map {
            val key = if (it.id.isNotEmpty()) it.id else "${it.t}-${it.seq}"
            LogRow(key, it.seq, timeOf(it.t), it.level, it.msg, it.role)
        }
    }

    val recordSummary = when {
        entries.isEmpty() -> ""
        loading -> "刷新中…"
        else -> "${entries.size} 条 · 新的在上面" + if (hasMore) " · 可向前翻页" else ""
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { if (!clearing) confirmClear = false },
            title = { Text("清空已落盘日志？") },
            text = {
                Text(
                    "将删除记录目录里所有已保存的日志文件（本页显示同步清空）。"
                        + "用量与统计记录不受影响。",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        clearing = true
                        scope.launch {
                            val r = BridgeRepo.recordsClearLogs(token)
                            clearing = false
                            confirmClear = false
                            if (r.ok) {
                                entries = emptyList()
                                hasMore = false
                                nextBefore = ""
                                onMessage("已清空落盘日志")
                                tick++
                            } else {
                                onMessage(r.error.ifEmpty { "清空失败" })
                            }
                        }
                    },
                    enabled = !clearing,
                ) { Text(if (clearing) "清空中…" else "清空") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }, enabled = !clearing) { Text("取消") }
            },
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 4.dp),
        // 行与行之间用官方 SegmentedGap；板块之间靠 SectionLabel 自身的 12dp 上边距隔开。
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
    ) {
        if (prefs == null) item { ServiceMissingCard() }

        item { SectionLabel("筛选与持久化") }
        item {
            SectionCard(
                title = "过滤日志",
                subtitle = "落盘日志保留 ${Contract.RECORDS_LOGS_DAYS_DEFAULT} 天，落盘前已脱敏并截断到 " +
                    "${Contract.LOG_MSG_MAX_CHARS} 字符",
                modifier = Modifier.padding(top = 6.dp),
            ) {
                // 范围
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = scopeFilter == ToolCatalog.SCOPE_ALL,
                        onClick = { scopeFilter = ToolCatalog.SCOPE_ALL },
                        label = { Text("全部") },
                    )
                    FilterChip(
                        selected = scopeFilter == ToolCatalog.SCOPE_SAVED,
                        onClick = { scopeFilter = ToolCatalog.SCOPE_SAVED },
                        label = { Text("落盘") },
                    )
                    FilterChip(
                        selected = scopeFilter == ToolCatalog.SCOPE_LIVE,
                        onClick = { scopeFilter = ToolCatalog.SCOPE_LIVE },
                        label = { Text("实时") },
                    )
                }
                // 级别
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        XiaoiIcons.FilterList,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    listOf("" to "全部级别", "I" to "INFO", "W" to "WARN", "E" to "ERROR").forEach { (lv, label) ->
                        FilterChip(
                            selected = levelFilter == lv,
                            onClick = { levelFilter = lv },
                            label = { Text(label) },
                        )
                    }
                }
                // 关键字 + 天数
                OutlinedTextField(
                    value = queryInput,
                    onValueChange = { queryInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("关键字") },
                    singleLine = true,
                    leadingIcon = { Icon(XiaoiIcons.Search, contentDescription = null) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { query = queryInput.trim() }),
                )
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        XiaoiIcons.CalendarMonth,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    listOf(1, 3, 7, 30, 90).forEach { d ->
                        FilterChip(
                            selected = daysFilter == d,
                            onClick = { daysFilter = d },
                            label = { Text("${d}天") },
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = {
                            query = queryInput.trim()
                            tick++
                        },
                    ) { Text("查询") }
                    OutlinedButton(
                        onClick = {
                            queryInput = ""
                            query = ""
                            levelFilter = ""
                            scopeFilter = ToolCatalog.SCOPE_ALL
                            daysFilter = Contract.RECORDS_LOGS_DAYS_DEFAULT
                            tick++
                        },
                    ) { Text("重置") }
                    OutlinedButton(
                        onClick = {
                            query = queryInput.trim()
                            tick++
                        },
                    ) { Text("刷新") }
                }
                Text(
                    when {
                        loading -> "状态读取中…"
                        persisted -> "落盘已启用：日志写入记录目录，重启小爱后仍可查"
                        persistReason.isNotEmpty() -> "仅内存：${persistReason}"
                        else -> "仅内存（记录目录不可用）"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item { SectionLabel("刷新与清理") }
        item {
            SectionCard(
                title = "自动刷新与手动清理",
                subtitle = "自动每 3 秒拉一次；离开本页自动停止，不占小爱的资源",
                modifier = Modifier.padding(top = 6.dp),
            ) {
                SwitchRow(
                    headline = "自动刷新",
                    supporting = "关掉后只在你点「刷新」时更新",
                    checked = auto,
                    onCheckedChange = { auto = it },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            if (!persisted) {
                                onMessage("落盘未启用，没有可清空的日志文件")
                            } else {
                                confirmClear = true
                            }
                        },
                        enabled = persisted && !loading,
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error,
                        ),
                    ) {
                        Icon(XiaoiIcons.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text("清空落盘", modifier = Modifier.padding(start = 6.dp))
                    }
                    OutlinedButton(
                        onClick = {
                            if (entries.isEmpty()) {
                                onMessage("没有可清空的日志")
                            } else {
                                entries = emptyList()
                                hasMore = false
                                nextBefore = ""
                                onMessage("已清空本页显示")
                            }
                        },
                    ) { Text("清空本页") }
                }
            }
        }

        item { SectionLabel("运行记录") }
        when {
            token.isEmpty() -> item {
                EmptyHint("还没有访问令牌，到「配置 → MCP」生成一个")
            }
            logError.isNotEmpty() -> item { EmptyHint(logError) }
            entries.isEmpty() && loading -> item { LoadingLine() }
            entries.isEmpty() -> item {
                EmptyHint("还没有日志。重启小爱后这里会出现安装与注入记录。")
            }
            else -> {
                item {
                    Text(
                        recordSummary,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                    )
                }
                // key 用日志自身的唯一 id（t-role-seq），不用下标：
                // 新日志插到前面时，旧行不会因为下标变化被当成新 item 重建。
                itemsIndexed(rows, key = { _, r -> r.key }) { index, row ->
                    LogItem(row, index, rows.size)
                }
                if (hasMore) {
                    item {
                        Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                            if (loadingMore) {
                                LoadingLine()
                            } else {
                                OutlinedButton(
                                    onClick = {
                                        loadingMore = true
                                        scope.launch {
                                            val r = BridgeRepo.logsPage(
                                                token = token,
                                                scope = if (scopeFilter == ToolCatalog.SCOPE_ALL) "" else scopeFilter,
                                                level = levelFilter,
                                                q = query,
                                                days = daysFilter,
                                                before = nextBefore,
                                                limit = LOG_LIMIT,
                                            )
                                            if (r.error.isNotEmpty()) {
                                                onMessage(r.error)
                                            } else {
                                                entries = r.entries + entries
                                                hasMore = r.hasMore
                                                nextBefore = r.nextBefore
                                            }
                                            loadingMore = false
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                ) { Text("加载更早的日志") }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 日志行底色：与列表行一致，用 surfaceContainer 和页面背景分开。 */
@Composable
private fun rowColors() = ListItemDefaults.colors(
    containerColor = MaterialTheme.colorScheme.surfaceContainer,
)

/** 一条日志 = 一个官方分段行：上方是「#序 角色 时间 级别」，正文等宽。 */
@Composable
private fun LogItem(row: LogRow, index: Int, count: Int) {
    val levelColor = when (row.level) {
        "E" -> MaterialTheme.colorScheme.error
        "W" -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val roleText = if (row.role.isNotEmpty() && row.role != "main") " ${row.role}" else ""
    SegmentedListItem(
        shapes = ListItemDefaults.segmentedShapes(index = index, count = count),
        colors = rowColors(),
        overlineContent = {
            Text(
                "#${row.seq}$roleText  ${row.stamp}  ${row.level}",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = levelColor,
            )
        },
        content = {
            Text(
                row.msg,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurface,
            )
        },
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LoadingLine() {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        LoadingIndicator()
        Text(
            "读取中…",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private val timeFmt = SimpleDateFormat("MM-dd HH:mm:ss", Locale.ROOT)

private fun timeOf(ms: Long): String =
    if (ms <= 0) "-- --:--:--" else timeFmt.format(Date(ms))
