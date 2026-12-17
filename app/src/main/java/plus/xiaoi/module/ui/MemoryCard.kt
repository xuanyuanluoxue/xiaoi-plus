/* SPDX-License-Identifier: GPL-3.0 */
package plus.xiaoi.module.ui

import android.content.SharedPreferences
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import plus.xiaoi.module.core.config.ModelPreferences

/**
 * 「配置 → 记忆」。
 *
 * 小爱的记忆是 `MEMORY.md`（按 `##` 小节组织）。这里只做两件事：
 * 看某个小节、往某个小节追加或整段替换。
 *
 * 写之前一定弹确认框——替换会覆盖整段内容，误点一次就丢了。
 * 服务端那层还有两步确认令牌，界面代持（人已经在敲字了，不再多按一次）。
 */
@Composable
fun MemoryCard(
    prefs: SharedPreferences,
    reloadKey: Int,
    onMessage: (String) -> Unit,
) {
    val token = prefs.getString(ModelPreferences.TOKEN, "").orEmpty()
    val scope = rememberCoroutineScope()

    var sections by remember { mutableStateOf<List<String>>(emptyList()) }
    var totalChars by remember { mutableStateOf(0) }
    var loadError by remember { mutableStateOf("") }
    var section by remember { mutableStateOf("") }
    var editor by remember { mutableStateOf("") }
    var loadingSection by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<Pair<String, String>?>(null) } // op to text

    suspend fun reload() {
        val m = BridgeRepo.memory(token)
        sections = m.sections
        totalChars = m.chars
        loadError = m.error
    }

    LaunchedEffect(token, reloadKey) { reload() }

    // 没读到内容（报错 / 零小节）时不给编辑区：写了也只会报错，还容易误以为改成功了。
    val blocked = loadError.isNotEmpty() || sections.isEmpty()

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionLabel("内容")

        SectionCard(
            title = "记忆",
            subtitle = "小爱的 MEMORY.md（按 ## 小节）",
        ) {
            when {
                loadError.isNotEmpty() -> EmptyHint(loadError)
                sections.isEmpty() -> EmptyHint("还没有记忆，或 MCP 未启动")
                else -> {
                    KeyValueRow("小节数", "${sections.size} 个")
                    KeyValueRow("总长度", "$totalChars 字符")

                    // 点标签直接载入该小节，省得手打名字。
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        sections.forEach { name ->
                            FilterChip(
                                selected = name == section,
                                onClick = {
                                    section = name
                                    scope.launch {
                                        loadingSection = true
                                        val r = BridgeRepo.memorySection(token, name)
                                        editor = r.text
                                        loadingSection = false
                                        if (r.error.isNotEmpty()) onMessage(r.error)
                                    }
                                },
                                label = { Text(name) },
                            )
                        }
                    }

                    if (loadingSection) {
                        Text(
                            "载入中…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        if (!blocked) {
            SectionLabel(if (section.isBlank()) "编辑小节" else "编辑「$section」")

            SectionCard(
                title = "写入记忆",
                subtitle = "追加＝同段文字不重复写；替换＝整段覆盖，不可撤销",
            ) {
                OutlinedTextField(
                    value = section,
                    onValueChange = { section = it },
                    label = { Text("小节名") },
                    singleLine = true,
                    supportingText = { Text("点上面的标签直接载入；也可以手填一个小节名") },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = editor,
                    onValueChange = { editor = it },
                    label = { Text("内容") },
                    placeholder = { Text("- 这一行会被追加到该小节末尾") },
                    minLines = 4,
                    maxLines = 12,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // 两个动作等宽，替换用 error 色但仍是次要按钮（outlined），不跟主按钮抢眼。
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Button(
                    onClick = {
                        if (section.isBlank() || editor.isBlank()) {
                            onMessage("名称和内容不能为空")
                        } else {
                            pending = "append" to editor
                        }
                    },
                    modifier = Modifier.weight(1f),
                ) { Text("追加") }
                OutlinedButton(
                    onClick = {
                        if (section.isBlank() || editor.isBlank()) {
                            onMessage("名称和内容不能为空")
                        } else {
                            pending = "replace" to editor
                        }
                    },
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                    modifier = Modifier.weight(1f),
                ) { Text("整段替换") }
            }
        }
    }

    pending?.let { (op, text) ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(if (op == "append") "追加到「$section」？" else "替换「$section」整段？") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "${text.length} 字符",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    // 等宽预览单独垫一层底，跟正文说明分开；只取前 300 字，免把对话框撑爆。
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        ),
                        shape = MaterialTheme.shapes.large,
                    ) {
                        Column(Modifier.padding(16.dp)) { MonoText(text.take(300)) }
                    }
                    if (op == "replace") {
                        Text(
                            "会覆盖该小节原有内容，且没有撤销。",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    pending = null
                    scope.launch {
                        val err = BridgeRepo.memoryWrite(token, op, section, text)
                        if (err == null) {
                            onMessage("已写入「$section」")
                            reload()
                        } else {
                            onMessage(err)
                        }
                    }
                }) { Text("确认") }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("取消") } },
        )
    }
}
