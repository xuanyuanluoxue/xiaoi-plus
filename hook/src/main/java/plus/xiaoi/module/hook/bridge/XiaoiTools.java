/* SPDX-License-Identifier: GPL-3.0 */
package plus.xiaoi.module.hook.bridge;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 小爱 MCP 的数据来源（原 {@code McpBridge.Tools}）。
 *
 * <p>协议层已经不认识这些方法了——工具表在 {@link XiaoiToolSet} 里登记，
 * 这里只是「工具要什么数据」的契约，由 {@link plus.xiaoi.module.hook.HostTools} 实现。</p>
 */
public interface XiaoiTools {

    /** 核心 hook 是否完整生效（health 的 hooks= 字段）。 */
    boolean hooksActive();

    /** 配置是否可写（health 的 prefs= 字段）。false 时配置写一律降级。 */
    boolean prefsWritable();

    Map<String, Object> status();

    /** 配置现状；{@code full} 为 true 时额外返回可编辑的完整值（含密钥明文）。 */
    Map<String, Object> config(boolean full);

    Map<String, Object> logs(int limit, long since);

    Map<String, Object> stats(int days);

    /** 系统提示词现状（含注入命中次数）。 */
    Map<String, Object> prompt();

    /** 读记忆小节。 */
    Map<String, Object> memoryRead(String file, String section, int limit);

    /** 追加到记忆小节（幂等由实现保证）。 */
    Map<String, Object> memoryAppend(String file, String section, String text);

    /** 整体替换记忆小节。 */
    Map<String, Object> memoryReplace(String file, String section, String text);

    /** 写配置；返回 {ok, applied[], note} 或 {ok:false, error}。 */
    Map<String, Object> configWrite(List<ConfigWrite.Op> ops);

    /**
     * 模型连通性测试：真发一次最小 chat 请求。
     *
     * <p>只读探针，不写任何配置；参数留空表示用当前保存的值。</p>
     */
    Map<String, Object> testModel(String baseUrl, String apiKey, String model);

    /**
     * 超级岛：{@code probe} 只看能力，{@code show} 投递，{@code clear} 收起。
     *
     * <p>幂等键是 {@code id}：同一个 id 重复 {@code show} 是「更新那一条」。</p>
     *
     * @param rawParam 非空则原样当 {@code miui.focus.param} 投递
     */
    Map<String, Object> island(String op, String id, String title, String text, String rawParam,
                              String style);

    /**
     * 用量账本。
     *
     * @param refresh 是否先拉一次上游账本（中转站 {@code /v1/usage}）
     * @param limit   最近多少条明细；{@code <= 0} 不要明细
     */
    Map<String, Object> usage(boolean refresh, int limit);

    /**
     * 记录版日志查询（持久化 + 过滤 + 分页）。
     *
     * <p>默认实现退回内存环，保持旧实现的兼容；{@code HostTools} 走
     * {@code RecordGlue.queryLogs}。</p>
     *
     * @param scope live=只看内存环，saved=只看落盘，all/空=两者合并
     */
    default Map<String, Object> logsQuery(int limit, String level, String q, int days,
                                          String before, String scope) {
        return logs(limit, 0L);
    }

    /**
     * 记录版用量查询：在 {@link #usage} 的基础上补聚合（bySource / breakdown /
     * series）、明细分页、segment 与保留策略。默认实现只返回旧结构。
     */
    default Map<String, Object> usageQuery(Map<String, Object> args) {
        boolean refresh = args != null && Boolean.TRUE.equals(args.get("refresh"));
        int limit = 0;
        Object raw = args == null ? null : args.get("limit");
        if (raw instanceof Number) limit = ((Number) raw).intValue();
        return usage(refresh, limit);
    }

    /** 记录管理（状态 / 清空 / 保留策略 / 开关）。默认实现报不可用。 */
    default Map<String, Object> records(String op, Map<String, Object> args) {
        Map<String, Object> m = new HashMap<String, Object>();
        m.put("ok", Boolean.FALSE);
        m.put("error", "记录功能不可用");
        return m;
    }
}
