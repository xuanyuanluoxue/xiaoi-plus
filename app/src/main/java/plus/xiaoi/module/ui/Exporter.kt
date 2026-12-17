/* SPDX-License-Identifier: GPL-3.0 */
package plus.xiaoi.module.ui

import android.content.Context
import android.os.Build
import androidx.annotation.WorkerThread
import plus.xiaoi.module.core.Contract
import plus.xiaoi.sdk.kernel.XiaoiCore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 导出：把小爱的记忆、工具清单与能力状态拼成一份 Markdown。
 *
 * 为什么导出这几样：记忆是「小爱对你的了解」，工具与能力是「模块能做什么」。
 * 换机、排障、备份、或者想看清楚模型到底能拿到什么，都靠这份文件。
 *
 * 数据全部走 MCP（`?profile=full`），不直接读小爱私有目录——界面在自己的进程里，
 * 读不到那些文件；走 MCP 还能顺带证明 MCP 是通的。
 *
 * 纯字符串拼接，不写盘：落盘交给系统的「创建文档」选择器，用户自己决定放哪。
 */
object Exporter {

    /** 生成结果。{@code error} 非空时 {@code content} 为空。 */
    data class Doc(val fileName: String, val content: String, val error: String)

    @WorkerThread
    suspend fun build(context: Context, token: String): Doc {
        val snap = BridgeRepo.snapshot(token)
        if (!snap.reachable) {
            return Doc(
                "", "",
                if (token.isBlank()) "先在「配置 → MCP」生成令牌" else "MCP 不可达：${snap.error}",
            )
        }

        val now = Date()
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(now)
        val human = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(now)
        val sb = StringBuilder(8 * 1024)

        sb.line("# 小爱plus 导出")
        sb.line()
        sb.line("> 导出时间：$human · 格式：Markdown")
        sb.line()

        environment(sb, context, snap)
        capabilities(sb, snap)
        tools(sb, token)
        memory(sb, token, "MEMORY", "记忆（MEMORY.md）")
        memory(sb, token, "OUTLINE", "记忆摘要（outline.md）")
        records(sb, token)

        return Doc("xiaoi-plus-export-$stamp.md", sb.toString(), "")
    }

    // ------------------------------------------------------------- 各段

    private fun environment(sb: StringBuilder, context: Context, snap: BridgeRepo.Snapshot) {
        sb.line("## 1. 环境")
        sb.line()
        sb.line("- 应用：小爱plus ${appVersion(context)}")
        // 版本不写死：SDK 版本直接读常量，界面与导出口径一致
        sb.line("- SDK：${plus.xiaoi.module.core.SdkInfo.display()}")
        sb.line(
            "- 设备：${Build.BRAND} ${Build.MODEL}（Android ${Build.VERSION.RELEASE} / " +
                "API ${Build.VERSION.SDK_INT}）",
        )
        sb.line("- 架构：${Build.SUPPORTED_ABIS.joinToString(", ")}")
        sb.line("- 小爱：${targetVersion(context)}")
        sb.line("- 原生核心：${XiaoiCore.version().ifEmpty { "未加载（${XiaoiCore.loadError()}）" }}")
        sb.line("- 已适配的小爱版本：${XiaoiCore.safeSupportedList().ifEmpty { "（读不到）" }}")
        sb.line("- MCP 协议：${Contract.MCP_PROTOCOL}")
        sb.line()
    }

    private fun capabilities(sb: StringBuilder, snap: BridgeRepo.Snapshot) {
        sb.line("## 2. 能力状态")
        sb.line()
        sb.line("| 项 | 值 |")
        sb.line("|---|---|")
        sb.line("| 模型重定向 | ${if (snap.hooksOn) "已安装" else "未安装"} |")
        sb.line("| 配置写入 | ${if (snap.prefsWritable) "可写" else "不可写（配置目录）"} |")
        sb.line("| MCP 端口 | ${snap.port} |")
        sb.line("| 只读档工具数 | ${snap.toolsReadonly.size} |")
        sb.line("| 完整档工具数 | ${snap.toolsFull.size} |")
        sb.line()

        val cfg = snap.config
        if (cfg != null) {
            sb.line("### 当前配置（密钥已脱敏）")
            sb.line()
            sb.line("- 启用：${if (cfg["enabled"] == true) "是" else "否"}")
            sb.line("- 模型：${(cfg["model"] as? String).orEmpty().ifEmpty { "（未填）" }}")
            sb.line("- 端点：${(cfg["endpointHost"] as? String).orEmpty().ifEmpty { "（未填）" }}")
            sb.line(
                "- API Key：" +
                    if (cfg["apiKeySet"] == true) "已设置 ${cfg["apiKeyChars"]} 字符" else "未设置",
            )
            sb.line("- 请求头标识：${if (cfg["marker"] == true) "开" else "关"}")
            sb.line("- 提示词模式：${(cfg["promptMode"] as? String).orEmpty()}")
            sb.line()
        }

        val prompt = snap.prompt
        if (prompt != null) {
            sb.line("### 系统提示词")
            sb.line()
            sb.line("- 长度：${prompt["chars"]} / ${prompt["maxChars"]}")
            sb.line("- 注入出口：${prompt["exitsInstalled"]} 处")
            sb.line("- 实际命中：${prompt["injectionHits"]} 次")
            val ph = (prompt["placeholders"] as? List<*>)?.joinToString(" ") { it.toString() }
            if (!ph.isNullOrEmpty()) sb.line("- 占位符：$ph")
            sb.line()
        }
    }

    private suspend fun tools(sb: StringBuilder, token: String) {
        sb.line("## 3. 工具清单")
        sb.line()
        sb.line("只读档是**小爱自己**能看到的；完整档额外部分是本地客户端（含本设置页）可用的。")
        sb.line()

        val ro = BridgeRepo.tools(token, null)
        sb.line("### 只读档（${ro.size}）")
        sb.line()
        ro.forEach { sb.line("- `${it.name}` — ${it.description.ifEmpty { "（无描述）" }}") }
        sb.line()

        val full = BridgeRepo.tools(token, "full")
        val extra = full.filterNot { f -> ro.any { it.name == f.name } }
        if (extra.isNotEmpty()) {
            sb.line("### 完整档额外（${extra.size}）")
            sb.line()
            extra.forEach { sb.line("- `${it.name}` — ${it.description.ifEmpty { "（无描述）" }}") }
            sb.line()
        }
    }
    private suspend fun memory(sb: StringBuilder, token: String, file: String, title: String) {
        sb.line("## ${if (file == "MEMORY") 4 else 5}. $title")
        sb.line()
        val summary = BridgeRepo.memory(token, file)
        if (summary.error.isNotEmpty()) {
            sb.line("> 读取失败：${summary.error}")
            sb.line()
            return
        }
        if (summary.sections.isEmpty()) {
            sb.line("> 没有内容")
            sb.line()
            return
        }
        sb.line("共 ${summary.sections.size} 个小节、${summary.chars} 字符。")
        sb.line()
        for (section in summary.sections) {
            val one = BridgeRepo.memorySection(token, section, file)
            sb.line("### $section")
            sb.line()
            sb.line(one.text.ifEmpty { "（空）" })
            sb.line()
        }
    }

    /**
     * 用量与运行日志（0.6.0 起）。
     *
     * <p>只导出聚合数字、模型名、host 与已脱敏的诊断日志；**不包含**对话/提示词/响应正文，
     * 也不会出现 API Key 明文（日志在落盘前已由内核统一脱敏）。</p>
     */
    private suspend fun records(sb: StringBuilder, token: String) {
        sb.line("## 6. 用量与记录")
        sb.line()

        val data = BridgeRepo.usageQuery(
            token = token,
            refresh = false,
            range = "30d",
            groupBy = "model",
            bucket = "day",
            seg = "all",
            limit = 0,
        )
        if (data == null) {
            sb.line("> 用量记录读取失败（MCP 不可达或未开启记录）")
            sb.line()
        } else {
            val calls = num(data["calls"])
            val prompt = num(data["prompt"])
            val completion = num(data["completion"])
            val reasoning = num(data["reasoning"])
            val cached = num(data["cached"])
            val cost = (data["cost"] as? Number)?.toDouble() ?: 0.0
            sb.line("### 近 30 天用量汇总")
            sb.line()
            sb.line("- 调用：${calls} 次")
            sb.line("- 输入：${prompt} tokens · 输出：${completion} tokens" +
                (if (reasoning > 0) " · 思考：${reasoning} tokens" else "") +
                (if (cached > 0) " · 缓存命中：${cached} tokens" else ""))
            if (cost > 0) sb.line("- 记录到的费用：${String.format(Locale.ROOT, "%.4f", cost)} 元")
            val persisted = data["persisted"] as? Map<*, *>
            sb.line(
                "- 落盘：" + when {
                    persisted?.get("enabled") == true -> "已启用（${persisted["files"] ?: 0} 个文件、" +
                        "${persisted["rows"] ?: 0} 行、" +
                        "${(persisted["bytes"] as? Number)?.toLong() ?: 0L} 字节）"
                    (persisted?.get("reason") as? String).orEmpty().isNotEmpty() ->
                        "仅内存（${persisted?.get("reason")}）"
                    else -> "仅内存"
                },
            )
            sb.line()

            val breakdown = (data["breakdown"] as? List<*>)?.mapNotNull { it as? Map<*, *> }
                ?: emptyList()
            if (breakdown.isNotEmpty()) {
                sb.line("### 按模型")
                sb.line()
                sb.line("| 模型 | 调用 | 输入 | 输出 | 思考 | 缓存 | 费用 |")
                sb.line("|---|---|---|---|---|---|---|")
                breakdown.take(15).forEach { row ->
                    val model = (row["model"] as? String).orEmpty().ifEmpty { "(未知)" }
                    sb.line(
                        "| ${model.replace("|", "/")} | ${num(row["calls"])} | ${num(row["prompt"])} | " +
                            "${num(row["completion"])} | ${num(row["reasoning"])} | ${num(row["cached"])} | " +
                            "${String.format(Locale.ROOT, "%.4f", (row["cost"] as? Number)?.toDouble() ?: 0.0)} |",
                    )
                }
                sb.line()
            }

            val bySource = (data["bySource"] as? List<*>)?.mapNotNull { it as? Map<*, *> }
                ?: emptyList()
            if (bySource.isNotEmpty()) {
                sb.line("### 按来源")
                sb.line()
                bySource.forEach { row ->
                    val src = (row["source"] as? String).orEmpty()
                    val label = when (src) {
                        "local" -> "本地（第三方模型）"
                        "router", "official" -> "路由 / 官方模型"
                        "upstream" -> "上游账本"
                        else -> src
                    }
                    val toks = num(row["prompt"]) + num(row["completion"]) + num(row["reasoning"])
                    sb.line("- $label：${num(row["calls"])} 次 · $toks tokens")
                }
                sb.line()
            }

            val segs = (data["segments"] as? List<*>)?.mapNotNull { it as? Map<*, *> }
                ?: emptyList()
            if (segs.isNotEmpty()) {
                sb.line("### 用量分段")
                sb.line()
                segs.takeLast(10).forEach { seg ->
                    val host = (seg["host"] as? String).orEmpty()
                    val model = (seg["model"] as? String).orEmpty()
                    val reason = (seg["reason"] as? String).orEmpty()
                    sb.line("- #${seg["id"] ?: "?"} · ${reason.ifEmpty { "-" }} · " +
                        "${model.ifEmpty { "-" }} · ${host.ifEmpty { "-" }}")
                }
                sb.line()
            }
        }

        // 运行日志（落盘，脱敏后）：最多 40 条，从新到旧
        val logs = BridgeRepo.logsPage(
            token = token,
            scope = "saved",
            days = 7,
            limit = 40,
        )
        sb.line("### 最近运行日志（已脱敏，最多 40 条）")
        sb.line()
        if (logs.error.isNotEmpty()) {
            sb.line("> 日志读取失败：${logs.error}")
            sb.line()
        } else if (logs.entries.isEmpty()) {
            sb.line("> 没有落盘日志（可能未开启落盘或刚启动）")
            sb.line()
        } else {
            sb.line("```text")
            logs.entries.reversed().forEach { e ->
                val stamp = java.text.SimpleDateFormat("MM-dd HH:mm:ss", Locale.ROOT)
                    .format(java.util.Date(e.t))
                val role = if (e.role.isNotEmpty() && e.role != "main") " ${e.role}" else ""
                sb.line("$stamp$role ${e.level} #${e.seq} ${e.msg.replace("\n", " ")}")
            }
            sb.line("```")
            sb.line()
        }
    }

    private fun num(v: Any?): Long = (v as? Number)?.toLong() ?: 0L

    // ------------------------------------------------------------- 小工具

    private fun StringBuilder.line(s: String = "") {
        append(s).append('\n')
    }

    private fun appVersion(context: Context): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?"
    }.getOrDefault("?")

    private fun targetVersion(context: Context): String = runCatching {
        val info = context.packageManager
            .getPackageInfo(plus.xiaoi.module.core.config.ConfigProvider.Scope.DEFAULT_TARGET, 0)
        "${info.versionName}（${if (XiaoiCore.safeIsSupported(info.versionName)) "已适配" else "未适配"}）"
    }.getOrDefault("未安装")
}
