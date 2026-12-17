/* SPDX-License-Identifier: GPL-3.0 */
package plus.xiaoi.module.hook;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import plus.xiaoi.module.Json;
import plus.xiaoi.module.core.UsageRecord;
import plus.xiaoi.sdk.xiaoi.UsageLedger;
import plus.xiaoi.sdk.xiaoi.UsageProbe;

/**
 * 用量账本的宿主胶水：把「我们数到的」和「上游账本上的」对上。
 *
 * <p>三个数各有来源，刻意不合并：</p>
 * <ul>
 *   <li><b>local</b>：拦截层数到的 token（{@link UsageRecord#fromOpenAiUsage}）。
 *       只覆盖走中转的请求，但能细分到模型与每次对话。</li>
 *   <li><b>upstream</b>：中转站 {@code GET /v1/usage} 的账本（已用金额/剩余）。
 *       最权威，但只有整账号一个数。</li>
 *   <li><b>officialDelta</b>：{@code upstream.used} 的增长里，减去我们 local 记录已知成本的
 *       部分。官方模型（走小爱自己的云）没有本地拦截点，只能这样反推。</li>
 * </ul>
 *
 * <p>官方模型桶自 0.6.0 起命名为 {@code router}（走路由/官方模型那一侧），
 * 旧键 {@code official} 仍作为兼容别名返回；0.6.0 之前的记录里 {@code official}
 * 会被内核归一为 {@code router}。</p>
 *
 * <p>官方差值只是「差额」，不是精确账单：我们并不知道 upstream 每次调用各收多少，
 * 所以差额里同时混着官方消耗与「本地记录缺成本」的部分。所以字段名写成
 * {@code officialDeltaEstimate}，并在 {@code note} 里说清楚——不假装是精确值。</p>
 *
 * <p>落盘：每次 {@link #record} 同时写进内存账本与 {@code records/usage/}；
 * 重启后 {@link #restore} 从磁盘恢复上游快照与官方差值。</p>
 */
final class UsageStore {

    /** 进程内账本；跨工具调用保留。 */
    static final UsageLedger LEDGER = new UsageLedger(UsageLedger.DEFAULT_CAPACITY);

    /** 上一次拉上游账本时的 used 值，用来算增量。 */
    private static double sLastUpstreamUsed = -1d;
    /** 上一次上游快照之后的净增量（官方差值估算）。 */
    private static double sOfficialDelta;

    private UsageStore() {}

    /** 记一条本地用量（拦截层调用）：内存 + 落盘。 */
    static void record(UsageRecord r) {
        LEDGER.record(r);
        try {
            RecordGlue.recordUsage(r);
        } catch (Throwable ignored) {
            // 落盘失败不影响记账
        }
    }

    /** 重启恢复：上游快照与官方差值从记录目录读回内存。 */
    static void restore() {
        try {
            Map<String, Object> last = RecordGlue.latestUpstream();
            if (last != null) {
                long t = longOf(last, "t");
                double used = doubleOf(last, "used");
                double remaining = doubleOf(last, "remaining");
                String plan = strOf(last, "plan");
                if (t > 0L) {
                    LEDGER.upstream(used, remaining, plan, t);
                    sLastUpstreamUsed = used;
                }
            }
            sOfficialDelta = RecordGlue.officialDelta();
        } catch (Throwable ignored) {
        }
    }

    /** 清空内存账本（不动磁盘）。 */
    static void clearLedger() {
        LEDGER.clear();
        sLastUpstreamUsed = -1d;
        sOfficialDelta = 0d;
    }

    /** 切换端点/模型时清空（旧账与新账混在一起没有意义）。 */
    static void reset() {
        clearLedger();
        try {
            RecordGlue.resetSegment("manual");
        } catch (Throwable ignored) {
        }
    }

    /**
     * 汇总，可选先拉一次上游。
     *
     * @param refresh 是否拉上游账本
     * @param limit   明细条数（0 = 不要）
     */
    static Map<String, Object> snapshot(String baseUrl, String apiKey,
                                        boolean refresh, int limit) {
        String refreshError = "";
        if (refresh) {
            UsageProbe.Snapshot s = UsageProbe.fetch(baseUrl, apiKey);
            if (s == null) {
                refreshError = "上游账本不可达（端点 / 密钥 / 网关可能不同）";
            } else {
                long now = System.currentTimeMillis();
                // 增量：这次 used - 上次 used。第一次拉只记基线，不产生「官方消耗」。
                if (sLastUpstreamUsed >= 0 && s.used >= sLastUpstreamUsed) {
                    sOfficialDelta += s.used - sLastUpstreamUsed;
                }
                sLastUpstreamUsed = s.used;
                UsageProbe.apply(LEDGER, s, now);
                try {
                    RecordGlue.recordUpstream(now, s.used, s.remaining, s.plan,
                            HostTools.hostOf(baseUrl));
                    RecordGlue.setOfficialDelta(sOfficialDelta);
                } catch (Throwable ignored) {
                }
            }
        }

        Map<String, Object> m = Json.obj();
        List<Object> router = totalsOf(UsageRecord.SRC_ROUTER);
        m.put("local", totalsOf(UsageRecord.SRC_LOCAL));
        m.put("router", router);
        m.put("official", router); // 兼容别名：0.6.0 前叫 official
        m.put("upstream", upstreamBlock(refreshError));
        m.put("officialDeltaEstimate", Double.valueOf(sOfficialDelta));
        m.put("persisted", RecordGlue.persistedInfo());
        m.put("segments", RecordGlue.segments());
        m.put("note", "local 是第三方模型我们数到的 token；router 是走路由/官方模型数到的 token"
                + "（official 为旧别名）；upstream 是中转站账本（最权威，只有总额）；"
                + "officialDeltaEstimate 是账本增长值，含官方模型消耗与我们缺成本的部分，不是精确账单");
        m.put("entries", entries(limit));
        return m;
    }

    private static List<Object> totalsOf(String source) {
        List<Object> out = Json.arr();
        for (UsageRecord.Total t : LEDGER.totals()) {
            if (source.equals(t.source)) out.add(t.toMap());
        }
        return out;
    }

    private static Map<String, Object> upstreamBlock(String error) {
        Map<String, Object> u = Json.obj();
        u.put("used", Double.valueOf(LEDGER.upstreamUsed()));
        u.put("remaining", Double.valueOf(LEDGER.upstreamRemaining()));
        u.put("plan", LEDGER.upstreamPlan());
        u.put("at", Long.valueOf(LEDGER.upstreamAt()));
        if (error != null && error.length() > 0) u.put("error", error);
        return u;
    }

    private static List<Object> entries(int limit) {
        List<Object> out = Json.arr();
        if (limit <= 0) return out;
        List<UsageRecord> recent = new ArrayList<UsageRecord>(LEDGER.recent(limit));
        for (UsageRecord r : recent) {
            Map<String, Object> row = Json.obj();
            row.put("source", r.source);
            row.put("model", r.model);
            row.put("prompt", Long.valueOf(r.promptTokens));
            row.put("completion", Long.valueOf(r.completionTokens));
            row.put("reasoning", Long.valueOf(r.reasoningTokens));
            row.put("cached", Long.valueOf(r.cachedTokens));
            row.put("cost", Double.valueOf(r.cost));
            row.put("at", Long.valueOf(r.at));
            out.add(row);
        }
        return out;
    }

    private static long longOf(Map<String, Object> m, String key) {
        Object v = m.get(key);
        return v instanceof Number ? ((Number) v).longValue() : 0L;
    }

    private static double doubleOf(Map<String, Object> m, String key) {
        Object v = m.get(key);
        return v instanceof Number ? ((Number) v).doubleValue() : 0d;
    }

    private static String strOf(Map<String, Object> m, String key) {
        Object v = m.get(key);
        return v == null ? "" : String.valueOf(v);
    }
}
