/* SPDX-License-Identifier: GPL-3.0 */
package plus.xiaoi.module.ui

import android.content.SharedPreferences
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import plus.xiaoi.module.core.config.ModelPreferences

/**
 * 主页：三个板块。
 *
 * <ol>
 *   <li>系统信息 + 当前模块核心信息（状态、模型、开关、调用量）</li>
 *   <li>GitHub 帮助（仓库 / 问题反馈）</li>
 *   <li>贡献人员（先只有作者）+「参与贡献」</li>
 * </ol>
 *
 * 刻意不再显示的东西（都还能在别处查到，或本来就没人看）：
 * 工具清单、只读/完整档工具数、提示词遥测、内核版本（移到「关于」）。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HomeScreen(
    prefs: SharedPreferences?,
    reloadKey: Int,
    modifier: Modifier = Modifier,
    onMessage: (String) -> Unit = {},
) {
    val token = prefs?.getString(ModelPreferences.TOKEN, "").orEmpty()
    var snapshot by remember { mutableStateOf<BridgeRepo.Snapshot?>(null) }
    var usage by remember { mutableStateOf<Map<*, *>?>(null) }

    // 下拉刷新：只重读 MCP 上的数据，不改任何配置（这里是只读页）。
    var refreshing by remember { mutableStateOf(false) }
    var refreshTick by remember { mutableIntStateOf(0) }
    // 只有「手动下拉」才去打上游账本并回提示；换页/重载沿用缓存值。
    var pulled by remember { mutableStateOf(false) }
    LaunchedEffect(token, reloadKey, refreshTick) {
        val manual = pulled
        val started = System.currentTimeMillis()
        snapshot = BridgeRepo.snapshot(token)
        // 看落盘聚合（range=all, seg=all）：重启小爱后内存账本为空，
        // 但记录目录里的历史用量仍在，主页不该显示「暂无记录」。
        usage = BridgeRepo.usageQuery(
            token = token,
            refresh = manual,
            range = "all",
            seg = "all",
            limit = 0,
        )
        if (manual) {
            // 本地读一次 MCP 只要几十毫秒：不兜一下时间，官方加载动画一闪就没了，
            // 用户看到的就是「刷了但什么也没发生」。
            val spent = System.currentTimeMillis() - started
            if (spent < 600) kotlinx.coroutines.delay(600 - spent)
            pulled = false
            refreshing = false
            val s = snapshot
            onMessage(
                when {
                    s == null -> "刷新失败：MCP 不可达"
                    !s.reachable -> "刷新失败：" + s.error.ifEmpty { "MCP 不可达" }
                    else -> "已刷新"
                },
            )
        }
    }

    // 模块配置读不到时也要能进页面：只说明原因，不拿整屏挡住。
    val body: @Composable () -> Unit = if (prefs == null) {
        {
            ServiceWaitCard()
            Spacer(Modifier.size(8.dp))
            GithubSection()
            Spacer(Modifier.size(8.dp))
            ContributorsSection()
        }
    } else {
        {
            when (val s = snapshot) {
                null -> LoadingCard()
                else -> if (!s.reachable) {
                    EmptyState(
                        icon = XiaoiIcons.LinkOff,
                        title = "MCP 不可达",
                        body = s.error.ifEmpty { "MCP 没开、令牌不对，或小爱进程还没启动。到「配置」检查开关与令牌。" },
                    )
                } else {
                    SystemSection(s, usage, token, onMessage)
                }
            }
            Spacer(Modifier.size(8.dp))
            GithubSection()
            Spacer(Modifier.size(8.dp))
            ContributorsSection()
        }
    }

    // 下拉刷新用官方的 PullToRefreshBox：指示器是 Material 3 的容器式加载圈，
    // 不是自己画的箭头/文字——规范只允许官方组件，动效也随组件走。
    // 下拉只是重读 MCP 上的数据（只读页），不会写配置。
    val pullState = rememberPullToRefreshState()
    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = {
            refreshing = true
            pulled = true
            refreshTick++
        },
        state = pullState,
        modifier = modifier.fillMaxSize(),
        indicator = {
            // 官方 M3 Expressive 加载指示器：几何体不断形变（不是自画的转圈箭头）。
            // 下拉时跟着距离浮现，松手后停在顶部一直转。
            val shown = if (refreshing) 1f else pullState.distanceFraction.coerceIn(0f, 1f)
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .graphicsLayer {
                        alpha = shown
                        translationY = size.height * 0.5f * shown
                    },
            ) {
                ContainedLoadingIndicator()
            }
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            body()
        }
    }
}

// ---------------------------------------------------------------- 板块一：系统信息

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SystemSection(
    s: BridgeRepo.Snapshot,
    usage: Map<*, *>?,
    token: String,
    onMessage: (String) -> Unit,
) {
    // 服务端报的 enabled 快照；热切换后立刻跟着变（不用重新拉整份快照）
    val cfg = s.config
    var enabled by remember(s) { mutableStateOf(cfg?.get("enabled") == true) }
    var switching by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    StatusBanner(
        ok = s.hooksOn && enabled,
        title = when {
            !s.hooksOn -> "模型重定向未安装"
            enabled -> "模型重定向已生效"
            else -> "已切回官方模型"
        },
        body = when {
            !s.hooksOn -> "配置未启用、版本不适配，或 SDK 未加载。到「配置」开启或补齐参数"
            enabled -> "小爱的请求正走第三方端点；关掉开关立刻回到官方模型，不用重启小爱"
            else -> "第三方配置已保存、重定向也已装上；打开开关后需要重启小爱，才会切回第三方模型"
        },
    )

    val model = (cfg?.get("model") as? String).orEmpty()
    val endpoint = (cfg?.get("endpointHost") as? String).orEmpty()

    // 开关放在这一组最上面：它是主页唯一的写操作，进主页先看到；
    // 和下面的信息行同组，不再像以前那样裸着浮在卡片外面（那是另一种组件，视觉上对不上）。
    val hasToggle = model.isNotEmpty()
    val rowCount = if (hasToggle) 4 else 3
    val infoBase = if (hasToggle) 1 else 0
    RowGroup {
        // 一键切换：改的是配置里的 enabled，每条请求现读；hook 始终装着，
        // 关掉时 safeOverride 返回 null → 走官方模型。
        // 实测只有「关」方向同进程内立即生效，「开」方向要重启小爱（见 docs/v1.0.md §4.3），
        // 所以这里按实测写文案，不承诺做不到的事。
        if (hasToggle) {
            ToggleCard(
                index = 0,
                count = rowCount,
                title = "使用第三方模型",
                subtitle = "关闭立刻回到官方模型；再打开需重启小爱生效",
                checked = enabled,
                enabled = !switching,
                onCheckedChange = { on ->
                    switching = true
                    scope.launch {
                        val err = BridgeRepo.setEnabled(token, on)
                        switching = false
                        if (err == null) {
                            enabled = on
                            onMessage(
                                if (on) "已开启，重启小爱生效"
                                else "已关闭，立即生效",
                            )
                        } else {
                            onMessage("切换失败：$err")
                        }
                    }
                },
            )
        }
        InfoCard(
            infoBase, rowCount,
            "当前模型",
            when {
                !enabled && model.isNotEmpty() -> "$model（已切回官方）"
                model.isNotEmpty() -> model
                else -> "（未配置）"
            },
        )
        InfoCard(infoBase + 1, rowCount, "端点", endpoint.ifEmpty { "（未配置）" })
        InfoCard(
            infoBase + 2, rowCount,
            "MCP",
            if (s.prefsWritable) "端口 ${s.port} · 可写" else "端口 ${s.port} · 不可写",
        )
    }

    // 调用量：第三方 / 路由（官方）分开，取落盘聚合的 bySource；
    // 第一次还没拉过上游账本时，官方模型回落到账本差值估算。
    val localTokens = localTotal(usage)
    val localCalls = localCalls(usage)
    val officialTokens = officialTotal(usage)
    val officialCalls = officialCalls(usage)
    val officialDelta = (usage?.get("officialDeltaEstimate") as? Number)?.toDouble() ?: 0.0
    SectionLabel("调用量")
    RowGroup {
        InfoCard(
            0, 2,
            "第三方模型",
            if (localCalls > 0) "${Numbers.calls(localCalls)} 次 · ${Numbers.tokens(localTokens)} tokens"
            else "暂无记录",
        )
        InfoCard(
            1, 2,
            "官方模型",
            when {
                officialCalls > 0 ->
                    "${Numbers.calls(officialCalls)} 次 · ${Numbers.tokens(officialTokens)} tokens"
                officialDelta > 0 -> "≈ ${Numbers.money(officialDelta)}（估算）"
                else -> "暂无记录"
            },
        )
    }

}

/** 某个来源的 token 总数：bySource 的 local（第三方）/ router（路由/官方）。 */
private fun sourceTotal(usage: Map<*, *>?, source: String): Long {
    val rows = usage?.get("bySource") as? List<*> ?: return 0L
    var total = 0L
    rows.forEach { row ->
        val m = row as? Map<*, *> ?: return@forEach
        if ((m["source"] as? String) != source) return@forEach
        total += (m["prompt"] as? Number)?.toLong() ?: 0L
        total += (m["completion"] as? Number)?.toLong() ?: 0L
        total += (m["reasoning"] as? Number)?.toLong() ?: 0L
    }
    return total
}

/** 某个来源的调用次数。 */
private fun sourceCalls(usage: Map<*, *>?, source: String): Long {
    val rows = usage?.get("bySource") as? List<*> ?: return 0L
    var calls = 0L
    rows.forEach { row ->
        val m = row as? Map<*, *> ?: return@forEach
        if ((m["source"] as? String) != source) return@forEach
        calls += (m["calls"] as? Number)?.toLong() ?: 0L
    }
    return calls
}

private fun localTotal(usage: Map<*, *>?): Long = sourceTotal(usage, "local")

private fun localCalls(usage: Map<*, *>?): Long = sourceCalls(usage, "local")

private fun officialTotal(usage: Map<*, *>?): Long = sourceTotal(usage, "router")

private fun officialCalls(usage: Map<*, *>?): Long = sourceCalls(usage, "router")

// ---------------------------------------------------------------- 板块二：GitHub

@Composable
private fun GithubSection() {
    val context = LocalContext.current
    SectionLabel("帮助与反馈")
    RowGroup {
        EntryCard(
            0, 2,
            XiaoiIcons.Link,
            "项目主页",
            "github.com/xuanyuanluoxue/xiaoi-plus",
        ) { Links.openRepo(context) }
        EntryCard(
            1, 2,
            XiaoiIcons.BugReport,
            "问题反馈",
            "新建 Issue，把日志和复现步骤附上",
        ) { Links.openNewIssue(context) }
    }
}

// ---------------------------------------------------------------- 板块三：贡献人员

@Composable
private fun ContributorsSection() {
    val context = LocalContext.current
    SectionLabel("贡献人员")
    RowGroup {
        ContributorRow(
            index = 0,
            count = 1,
            name = "轩辕落雪",
            role = "作者 / 维护者",
            url = Links.GITHUB_PROFILE,
        ) { Links.openProfile(context) }
    }
    Button(onClick = { Links.openRepo(context) }, modifier = Modifier.fillMaxWidth()) {
        Text("参与贡献")
    }
}

// ---------------------------------------------------------------- 小部件

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LoadingCard(text: String = "正在连接 MCP…") {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(24.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            LoadingIndicator()
            Text(text, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

/** 状态横幅：正常用 tonal 底；异常用中性底 + error 色的图标与标题。 */
@Composable
private fun StatusBanner(ok: Boolean, title: String, body: String) {
    val container = if (ok) MaterialTheme.colorScheme.secondaryContainer
    else MaterialTheme.colorScheme.surfaceContainerHighest
    val content = if (ok) MaterialTheme.colorScheme.onSecondaryContainer
    else MaterialTheme.colorScheme.onSurface
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = container, contentColor = content),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // 左边固定用品牌图形「轩」（自带两色，tint 用 Unspecified 保留原色）；
            // 状态好/坏靠下面的标题颜色和卡片底色区分。
            Icon(
                XiaoiIcons.Xuan,
                contentDescription = null,
                tint = Color.Unspecified,
                modifier = Modifier.size(32.dp),
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (ok) content else MaterialTheme.colorScheme.error,
                )
                Text(body, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/** 读不到模块配置时：先转 2 秒（框架绑定需要一点时间），再把原因写清楚。 */
@Composable
private fun ServiceWaitCard() {
    var waited by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(2000)
        waited = true
    }
    if (waited) ServiceMissingCard() else LoadingCard("正在读取模块配置…")
}
