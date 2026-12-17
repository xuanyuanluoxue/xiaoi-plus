/* SPDX-License-Identifier: GPL-3.0 */
package plus.xiaoi.module.ui

import android.content.SharedPreferences
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import plus.xiaoi.module.core.Contract
import plus.xiaoi.module.core.config.ModelPreferences

/**
 * 「配置 → MCP → 超级岛」折叠板块的内容（默认收起，展开后才组合并发起探测）。
 *
 * <p>按任务顺序排成五张同级卡片：</p>
 * <ol>
 *   <li><b>设备能力</b>：系统岛开关、焦点通知协议与权限、小爱 {@code super_island} 渠道、通知权限；
 *       有阻塞项会标红。</li>
 *   <li><b>投递测试</b>：用小爱自己的岛渠道发一条；同一个 id 再发就是更新那一条。</li>
 *   <li><b>投递结果</b>：显示投递回执与参数原文。</li>
 *   <li><b>高级 JSON</b>：默认收起；展开后可编辑 {@code miui.focus.param} 原文，
 *       并选择是否用这段 JSON 投递（未开自定义时仍由标题/正文现构）。</li>
 *   <li><b>官方说明</b>：内核带回的字段说明与文档地址。</li>
 * </ol>
 *
 * <p>界面不说「已显示」：系统不回传 {@code visible}（恒为 unknown），看见了就是看见了。</p>
 */
@Composable
fun IslandTestScreen(
    prefs: SharedPreferences,
    onMessage: (String) -> Unit,
) {
    val token = prefs.getString(ModelPreferences.TOKEN, "").orEmpty()
    val scope = rememberCoroutineScope()

    var probe by remember { mutableStateOf<Map<*, *>?>(null) }
    var probing by remember { mutableStateOf(true) }
    var title by remember { mutableStateOf("小爱plus") }
    var text by remember { mutableStateOf("超级岛测试") }
    var islandId by remember { mutableStateOf("test") }
    var useRaw by remember { mutableStateOf(false) }
    // 两条路都留着：小爱自己的通知工具是「普通通知 + super_island 渠道」，不带 focus 参数。
    var focusStyle by remember { mutableStateOf(true) }
    var raw by remember { mutableStateOf("") }
    // 内核给的官方样例与说明：进页面就预填，用户不用自己拼 JSON
    var sample by remember { mutableStateOf("") }
    var spec by remember { mutableStateOf("") }
    var docUrl by remember { mutableStateOf("") }
    var showSpec by remember { mutableStateOf(false) }
    var jsonOpen by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Map<*, *>?>(null) }

    /** 把 probe 回来的内核数据吸收进界面状态（样例只在第一次预填，不覆盖用户改过的）。 */
    fun absorb(p: Map<*, *>?) {
        spec = (p?.get("spec") as? String).orEmpty()
        docUrl = (p?.get("docUrl") as? String).orEmpty()
        val s = (p?.get("sampleParam") as? String).orEmpty()
        if (s.isNotBlank()) {
            sample = s
            if (raw.isBlank()) raw = s
        }
    }

    fun run(op: String) {
        if (token.isBlank()) {
            onMessage("先打开 MCP")
            return
        }
        busy = true
        scope.launch {
            val r = BridgeRepo.island(
                token = token,
                op = op,
                id = islandId.trim(),
                title = if (op == "probe") "" else title.trim(),
                text = if (op == "probe") "" else text.trim(),
                rawParam = if (op == "show" && useRaw) raw.trim() else "",
                style = if (focusStyle) "focus" else "plain",
            )
            busy = false
            if (r.error.isNotEmpty()) {
                onMessage(r.error)
            } else {
                result = r.payload
                if (op == "probe") {
                    probe = r.payload
                    absorb(r.payload)
                }
            }
        }
    }

    LaunchedEffect(token) {
        probing = true
        val r = BridgeRepo.island(token, op = "probe")
        probe = r.payload
        absorb(r.payload)
        probing = false
        if (r.error.isNotEmpty() && token.isNotBlank()) onMessage(r.error)
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // ------------------------------------------------------------ 设备能力
        SectionCard(
            title = "设备能力",
            subtitle = when {
                probing -> "正在探测…"
                token.isBlank() -> "先打开「MCP」填入令牌，才能探测"
                else -> "标红项需要先处理；都正常再投递测试"
            },
        ) {
            val p = probe
            if (p == null) {
                when {
                    probing -> EmptyHint("正在探测设备能力…")
                    token.isBlank() -> InfoBanner(
                        text = "先打开「MCP」并填入令牌，岛要经它触发",
                        icon = XiaoiIcons.LinkOff,
                        warn = true,
                    )
                    else -> InfoBanner(
                        text = "没读到设备能力，点下面「重新探测」再试一次",
                        icon = XiaoiIcons.Error,
                        warn = true,
                    )
                }
            } else {
                val islandOn = p["deviceIslandEnabled"] == true
                val protocol = (p["focusProtocol"] as? Number)?.toInt() ?: 0
                val protocolOld = protocol in 1..2
                val focusPerm = (p["focusPermission"] as? String).orEmpty()
                val focusDenied = focusPerm == "denied"
                val channelOk = p["channelExists"] == true
                val notifOn = p["notificationsEnabled"] == true
                // 会挡住上岛的情况都算阻塞项：开关、协议过旧、通知被关、缺岛渠道、焦点权限被拒
                val blocked = !islandOn || protocolOld || !notifOn || !channelOk || focusDenied

                when {
                    blocked -> StatusPill(
                        on = false,
                        onText = "",
                        offText = "有阻塞项，先处理下方标红项",
                        warnOnFalse = true,
                    )
                    focusPerm == "granted" -> StatusPill(
                        on = true,
                        onText = "已具备上岛条件，可以投递测试",
                        offText = "",
                        warnOnFalse = true,
                    )
                    else -> StatusPill(
                        on = false,
                        onText = "",
                        offText = "焦点权限查不到，投递后以屏幕为准",
                        warnOnFalse = false,
                    )
                }

                CapabilityRow(
                    label = "系统岛开关",
                    value = if (islandOn) "已开启" else "未开启",
                    ok = islandOn,
                )
                CapabilityRow(
                    label = "焦点通知协议",
                    value = (p["focusProtocol"] as? Number)?.toString().orEmpty().ifBlank { "—" } +
                        " · " + (p["focusProtocolMeaning"] as? String).orEmpty().ifBlank { "未知" },
                    ok = when {
                        protocolOld -> false
                        protocol >= 3 -> true
                        else -> null
                    },
                )
                CapabilityRow(
                    label = "焦点通知权限",
                    value = when (focusPerm) {
                        "granted" -> "已开启（能上岛）"
                        "denied" -> "已关闭（会退化成普通通知）"
                        else -> "查不到"
                    },
                    ok = when (focusPerm) {
                        "granted" -> true
                        "denied" -> false
                        else -> null
                    },
                )
                CapabilityRow(
                    label = "小爱岛渠道",
                    value = if (channelOk) {
                        "super_island · 重要度 " + p["channelImportance"]
                    } else {
                        "没有（会退回自建渠道，系统不认）"
                    },
                    ok = channelOk,
                )
                CapabilityRow(
                    label = "通知权限",
                    value = if (notifOn) "已允许" else "被关掉了",
                    ok = notifOn,
                )
                CapabilityRow(
                    label = "宿主包名",
                    value = (p["app"] as? String).orEmpty().ifBlank { "—" },
                    ok = null,
                    mono = true,
                )

                val note = (p["note"] as? String).orEmpty()
                if (note.isNotEmpty()) {
                    InfoBanner(
                        text = note,
                        icon = if (blocked) XiaoiIcons.Error else XiaoiIcons.CheckCircle,
                        warn = blocked,
                    )
                }
            }
            OutlinedButton(
                onClick = { run("probe") },
                enabled = !probing && !busy,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (probing) "探测中…" else "重新探测") }
        }

        // ------------------------------------------------------------ 投递测试
        SectionCard(
            title = "投递测试",
            subtitle = "同一个 id 再发就是更新那一条，不会叠出多条",
        ) {
            OutlinedTextField(
                value = title,
                onValueChange = { title = it.take(Contract.NOTIFY_ISLAND_TITLE_MAX) },
                label = { Text("标题（岛上大字）") },
                singleLine = true,
                supportingText = {
                    Text("${title.length} / ${Contract.NOTIFY_ISLAND_TITLE_MAX}")
                },
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(Contract.NOTIFY_ISLAND_MAX) },
                label = { Text("正文（岛上小字）") },
                singleLine = true,
                supportingText = {
                    Text("${text.length} / ${Contract.NOTIFY_ISLAND_MAX}")
                },
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = islandId,
                onValueChange = { islandId = it.take(64) },
                label = { Text("幂等键 id") },
                singleLine = true,
                supportingText = { Text("同一个 id = 同一条岛") },
                modifier = Modifier.fillMaxWidth(),
            )
            SwitchRow(
                headline = "带焦点参数",
                supporting = "开＝带 miui.focus.param；关＝普通通知，只靠岛渠道",
                checked = focusStyle,
                onCheckedChange = { focusStyle = it },
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = { run("show") },
                    enabled = !busy && token.isNotBlank(),
                    modifier = Modifier.weight(1f),
                ) { Text(if (busy) "投递中…" else "显示 / 更新") }
                OutlinedButton(
                    onClick = { run("clear") },
                    enabled = !busy && token.isNotBlank(),
                ) { Text("收起") }
            }
        }

        // ------------------------------------------------------------ 结果
        val r = result
        SectionCard(
            title = "投递结果",
            subtitle = "成功只代表系统收下了通知，不代表屏幕上一定有岛",
        ) {
            if (r == null) {
                EmptyHint("还没投递过，填好上面的内容点「显示 / 更新」试试")
            } else {
                val ok = r["ok"] == true
                val delivered = r["delivered"] == true
                val channelOk = r["channelExists"] == true
                InfoBanner(
                    text = when {
                        !ok -> "投递失败：" + (r["error"] ?: "未知原因")
                        delivered && channelOk ->
                            "已投递到小爱的超级岛渠道 · 幂等键 " + r["id"]
                        delivered -> "已交给系统，但没有小爱的岛渠道，系统不会画成岛"
                        else -> (r["note"] as? String).orEmpty().ifBlank { "已收起" }
                    },
                    icon = if (ok) XiaoiIcons.CheckCircle else XiaoiIcons.Error,
                    warn = !ok,
                )
                if (r["channel"] != null) {
                    KeyValueRow("渠道", (r["channel"] as? String).orEmpty(), mono = true)
                }
                if (r["paramSource"] == "raw") {
                    InfoBanner(
                        text = "这次用的是「高级」里贴的 JSON 原文，模块没有改写它。",
                        icon = XiaoiIcons.DataObject,
                        warn = false,
                    )
                }
                if (ok && r["focusPermission"] == "denied") {
                    InfoBanner(
                        text = "焦点通知权限是关的：系统会按普通通知处理，屏幕上不会有岛。",
                        icon = XiaoiIcons.Error,
                        warn = true,
                    )
                }
                val param = r["param"] as? String
                if (!param.isNullOrBlank()) {
                    MonoText(param.take(1200))
                }
                val note = (r["note"] as? String).orEmpty()
                if (note.isNotBlank()) EmptyHint(note)
                Text(
                    "系统不回报是否真的显示（visible 恒为 unknown）：看见了就是看见了。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // ------------------------------------------------------------ 高级 JSON（默认收起）
        SectionCard(
            title = "高级 JSON",
            subtitle = when {
                jsonOpen -> "编辑 miui.focus.param 原文；改完可直接用这段 JSON 发送"
                useRaw -> "当前按自定义 JSON 原文投递；展开可编辑或改回自动生成"
                else -> "一般不用动；需要换模板或调试原文时再展开编辑"
            },
        ) {
            ExpandButton(
                expanded = jsonOpen,
                onToggle = { jsonOpen = !jsonOpen },
                expandText = "展开高级 JSON",
                collapseText = "收起高级 JSON",
            )
            if (jsonOpen) {
                SwitchRow(
                    headline = "改用自定义 JSON 原文",
                    supporting = "开：用下方原文投递；关：由上面的标题和正文现构",
                    checked = useRaw,
                    onCheckedChange = { useRaw = it },
                )
                OutlinedTextField(
                    value = raw,
                    onValueChange = { raw = it },
                    label = { Text("miui.focus.param 原文") },
                    placeholder = { Text("{\"param_v2\":{…}}") },
                    supportingText = { Text("已预填官方样例，可直接修改后发送") },
                    minLines = 6,
                    maxLines = 14,
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    onClick = {
                        useRaw = true
                        run("show")
                    },
                    enabled = !busy && token.isNotBlank() && raw.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("用这段 JSON 发送") }
                OutlinedButton(
                    onClick = {
                        if (sample.isNotBlank()) {
                            raw = sample
                            useRaw = true
                        }
                    },
                    enabled = sample.isNotBlank() && !busy,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("恢复官方样例") }
            }
        }

        // ------------------------------------------------------------ 官方说明
        SectionCard(
            title = "官方说明",
            subtitle = "miui.focus.param 字段说明，来自内核，与 MCP 工具描述同一份",
        ) {
            if (docUrl.isNotBlank()) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "文档",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    MonoText(docUrl)
                }
            }
            if (spec.isBlank()) {
                EmptyHint("内核不可用，读不到官方说明")
            } else {
                Text(
                    "共 ${spec.length} 字",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ExpandButton(
                    expanded = showSpec,
                    onToggle = { showSpec = !showSpec },
                    expandText = "展开完整说明",
                    collapseText = "收起完整说明",
                )
                if (showSpec) MonoText(spec)
            }
        }
    }
}

/** 能力项一行：名称 + 当前值；ok 为 null 表示只报事实，不判好坏。只读能力行不带图标。 */
@Composable
private fun CapabilityRow(
    label: String,
    value: String,
    ok: Boolean?,
    mono: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurfaceVariant,
        )
        Text(
            value,
            style = MaterialTheme.typography.bodyLarge.copy(
                fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
            ),
            color = if (ok == false) scheme.error else scheme.onSurface,
        )
    }
}
