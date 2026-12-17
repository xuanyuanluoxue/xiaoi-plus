/* SPDX-License-Identifier: GPL-3.0 */
package plus.xiaoi.module.ui

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import plus.xiaoi.module.EndpointProbe
import plus.xiaoi.module.core.Contract
import plus.xiaoi.module.core.config.ConfigProvider
import plus.xiaoi.module.core.config.ModelPreferences
import plus.xiaoi.module.core.config.TargetConfig
import plus.xiaoi.sdk.kernel.XiaoiCore

/** 提示词上限：与协议契约同一份值。 */
private val PROMPT_MAX = Contract.PROMPT_TEXT_MAX

/** 草稿（不可变，用于判断 dirty）。 */
private data class Draft(
    val enabled: Boolean,
    val baseUrl: String,
    val apiKey: String,
    val model: String,
    val marker: Boolean,
    val promptText: String,
    val promptMode: String,
    val force: Boolean,
)

/**
 * 「配置 → 第三方大模型」。
 *
 * 保存前依次校验版本、端点格式、模型名与 API Key，再做端点预检；预检失败只提醒、不拦保存。
 * 连通性测试经 MCP 发出，与真实对话同一出口，不影响保存。
 */
@Composable
fun ModelCard(
    prefs: SharedPreferences,
    context: Context,
    onMessage: (String) -> Unit,
    onOpenDetail: (Detail) -> Unit,
) {
    // 配置的唯一真相在小爱侧 config.json，只有 MCP 能读到它。
    // 旧写法读 prefs 会在 P2 之后永远显示「未配置」（写入走 MCP、读取没跟上）。
    val token = prefs.getString(ModelPreferences.TOKEN, "").orEmpty()
    var enabled by remember { mutableStateOf(false) }
    var baseUrl by remember { mutableStateOf("") }
    var apiKey by remember { mutableStateOf("") }
    var model by remember { mutableStateOf("") }
    var marker by remember { mutableStateOf(false) }
    var force by remember { mutableStateOf(false) }
    var promptText by remember { mutableStateOf("") }
    var promptMode by remember { mutableStateOf(TargetConfig.MODE_APPEND) }
    var baseline by remember { mutableStateOf<Draft?>(null) }
    var rev by remember { mutableLongStateOf(0L) }
    var saving by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf("") }
    // 连通性测试的结果与耗时过程（与「保存」互不影响：测不过也能存）
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<Map<*, *>?>(null) }
    // 高级选项默认收起，只看摘要；需要时再展开
    var advancedOpen by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    // 读一次 MCP 上的完整配置，回填所有输入框。
    LaunchedEffect(token, rev) {
        loading = true
        val e = BridgeRepo.editableConfig(token)
        if (e == null) {
            loadError = if (token.isEmpty()) "需要先打开「MCP」" else "MCP 不可达，读不到配置"
        } else {
            loadError = ""
            enabled = e["enabled"] as? Boolean ?: false
            baseUrl = e["baseUrl"] as? String ?: ""
            apiKey = e["apiKey"] as? String ?: ""
            model = e["model"] as? String ?: ""
            marker = e["marker"] as? Boolean ?: false
            force = e["forceUnsupported"] as? Boolean ?: false
            promptText = e["promptText"] as? String ?: ""
            promptMode = (e["promptMode"] as? String) ?: TargetConfig.MODE_APPEND
            baseline = Draft(enabled, baseUrl, apiKey, model, marker, promptText, promptMode, force)
        }
        loading = false
    }

    val draft = Draft(enabled, baseUrl.trim(), apiKey.trim(), model.trim(), marker,
        promptText.trim(), promptMode, force)
    val dirty = baseline == null || draft != baseline
    val canTest = baseUrl.isNotBlank() && apiKey.isNotBlank() && model.isNotBlank()

    // 分组标题在卡外；一页只有一个主操作（保存）。
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // ------------------------------------------------------------ 基础配置
        SectionLabel("基础配置")

        if (loading) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
        }
        if (loadError.isNotEmpty()) {
            InfoBanner(text = loadError, icon = XiaoiIcons.Error, warn = true)
        }

        SectionCard(
            title = "第三方大模型",
            subtitle = "小爱 ${targetVersionLabel(context)} · 保存后重启小爱生效",
        ) {
            SwitchRow(
                headline = "启用重定向",
                supporting = "关闭即使用官方模型，已填内容保留",
                checked = enabled,
                onCheckedChange = { enabled = it },
            )
            OutlinedTextField(
                value = baseUrl,
                onValueChange = { baseUrl = it },
                label = { Text("端点 Base URL") },
                placeholder = { Text("https://api.example.com/v1") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = apiKey,
                onValueChange = { apiKey = it },
                label = { Text("API Key") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = model,
                onValueChange = { model = it },
                label = { Text("模型名") },
                placeholder = { Text("例如 deepseek-chat") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        // ------------------------------------------------------------ 高级选项
        SectionLabel("高级选项")

        SectionCard(
            title = "请求标识与手动安装",
            subtitle = when {
                advancedOpen -> "一般保持默认；仅在需要时调整"
                loading -> "读取中…"
                else -> "当前：请求头标识${if (marker) "开" else "关"} · " +
                    "未适配手动安装${if (force) "开" else "关"}"
            },
        ) {
            if (advancedOpen) {
                SwitchRow(
                    headline = "请求头标识",
                    supporting = "在 X-Model-Provider-Id 中标记第三方模型",
                    checked = marker,
                    onCheckedChange = { marker = it },
                )
                SwitchRow(
                    headline = "未适配版本手动安装",
                    supporting = "小爱版本未适配时仍尝试安装（有风险）",
                    checked = force,
                    onCheckedChange = { force = it },
                )
                Text(
                    "小爱升级后映射可能失效；启用重定向时，未适配版本默认拒绝保存。" +
                        "打开后会用最新一条已适配的映射尝试：名字没变就能直接用；" +
                        "变了的槽位会各自失败并记日志，不会乱改。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            ExpandButton(
                expanded = advancedOpen,
                onToggle = { advancedOpen = !advancedOpen },
                expandText = "展开高级选项",
                collapseText = "收起高级选项",
            )
        }

        // ------------------------------------------------------------ 连通性测试
        SectionLabel("连通性测试")

        // 端点可达 ≠ 能对话：模型名写错、key 没开这个模型、额度为 0 都只有真发一次才看得出来。
        // 测试走 MCP（与小爱真实对话同一个出口），设置页自己不拼 HTTP。
        SectionCard(
            title = "测试连接",
            subtitle = "发一次最小请求（max_tokens=8），只确认现在能否对话；" +
                "不写入配置，会消耗一次极小额度",
        ) {
            val result = testResult
            if (result == null) {
                EmptyHint(
                    when {
                        testing -> "正在发送最小请求…"
                        !canTest -> "填好端点、API Key 和模型名后即可测试。"
                        else -> "还没测过。点「测试连接」发一次最小请求。"
                    },
                )
            } else {
                val passed = result["ok"] == true
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    InfoBanner(
                        text = if (passed) {
                            "连接正常，当前参数可以对话"
                        } else {
                            "不可用：" + (result["error"] ?: "未知原因")
                        },
                        icon = if (passed) XiaoiIcons.CheckCircle else XiaoiIcons.Error,
                        warn = !passed,
                    )
                    val status = result["status"]
                    val ms = result["ms"]
                    if (status != null) KeyValueRow("HTTP 状态", status.toString())
                    if (ms != null) KeyValueRow("耗时", "${ms}ms")
                    val reply = result["reply"]
                    if (passed && reply != null && reply.toString().isNotBlank()) {
                        Text(
                            "模型回复：「$reply」",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    if (!passed) {
                        EmptyHint("测试不通过不影响保存，仍可保存当前配置。")
                    }
                }
            }
            Button(
                onClick = {
                    testing = true
                    scope.launch {
                        val res = BridgeRepo.testModel(
                            prefs.getString(ModelPreferences.TOKEN, "").orEmpty(),
                            baseUrl.trim(),
                            apiKey.trim(),
                            model.trim(),
                        )
                        testing = false
                        testResult = res
                        if (res == null) onMessage("MCP 不可达")
                    }
                },
                enabled = !testing && canTest,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (testing) "测试中…" else "测试连接")
            }
            // 模型测试（独立页：改端点 / 换模型名都是临时试，不写回配置）
            OutlinedButton(
                onClick = { onOpenDetail(Detail.ModelTest) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("模型测试（换套参数试，不写配置）")
            }
        }

        // ------------------------------------------------------------ 系统提示词
        SectionLabel("系统提示词")

        SectionCard(
            title = "提示词内容",
            subtitle = "占位符 {{date}} {{time}} {{model}} {{device}} 在注入那一刻渲染",
        ) {
            SwitchRow(
                headline = "整段覆盖原生提示词",
                supporting = "关闭＝追加到末尾（推荐）；开启＝覆盖（风险更高）",
                checked = promptMode == TargetConfig.MODE_REPLACE,
                onCheckedChange = {
                    promptMode = if (it) TargetConfig.MODE_REPLACE else TargetConfig.MODE_APPEND
                },
                enabled = promptText.isNotBlank(),
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedTextField(
                    value = promptText,
                    onValueChange = { promptText = it.take(PROMPT_MAX) },
                    label = { Text("提示词正文（可选）") },
                    placeholder = { Text("例如：今天是 {{date}}，回答尽量简洁。") },
                    minLines = 3,
                    maxLines = 8,
                    supportingText = {
                        Text(
                            if (promptText.length >= PROMPT_MAX) {
                                "${promptText.length} / $PROMPT_MAX 字 · 已达上限"
                            } else {
                                "${promptText.length} / $PROMPT_MAX 字"
                            },
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                LinearProgressIndicator(
                    progress = { (promptText.length.toFloat() / PROMPT_MAX).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                    color = if (promptText.length >= PROMPT_MAX) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )
            }
            if (promptText.isNotBlank()) {
                val preview = remember(promptText, model) { previewPrompt(promptText, model) }
                // 预览只是「注入后长什么样」的示意，底色比卡片再降一级才分得开。
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    ),
                    shape = MaterialTheme.shapes.large,
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            "注入预览",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(preview, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        // 页面级主操作：放在卡片外，全宽；危险操作不跟它并排。
        Button(
            onClick = {
                saving = true
                val nextRev = rev + 1
                scope.launch {
                    when (val result = persist(context, prefs, draft, nextRev)) {
                        is SaveResult.Saved -> {
                            rev = nextRev
                            onMessage(
                                if (result.warning.isEmpty()) "已保存，重启小爱生效"
                                else "已保存（${result.warning}）",
                            )
                        }
                        is SaveResult.Failed -> onMessage(result.error)
                    }
                    saving = false
                }
            },
            enabled = dirty && !saving && !loading && loadError.isEmpty(),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                when {
                    loading -> "读取配置中…"
                    dirty -> "保存"
                    else -> "已保存"
                },
            )
        }

        // ------------------------------------------------------------ 危险操作
        SectionLabel("危险操作")

        SectionCard(title = "恢复官方模型", tone = CardTone.Warn) {
            Text(
                "只关闭重定向开关：端点、API Key、提示词都会保留，随时可再打开。" +
                    "停用后立即回到官方模型，无需重启。",
                style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedButton(
                onClick = {
                    scope.launch {
                        val err = BridgeRepo.setEnabled(prefs.getString(ModelPreferences.TOKEN, "").orEmpty(), false)
                        if (err == null) {
                            enabled = false
                            rev += 1
                            onMessage("已停用，恢复官方模型")
                        } else {
                            onMessage("停用失败：$err")
                        }
                    }
                },
                enabled = !saving,
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.error,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("停用并恢复官方模型")
            }
        }
    }
}

/**
 * 保存结果。
 *
 * <p>{@code Saved.warning} 非空 = **存下了，但端点没通过预检**。这是刻意的：预检只是
 * 「排除低级错误」的辅助判断（域名写错 / 服务没起 / 被墙），不是「这个模型能用」的证明。
 * 用它拦住保存会让用户没处可去——中转站临时抖动、内网端点、预检不被支持的网关都会误报。
 * 所以预检失败只提醒，保存照做；真要判断能不能对话，用「连通性测试」。</p>
 */
private sealed interface SaveResult {
    data class Saved(val warning: String) : SaveResult
    data class Failed(val error: String) : SaveResult
}

/** 校验 + 探测 + 落盘。 */
private suspend fun persist(
    context: Context,
    prefs: SharedPreferences,
    d: Draft,
    rev: Long,
): SaveResult = withContext(Dispatchers.IO) {
    var warning = ""
    runCatching {
        if (d.enabled) {
            val info = context.packageManager
                .getPackageInfo(ConfigProvider.Scope.DEFAULT_TARGET, 0)
            // 未适配版本默认拒绝；用户显式打开「手动安装」才放行（用最新映射去试）。
            require(XiaoiCore.safeIsSupported(info.versionName) || d.force) {
                "小爱版本 ${info.versionName} 未适配；如确实要试，" +
                    "打开「未适配版本手动安装」后再保存"
            }
            val uri = java.net.URI(d.baseUrl)
            require(
                uri.scheme.equals("https", true) &&
                    !uri.host.isNullOrBlank() &&
                    uri.userInfo == null &&
                    uri.fragment == null &&
                    uri.query == null,
            ) { "端点必须是 https 且不含账号/参数/锚点" }
            require(d.model.isNotBlank()) { "请填写模型名" }
            require(d.apiKey.isNotBlank()) { "请填写 API Key" }
            // 预检失败不再拦保存（用户明确要求「允许保存未通过的模型」）：
            // 记一条警示，存完之后一起回给界面。
            when (val probe = EndpointProbe.check(d.baseUrl)) {
                is EndpointProbe.Result.Fail -> warning = probe.reason + "，小爱可能无法对话"
                EndpointProbe.Result.Ok -> Unit
            }
        }
        require(d.promptText.length <= PROMPT_MAX) { "提示词最多 $PROMPT_MAX 字符" }
        // 配置写入走 MCP（SDK 在小爱侧把它落进 config.json 并热更新）。
        // rev 只对旧 prefs 有意义，这里保留参数是为了不改调用方。
        val token = prefs.getString(ModelPreferences.TOKEN, "").orEmpty()
        val err = BridgeRepo.saveConfig(
            token,
            mapOf(
                "enabled" to d.enabled,
                "endpoint" to d.baseUrl.trim(),
                "apiKey" to d.apiKey.trim(),
                "model" to d.model.trim(),
                "marker" to d.marker,
                "vision" to true,
                "forceUnsupported" to d.force,
                "promptText" to d.promptText.trim(),
                "promptMode" to d.promptMode,
            ),
        )
        if (err != null) throw IllegalStateException(err)
    }.fold(
        onSuccess = { SaveResult.Saved(warning) },
        onFailure = { e ->
            SaveResult.Failed(
                when (e) {
                    is java.net.URISyntaxException -> "端点格式无效"
                    is IllegalArgumentException -> e.message ?: "参数无效"
                    is IllegalStateException -> e.message ?: "写入失败"
                    else -> "保存失败：${e.javaClass.simpleName}"
                },
            )
        },
    )
}

/** 设置页的占位符预览（仅展示；权威渲染在 Rust，一次性扫描）。 */
private fun previewPrompt(text: String, model: String): String {
    val now = java.util.Date()
    val day = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).format(now)
    val clock = java.text.SimpleDateFormat("HH:mm", java.util.Locale.ROOT).format(now)
    val device = "${android.os.Build.BRAND} ${android.os.Build.MODEL}".trim()
    return text
        .replace("{{date}}", day)
        .replace("{{time}}", clock)
        .replace("{{model}}", model)
        .replace("{{device}}", device)
}

/** 卡片副标题里显示的目标版本与适配状态。 */
@Composable
private fun targetVersionLabel(context: Context): String = remember {
    runCatching {
        val info = context.packageManager
            .getPackageInfo(ConfigProvider.Scope.DEFAULT_TARGET, 0)
        val ok = XiaoiCore.safeIsSupported(info.versionName)
        "${info.versionName}（${if (ok) "已适配" else "未适配"}）"
    }.getOrDefault("未安装")
}
