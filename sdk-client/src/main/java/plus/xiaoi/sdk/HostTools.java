/* SPDX-License-Identifier: Apache-2.0 */
package plus.xiaoi.sdk;

import java.util.LinkedHashMap;
import java.util.Map;

import plus.xiaoi.module.Json;
import plus.xiaoi.module.core.Contract;
import plus.xiaoi.module.core.ToolCatalog;

/**
 * MCP 工具的强类型封装（7 个工具，纯 JVM，零依赖）。
 *
 * <p>为什么要这一层：{@link McpClient} 只认「方法名 + 参数对象」，调用方要自己拼
 * 工具名、参数名、档位（写类工具只在 {@code full} 档存在）、还要自己从
 * {@code content[0].text} 里把 JSON 抠出来。这些全是协议细节，不该让每个调用方重写一遍
 * ——App 的界面与第三方客户端现在共用这一层。</p>
 *
 * <p>约定：</p>
 * <ul>
 *   <li>所有方法返回 {@link McpClient.Result}，<b>不抛异常</b>；结构化结果用
 *       {@code result.toolPayload()} 取。</li>
 *   <li>读类工具走服务端默认档；写类工具（记忆写、热切换模型）自动走
 *       {@link ToolCatalog#PROFILE_FULL}。</li>
 *   <li>{@code memoryAppend} / {@code memoryReplace} <b>内部完成两步确认</b>：先拿
 *       confirmToken，再带令牌重放。服务端的闸门照旧生效，客户端只是代持令牌。</li>
 * </ul>
 */
public final class HostTools {

    private final McpClient mcp;
    private final String prefix;

    public HostTools(McpClient mcp) {
        this(mcp, "");
    }

    /**
     * @param mcp    MCP 客户端
     * @param prefix 工具名前缀（含分隔符，如 {@code "xiaoi__"}）；空串表示不加
     */
    public HostTools(McpClient mcp, String prefix) {
        if (mcp == null) throw new IllegalArgumentException("mcp 不能为空");
        this.mcp = mcp;
        this.prefix = prefix == null ? "" : prefix;
    }

    /** 便捷构造：{@code http://host:port}。 */
    public static HostTools of(String host, int port, String token) {
        return new HostTools(McpClient.of(host, port, token));
    }

    /** 本机默认端点（8771）。 */
    public static HostTools loopback(String token) {
        return of("127.0.0.1", Contract.BRIDGE_PORT, token);
    }

    public McpClient mcp() {
        return mcp;
    }

    /** 加上前缀后的实际工具名。 */
    public String toolName(String tool) {
        return ToolCatalog.withPrefix(prefix, tool);
    }

    // ------------------------------------------------------------- 只读

    /** 运行状态：hook 是否安装、可写否、端口、内核版本、适配列表。 */
    public McpClient.Result status() {
        return call(ToolCatalog.STATUS, null);
    }

    /** 当前配置摘要（端点只给 host、密钥只给长度）。 */
    public McpClient.Result config() {
        return call(ToolCatalog.CONFIG, null);
    }

    /**
     * 配置 + 可编辑的完整值（界面回填用）。
     *
     * <p>{@code xiaoai_config} 在完整档会多返回一个 {@code editable} 段（端点、密钥明文、
     * 模型、开关、视觉、手动安装、提示词）。只读档拿不到它——这是刻意的：把明文密钥
     * 交给一个「只读诊断」档位没有道理。</p>
     */
    public McpClient.Result configEditable() {
        // 显式走 full 档：CONFIG 在只读档也有，但只有 full 才带 editable 段
        return mcp.toolsCall(toolName(ToolCatalog.CONFIG), (Map<String, Object>) null,
                ToolCatalog.PROFILE_FULL);
    }

    /** 日志环。{@code limit <= 0} 用服务端默认，{@code since <= 0} 表示从头。 */
    public McpClient.Result logs(int limit, long since) {
        Map<String, Object> args = Json.obj();
        if (limit > 0) args.put(ToolCatalog.ARG_LIMIT, Integer.valueOf(limit));
        if (since > 0) args.put(ToolCatalog.ARG_SINCE, Long.valueOf(since));
        return call(ToolCatalog.LOGS, args);
    }

    /** 用量统计。{@code days <= 0} 用服务端默认。 */
    public McpClient.Result stats(int days) {
        Map<String, Object> args = Json.obj();
        if (days > 0) args.put(ToolCatalog.ARG_DAYS, Integer.valueOf(days));
        return call(ToolCatalog.STATS, args);
    }

    /** 提示词：模式/正文长度/占位符/出口数/注入命中次数。 */
    public McpClient.Result prompt() {
        return call(ToolCatalog.PROMPT, null);
    }

    /**
     * token 消耗计数。
     *
     * @param refresh 是否先拉一次上游账本（较慢，需要端点可达）
     * @param limit   最近明细条数，0 = 只要汇总
     */
    public McpClient.Result usage(boolean refresh, int limit) {
        Map<String, Object> args = Json.obj();
        args.put("refresh", Boolean.valueOf(refresh));
        args.put("limit", Integer.valueOf(limit));
        return call(ToolCatalog.USAGE, args);
    }

    /**
     * 模型连通性测试：真发一次最小 chat 请求。
     *
     * <p>参数留空表示用服务端当前保存的值。它**不写配置**，但会让上游产生一次极小计费，
     * 所以只在完整档暴露；不需要两步确认。</p>
     */
    public McpClient.Result testModel(String endpoint, String apiKey, String model) {
        Map<String, Object> args = Json.obj();
        if (endpoint != null && endpoint.trim().length() > 0) args.put("endpoint", endpoint.trim());
        if (apiKey != null && apiKey.trim().length() > 0) args.put("apiKey", apiKey.trim());
        if (model != null && model.trim().length() > 0) args.put("model", model.trim());
        return mcp.toolsCall(toolName(ToolCatalog.TEST_MODEL), args, ToolCatalog.PROFILE_FULL);
    }

    /**
     * 超级岛：探活 / 显示 / 收起。
     *
     * <p>只有 {@code show} 有副作用（投递一条本地通知），而且不是破坏性的：同 {@code id}
     * 重复调用是「更新那一条」，{@code clear} 就收起。所以**不走两步确认**——
     * 否则「MCP 触发超级岛」每弹一次都要先换一次令牌，等于不能触发。</p>
     *
     * @param op       {@code probe} / {@code show} / {@code clear}
     * @param id       幂等键；空串用服务端默认
     * @param title    右侧大字；空串用服务端默认
     * @param text     正文；空串用服务端默认
     * @param rawParam 岛 JSON 原文；非空则原样投递（校准结构用）
     * @param style    {@code focus}（默认，带 {@code miui.focus.param}）或 {@code plain}（只靠渠道）
     */
    public McpClient.Result island(String op, String id, String title, String text,
                                   String rawParam, String style) {
        Map<String, Object> args = Json.obj();
        args.put(ToolCatalog.ARG_OP, op == null ? ToolCatalog.OP_PROBE : op);
        if (id != null && id.length() > 0) args.put(ToolCatalog.ARG_ID, id);
        if (title != null && title.length() > 0) args.put(ToolCatalog.ARG_TITLE, title);
        if (text != null && text.length() > 0) args.put(ToolCatalog.ARG_TEXT, text);
        if (rawParam != null && rawParam.length() > 0) args.put(ToolCatalog.ARG_RAW, rawParam);
        if (style != null && style.length() > 0) args.put(ToolCatalog.ARG_STYLE, style);
        return mcp.toolsCall(toolName(ToolCatalog.ISLAND), args, ToolCatalog.PROFILE_FULL);
    }

    /** 只探活，不投递。 */
    public McpClient.Result islandProbe() {
        return island(ToolCatalog.OP_PROBE, null, null, null, null, null);
    }

    /** 工具清单。{@code profile} 为空时用服务端默认档。 */
    public McpClient.Result toolsList(String profile) {
        return mcp.toolsList(profile);
    }

    // ------------------------------------------------------------- 记忆
    //
    // 读也在 full 档：MCP 只在 full 档暴露 xiaoai_memory（只读档刻意不含记忆）。

    /** 概览：小节列表 + 每节前几条。 */
    public McpClient.Result memoryOverview(String file) {
        return memory(file, "", 0);
    }

    /** 单节全文。{@code limit <= 0} 用服务端默认。 */
    public McpClient.Result memorySection(String file, String section, int limit) {
        return memory(file, section, limit);
    }

    /** 追加到小节末尾（同段文字已存在时服务端不会重复写）。 */
    public McpClient.Result memoryAppend(String file, String section, String text) {
        return writeMemory(ToolCatalog.OP_APPEND, file, section, text);
    }

    /** 整段替换该小节（不可撤销）。 */
    public McpClient.Result memoryReplace(String file, String section, String text) {
        return writeMemory(ToolCatalog.OP_REPLACE, file, section, text);
    }

    // ------------------------------------------------------------- 写配置

    /** 热切换模型（走配置写入，立即生效）。 */
    public McpClient.Result switchModel(String model) {
        Map<String, Object> args = Json.obj();
        args.put(ToolCatalog.ARG_MODEL, model == null ? "" : model);
        return call(ToolCatalog.SWITCH_MODEL, args);
    }

    /**
     * 写配置（完整字段，0.3.1 起）。
     *
     * <p>MCP 的 {@code xiaoai_switch_model} 从「只换模型」扩展成「写配置」：
     * 传哪些字段就改哪些，没传的不动。写类工具只在 {@code full} 档存在，
     * 并且会走两步确认（先拿令牌再重放）——与记忆写同一套闸门。</p>
     *
     * <p>可用键：{@code model} / {@code endpoint} / {@code apiKey} / {@code enabled} /
     * {@code marker} / {@code vision} / {@code forceUnsupported} / {@code promptText} /
     * {@code promptMode}。{@code bridge} / {@code token} 是写入通道本身的开关与凭据，
     * 存在客户端一侧，MCP 会拒绝写它们（否则第一次关掉 MCP 就再也打不开）。</p>
     */
    public McpClient.Result writeConfig(Map<String, Object> fields) {
        if (fields == null || fields.isEmpty()) {
            return McpClient.Result.failure(0, "没有要写入的字段", null);
        }
        Map<String, Object> args = Json.obj();
        for (Map.Entry<String, Object> e : fields.entrySet()) {
            args.put(e.getKey(), e.getValue());
        }

        McpClient.Result first = call(ToolCatalog.SWITCH_MODEL, args);
        if (!first.ok) return first;

        Map<String, Object> payload = first.toolPayload();
        if (payload == null) return first;

        Object token = payload.get(ToolCatalog.ARG_CONFIRM);
        if (!(token instanceof String) || ((String) token).length() == 0) {
            return first;
        }
        Map<String, Object> confirmed = new LinkedHashMap<String, Object>(args);
        confirmed.put(ToolCatalog.ARG_CONFIRM, token);
        return call(ToolCatalog.SWITCH_MODEL, confirmed);
    }

    // ------------------------------------------------------------- 记录（0.6.0）

    /**
     * 落盘日志查询：{@code scope} live/saved/all，外加级别/关键字/天数/翻页游标。
     * 不传这些参数时与 {@link #logs(int, long)} 行为一致。
     */
    public McpClient.Result logsQuery(String scope, String level, String q, int days,
                                      String before, int limit) {
        Map<String, Object> args = Json.obj();
        if (limit > 0) args.put(ToolCatalog.ARG_LIMIT, Integer.valueOf(limit));
        if (scope != null && scope.length() > 0) args.put(ToolCatalog.ARG_SCOPE, scope);
        if (level != null && level.length() > 0) args.put(ToolCatalog.ARG_LEVEL, level);
        if (q != null && q.length() > 0) args.put(ToolCatalog.ARG_Q, q);
        if (days > 0) args.put(ToolCatalog.ARG_DAYS, Integer.valueOf(days));
        if (before != null && before.length() > 0) args.put(ToolCatalog.ARG_BEFORE, before);
        return call(ToolCatalog.LOGS, args);
    }

    /**
     * 记录版用量查询：range/groupBy/bucket/seg/cursor 都可由服务端取默认。
     *
     * @param range   session / today / 7d / 30d / all；空串用服务端默认
     * @param groupBy sourceModel / source / model / day / week / month；空串用服务端默认
     * @param bucket  day / week / month；空串用服务端默认
     * @param seg     current / all / 数字；空串用服务端默认
     * @param limit   明细条数上限，0 = 只要聚合
     */
    public McpClient.Result usageQuery(String range, String groupBy, String bucket,
                                       String seg, int limit, boolean refresh) {
        Map<String, Object> args = Json.obj();
        args.put("refresh", Boolean.valueOf(refresh));
        args.put("limit", Integer.valueOf(Math.max(0, limit)));
        if (range != null && range.length() > 0) args.put(ToolCatalog.ARG_RANGE, range);
        if (groupBy != null && groupBy.length() > 0) args.put(ToolCatalog.ARG_GROUP_BY, groupBy);
        if (bucket != null && bucket.length() > 0) args.put(ToolCatalog.ARG_BUCKET, bucket);
        if (seg != null && seg.length() > 0) args.put(ToolCatalog.ARG_SEG, seg);
        return call(ToolCatalog.USAGE, args);
    }

    /** 带游标的用量明细续页（其余参数同上）。 */
    public McpClient.Result usageQueryCursor(String range, String seg, String cursor, int limit) {
        Map<String, Object> args = Json.obj();
        args.put("refresh", Boolean.FALSE);
        args.put("limit", Integer.valueOf(Math.max(1, limit)));
        if (range != null && range.length() > 0) args.put(ToolCatalog.ARG_RANGE, range);
        if (seg != null && seg.length() > 0) args.put(ToolCatalog.ARG_SEG, seg);
        if (cursor != null && cursor.length() > 0) args.put(ToolCatalog.ARG_CURSOR, cursor);
        return call(ToolCatalog.USAGE, args);
    }

    /** 记录状态（只读，不需要确认）。 */
    public McpClient.Result recordsStatus() {
        return records(ToolCatalog.OP_STATUS, null);
    }

    /** 清空已落盘日志（写操作，自动两步确认）。 */
    public McpClient.Result recordsClearLogs() {
        return records(ToolCatalog.OP_CLEAR_LOGS, null);
    }

    /**
     * 清空用量记录（写操作，自动两步确认）。
     *
     * @param beforeMs 毫秒时间戳；{@code > 0} 只清更早的，{@code <= 0} 全清
     */
    public McpClient.Result recordsClearUsage(long beforeMs) {
        Map<String, Object> args = Json.obj();
        if (beforeMs > 0L) args.put(ToolCatalog.ARG_BEFORE, Long.valueOf(beforeMs));
        return records(ToolCatalog.OP_CLEAR_USAGE, args);
    }

    /** 调整保留策略（写操作，自动两步确认）。键见 {@code xiaoai_records} 的入参。 */
    public McpClient.Result recordsSetRetention(Map<String, Object> retention) {
        return records(ToolCatalog.OP_SET_RETENTION, retention);
    }

    /** 开关四类落盘（写操作，自动两步确认）。键：logs/usage/upstream/stats。 */
    public McpClient.Result recordsSetEnabled(Map<String, Object> flags) {
        return records(ToolCatalog.OP_SET_ENABLED, flags);
    }

    /**
     * 记录管理的通用入口：{@code op=status} 直接返回；写操作自动走两步确认
     * （服务端返回 confirmToken 就带令牌重放一次）。
     */
    public McpClient.Result records(String op, Map<String, Object> fields) {
        Map<String, Object> args = Json.obj();
        args.put(ToolCatalog.ARG_OP, op == null || op.length() == 0 ? ToolCatalog.OP_STATUS : op);
        if (fields != null) {
            for (Map.Entry<String, Object> e : fields.entrySet()) {
                if (e.getKey() != null && e.getValue() != null) args.put(e.getKey(), e.getValue());
            }
        }
        McpClient.Result first = call(ToolCatalog.RECORDS, args);
        if (!first.ok) return first;
        Map<String, Object> payload = first.toolPayload();
        if (payload == null) return first;
        Object token = payload.get(ToolCatalog.ARG_CONFIRM);
        if (!(token instanceof String) || ((String) token).length() == 0) {
            return first;
        }
        Map<String, Object> confirmed = new LinkedHashMap<String, Object>(args);
        confirmed.put(ToolCatalog.ARG_CONFIRM, token);
        return call(ToolCatalog.RECORDS, confirmed);
    }

    // ------------------------------------------------------------- 内部

    private McpClient.Result call(String tool, Map<String, Object> args) {
        return mcp.toolsCall(toolName(tool), args, profileFor(tool));
    }

    /** 只读档里没有的工具一律走 full（写类工具只在 full 暴露）。 */
    private static String profileFor(String tool) {
        return ToolCatalog.READONLY.contains(tool) ? null : ToolCatalog.PROFILE_FULL;
    }

    private McpClient.Result memory(String file, String section, int limit) {
        Map<String, Object> args = Json.obj();
        args.put(ToolCatalog.ARG_OP, ToolCatalog.OP_GET);
        args.put(ToolCatalog.ARG_FILE, normalizeFile(file));
        if (section != null && section.length() > 0) {
            args.put(ToolCatalog.ARG_SECTION, section);
        }
        if (limit > 0) args.put(ToolCatalog.ARG_LIMIT, Integer.valueOf(limit));
        return call(ToolCatalog.MEMORY, args);
    }

    private McpClient.Result writeMemory(String op, String file, String section, String text) {
        Map<String, Object> args = Json.obj();
        args.put(ToolCatalog.ARG_OP, op);
        args.put(ToolCatalog.ARG_FILE, normalizeFile(file));
        args.put(ToolCatalog.ARG_SECTION, section == null ? "" : section);
        args.put(ToolCatalog.ARG_TEXT, text == null ? "" : text);

        McpClient.Result first = call(ToolCatalog.MEMORY, args);
        if (!first.ok) return first;

        Map<String, Object> payload = first.toolPayload();
        if (payload == null) return first;

        Object token = payload.get(ToolCatalog.ARG_CONFIRM);
        if (!(token instanceof String) || ((String) token).length() == 0) {
            // 服务端没要求二次确认：要么直接执行了，要么返回了业务错误，都在 payload 里
            return first;
        }

        Map<String, Object> confirmed = new LinkedHashMap<String, Object>(args);
        confirmed.put(ToolCatalog.ARG_CONFIRM, token);
        return call(ToolCatalog.MEMORY, confirmed);
    }

    private static String normalizeFile(String file) {
        return file == null || file.length() == 0 ? ToolCatalog.FILE_MEMORY : file;
    }

    @Override
    public String toString() {
        return "HostTools(" + mcp + (prefix.length() == 0 ? "" : ", prefix=" + prefix) + ")";
    }
}
