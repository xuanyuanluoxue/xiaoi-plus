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
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import plus.xiaoi.module.core.config.ModelPreferences

/**
 * 增强页。
 *
 * 每个功能一行卡片：右侧开关管开关，开关左侧整行进二级页。
 * 列表按 M3 Expressive：一行一张卡、8dp 间隔、标题 titleLarge。
 */
@Composable
fun EnhanceScreen(
    prefs: SharedPreferences?,
    reloadKey: Int,
    onOpen: (Detail) -> Unit,
    modifier: Modifier = Modifier,
    onMessage: (String) -> Unit,
) {
    // 模块配置读不到：只说明原因，不显示一堆点不动的开关。
    if (prefs == null) {
        Column(
            modifier = modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 4.dp),
        ) {
            ServiceMissingCard()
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
        SectionLabel("增强项")
        RowGroup {
            SwitchEntryCard(
                index = 0,
                count = 6,
                icon = XiaoiIcons.Psychology,
                title = "第三方大模型",
                subtitle = if (cfgModel.isBlank()) "未配置 · 点此填端点与模型"
                else "$cfgModel · ${hostOf(cfgBaseUrl)}",
                checked = cfgEnabled,
                onCheckedChange = { on ->
                    if (on && (cfgBaseUrl.isBlank() || cfgModel.isBlank() || cfgApiKey.isBlank())) {
                        onMessage("参数没填完，先进详情页补齐")
                    } else if (!bridgeEnabled) {
                        onMessage("先打开「MCP」——配置只能经它写入")
                    } else {
                        writeScope.launch {
                            val err = BridgeRepo.setEnabled(token, on)
                            if (err == null) {
                                onMessage(if (on) "已开启" else "已关闭，回到官方模型")
                            } else {
                                onMessage("保存失败：$err")
                            }
                        }
                    }
                },
                onOpen = { onOpen(Detail.Model) },
            )
            EntryCard(
                index = 1,
                count = 6,
                icon = XiaoiIcons.Link,
                title = "模型测试",
                subtitle = "发一次最小请求，验当前模型",
                onClick = { onOpen(Detail.ModelTest) },
            )
            EntryCard(
                index = 2,
                count = 6,
                icon = XiaoiIcons.Database,
                title = "记忆",
                subtitle = memorySummary,
                onClick = { onOpen(Detail.Memory) },
            )
            SwitchEntryCard(
                index = 3,
                count = 6,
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
                index = 4,
                count = 6,
                icon = XiaoiIcons.BarChart,
                title = "用量",
                subtitle = if (usageSummary.isBlank()) "第三方与官方的 token 消耗" else usageSummary,
                onClick = { onOpen(Detail.Usage) },
            )
            EntryCard(
                index = 5,
                count = 6,
                icon = XiaoiIcons.Bolt,
                title = "超级岛测试",
                subtitle = "投一条岛，验 MCP 能不能触发",
                onClick = { onOpen(Detail.IslandTest) },
            )
        }

        SectionLabel("规划中")
        RowGroup {
            InfoCard(0, 3, "Skill", "把常用指令打包成可复用技能；缺编排与存储")
            InfoCard(1, 3, "更多 Agent 能力", "代问小爱、多轮 session、待办卡片；需绑小爱 CLI 通道")
            InfoCard(2, 3, "设备动作", "通知、打开应用；需先补幂等键与确认令牌")
        }
    }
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
