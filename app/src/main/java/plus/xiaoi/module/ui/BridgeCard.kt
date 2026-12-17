/* SPDX-License-Identifier: GPL-3.0 */
package plus.xiaoi.module.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import plus.xiaoi.module.core.Contract
import plus.xiaoi.module.core.ToolCatalog
import plus.xiaoi.module.core.config.ModelPreferences

/**
 * 「配置 → MCP」二级页。
 *
 * 这一页管的是「外部能不能连进来」：开关与端口、令牌、连接状态与工具、给其他 Agent 的接入包、超级岛。
 * 它和模型重定向是两件事——MCP 关着，重定向照常工作；反过来也一样。
 *
 * 顺序按用户任务排：先开关（顺手看端口）→ 再拿令牌 → 确认通没通、有哪些工具（列表默认折叠）
 * → 一键复制 MCP 配置 / Skill 给其他 Agent → 最后是超级岛折叠板块（默认收起，展开后才探测与渲染）。
 * 令牌段整段跟着开关出现/消失——关着的时候重排令牌没有意义。
 */
@Composable
fun BridgeCard(
    prefs: SharedPreferences,
    reloadKey: Int,
    onMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    var enabled by remember {
        mutableStateOf(prefs.getBoolean(ModelPreferences.BRIDGE, false))
    }
    var token by remember {
        mutableStateOf(prefs.getString(ModelPreferences.TOKEN, "").orEmpty())
    }
    var snapshot by remember { mutableStateOf<BridgeRepo.Snapshot?>(null) }
    var islandOpen by remember { mutableStateOf(false) }
    var statusOpen by remember { mutableStateOf(false) }

    LaunchedEffect(reloadKey, enabled, token) {
        snapshot = BridgeRepo.snapshot(token)
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // 开关与端口是同一个问题「开没开、连哪儿」，合在一张卡里。
        SectionLabel("开关")
        SectionCard(
            title = "MCP 服务",
            subtitle = "让外部客户端（adb 转发 / 桌面 AI）读取并操作本模块",
        ) {
            SwitchRow(
                headline = "启用 MCP 服务",
                supporting = if (enabled) {
                    "已启用 · 重启小爱后生效；与模型重定向互相独立"
                } else {
                    "与模型重定向互相独立；开启并重启小爱后生效"
                },
                checked = enabled,
                onCheckedChange = { on ->
                    enabled = on
                    // 首次启用顺手生成令牌：否则用户开着 MCP 却拿到一个连不上的空壳。
                    if (on && token.isBlank()) token = newToken()
                    val ok = save(prefs, on, token)
                    onMessage(
                        when {
                            !ok -> "保存失败"
                            on -> "已启用，重启小爱生效"
                            else -> "已关闭，重启小爱生效"
                        },
                    )
                },
            )
            KeyValueRow("监听端口", "${Contract.BRIDGE_PORT}", mono = true)
        }

        if (enabled) {
            SectionLabel("访问令牌")
            SectionCard(
                title = "连接令牌",
                subtitle = "小爱自动注册与外部客户端共用同一个 Bearer；更换后需重启小爱生效",
            ) {
                OutlinedTextField(
                    value = token,
                    onValueChange = {
                        token = it.trim()
                        save(prefs, true, token)
                    },
                    label = { Text("访问令牌") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Button(
                        onClick = {
                            if (token.isBlank()) {
                                onMessage("还没有令牌，先点「重新生成」")
                            } else {
                                copyText(context, "xiaoi token", token)
                                onMessage("令牌已复制")
                            }
                        },
                        modifier = Modifier.weight(1f),
                    ) { Text("复制令牌") }
                    OutlinedButton(
                        onClick = {
                            token = newToken()
                            val ok = save(prefs, true, token)
                            onMessage(if (ok) "令牌已更换，重启生效" else "保存失败")
                        },
                        modifier = Modifier.weight(1f),
                    ) { Text("重新生成") }
                }
            }
        }

        // ------------------------------------------------------------------ 连接状态（默认折叠的列表）
        SectionLabel("连接状态")
        SectionCard(
            title = "服务与工具",
            subtitle = "MCP 可达时才列得出工具；展开查看完整状态列表",
        ) {
            val s = snapshot
            // 还没拿到快照时说「检查中」，别先闪一句「MCP 不可达」吓人。
            StatusPill(
                on = s?.reachable == true,
                onText = "MCP 可达 · 只读档 ${s?.toolsReadonly?.size ?: 0} 个工具",
                offText = if (s == null) "检查中…" else "MCP 不可达（未启用 / 未重启 / 令牌不符）",
                warnOnFalse = false,
            )
            ExpandButton(
                expanded = statusOpen,
                onToggle = { statusOpen = !statusOpen },
                expandText = "展开连接状态",
                collapseText = "收起连接状态",
            )
        }
        if (statusOpen) {
            val s = snapshot
            val rows = buildList {
                if (s == null) {
                    add(StatusRow("服务", "检查中…"))
                } else {
                    add(
                        StatusRow(
                            "服务",
                            if (s.reachable) {
                                "MCP 可达 · 端口 ${s.port}"
                            } else {
                                "MCP 不可达" + s.error.takeIf { it.isNotBlank() }?.let { "（$it）" }.orEmpty()
                            },
                        ),
                    )
                    add(StatusRow("访问令牌", if (token.isBlank()) "未配置" else "已配置"))
                    if (s.reachable) {
                        add(StatusRow("内核版本", s.coreVersion.ifBlank { "—" }))
                        add(StatusRow("钩子状态", if (s.hooksOn) "已生效" else "未生效"))
                        add(StatusRow("配置写入", if (s.prefsWritable) "可写" else "只读"))
                        val extra = s.toolsFull.filterNot { s.toolsReadonly.contains(it) }
                        s.toolsReadonly.forEach { name ->
                            add(StatusRow(toolLabel(name), name))
                        }
                        extra.forEach { name ->
                            add(StatusRow(toolLabel(name), "$name · 完整档"))
                        }
                    }
                }
            }
            RowGroup {
                rows.forEachIndexed { index, row ->
                    InfoCard(index, rows.size, row.title, row.value)
                }
            }
            if (s != null && s.reachable) {
                Text(
                    "小爱自动注册用只读档（语音助手不改自身配置）；" +
                        "写类工具（模型 / 记忆 / 提示词）只在完整档（?profile=full）可用。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // ------------------------------------------------------------------ 外部客户端：一键复制 MCP / Skill
        SectionLabel("外部客户端")
        SectionCard(
            title = "给其他 Agent 的接入包",
            subtitle = "先 adb 转发到本机，再复制 MCP 配置或 Skill 粘给 Agent",
        ) {
            MonoText("adb forward tcp:19001 tcp:${Contract.BRIDGE_PORT}")
            val useToken = token.ifBlank { "<令牌>" }
            Button(
                onClick = {
                    copyText(context, "xiaoi mcp config", mcpConfigText(useToken))
                    onMessage(
                        if (token.isBlank()) "已复制 MCP 配置（令牌占位）"
                        else "已复制 MCP 配置",
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("复制 MCP 配置") }
            OutlinedButton(
                onClick = {
                    copyText(context, "xiaoi skill", skillText(useToken))
                    onMessage(
                        if (token.isBlank()) "已复制 Skill 说明（令牌占位）"
                        else "已复制 Skill 说明",
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("复制 Skill 说明") }
        }

        // ------------------------------------------------------------------ 超级岛折叠板块
        // 超级岛是 MCP 的一个板块：默认收起，展开后才发起探测并渲染投递测试与高级 JSON。
        SectionLabel("超级岛")
        SectionCard(
            title = "超级岛通知",
            subtitle = if (islandOpen) "探测设备能力、投递测试与高级 JSON"
            else "用小爱的通知渠道发一条带 miui.focus.param 的通知，验证能否弹出超级岛",
        ) {
            ExpandButton(
                expanded = islandOpen,
                onToggle = { islandOpen = !islandOpen },
                expandText = "展开超级岛测试",
                collapseText = "收起超级岛测试",
            )
        }
        if (islandOpen) {
            IslandTestScreen(prefs = prefs, onMessage = onMessage)
        }
    }
}

/** 连接状态列表的一行数据。 */
private data class StatusRow(val title: String, val value: String)

/** 给其他 Agent 的 MCP 配置（标准 mcpServers 结构，HTTP 传输 + Bearer）。 */
private fun mcpConfigText(token: String): String =
    "{\n" +
        "  \"mcpServers\": {\n" +
        "    \"xiaoi-plus\": {\n" +
        "      \"type\": \"http\",\n" +
        "      \"url\": \"http://127.0.0.1:19001/mcp?profile=${ToolCatalog.PROFILE_FULL}\",\n" +
        "      \"headers\": {\n" +
        "        \"Authorization\": \"Bearer $token\"\n" +
        "      }\n" +
        "    }\n" +
        "  }\n" +
        "}"

/** 给其他 Agent 的 Skill 说明（Markdown，可直接另存为 SKILL.md）。 */
private fun skillText(token: String): String =
    """
    ---
    name: xiaoi-plus-mcp
    description: 通过本机 MCP 连接小爱plus，查看状态与用量，读写小爱的第三方大模型配置、提示词与记忆，测试模型与超级岛通知。
    ---

    # 小爱plus MCP

    小爱plus 的 MCP 服务跑在小爱进程里，只绑定本机回环；外部 Agent 在宿主机上经 adb 转发访问。

    ## 连接方式

    - 宿主机先执行：`adb forward tcp:19001 tcp:8771`
    - 端点：`http://127.0.0.1:19001/mcp?profile=full`（只读可用 `?profile=readonly`）
    - 授权头：`Authorization: Bearer $token`

    ## 可用工具

    | 工具 | 用途 |
    | --- | --- |
    | `xiaoai_status` | 读取模块状态与生效情况 |
    | `xiaoai_config` | 读取或修改配置（模型、端点、提示词等） |
    | `xiaoai_logs` | 查询运行日志 |
    | `xiaoai_stats` | 查看 MCP 工具调用统计 |
    | `xiaoai_usage` | 查看 token 用量与中转站额度 |
    | `xiaoai_prompt` | 读取或修改系统提示词 |
    | `xiaoai_memory` | 读取、追加或替换记忆小节 |
    | `xiaoai_test_model` | 发一次最小请求测试模型连通性 |
    | `xiaoai_switch_model` | 热切换模型 |
    | `xiaoai_island` | 探测设备能力、显示或收起超级岛通知 |
    | `xiaoai_records` | 查看或清理日志与用量记录 |

    ## 注意

    - 写操作（配置 / 记忆）会先返回确认令牌，带令牌再调用一次才会执行。
    - 只读档只暴露读取类工具；写类工具需要 `?profile=full`。
    - 令牌就是小爱plus 设置页「配置 → MCP」里的访问令牌，不要外传。
    """.trimIndent()

/** 工具名对应的中文标签；未知工具退回原名（去掉 xiaoai_ 前缀）。 */
private fun toolLabel(name: String): String = when (name) {
    ToolCatalog.STATUS -> "状态"
    ToolCatalog.CONFIG -> "配置"
    ToolCatalog.LOGS -> "日志"
    ToolCatalog.STATS -> "统计"
    ToolCatalog.USAGE -> "用量"
    ToolCatalog.PROMPT -> "提示词"
    ToolCatalog.MEMORY -> "记忆"
    ToolCatalog.TEST_MODEL -> "模型测试"
    ToolCatalog.SWITCH_MODEL -> "切换模型"
    ToolCatalog.ISLAND -> "超级岛"
    ToolCatalog.RECORDS -> "记录管理"
    else -> name.removePrefix("xiaoai_").ifEmpty { name }
}

/** 写剪贴板：令牌、配置与 Skill 共用。 */
private fun copyText(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
}

/** 直接写 prefs（本进程就是写入方，不需要走 relay）。写失败返回 false。 */
private fun save(prefs: SharedPreferences, enabled: Boolean, token: String): Boolean =
    runCatching {
        prefs.edit()
            .putBoolean(ModelPreferences.BRIDGE, enabled)
            .putString(ModelPreferences.TOKEN, token)
            .putLong(ModelPreferences.REV, System.currentTimeMillis())
            .commit()
    }.getOrDefault(false)
