/* SPDX-License-Identifier: GPL-3.0 */
package plus.xiaoi.module.ui

import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import plus.xiaoi.module.core.Contract
import plus.xiaoi.module.core.config.ModelPreferences
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TreeMap
import kotlin.math.roundToInt

private const val USAGE_DETAIL_LIMIT = 20
private const val USAGE_CHART_BUCKETS = 30

private val RANGE_OPTIONS = listOf(
    "session" to "本次",
    "today" to "今天",
    "7d" to "7天",
    "30d" to "30天",
    "all" to "全部",
)

/** 一根柱子：同一时间桶里第三方与官方各自的 token（以及费用）。 */
private data class UsageBucket(
    val t: Long,
    val local: Long,
    val router: Long,
    val cost: Double,
) {
    val total: Long get() = local + router
}

/** 模型占比的一行。 */
private data class ModelShare(val model: String, val tokens: Long, val calls: Long)

/**
 * 「用量」页：token 消耗、趋势、模型占比、来源、费用参考、明细与记录设置。
 *
 * <p>四类数字分开显示，不合成一个「总花费」：</p>
 * <ul>
 *   <li><b>第三方模型</b>：启用第三方模型时按响应 usage 统计的 token（local 桶）</li>
 *   <li><b>官方模型</b>：使用官方/路由模型时按响应 usage 统计的 token（router 桶，兼容旧名 official）</li>
 *   <li><b>中转站额度</b>：中转站 /v1/usage 的已用与剩余金额（最权威，只有整账号总额）</li>
 *   <li><b>官方消耗估算</b>：按额度增长反推的差额（officialDeltaEstimate），仅供参考</li>
 * </ul>
 *
 * <p>聚合与序列由内核 usage_aggregate 完成，本页只把返回的数据画成 Material 3 组件。</p>
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun UsageCard(
    prefs: SharedPreferences,
    reloadKey: Int,
    onMessage: (String) -> Unit = {},
) {
    val token = prefs.getString(ModelPreferences.TOKEN, "").orEmpty()
    val scope = rememberCoroutineScope()

    var range by remember { mutableStateOf("session") }
    var tick by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }

    // 汇总
    var totalCalls by remember { mutableStateOf(0L) }
    var totalTokens by remember { mutableStateOf(0L) }
    var totalPrompt by remember { mutableStateOf(0L) }
    var totalCompletion by remember { mutableStateOf(0L) }
    var totalReasoning by remember { mutableStateOf(0L) }
    var totalCached by remember { mutableStateOf(0L) }
    var totalCost by remember { mutableStateOf(0.0) }
    var localRows by remember { mutableStateOf<List<Map<*, *>>>(emptyList()) }
    var routerRows by remember { mutableStateOf<List<Map<*, *>>>(emptyList()) }
    var buckets by remember { mutableStateOf<List<UsageBucket>>(emptyList()) }
    var modelShares by remember { mutableStateOf<List<ModelShare>>(emptyList()) }
    var modelRest by remember { mutableStateOf<ModelShare?>(null) }
    var modelTotal by remember { mutableStateOf(0L) }

    // 上游账本
    var upstreamUsed by remember { mutableStateOf(0.0) }
    var upstreamLeft by remember { mutableStateOf(-1.0) }
    var upstreamPlan by remember { mutableStateOf("") }
    var officialDelta by remember { mutableStateOf(0.0) }

    // 明细
    var detailRows by remember { mutableStateOf<List<Map<*, *>>>(emptyList()) }
    var detailHasMore by remember { mutableStateOf(false) }
    var detailCursor by remember { mutableStateOf("") }
    var loadingMore by remember { mutableStateOf(false) }

    // 记录管理
    var persisted by remember { mutableStateOf(false) }
    var persistReason by remember { mutableStateOf("") }
    var recordEnabled by remember { mutableStateOf<Map<String, Boolean>>(emptyMap()) }
    var recordRetention by remember { mutableStateOf<Map<String, Long>>(emptyMap()) }
    var currentSeg by remember { mutableStateOf<Map<*, *>?>(null) }
    var confirmClearUsage by remember { mutableStateOf(false) }
    var clearingUsage by remember { mutableStateOf(false) }

    fun segParam(): String = if (range == "session") "current" else "all"

    suspend fun load(refresh: Boolean) {
        loading = true
        error = ""
        val seg = if (range == "session") "current" else "all"
        val data = BridgeRepo.usageQuery(
            token = token,
            refresh = refresh,
            range = range,
            groupBy = "sourceModel",
            bucket = "day",
            seg = seg,
            limit = USAGE_DETAIL_LIMIT,
        )
        if (data == null) {
            error = if (token.isEmpty()) "需要先打开「MCP」" else "MCP 不可达"
            loading = false
            return
        }
        note = data["note"] as? String ?: ""
        totalCalls = numOf(data, "calls")
        totalTokens = numOf(data, "prompt") + numOf(data, "completion") + numOf(data, "reasoning")
        totalPrompt = numOf(data, "prompt")
        totalCompletion = numOf(data, "completion")
        totalReasoning = numOf(data, "reasoning")
        totalCached = numOf(data, "cached")
        totalCost = dblOf(data, "cost")

        // 按来源：用内核按所选范围/分段聚合出的 breakdown（重启后仍准确）；
        // 旧字段 local/router 来自内存账本，只给旧客户端兼容。
        val breakdownRows = (data["breakdown"] as? List<*>)
            ?.mapNotNull { it as? Map<*, *> }
            .orEmpty()
        localRows = breakdownRows.filter { (it["source"] as? String) == "local" }
        routerRows = breakdownRows.filter { (it["source"] as? String) == "router" }

        val up = data["upstream"] as? Map<*, *>
        upstreamUsed = dblOf(up, "used")
        upstreamLeft = if (up?.containsKey("remaining") == true) dblOf(up, "remaining") else -1.0
        upstreamPlan = up?.get("plan") as? String ?: ""
        val upErr = up?.get("error") as? String ?: ""
        if (upErr.isNotEmpty()) error = upErr
        officialDelta = dblOf(data, "officialDeltaEstimate")

        // 趋势：把 series（source 分桶）合并成每桶一行
        val series = data["series"] as? List<*> ?: emptyList<Any?>()
        val byBucket = TreeMap<Long, LongArray>()
        val costByBucket = TreeMap<Long, Double>()
        for (raw in series) {
            val row = raw as? Map<*, *> ?: continue
            val t = numOf(row, "t")
            val arr = byBucket.getOrPut(t) { LongArray(2) }
            val src = row["source"] as? String ?: ""
            val tokens = numOf(row, "prompt") + numOf(row, "completion") + numOf(row, "reasoning")
            if (src == "local") arr[0] += tokens else arr[1] += tokens
            costByBucket[t] = (costByBucket[t] ?: 0.0) + dblOf(row, "cost")
        }
        val allBuckets = byBucket.entries.map { e ->
            UsageBucket(e.key, e.value[0], e.value[1], costByBucket[e.key] ?: 0.0)
        }
        buckets = if (allBuckets.size > USAGE_CHART_BUCKETS) {
            allBuckets.takeLast(USAGE_CHART_BUCKETS)
        } else {
            allBuckets
        }

        // 模型占比：按模型名合并（breakdown 默认按 sourceModel 分组）
        val byModel = LinkedHashMap<String, LongArray>() // [tokens, calls]
        for (raw in breakdownRows) {
            val row = raw as? Map<*, *> ?: continue
            val rawModel = (row["model"] as? String).orEmpty()
            val name = rawModel.ifEmpty { "未知模型" }
            val arr = byModel.getOrPut(name) { LongArray(2) }
            arr[0] += numOf(row, "prompt") + numOf(row, "completion") + numOf(row, "reasoning")
            arr[1] += numOf(row, "calls")
        }
        val allShares = byModel.entries
            .map { ModelShare(it.key, it.value[0], it.value[1]) }
            .sortedByDescending { it.tokens }
        modelTotal = allShares.sumOf { it.tokens }
        modelShares = allShares.take(6)
        modelRest = if (allShares.size > 6) {
            val rest = allShares.drop(6)
            ModelShare("其他 ${rest.size} 个模型", rest.sumOf { it.tokens }, rest.sumOf { it.calls })
        } else {
            null
        }

        // 明细
        val detail = data["detail"] as? Map<*, *>
        val dRows = detail?.get("entries") as? List<*> ?: emptyList<Any?>()
        detailRows = dRows.mapNotNull { it as? Map<*, *> }
        detailHasMore = detail?.get("hasMore") == true
        detailCursor = (detail?.get("nextCursor") as? String).orEmpty()

        val pinfo = data["persisted"] as? Map<*, *>
        persisted = pinfo?.get("enabled") == true
        persistReason = (pinfo?.get("reason") as? String).orEmpty()

        // 记录设置（只读状态）
        val status = BridgeRepo.recordsStatus(token)
        val sdata = status.data
        val enabledMap = sdata?.get("enabled") as? Map<*, *>
        recordEnabled = buildMap {
            for (k in listOf("logs", "usage", "upstream", "stats")) {
                put(k, enabledMap?.get(k) == true)
            }
        }
        val retMap = sdata?.get("retention") as? Map<*, *>
        recordRetention = buildMap {
            if (retMap != null) {
                for ((k, v) in retMap) {
                    val key = k as? String ?: continue
                    if (v is Number) put(key, v.toLong())
                }
            }
        }
        val segs = sdata?.get("segments") as? List<*>
        currentSeg = segs?.lastOrNull() as? Map<*, *>
        loading = false
    }

    LaunchedEffect(token, reloadKey, range, tick) { load(false) }

    fun toggleRecord(key: String, value: Boolean) {
        scope.launch {
            val r = BridgeRepo.recordsSetEnabled(token, mapOf(key to value))
            if (r.ok) {
                recordEnabled = recordEnabled + (key to value)
                onMessage("已更新记录开关")
            } else {
                onMessage(r.error.ifEmpty { "更新失败" })
            }
        }
    }

    if (confirmClearUsage) {
        AlertDialog(
            onDismissRequest = { if (!clearingUsage) confirmClearUsage = false },
            title = { Text("清空用量记录？") },
            text = {
                Text("将删除已保存的全部用量明细与日汇总，并清空当前会话统计重新计数。日志不受影响。")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        clearingUsage = true
                        scope.launch {
                            val r = BridgeRepo.recordsClearUsage(token)
                            clearingUsage = false
                            confirmClearUsage = false
                            if (r.ok) {
                                onMessage("已清空用量记录")
                                tick++
                            } else {
                                onMessage(r.error.ifEmpty { "清空失败" })
                            }
                        }
                    },
                    enabled = !clearingUsage,
                ) { Text(if (clearingUsage) "清空中…" else "清空") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearUsage = false }, enabled = !clearingUsage) { Text("取消") }
            },
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionLabel("范围与刷新")
        SectionCard(
            title = "时间范围",
            subtitle = when {
                loading -> "读取中…"
                range == "session" -> "当前会话（切换模型或端点后重新开始，旧记录保留）"
                else -> "跨会话汇总已保存的记录（保留 ${Contract.RECORDS_USAGE_DAYS_DEFAULT} 天）"
            },
        ) {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                RANGE_OPTIONS.forEachIndexed { index, (value, label) ->
                    SegmentedButton(
                        selected = range == value,
                        onClick = { range = value },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = RANGE_OPTIONS.size),
                        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = { tick++ },
                    enabled = !loading,
                ) { Text(if (loading) "读取中…" else "刷新") }
                OutlinedButton(
                    onClick = { scope.launch { load(true) } },
                    enabled = !loading,
                ) { Text("刷新上游") }
            }
            Text(
                when {
                    persisted -> "已开启保存：重启后仍可查看用量"
                    persistReason.isNotEmpty() -> "仅本次运行有效：${persistReason}"
                    else -> "仅本次运行有效（记录目录不可用）"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (token.isEmpty()) {
            InfoBanner("还没有连接 MCP。打开「配置 → MCP」后这里才有数据。", XiaoiIcons.Link)
        } else if (error.isNotEmpty()) {
            InfoBanner(error, XiaoiIcons.Error, warn = true)
        }

        SectionLabel("总览")
        SectionCard(
            title = "合计",
            subtitle = if (loading) "读取中…"
            else "${Numbers.calls(totalCalls)} 次调用 · ${Numbers.tokens(totalTokens)} tokens",
        ) {
            if (totalCalls == 0L && !loading) {
                EmptyHint("还没有用量记录。和小爱对话后会自动统计。")
            } else {
                val scheme = MaterialTheme.colorScheme
                if (totalTokens > 0L) {
                    TokenCompositionBar(totalPrompt, totalCompletion, totalReasoning)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        CompositionRow(
                            label = "输入",
                            value = "${Numbers.tokens(totalPrompt)} · ${percentOf(totalPrompt, totalTokens)}%",
                            color = scheme.primary,
                        )
                        CompositionRow(
                            label = "输出",
                            value = "${Numbers.tokens(totalCompletion)} · ${percentOf(totalCompletion, totalTokens)}%",
                            color = scheme.tertiary,
                        )
                        if (totalReasoning > 0L) {
                            CompositionRow(
                                label = "思考",
                                value = "${Numbers.tokens(totalReasoning)} · ${percentOf(totalReasoning, totalTokens)}%",
                                color = scheme.secondary,
                            )
                        }
                    }
                } else {
                    KeyValueRow("输入", Numbers.tokens(totalPrompt))
                    KeyValueRow("输出", Numbers.tokens(totalCompletion))
                }
                if (totalCached > 0L || totalCost > 0.0) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (totalCached > 0L) KeyValueRow("缓存命中", Numbers.tokens(totalCached))
                        if (totalCost > 0.0) KeyValueRow("记录费用", Numbers.money(totalCost))
                    }
                }
            }
        }

        val maxBucketTokens = buckets.maxOfOrNull { it.total } ?: 0L
        SectionLabel("趋势")
        SectionCard(
            title = "按天 token",
            subtitle = if (buckets.isEmpty() || maxBucketTokens <= 0L) "暂无数据"
            else "${buckets.size} 个有记录的日子 · 峰值 ${Numbers.tokens(maxBucketTokens)} tokens",
        ) {
            if (buckets.isEmpty() || maxBucketTokens <= 0L) {
                EmptyHint("暂无趋势。产生用量后这里会按天显示 token 变化。")
            } else {
                ChartLegend(
                    items = listOf(
                        MaterialTheme.colorScheme.primary to "第三方",
                        MaterialTheme.colorScheme.tertiary to "官方",
                    ),
                )
                StackedTokenChart(buckets)
            }
        }
        if (totalCost > 0.0) {
            val maxBucketCost = buckets.maxOfOrNull { it.cost } ?: 0.0
            SectionCard(
                title = "按天费用",
                subtitle = if (maxBucketCost <= 0.0) "暂无数据" else "累计 ${Numbers.money(totalCost)}",
            ) {
                if (maxBucketCost <= 0.0) {
                    EmptyHint("暂无费用趋势。")
                } else {
                    SingleBarChart(
                        values = buckets.map { it.cost },
                        labels = buckets.map { it.t },
                        color = MaterialTheme.colorScheme.secondary,
                    )
                }
            }
        }

        if (modelShares.isNotEmpty()) {
            SectionLabel("模型占比")
            SectionCard(
                title = "按模型",
                subtitle = "合计 ${Numbers.tokens(modelTotal)} tokens",
            ) {
                val palette = modelShareColors()
                if (modelTotal > 0L) {
                    ModelShareBar(modelShares, modelRest, modelTotal, palette)
                }
                modelShares.forEachIndexed { index, share ->
                    ModelShareRow(
                        share = share,
                        fraction = fractionOf(share.tokens, modelTotal),
                        color = palette[index % palette.size],
                    )
                }
                modelRest?.let { rest ->
                    ModelShareRow(
                        share = rest,
                        fraction = fractionOf(rest.tokens, modelTotal),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        SectionLabel("按来源")
        SourceBlock(
            title = "第三方模型",
            rows = localRows,
            emptyText = "暂无记录。启用第三方模型并对话后会自动统计。",
        )
        SourceBlock(
            title = "官方模型",
            rows = routerRows,
            emptyText = "暂无记录。使用官方模型对话后会自动统计。",
        )

        SectionLabel("费用参考")
        SectionCard(
            title = "中转站额度",
            subtitle = if (upstreamPlan.isNotEmpty()) "套餐：$upstreamPlan" else "中转站账户",
        ) {
            if (upstreamUsed <= 0.0) {
                EmptyHint("尚未同步。点上方「刷新上游」拉取账户额度。")
            } else {
                KeyValueRow("已用", Numbers.money(upstreamUsed))
                if (upstreamLeft >= 0.0) {
                    KeyValueRow("剩余", Numbers.money(upstreamLeft))
                    QuotaBar(used = upstreamUsed, remaining = upstreamLeft)
                }
                Text(
                    "来自中转站账户总额，无法分摊到单次对话；含官方价，是最准确的金额。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        SectionCard(
            title = "官方消耗估算",
            subtitle = if (officialDelta <= 0.0) "暂无估算" else "≈ ${Numbers.money(officialDelta)}",
        ) {
            Text(
                "按账户额度增长反推，包含本机未统计到的消耗，仅供参考，不是精确账单。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        SectionLabel("最近明细")
        SectionCard(
            title = "逐条记录",
            subtitle = if (detailRows.isEmpty()) null else "最新在前 · 已显示 ${detailRows.size} 条",
        ) {
            if (detailRows.isEmpty()) {
                EmptyHint("暂无明细。记录用量后，这里会显示每次调用的时间、模型与 token 数，不保存对话内容。")
            } else {
                detailRows.forEach { row -> DetailRow(row) }
                if (detailHasMore) {
                    OutlinedButton(
                        onClick = {
                            loadingMore = true
                            scope.launch {
                                val more = BridgeRepo.usageDetailMore(
                                    token = token,
                                    range = range,
                                    seg = segParam(),
                                    cursor = detailCursor,
                                    limit = USAGE_DETAIL_LIMIT,
                                )
                                if (more == null) {
                                    onMessage("读取更多明细失败")
                                } else {
                                    val rows = more["entries"] as? List<*> ?: emptyList<Any?>()
                                    detailRows = detailRows + rows.mapNotNull { it as? Map<*, *> }
                                    detailHasMore = more["hasMore"] == true
                                    detailCursor = (more["nextCursor"] as? String).orEmpty()
                                }
                                loadingMore = false
                            }
                        },
                        enabled = !loadingMore,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(if (loadingMore) "读取中…" else "加载更多") }
                }
            }
        }

        SectionLabel("记录设置")
        SectionCard(
            title = "保存与保留",
            subtitle = "记录目录：xiaoi-plus/records（不含对话、提示词与回复正文）",
        ) {
            SwitchRow(
                headline = "日志",
                supporting = "运行日志，脱敏后按天分片",
                checked = recordEnabled["logs"] == true,
                onCheckedChange = { toggleRecord("logs", it) },
                enabled = persisted,
            )
            SwitchRow(
                headline = "用量明细",
                supporting = "token 消耗（只记数值与模型名）",
                checked = recordEnabled["usage"] == true,
                onCheckedChange = { toggleRecord("usage", it) },
                enabled = persisted,
            )
            SwitchRow(
                headline = "中转站额度",
                supporting = "记录已用与剩余金额",
                checked = recordEnabled["upstream"] == true,
                onCheckedChange = { toggleRecord("upstream", it) },
                enabled = persisted,
            )
            SwitchRow(
                headline = "调用统计",
                supporting = "MCP 工具调用次数（只记工具名）",
                checked = recordEnabled["stats"] == true,
                onCheckedChange = { toggleRecord("stats", it) },
                enabled = persisted,
            )
            val ret = recordRetention
            Text(
                "保留：日志 ${ret["logsDays"] ?: 7} 天（上限 " +
                    "${((ret["logsMaxBytes"] ?: 2097152L) / 1024L / 1024L)} MB）；" +
                    "用量 ${ret["usageDays"] ?: 90} 天（上限 ${Numbers.calls(ret["usageMaxRows"] ?: 20000L)} 行）；" +
                    "日汇总 ${ret["dailyDays"] ?: 366} 天；" +
                    "中转站额度 ${ret["upstreamDays"] ?: 90} 天（${Numbers.calls(ret["upstreamRows"] ?: 2000L)} 行）；" +
                    "统计 ${ret["statsDays"] ?: 120} 天",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            currentSeg?.let { seg ->
                val host = seg["host"] as? String ?: ""
                val model = seg["model"] as? String ?: ""
                val id = (seg["id"] as? Number)?.toLong() ?: 0L
                val startAt = (seg["startAt"] as? Number)?.toLong() ?: 0L
                Text(
                    "当前会话段 #$id" +
                        (if (host.isNotEmpty()) " · $host" else "") +
                        (if (model.isNotEmpty()) " · $model" else "") +
                        (if (startAt > 0) " · 始于 ${segmentTime(startAt)}" else ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            OutlinedButton(
                onClick = {
                    if (!persisted) onMessage("尚未开启记录保存") else confirmClearUsage = true
                },
                enabled = persisted && !clearingUsage,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.error,
                ),
            ) {
                Icon(XiaoiIcons.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                Text("清空用量记录", modifier = Modifier.padding(start = 6.dp))
            }
        }

        if (note.isNotEmpty()) {
            Text(
                note,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// ------------------------------------------------------------- 子组件

@Composable
private fun SourceBlock(title: String, rows: List<Map<*, *>>, emptyText: String) {
    val total = rows.sumOf { rowTokens(it) }
    val calls = rows.sumOf { numOf(it, "calls") }
    SectionCard(
        title = title,
        subtitle = if (rows.isEmpty()) null
        else "${Numbers.tokens(total)} tokens · ${Numbers.calls(calls)} 次调用",
    ) {
        if (rows.isEmpty()) {
            EmptyHint(emptyText)
        } else {
            rows.forEach { row -> SourceModelRow(row) }
        }
    }
}

@Composable
private fun SourceModelRow(row: Map<*, *>) {
    val model = (row["model"] as? String).orEmpty().ifEmpty { "未知模型" }
    val p = numOf(row, "prompt")
    val c = numOf(row, "completion")
    val r = numOf(row, "reasoning")
    val cached = numOf(row, "cached")
    val calls = numOf(row, "calls")
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                model,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                "${Numbers.calls(calls)} 次",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
        Text(
            buildString {
                append("输入 ${Numbers.tokens(p)} · 输出 ${Numbers.tokens(c)}")
                if (r > 0L) append(" · 思考 ${Numbers.tokens(r)}")
                if (cached > 0L) append(" · 缓存命中 ${Numbers.tokens(cached)}")
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun TokenCompositionBar(prompt: Long, completion: Long, reasoning: Long) {
    if (prompt + completion + reasoning <= 0L) return
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(10.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(scheme.outlineVariant),
    ) {
        if (prompt > 0L) {
            Box(
                modifier = Modifier
                    .weight(prompt.toFloat())
                    .fillMaxHeight()
                    .background(scheme.primary),
            )
        }
        if (completion > 0L) {
            Box(
                modifier = Modifier
                    .weight(completion.toFloat())
                    .fillMaxHeight()
                    .background(scheme.tertiary),
            )
        }
        if (reasoning > 0L) {
            Box(
                modifier = Modifier
                    .weight(reasoning.toFloat())
                    .fillMaxHeight()
                    .background(scheme.secondary),
            )
        }
    }
}

@Composable
private fun CompositionRow(label: String, value: String, color: Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.size(8.dp).background(color, CircleShape))
            Text(
                label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
        )
    }
}

@Composable
private fun modelShareColors(): List<Color> {
    val scheme = MaterialTheme.colorScheme
    return listOf(
        scheme.primary,
        scheme.tertiary,
        scheme.secondary,
        scheme.primary.copy(alpha = 0.55f),
        scheme.tertiary.copy(alpha = 0.55f),
        scheme.secondary.copy(alpha = 0.55f),
    )
}

@Composable
private fun ModelShareBar(
    shares: List<ModelShare>,
    rest: ModelShare?,
    total: Long,
    palette: List<Color>,
) {
    if (total <= 0L) return
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(10.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(scheme.outlineVariant),
    ) {
        shares.forEachIndexed { index, share ->
            if (share.tokens > 0L) {
                Box(
                    modifier = Modifier
                        .weight(share.tokens.toFloat())
                        .fillMaxHeight()
                        .background(palette[index % palette.size]),
                )
            }
        }
        if (rest != null && rest.tokens > 0L) {
            Box(
                modifier = Modifier
                    .weight(rest.tokens.toFloat())
                    .fillMaxHeight()
                    .background(scheme.onSurfaceVariant),
            )
        }
    }
}

@Composable
private fun QuotaBar(used: Double, remaining: Double) {
    val total = used + remaining
    if (used <= 0.0 || remaining < 0.0 || total <= 0.0) return
    val scheme = MaterialTheme.colorScheme
    val usedFraction = (used / total).toFloat().coerceIn(0f, 1f)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(10.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(scheme.outlineVariant),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(usedFraction)
                .fillMaxHeight()
                .background(scheme.primary),
        )
    }
}

@Composable
private fun ChartLegend(items: List<Pair<Color, String>>) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEach { (color, label) ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .width(10.dp)
                        .height(10.dp)
                        .background(color, RoundedCornerShape(2.dp)),
                )
                Text(
                    label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * 堆叠柱状图：每桶一根柱，底部是第三方（primary）、顶部是官方（tertiary）。
 * 高度按全局最大值归一；柱与柱之间按桶数收窄间距，日期刻度最多 5 个。
 */
@Composable
private fun StackedTokenChart(buckets: List<UsageBucket>) {
    val max = buckets.maxOfOrNull { it.total } ?: 0L
    if (max <= 0L) return
    val scheme = MaterialTheme.colorScheme
    val ticks = chartTicks(buckets.size)
    val barWidth = chartBarWidth(buckets.size)
    val gap = chartGap(buckets.size)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(gap),
        verticalAlignment = Alignment.Bottom,
    ) {
        buckets.forEachIndexed { index, bucket ->
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Column(
                    modifier = Modifier.width(barWidth).height(110.dp),
                    verticalArrangement = Arrangement.Bottom,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val routerH: Dp = (110f * (bucket.router.toFloat() / max.toFloat())).dp
                    val localH: Dp = (110f * (bucket.local.toFloat() / max.toFloat())).dp
                    if (bucket.router > 0L) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(if (routerH < 2.dp) 2.dp else routerH)
                                .background(
                                    scheme.tertiary,
                                    RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp),
                                ),
                        )
                    }
                    if (bucket.local > 0L) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(if (localH < 2.dp) 2.dp else localH)
                                .background(
                                    scheme.primary,
                                    if (bucket.router > 0L) RoundedCornerShape(0.dp)
                                    else RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp),
                                ),
                        )
                    }
                }
                Text(
                    text = if (index in ticks) bucketLabel(bucket.t).ifEmpty { " " } else " ",
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.wrapContentWidth(unbounded = true),
                )
            }
        }
    }
}

/** 单色柱状图（按天费用用）。 */
@Composable
private fun SingleBarChart(
    values: List<Double>,
    labels: List<Long>,
    color: Color,
) {
    val max = values.maxOrNull() ?: 0.0
    if (max <= 0.0) return
    val ticks = chartTicks(values.size)
    val barWidth = chartBarWidth(values.size)
    val gap = chartGap(values.size)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(gap),
        verticalAlignment = Alignment.Bottom,
    ) {
        values.forEachIndexed { index, v ->
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Column(
                    modifier = Modifier.width(barWidth).height(110.dp),
                    verticalArrangement = Arrangement.Bottom,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val h: Dp = (110f * (v.toFloat() / max.toFloat())).dp
                    if (v > 0.0) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(if (h < 2.dp) 2.dp else h)
                                .background(color, RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp)),
                        )
                    }
                }
                Text(
                    text = if (index in ticks) bucketLabel(labels.getOrElse(index) { 0L }).ifEmpty { " " } else " ",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.wrapContentWidth(unbounded = true),
                )
            }
        }
    }
}

@Composable
private fun ModelShareRow(share: ModelShare, fraction: Float, color: Color) {
    val frac = fraction.coerceIn(0f, 1f)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(Modifier.size(8.dp).background(color, CircleShape))
                Text(
                    share.model,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                "${Numbers.tokens(share.tokens)} · ${share.calls} 次 · ${(frac * 100f).roundToInt()}%",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .background(MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(3.dp)),
        ) {
            if (frac > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(frac)
                        .fillMaxHeight()
                        .background(color, RoundedCornerShape(3.dp)),
                )
            }
        }
    }
}

@Composable
private fun DetailRow(row: Map<*, *>) {
    val src = row["source"] as? String ?: ""
    val sourceLabel = when (src) {
        "local" -> "第三方"
        "router", "official" -> "官方"
        "upstream" -> "上游"
        else -> src.ifEmpty { "未知" }
    }
    val model = (row["model"] as? String).orEmpty().ifEmpty { "未知模型" }
    val tokens = numOf(row, "prompt") + numOf(row, "completion") + numOf(row, "reasoning")
    val t = numOf(row, "t")
    Text(
        "${detailTime(t)} · $sourceLabel · $model · ${Numbers.tokens(tokens)} tokens",
        style = MaterialTheme.typography.bodySmall,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

// ------------------------------------------------------------- 小工具

private fun numOf(m: Map<*, *>?, key: String): Long = (m?.get(key) as? Number)?.toLong() ?: 0L

private fun dblOf(m: Map<*, *>?, key: String): Double = (m?.get(key) as? Number)?.toDouble() ?: 0.0

private fun rowTokens(row: Map<*, *>): Long =
    numOf(row, "prompt") + numOf(row, "completion") + numOf(row, "reasoning")

private fun percentOf(part: Long, whole: Long): Int =
    if (whole <= 0L) 0 else ((part.toDouble() / whole.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)

private fun fractionOf(part: Long, whole: Long): Float =
    if (whole <= 0L) 0f else (part.toFloat() / whole.toFloat()).coerceIn(0f, 1f)

private fun chartBarWidth(count: Int): Dp = when {
    count <= 8 -> 24.dp
    count <= 16 -> 10.dp
    else -> 6.dp
}

private fun chartGap(count: Int): Dp = if (count > 20) 2.dp else 4.dp

private fun chartTicks(count: Int): Set<Int> {
    if (count <= 0) return emptySet()
    if (count <= 5) return (0 until count).toSet()
    val maxTicks = if (count <= 10) 4 else 5
    val step = (count - 1).toFloat() / (maxTicks - 1)
    val ticks = LinkedHashSet<Int>()
    for (i in 0 until maxTicks) {
        ticks.add((i * step).roundToInt().coerceIn(0, count - 1))
    }
    return ticks
}

private val bucketFmt = SimpleDateFormat("MM-dd", Locale.ROOT)
private val detailFmt = SimpleDateFormat("MM-dd HH:mm", Locale.ROOT)
private val segmentFmt = SimpleDateFormat("MM-dd HH:mm", Locale.ROOT)

private fun bucketLabel(t: Long): String = if (t <= 0) "" else bucketFmt.format(Date(t))

private fun detailTime(t: Long): String = if (t <= 0) "--" else detailFmt.format(Date(t))

private fun segmentTime(t: Long): String = segmentFmt.format(Date(t))
