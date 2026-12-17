/* SPDX-License-Identifier: GPL-3.0 */
package plus.xiaoi.module.ui

import android.content.Context
import android.content.SharedPreferences
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import plus.xiaoi.module.core.Contract
import plus.xiaoi.module.core.SdkInfo
import plus.xiaoi.module.core.config.ModelPreferences
import plus.xiaoi.sdk.kernel.XiaoiCore

/**
 * 关于：版本、数据入口（日志 / 导出）、支持，以及置底的小爱版本适配列表。
 *
 * <p>项目主页 / 问题反馈 / 贡献者在主页已有入口，这里不重复；MCP 协议版本属于
 * 协议细节，也不再放在用户可见的版本列表里。只读信息行不带图标，只有可进入的
 * 入口行保留左侧图标。</p>
 */
@Composable
fun AboutScreen(
    prefs: SharedPreferences?,
    reloadKey: Int,
    modifier: Modifier = Modifier,
    onMessage: (String) -> Unit = {},
    onOpenDetail: (Detail) -> Unit = {},
) {
    val context = LocalContext.current
    val apkVersion = remember(context) { versionName(context) }
    // 映射表内容要跨 JNI 读，放到 remember 里，别每次重组都读一遍。
    val supportedList = remember { XiaoiCore.safeSupportedList() }
    val versions = remember(supportedList) {
        supportedList.split(',').map { it.trim() }.filter { it.isNotEmpty() }
    }
    // 当前安装的小爱版本：拿不到就不下结论，也不假装已适配。
    val installedVersion = remember(context) {
        runCatching {
            context.packageManager
                .getPackageInfo(XIAOI_PACKAGE, 0).versionName ?: ""
        }.getOrDefault("")
    }
    val supported = remember(installedVersion, supportedList) {
        installedVersion.isNotEmpty() &&
            runCatching { XiaoiCore.safeIsSupported(installedVersion) }.getOrDefault(false)
    }
    val token = prefs?.getString(ModelPreferences.TOKEN, "").orEmpty()
    val scope = rememberCoroutineScope()
    var pendingExport by remember { mutableStateOf<String?>(null) }

    // 落盘交给系统的「创建文档」选择器：用户自己决定放哪，应用不需要存储权限。
    val saver = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/markdown"),
    ) { uri ->
        val text = pendingExport
        pendingExport = null
        if (uri != null && text != null) {
            scope.launch {
                val err = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use {
                            it.write(text.toByteArray())
                        } ?: throw IllegalStateException("无法打开目标文件")
                    }.exceptionOrNull()?.let { "写入失败：${it.message}" } ?: ""
                }
                onMessage(if (err.isEmpty()) "已导出" else err)
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (prefs == null) ServiceMissingCard()

        SectionLabel("版本")
        RowGroup {
            InfoCard(0, 3, "APK 版本", apkVersion)
            InfoCard(1, 3, "SDK 版本", SdkInfo.VERSION)
            InfoCard(2, 3, "MCP 端口", "${Contract.BRIDGE_PORT}")
        }

        SectionLabel("数据")
        RowGroup {
            EntryCard(
                index = 0,
                count = 2,
                icon = XiaoiIcons.Logs,
                title = "日志",
                subtitle = "落盘运行日志 + 内存环（可过滤、翻页、清空落盘）",
                onClick = { onOpenDetail(Detail.Logs) },
            )
            EntryCard(
                index = 1,
                count = 2,
                icon = XiaoiIcons.FileDownload,
                title = "导出数据",
                subtitle = "记忆 + 工具清单 + 能力状态 + 用量与日志（Markdown）",
                onClick = {
                    scope.launch {
                        val doc = Exporter.build(context, token)
                        if (doc.error.isNotEmpty()) {
                            onMessage(doc.error)
                        } else {
                            pendingExport = doc.content
                            saver.launch(doc.fileName)
                        }
                    }
                },
            )
        }

        SectionLabel("支持")
        RowGroup {
            // 两个渠道（爱发电 / 微信收款码）在二级页里，
            // 关于页只放一行入口，保持可扫读。
            EntryCard(
                index = 0,
                count = 1,
                icon = XiaoiIcons.VolunteerActivism,
                title = "支持小爱plus",
                subtitle = "爱发电 · 微信收款码",
                onClick = { onOpenDetail(Detail.Support) },
            )
        }

        // 适配信息优先级低，放在页面最底部；一行状态 + 一行等宽版本号，不再逐行列表。
        SectionCard(
            title = "小爱版本适配",
            subtitle = when {
                versions.isEmpty() -> "SDK 未加载，读不到适配表"
                installedVersion.isEmpty() -> "共 ${versions.size} 个已适配版本 · 读不到当前版本号"
                supported -> "当前 $installedVersion 已适配 · 共 ${versions.size} 个"
                else -> "当前 $installedVersion 未适配 · 共 ${versions.size} 个"
            },
        ) {
            if (versions.isNotEmpty()) {
                VersionLine(versions = versions, current = installedVersion)
                if (installedVersion.isNotEmpty() && !supported) {
                    Text(
                        "小爱升级后会重新混淆，版本对不上默认拒绝安装；" +
                            "确需尝试可在「配置 → 第三方大模型」高级选项打开「未适配版本手动安装」。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** 已适配版本挤在一行等宽文本里；当前安装的版本用主色标出，不再逐行展开。 */
@Composable
private fun VersionLine(versions: List<String>, current: String) {
    val scheme = MaterialTheme.colorScheme
    Text(
        text = buildAnnotatedString {
            versions.forEachIndexed { index, version ->
                if (index > 0) append("  ·  ")
                if (version == current) {
                    withStyle(SpanStyle(color = scheme.primary, fontWeight = FontWeight.SemiBold)) {
                        append(version)
                    }
                } else {
                    append(version)
                }
            }
        },
        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
        color = scheme.onSurfaceVariant,
    )
}

/** 小爱宿主包名：与 ConfigProvider.Scope.DEFAULT_TARGET 保持一致。 */
private const val XIAOI_PACKAGE = "com.miui.voiceassist"

private fun versionName(context: Context): String = runCatching {
    context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?"
}.getOrDefault("?")
