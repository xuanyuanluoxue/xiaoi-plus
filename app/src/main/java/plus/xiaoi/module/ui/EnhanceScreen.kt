/* SPDX-License-Identifier: GPL-3.0 */
package plus.xiaoi.module.ui

import android.content.SharedPreferences
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import plus.xiaoi.module.RootShell
import plus.xiaoi.module.core.config.ModelPreferences

/**
 * 配置页。
 *
 * 每个功能一行分段卡片：右侧开关管开关，开关左侧整行进二级页。
 * 行标题 titleMedium+Medium、说明 bodyMedium、行间 SegmentedGap(2dp)，模块间距 8dp。
 *
 * 原「设置」二级页已删除：本页底部只留一行「检查 Root」入口（不依赖模块配置，
 * prefs 读不到时也能用）；重启超级小爱在顶栏按钮。
 */
@Composable
fun EnhanceScreen(
    prefs: SharedPreferences?,
    reloadKey: Int,
    onOpen: (Detail) -> Unit,
    modifier: Modifier = Modifier,
    onMessage: (String) -> Unit,
) {
    // 模块配置读不到：只说明原因，不显示一堆点不动的开关；Root 检查仍可用。
    if (prefs == null) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ServiceMissingCard()
            RowGroup { RootRow(onMessage = onMessage) }
        }
        return
    }
    var token by remember(reloadKey) {
        mutableStateOf(prefs.getString(ModelPreferences.TOKEN, "").orEmpty())
    }
    // 配置的唯一真相在小爱侧：界面只能经 MCP 读。用 mutableState 承接，读完刷新。
    var cfgModel by remember { mutableStateOf("") }
    var cfgEnabled by remember { mutableStateOf(false) }
    var cfgBaseUrl by remember { mutableStateOf("") }
    var cfgApiKey by remember { mutableStateOf("") }
    var bridgeEnabled by remember { mutableStateOf(prefs.getBoolean(ModelPreferences.BRIDGE, false)) }
    val writeScope = rememberCoroutineScope()
    var memorySummary by remember { mutableStateOf("读取中…") }
    var usageSummary by remember { mutableStateOf("") }
    var bridgeSummary by remember { mutableStateOf("检查中…") }

    LaunchedEffect(token, reloadKey) {
        if (token.isEmpty()) {
            memorySummary = "需要先在 MCP 里生成令牌"
            bridgeSummary = "未启用"
            cfgModel = ""
            cfgEnabled = false
            cfgBaseUrl = ""
            cfgApiKey = ""
            return@LaunchedEffect
        }
        // 摘要行也要读 MCP 上的真实配置（读 prefs 会永远显示「未配置」）
        val e = BridgeRepo.editableConfig(token)
        cfgModel = e?.get("model") as? String ?: ""
        cfgEnabled = e?.get("enabled") as? Boolean ?: false
        cfgBaseUrl = e?.get("baseUrl") as? String ?: ""
        cfgApiKey = e?.get("apiKey") as? String ?: ""

        val mem = BridgeRepo.memory(token)
        memorySummary = if (mem.error.isNotEmpty()) mem.error
        else "${mem.sections.size} 个小节 · ${mem.chars} 字符"

        // 用量摘要：只显示本地 token 总数（详细在二级页）
        val u = BridgeRepo.usage(token, false)
        run {
            val rows = u?.get("local") as? List<*> ?: emptyList<Any?>()
            var total = 0L
            rows.forEach { row ->
                val m = row as? Map<*, *> ?: return@forEach
                total += (m["promptTokens"] as? Number)?.toLong() ?: 0L
                total += (m["completionTokens"] as? Number)?.toLong() ?: 0L
                total += (m["reasoningTokens"] as? Number)?.toLong() ?: 0L
            }
            usageSummary = if (total > 0) "本地累计 $total tokens" else ""
        }

        val snap = BridgeRepo.snapshot(token)
        bridgeSummary = if (snap.reachable) {
            // 尾部有「开关 + 箭头」，横向空间紧，这里把措辞压到一行能放下
            "可达 · ${snap.port} · ${snap.toolsReadonly.size} 个工具"
        } else {
            "不可达 · ${snap.error}"
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SectionLabel("配置项")
        RowGroup {
            // 两个开关行置顶（与主页一致：能直接切的放最上面），其余入口排在后面。
            SwitchEntryCard(
                index = 0,
                count = 4,
                icon = XiaoiIcons.Psychology,
                title = "第三方大模型",
                subtitle = if (cfgModel.isBlank()) "未配置 · 点此填端点与模型"
                else "$cfgModel · ${hostOf(cfgBaseUrl)}",
                checked = cfgEnabled,
                onCheckedChange = { on ->
                    if (on && (cfgBaseUrl.isBlank() || cfgModel.isBlank() || cfgApiKey.isBlank())) {
                        onMessage("先补齐参数")
                    } else if (!bridgeEnabled) {
                        onMessage("先打开 MCP")
                    } else {
                        writeScope.launch {
                            val err = BridgeRepo.setEnabled(token, on)
                            if (err == null) {
                                onMessage(if (on) "已开启，重启小爱生效" else "已关闭")
                            } else {
                                onMessage("保存失败：$err")
                            }
                        }
                    }
                },
                onOpen = { onOpen(Detail.Model) },
            )
            SwitchEntryCard(
                index = 1,
                count = 4,
                icon = XiaoiIcons.Hub,
                title = "MCP",
                subtitle = bridgeSummary,
                checked = bridgeEnabled,
                onCheckedChange = { on ->
                    // 通道自身的开关写在 App 侧 prefs 里，不经过 MCP——
                    // 否则「关掉 MCP」就等于「关掉改 MCP 的能力」。
                    val tok = if (on && token.isBlank()) newToken() else token
                    val ok = runCatching {
                        prefs.edit().apply {
                            if (tok != token) putString(ModelPreferences.TOKEN, tok)
                            putBoolean(ModelPreferences.BRIDGE, on)
                            putLong(ModelPreferences.REV, System.currentTimeMillis())
                        }.commit()
                    }.getOrDefault(false)
                    if (ok) {
                        bridgeEnabled = on
                        token = tok
                        onMessage(if (on) "已启用，重启小爱生效" else "已关闭，重启小爱生效")
                    } else {
                        onMessage("保存失败：无法写入配置")
                    }
                },
                onOpen = { onOpen(Detail.Mcp) },
            )
            EntryCard(
                index = 2,
                count = 4,
                icon = XiaoiIcons.Database,
                title = "记忆",
                subtitle = memorySummary,
                onClick = { onOpen(Detail.Memory) },
            )
            EntryCard(
                index = 3,
                count = 4,
                icon = XiaoiIcons.BarChart,
                title = "用量",
                subtitle = if (usageSummary.isBlank()) "第三方与官方的 token 消耗" else usageSummary,
                onClick = { onOpen(Detail.Usage) },
            )
        }

        SectionLabel("规划中")
        RowGroup {
            InfoCard(0, 3, "Skill", "把常用指令打包成可复用技能；缺编排与存储")
            InfoCard(1, 3, "更多 Agent 能力", "代问小爱、多轮 session、待办卡片；需绑小爱 CLI 通道")
            InfoCard(2, 3, "设备动作", "通知、打开应用；需先补幂等键与确认令牌")
        }

        RowGroup { RootRow(onMessage = onMessage) }
    }
}

/**
 * Root 检测入口：整页只有一行，点击即检查；结果既写回本行摘要，也经统一反馈
 * （超级岛）回报。检查进行中重复点击无效。
 */
@Composable
private fun RootRow(onMessage: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var summary by remember { mutableStateOf("确认模块是否已获得 root 权限") }
    EntryCard(
        index = 0,
        count = 1,
        icon = XiaoiIcons.ShieldCheck,
        title = "检查 Root",
        subtitle = if (busy) "检查中…" else summary,
        onClick = {
            if (!busy) {
                busy = true
                scope.launch {
                    val st = RootShell.check()
                    busy = false
                    // 未授权原因压成「结论 + 下一步」，保证塞得进岛标题的 22 字上限；
                    // 行摘要允许两行，但也用同一句短原因，避免硬切在半个词上。
                    val denied = when {
                        st is RootShell.State.Denied && st.reason.contains("授权") -> "请在授权框点允许"
                        st is RootShell.State.Denied && st.reason.contains("su") -> "没有可用的 su"
                        st is RootShell.State.Denied -> st.reason.take(12)
                        else -> ""
                    }
                    val msg = when (st) {
                        is RootShell.State.Granted -> "Root 已授权"
                        is RootShell.State.Denied -> "Root 未授权：$denied"
                        RootShell.State.Checking -> "正在检查 Root…"
                    }
                    summary = when (st) {
                        is RootShell.State.Granted -> "已授权"
                        is RootShell.State.Denied -> "未授权：$denied"
                        RootShell.State.Checking -> "正在检查…"
                    }
                    onMessage(msg)
                }
            }
        },
    )
}

/** 32 位十六进制随机令牌。 */
fun newToken(): String {
    val bytes = ByteArray(16)
    java.security.SecureRandom().nextBytes(bytes)
    val sb = StringBuilder(32)
    for (b in bytes) sb.append(String.format("%02x", b))
    return sb.toString()
}

/**
 * 只取 host（主机 + 端口），**连协议一起去掉**。
 *
 * 行说明被锁死成一行（见 `RowSupporting`）：原来带 `https://` 的写法一放进来就折行，
 * 把行撑高、开关被顶到标题行去。完整地址仍在二级页里。
 */
internal fun hostOf(url: String): String {
    if (url.isBlank()) return "未配置端点"
    val scheme = url.indexOf("://")
    val start = if (scheme >= 0) scheme + 3 else 0
    val end = url.indexOf('/', start)
    return if (end > 0) url.substring(start, end) else url.substring(start)
}
