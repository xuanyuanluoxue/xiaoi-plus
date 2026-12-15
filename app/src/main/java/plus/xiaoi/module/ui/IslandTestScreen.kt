/* SPDX-License-Identifier: GPL-3.0 */
package plus.xiaoi.module.ui

import android.content.SharedPreferences
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import plus.xiaoi.module.core.Contract
import plus.xiaoi.module.core.config.ModelPreferences

/**
 * 「增强 → 超级岛测试」。
 *
 * <p>它做三件事，顺序就是页面顺序：</p>
 * <ol>
 *   <li><b>探能力</b>：系统有没有开岛、焦点通知协议版本、小爱有没有 {@code super_island}
 *       渠道、通知是否被关。这些是「投递了也不会显示」的常见原因，先摆出来。</li>
 *   <li><b>投递</b>：用小爱自己的岛渠道发一条，同一个 id 再点就是更新那一条。</li>
 *   <li><b>校准</b>：默认 JSON 按小米官方《开发指南》的 {@code param_v2} 结构构建
 *       （{@code param_island} + 必传的 {@code business} + {@code baseInfo}）。想换模板就把
 *       整段 JSON 贴进「高级」原样投递，不用等模块发版。</li>
 * </ol>
 *
 * <p>页面不会说「成功显示」——工具返回的 {@code visible} 永远是 {@code unknown}。
 * 看见了岛是看见了，没看见就是没看见，界面不替系统下结论。</p>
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
            onMessage("先打开「MCP」——岛是经它触发的")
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
        SectionLabel("设备能力")

        SectionCard(
            title = "这台设备的超级岛",
            subtitle = if (probing) "探测中…" else "投递之前先确认「有没有地方显示」",
        ) {
            val p = probe
            if (p == null) {
                EmptyHint(if (token.isBlank()) "需要先打开「MCP」" else "读取失败，点下面重试一次")
            } else {
                KeyValueRow(
                    "系统开关",
                    if (p["deviceIslandEnabled"] == true) "已开启" else "未开启",
                )
                KeyValueRow(
                    "焦点通知协议",
                    (p["focusProtocol"] as? Number)?.toString().orEmpty().ifBlank { "—" } +
                        " · " + (p["focusProtocolMeaning"] as? String).orEmpty().ifBlank { "未知" },
                )
                KeyValueRow(
                    "焦点通知权限",
                    when (p["focusPermission"]) {
                        "granted" -> "已开启（能上岛）"
                        "denied" -> "已关闭（会退化成普通通知）"
                        else -> "查不到"
                    },
                )
                KeyValueRow(
                    "小爱岛渠道",
                    if (p["channelExists"] == true) {
                        "super_island · 重要度 " + p["channelImportance"]
                    } else {
                        "没有（会退回自建渠道，系统不认）"
                    },
                )
                KeyValueRow(
                    "通知权限",
                    if (p["notificationsEnabled"] == true) "已允许" else "被关掉了",
                )
                KeyValueRow("宿主包名", (p["app"] as? String).orEmpty().ifBlank { "—" })
                val note = (p["note"] as? String).orEmpty()
                if (note.isNotEmpty()) {
                    val bad = p["deviceIslandEnabled"] != true || p["focusPermission"] == "denied"
                    InfoBanner(
                        text = note,
                        icon = if (bad) XiaoiIcons.Error else XiaoiIcons.Bolt,
                        warn = bad,
                    )
                }
            }
            OutlinedButton(
                onClick = { run("probe") },
                enabled = !probing && !busy,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (probing) "探测中…" else "重新探测") }
        }

        SectionLabel("投递")

        SectionCard(
            title = "弹一条岛",
            subtitle = "同一个 id 再点就是更新那一条，不会叠一堆",
        ) {
            OutlinedTextField(
                value = title,
                onValueChange = { title = it.take(Contract.NOTIFY_ISLAND_TITLE_MAX) },
                label = { Text("岛上的大字") },
                singleLine = true,
                supportingText = {
                    Text("${title.length} / ${Contract.NOTIFY_ISLAND_TITLE_MAX}")
                },
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(Contract.NOTIFY_ISLAND_MAX) },
                label = { Text("岛上的正文") },
                singleLine = true,
                supportingText = {
                    Text("${text.length} / ${Contract.NOTIFY_ISLAND_MAX}")
                },
                modifier = Modifier.fillMaxWidth(),
            )
            SwitchRow(
                headline = "带焦点参数",
                supporting = "开＝带 miui.focus.param；关＝普通通知，只靠岛渠道",
                checked = focusStyle,
                onCheckedChange = { focusStyle = it },
            )
            OutlinedTextField(
                value = islandId,
                onValueChange = { islandId = it.take(64) },
                label = { Text("幂等键 id") },
                singleLine = true,
                supportingText = { Text("同一个 id = 同一条岛") },
                modifier = Modifier.fillMaxWidth(),
            )

            Button(
                onClick = { run("show") },
                enabled = !busy && token.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (busy) "投递中…" else "显示 / 更新超级岛") }

            OutlinedButton(
                onClick = { run("clear") },
                enabled = !busy && token.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) { Text("收起") }
        }

        SectionLabel("结果")

        val r = result
        SectionCard(
            title = "上一次投递",
            subtitle = "delivered 只代表「通知已交给系统」；会不会画成岛要眼睛看",
        ) {
            if (r == null) {
                EmptyHint("还没投递过")
            } else {
                val ok = r["ok"] == true
                InfoBanner(
                    text = when {
                        !ok -> "投递失败：" + (r["error"] ?: "未知原因")
                        r["delivered"] == true && r["channelExists"] == true ->
                            "已投递到小爱的超级岛渠道 · 幂等键 " + r["id"]
                        r["delivered"] == true ->
                            "已投递，但没有小爱的岛渠道，系统不会渲染成岛"
                        else -> (r["note"] as? String).orEmpty().ifBlank { "已收起" }
                    },
                    icon = if (ok) XiaoiIcons.CheckCircle else XiaoiIcons.Error,
                    warn = !ok,
                )
                if (r["channel"] != null) {
                    KeyValueRow("渠道", (r["channel"] as? String).orEmpty())
                }
                if (r["paramSource"] == "raw") {
                    InfoBanner(
                        text = "这次用的是「高级」里贴的原文，模块没有改写它。",
                        icon = XiaoiIcons.Bolt,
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
            }
        }

        SectionLabel("高级")

        SectionCard(
            title = "自定义 miui.focus.param",
            subtitle = "下面是内核按官方结构生成的样例，改动后可以直接点按钮投递",
        ) {
            SwitchRow(
                headline = "用这段 JSON 投递",
                supporting = "关掉＝用上面的标题/正文让内核现构一份",
                checked = useRaw,
                onCheckedChange = { useRaw = it },
            )
            OutlinedTextField(
                value = raw,
                onValueChange = { raw = it },
                label = { Text("miui.focus.param 原文") },
                placeholder = { Text("{\"param_v2\":{…}}") },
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
            ) { Text("用这段 JSON 触发") }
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

        SectionLabel("官方说明")

        SectionCard(
            title = "miui.focus.param 怎么调",
            subtitle = "与 MCP 工具描述里的说明是同一份文本（来自内核）",
        ) {
            if (docUrl.isNotBlank()) KeyValueRow("文档", docUrl)
            if (spec.isBlank()) {
                EmptyHint("内核不可用，读不到官方说明")
            } else {
                SwitchRow(
                    headline = "展开全文",
                    supporting = "共 " + spec.length + " 字",
                    checked = showSpec,
                    onCheckedChange = { showSpec = it },
                )
                if (showSpec) MonoText(spec)
            }
        }
    }
}
