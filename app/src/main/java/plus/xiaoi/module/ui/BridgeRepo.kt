/* SPDX-License-Identifier: GPL-3.0 */
package plus.xiaoi.module.ui

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import plus.xiaoi.module.core.Contract
import plus.xiaoi.module.core.ErrorCatalog
import plus.xiaoi.module.core.ToolCatalog
import plus.xiaoi.sdk.BridgeClient
import plus.xiaoi.sdk.HostTools
import plus.xiaoi.sdk.McpClient

/**
 * 界面唯一的数据入口：全部走 MCP 的 HTTP 接口。
 *
 * <p>为什么 UI 不直接读内部状态：设置页跑在自己的进程里，读不到小爱进程里的
 * hook 状态、日志环、注入计数。MCP 就是为这个场景存在的——界面和外部客户端
 * 用的是同一套接口，所以「界面显示正常」本身就是 MCP 可用的一条证据。</p>
 *
 * <p><b>协议细节全在 SDK</b>：JSON-RPC 信封、`?profile=` 档位、工具名与参数名、
 * 两步确认流程都由 `sdk-client`（`HostTools` / `McpClient`）负责。本类只做
 * 「调用方视角的聚合」和「把失败翻成用户能行动的一句话」。</p>
 *
 * <p>所有调用都在 IO 线程，且失败只返回数据（带上原因），不抛异常——网络/服务端
 * 不在是常态（小爱没起、MCP 没开），界面要能安静降级。</p>
 */
object BridgeRepo {

    private const val HOST = "127.0.0.1"

    /** 一次概览所需的全部数据。 */
    data class Snapshot(
        val reachable: Boolean,
        val error: String,
        val hooksOn: Boolean,
        val prefsWritable: Boolean,
        val port: Int,
        val coreVersion: String,
        val toolsReadonly: List<String>,
        val toolsFull: List<String>,
        val config: Map<*, *>?,
        val prompt: Map<*, *>?,
    ) {
        companion object {
            fun down(error: String) = Snapshot(
                reachable = false, error = error, hooksOn = false, prefsWritable = false,
                port = 0, coreVersion = "", toolsReadonly = emptyList(),
                toolsFull = emptyList(), config = null, prompt = null,
            )
        }
    }

    data class LogEntry(
        val seq: Long,
        val t: Long,
        val level: String,
        val msg: String,
        val id: String = "",
        val role: String = "",
    )

    data class Logs(val entries: List<LogEntry>, val lastSeq: Long, val error: String)

    /** 落盘日志的一页（带持久化状态与向更早翻页的游标）。 */
    data class LogsPage(
        val entries: List<LogEntry>,
        val hasMore: Boolean,
        val nextBefore: String,
        val persisted: Boolean,
        val persistReason: String,
        val error: String,
    )

    /** 记录管理（xiaoai_records）的结果。 */
    data class RecordResult(val ok: Boolean, val error: String, val data: Map<*, *>?)

    data class Memory(val sections: List<String>, val chars: Int, val text: String, val error: String)

    /** 单个小节的内容。 */
    data class MemorySection(val found: Boolean, val text: String, val error: String)

    /** 工具名 + 描述（导出用）。 */
    data class ToolInfo(val name: String, val description: String)

    // ------------------------------------------------------------- 公共 API

    suspend fun snapshot(token: String): Snapshot = withContext(Dispatchers.IO) {
        if (token.isEmpty()) return@withContext Snapshot.down(noToken())

        // /health 是原生端点（不是 MCP 工具），仍用 BridgeClient
        val health = runCatching {
            BridgeClient.of(HOST, Contract.BRIDGE_PORT, token).health()
        }.getOrElse { return@withContext Snapshot.down(unreachable()) }
        if (!health.reachable) {
            return@withContext Snapshot.down(
                health.error.ifEmpty { "MCP 未启动（code=${health.code}）" },
            )
        }

        val tools = hostTools(token)
        Snapshot(
            reachable = true,
            error = "",
            hooksOn = "on" == health.hooks,
            prefsWritable = "rw" == health.prefs,
            port = health.port,
            coreVersion = health.version,
            toolsReadonly = toolNames(tools, null),
            toolsFull = toolNames(tools, ToolCatalog.PROFILE_FULL),
            config = payload(tools.config()),
            prompt = payload(tools.prompt()),
        )
    }

    suspend fun logs(token: String, limit: Int, since: Long): Logs = withContext(Dispatchers.IO) {
        if (token.isEmpty()) return@withContext Logs(emptyList(), since, noToken())
        val r = hostTools(token).logs(limit, since)
        val data = payload(r) ?: return@withContext Logs(emptyList(), since, failure(r))
        val rows = data["entries"] as? List<*> ?: emptyList<Any?>()
        val out = rows.mapNotNull { row ->
            val m = row as? Map<*, *> ?: return@mapNotNull null
            LogEntry(
                seq = (m["seq"] as? Number)?.toLong() ?: 0L,
                t = (m["t"] as? Number)?.toLong() ?: 0L,
                level = m["level"] as? String ?: "I",
                msg = m["msg"] as? String ?: "",
            )
        }
        Logs(out, (data["lastSeq"] as? Number)?.toLong() ?: since, "")
    }

    /**
     * 落盘日志查询：支持 scope/level/q/days 过滤与 before 向前翻页。
     *
     * <p>空参数走服务端默认（all + 保留天数），与旧 [logs] 的返回只多不少。</p>
     */
    suspend fun logsPage(
        token: String,
        scope: String = "",
        level: String = "",
        q: String = "",
        days: Int = 0,
        before: String = "",
        limit: Int = 150,
    ): LogsPage = withContext(Dispatchers.IO) {
        if (token.isEmpty()) {
            return@withContext LogsPage(emptyList(), false, "", false, noToken(), noToken())
        }
        val r = hostTools(token).logsQuery(scope, level, q, days, before, limit)
        val data = payload(r)
            ?: return@withContext LogsPage(emptyList(), false, "", false, "", failure(r))
        val rows = data["entries"] as? List<*> ?: emptyList<Any?>()
        val out = rows.mapNotNull { row ->
            val m = row as? Map<*, *> ?: return@mapNotNull null
            LogEntry(
                seq = (m["seq"] as? Number)?.toLong() ?: 0L,
                t = (m["t"] as? Number)?.toLong() ?: 0L,
                level = m["level"] as? String ?: "I",
                msg = m["msg"] as? String ?: "",
                id = m["id"] as? String ?: "",
                role = m["role"] as? String ?: "",
            )
        }
        val pinfo = data["persisted"] as? Map<*, *>
        LogsPage(
            entries = out,
            hasMore = data["hasMore"] == true,
            nextBefore = (data["nextBefore"] as? String).orEmpty(),
            persisted = pinfo?.get("enabled") == true,
            persistReason = (pinfo?.get("reason") as? String).orEmpty(),
            error = "",
        )
    }

    suspend fun memory(token: String, file: String = ToolCatalog.FILE_MEMORY): Memory =
        withContext(Dispatchers.IO) {
            if (token.isEmpty()) return@withContext Memory(emptyList(), 0, "", noToken())
            val r = hostTools(token).memoryOverview(file)
            val data = payload(r)
                ?: return@withContext Memory(emptyList(), 0, "", failure(r))
            val secs = (data["sections"] as? List<*>)?.mapNotNull { it as? String } ?: emptyList()
            val preview = data["preview"] as? List<*> ?: emptyList<Any?>()
            val sb = StringBuilder()
            for (row in preview) {
                val m = row as? Map<*, *> ?: continue
                sb.append("## ").append(m["section"] as? String ?: "").append('\n')
                sb.append(m["text"] as? String ?: "").append("\n\n")
            }
            Memory(secs, (data["chars"] as? Number)?.toInt() ?: 0, sb.toString().trim(), "")
        }

    suspend fun memorySection(
        token: String,
        section: String,
        file: String = ToolCatalog.FILE_MEMORY,
        limit: Int = Contract.MEMORY_GET_LIMIT_MAX,
    ): MemorySection = withContext(Dispatchers.IO) {
        if (token.isEmpty()) return@withContext MemorySection(false, "", noToken())
        val r = hostTools(token).memorySection(file, section, limit)
        val data = payload(r) ?: return@withContext MemorySection(false, "", failure(r))
        MemorySection(
            found = data["found"] == true,
            text = (data["text"] as? String).orEmpty(),
            error = "",
        )
    }

    /**
     * 写记忆。两步确认（先拿令牌再执行）由 SDK 的 `HostTools` 内部完成。
     *
     * 界面里已经是人在敲字、人在点按钮，意图明确，所以由界面代持令牌；
     * 协议上的两步确认照旧执行，不绕过服务端的闸门。
     *
     * @return null 表示成功，否则是错误文案
     */
    suspend fun memoryWrite(
        token: String,
        op: String,
        section: String,
        text: String,
    ): String? = withContext(Dispatchers.IO) {
        if (token.isEmpty()) return@withContext noToken()
        val tools = hostTools(token)
        val r = if (op == ToolCatalog.OP_REPLACE) {
            tools.memoryReplace(ToolCatalog.FILE_MEMORY, section, text)
        } else {
            tools.memoryAppend(ToolCatalog.FILE_MEMORY, section, text)
        }
        if (!r.ok) return@withContext failure(r)
        val data = r.toolPayload() ?: return@withContext "写入结果无法解析"
        if (data["ok"] == true) null
        else (data["error"] as? String) ?: "写入被拒绝"
    }

    /**
     * 写配置（字段名与 MCP 的工具参数一致）。null = 成功，否则错误文案。
     *
     * <p>这是界面唯一的配置写入路径：SDK 管的 {@code config.json} 在小爱侧，
     * 我们（另一个 uid）只能经 MCP 写。两步确认由 SDK 的 HostTools 代做。</p>
     */
    suspend fun saveConfig(token: String, fields: Map<String, Any?>): String? =
        withContext(Dispatchers.IO) {
            if (token.isEmpty()) return@withContext noToken()
            val r = hostTools(token).writeConfig(fields)
            if (!r.ok) return@withContext failure(r)
            val data = r.toolPayload() ?: return@withContext "写入结果无法解析"
            if (data["ok"] == true) null else (data["error"] as? String) ?: "写入被拒绝"
        }

    suspend fun setEnabled(token: String, on: Boolean): String? =
        saveConfig(token, mapOf("enabled" to on))

    suspend fun setBridge(token: String, on: Boolean): String? =
        saveConfig(token, mapOf("bridge" to on))

    /** 用量账本。null = 读不到（MCP 不可达/没令牌）。 */
    suspend fun usage(token: String, refresh: Boolean): Map<*, *>? = withContext(Dispatchers.IO) {
        if (token.isEmpty()) return@withContext null
        val r = hostTools(token).usage(refresh, 0)
        if (!r.ok) return@withContext null
        r.toolPayload()
    }

    /**
     * 记录版用量查询：带时间范围、分组、分桶、segment 与明细分页。
     *
     * @param range  session / today / 7d / 30d / all
     * @param seg    current / all / 数字；空串用服务端默认
     */
    suspend fun usageQuery(
        token: String,
        refresh: Boolean = false,
        range: String = "session",
        groupBy: String = "sourceModel",
        bucket: String = "day",
        seg: String = "",
        limit: Int = 0,
    ): Map<*, *>? = withContext(Dispatchers.IO) {
        if (token.isEmpty()) return@withContext null
        val r = hostTools(token).usageQuery(range, groupBy, bucket, seg, limit, refresh)
        if (!r.ok) return@withContext null
        r.toolPayload()
    }

    /** 用量明细续页（cursor 为上一页返回的 nextCursor）。 */
    suspend fun usageDetailMore(
        token: String,
        range: String,
        seg: String,
        cursor: String,
        limit: Int = 20,
    ): Map<*, *>? = withContext(Dispatchers.IO) {
        if (token.isEmpty()) return@withContext null
        val r = hostTools(token).usageQueryCursor(range, seg, cursor, limit)
        if (!r.ok) return@withContext null
        (r.toolPayload()?.get("detail") as? Map<*, *>)
    }

    // ------------------------------------------------------------- 记录管理

    private fun wrapRecord(r: McpClient.Result): RecordResult {
        if (!r.ok) return RecordResult(false, failure(r), null)
        val data = r.toolPayload() ?: return RecordResult(false, "结果无法解析", null)
        val ok = data["ok"] != false
        val err = (data["error"] as? String).orEmpty()
        return RecordResult(ok, err, data)
    }

    suspend fun recordsStatus(token: String): RecordResult = withContext(Dispatchers.IO) {
        if (token.isEmpty()) return@withContext RecordResult(false, noToken(), null)
        wrapRecord(hostTools(token).recordsStatus())
    }

    suspend fun recordsClearLogs(token: String): RecordResult = withContext(Dispatchers.IO) {
        if (token.isEmpty()) return@withContext RecordResult(false, noToken(), null)
        wrapRecord(hostTools(token).recordsClearLogs())
    }

    suspend fun recordsClearUsage(token: String, beforeMs: Long = 0L): RecordResult =
        withContext(Dispatchers.IO) {
            if (token.isEmpty()) return@withContext RecordResult(false, noToken(), null)
            wrapRecord(hostTools(token).recordsClearUsage(beforeMs))
        }

    suspend fun recordsSetRetention(token: String, fields: Map<String, Any>): RecordResult =
        withContext(Dispatchers.IO) {
            if (token.isEmpty()) return@withContext RecordResult(false, noToken(), null)
            wrapRecord(hostTools(token).recordsSetRetention(fields))
        }

    suspend fun recordsSetEnabled(token: String, fields: Map<String, Any>): RecordResult =
        withContext(Dispatchers.IO) {
            if (token.isEmpty()) return@withContext RecordResult(false, noToken(), null)
            wrapRecord(hostTools(token).recordsSetEnabled(fields))
        }

    /**
     * 模型连通性测试：真发一次最小 chat 请求。
     *
     * <p>请求由小爱进程里的 MCP 发出，与「小爱真实对话」同一份配置、同一个网络出口；
     * 设置页自己不拼 HTTP。返回 {@code null} = MCP 调不通（不是模型不行）。</p>
     */
    suspend fun testModel(
        token: String,
        endpoint: String,
        apiKey: String,
        model: String,
    ): Map<*, *>? = withContext(Dispatchers.IO) {
        if (token.isEmpty()) return@withContext null
        val r = hostTools(token).testModel(endpoint, apiKey, model)
        if (!r.ok) return@withContext null
        r.toolPayload()
    }

    /** 超级岛的一次调用结果。{@code payload} 为 null 表示压根没调通。 */
    data class Island(val payload: Map<*, *>?, val error: String)

    /**
     * 超级岛：{@code probe} 探能力、{@code show} 投递/更新、{@code clear} 收起。
     *
     * <p>走 MCP 而不是界面自己发通知：通知必须由**小爱**发（它才有那个渠道），
     * 而小爱在另一个进程里。这一层只做「调用方视角的聚合」。</p>
     */
    suspend fun island(
        token: String,
        op: String,
        id: String = "",
        title: String = "",
        text: String = "",
        rawParam: String = "",
        style: String = "",
    ): Island = withContext(Dispatchers.IO) {
        if (token.isEmpty()) return@withContext Island(null, noToken())
        val r = hostTools(token).island(op, id, title, text, rawParam, style)
        if (!r.ok) return@withContext Island(null, failure(r))
        val data = r.toolPayload() ?: return@withContext Island(null, "结果无法解析")
        Island(data, "")
    }

    /** 界面回填用的完整配置（含端点、密钥明文与两个策略位）。null = 读不到。 */
    suspend fun editableConfig(token: String): Map<*, *>? = withContext(Dispatchers.IO) {
        if (token.isEmpty()) return@withContext null
        val r = hostTools(token).configEditable()
        if (!r.ok) return@withContext null
        r.toolPayload()?.get("editable") as? Map<*, *>
    }

    /** 工具名 + 描述（导出用）。 */
    suspend fun tools(token: String, profile: String?): List<ToolInfo> =
        withContext(Dispatchers.IO) {
            val res = hostTools(token).toolsList(profile)
            if (!res.ok) return@withContext emptyList()
            val list = res.result?.get("tools") as? List<*> ?: return@withContext emptyList()
            list.mapNotNull { row ->
                val m = row as? Map<*, *> ?: return@mapNotNull null
                val n = m["name"] as? String ?: return@mapNotNull null
                ToolInfo(n, (m["description"] as? String).orEmpty())
            }
        }

    // ------------------------------------------------------------- 内部

    private fun hostTools(token: String): HostTools =
        HostTools.of(HOST, Contract.BRIDGE_PORT, token)

    private fun payload(r: McpClient.Result): Map<*, *>? = if (r.ok) r.toolPayload() else null

    private fun toolNames(tools: HostTools, profile: String?): List<String> {
        val res = tools.toolsList(profile)
        if (!res.ok) return emptyList()
        val list = res.result?.get("tools") as? List<*> ?: return emptyList()
        return list.mapNotNull { (it as? Map<*, *>)?.get("name") as? String }
    }

    /** 把工具/传输层的失败翻成「出了什么问题 + 下一步做什么」。 */
    private fun failure(r: McpClient.Result): String = when {
        r.code == 0 -> unreachable()
        r.code == 401 -> ErrorCatalog.message(ErrorCatalog.Code.TOKEN_ROTATED)
        r.error.isNotEmpty() -> r.error
        else -> ErrorCatalog.message(ErrorCatalog.Code.PORT_UNREACHABLE)
    }

    private fun noToken() = ErrorCatalog.message(ErrorCatalog.Code.NO_TOKEN)

    private fun unreachable() = ErrorCatalog.message(ErrorCatalog.Code.PORT_UNREACHABLE)
}
