/* SPDX-License-Identifier: GPL-3.0 */
package plus.xiaoi.module.ui

import android.content.SharedPreferences
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import plus.xiaoi.module.core.Contract
import plus.xiaoi.module.core.config.ModelPreferences

/**
 * 「增强 → 模型测试」。
 *
 * <p>与「第三方大模型」里的那张连通性卡是同一件事，但这里**不写配置**：
 * 它是「拿这套参数试一次」的独立台面，改端点、换模型名、连点几次都不影响已保存的配置。
 * 想改就回「第三方大模型」保存——测试页只有一个动作，不掺保存。</p>
 *
 * <p>请求由小爱进程里的 MCP 发出（{@code xiaoai_test_model}），与真实对话同一个出口、
 * 同一份网络环境；设置页自己不拼 HTTP。</p>
 */
@Composable
fun ModelTestScreen(
    prefs: SharedPreferences,
    onMessage: (String) -> Unit,
) {
    val token = prefs.getString(ModelPreferences.TOKEN, "").orEmpty()

    // 回填用「当前保存的值」，但用户改这里不会写回配置。
    var savedModel by remember { mutableStateOf("") }
    var savedHost by remember { mutableStateOf("") }
    var endpoint by remember { mutableStateOf("") }
    var apiKey by remember { mutableStateOf("") }
    var model by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var testing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Map<*, *>?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(token) {
        loading = true
        val e = BridgeRepo.editableConfig(token)
        if (e != null) {
            savedModel = e["model"] as? String ?: ""
            savedHost = hostOf(e["baseUrl"] as? String ?: "")
            endpoint = e["baseUrl"] as? String ?: ""
            apiKey = e["apiKey"] as? String ?: ""
            model = savedModel
        } else {
            onMessage(if (token.isEmpty()) "先打开「MCP」，测试要经它发请求" else "MCP 不可达")
        }
        loading = false
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionLabel("当前配置")

        SectionCard(
            title = "小爱正在用的模型",
            subtitle = if (savedModel.isBlank()) "还没配置第三方模型" else savedHost,
        ) {
            KeyValueRow("模型", savedModel.ifBlank { "官方模型" })
            KeyValueRow("端点", savedHost.ifBlank { "—" })
            KeyValueRow("测试请求", "max_tokens=8 · 会消耗一次极小额度")
        }

        SectionLabel("测试参数")

        SectionCard(
            title = "改这里不影响已保存的配置",
            subtitle = "留空 = 用当前保存的值",
        ) {
            OutlinedTextField(
                value = endpoint,
                onValueChange = { endpoint = it },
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
                onValueChange = { model = it.take(Contract.MODEL_MAX) },
                label = { Text("模型名") },
                placeholder = { Text("例如 deepseek-chat") },
                singleLine = true,
                supportingText = {
                    Text("${model.length} / ${Contract.MODEL_MAX}")
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        SectionLabel("结果")

        SectionCard(
            title = "发一次最小请求",
            subtitle = "真发一次 chat，看这套端点 / 密钥 / 模型名现在能不能对话",
        ) {
            val r = result
            if (r != null) {
                val ok = r["ok"] == true
                InfoBanner(
                    text = if (ok) {
                        "可对话 · HTTP " + r["status"] + " · " + r["ms"] + "ms · 回复「" +
                            r["reply"] + "」"
                    } else {
                        "不可用：" + (r["error"] ?: "未知原因")
                    },
                    icon = if (ok) XiaoiIcons.CheckCircle else XiaoiIcons.Error,
                    warn = !ok,
                )
                // 失败时要能看见原始状态码与上游原话，否则「不可用」等于没说
                if (!ok && r["body"] != null) {
                    MonoText((r["body"] as? String).orEmpty().take(600))
                }
            } else {
                EmptyHint(
                    if (loading) "读取当前配置…"
                    else "还没测过。点下面的按钮会真发一次最小请求。",
                )
            }

            Button(
                onClick = {
                    testing = true
                    scope.launch {
                        val res = BridgeRepo.testModel(token, endpoint.trim(), apiKey.trim(), model.trim())
                        testing = false
                        if (res == null) {
                            onMessage(
                                if (token.isEmpty()) "先打开「MCP」——测试要经它发请求"
                                else "MCP 不可达，测不了",
                            )
                        } else {
                            result = res
                        }
                    }
                },
                enabled = !testing && token.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (testing) "测试中…" else "发一次最小请求")
            }

            if (result != null) {
                TextButton(
                    onClick = { result = null },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("清掉结果") }
            }
        }
    }
}
