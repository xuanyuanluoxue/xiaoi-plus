/* SPDX-License-Identifier: Apache-2.0 */
package plus.xiaoi.module.core;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 一次模型请求的消耗记录（纯 JVM，契约层）。
 *
 * <p>三个来源要分开记，因为它们的可信度不同：</p>
 *
 * <table>
 *   <caption>三个来源的分工</caption>
 *   <tr><th>来源</th><th>怎么来</th><th>特点</th></tr>
 *   <tr><td>{@code LOCAL}</td><td>我们自己数（请求体 + 响应体估算，或用服务端返回的 usage）</td>
 *       <td>只覆盖走中转的流量；小爱自己的官方请求也能量到，但只有字符数</td></tr>
 *   <tr><td>{@code UPSTREAM}</td><td>中转站账本（{@code GET /v1/usage}）</td>
 *       <td>最权威、含官方价；但只能整账号看，分不到哪一次对话</td></tr>
 *   <tr><td>{@code OFFICIAL}</td><td>小爱自己的官方模型用量</td>
 *       <td>拿不到接口，只能由上游账本差值反推，因此只有总量没有明细</td></tr>
 * </table>
 *
 * <p>为什么要分开：用户想知道「这一版到底花了我多少钱」。把三者混成一个数会出现
 * 「本地统计说 100 tokens、账本说 0.02 元」这种对不上的情况，反而不可信。</p>
 */
public final class UsageRecord {

    /** 消耗来源。 */
    public static final String SRC_LOCAL = "local";
    public static final String SRC_UPSTREAM = "upstream";
    /** 路由层用量（旧名 official 保留为兼容别名）。 */
    public static final String SRC_ROUTER = "router";
    /** @deprecated 旧名，读写都归一到 {@link #SRC_ROUTER}；旧客户端仍可读 official 键。 */
    @Deprecated
    public static final String SRC_OFFICIAL = "official";

    /** 统计的是哪一类 token。{@code reasoning} 是 deepseek 这类思考模型的额外消耗。 */
    public static final String KIND_PROMPT = "prompt";
    public static final String KIND_COMPLETION = "completion";
    public static final String KIND_REASONING = "reasoning";
    public static final String KIND_CACHED = "cached";

    /** 来源；空串按 {@link #SRC_LOCAL} 处理。 */
    public final String source;
    /** 模型名（可能是空串：官方请求不一定拿得到）。 */
    public final String model;
    public final long promptTokens;
    public final long completionTokens;
    public final long reasoningTokens;
    /** 命中缓存的 prompt tokens（便宜很多，必须单独记，否则算钱会算多）。 */
    public final long cachedTokens;
    /** 金额（单位：{@code currency} 的最小单位元），0 表示这次没拿到钱。 */
    public final double cost;
    /** 币种；空串视为 {@code CNY}。 */
    public final String currency;
    public final long at;

    public UsageRecord(String source, String model, long promptTokens, long completionTokens,
                       long reasoningTokens, long cachedTokens, double cost, String currency,
                       long at) {
        this.source = src(source);
        this.model = model == null ? "" : model;
        this.promptTokens = Math.max(0L, promptTokens);
        this.completionTokens = Math.max(0L, completionTokens);
        this.reasoningTokens = Math.max(0L, reasoningTokens);
        this.cachedTokens = Math.max(0L, cachedTokens);
        this.cost = cost > 0 ? cost : 0d;
        this.currency = currency == null || currency.length() == 0 ? "CNY" : currency;
        this.at = at;
    }

    /** 总 token（prompt + completion + reasoning；cached 已含在 prompt 内，不重复加）。 */
    public long totalTokens() {
        return promptTokens + completionTokens + reasoningTokens;
    }

    private static String src(String s) {
        if (SRC_UPSTREAM.equals(s)) return SRC_UPSTREAM;
        if (SRC_ROUTER.equals(s) || SRC_OFFICIAL.equals(s)) return SRC_ROUTER;
        return SRC_LOCAL;
    }

    /**
     * 从 OpenAI 兼容响应里的 {@code usage} 段解析。
     *
     * <pre>
     * {"usage":{"prompt_tokens":33,"completion_tokens":32,
     *           "completion_tokens_details":{"reasoning_tokens":32},
     *           "prompt_tokens_details":{"cached_tokens":0},"total_tokens":65}}
     * </pre>
     *
     * @param source 来源（{@link #SRC_LOCAL} / {@link #SRC_UPSTREAM} …）
     * @return 解析结果；{@code usage} 不存在或缺字段时返回 null（宁可没有，也不要编造）
     */
    public static UsageRecord fromOpenAiUsage(Map<?, ?> usage, String source, String model,
                                              long at) {
        if (usage == null) return null;
        Object prompt = usage.get("prompt_tokens");
        Object completion = usage.get("completion_tokens");
        if (!(prompt instanceof Number) && !(completion instanceof Number)) return null;

        long p = asLong(prompt);
        long c = asLong(completion);
        long reasoning = 0L;
        long cached = 0L;
        Object cd = usage.get("completion_tokens_details");
        if (cd instanceof Map) {
            reasoning = asLong(((Map<?, ?>) cd).get("reasoning_tokens"));
        }
        Object pd = usage.get("prompt_tokens_details");
        if (pd instanceof Map) {
            cached = asLong(((Map<?, ?>) pd).get("cached_tokens"));
        }
        // 有些网关把 reasoning 直接放在顶层
        if (reasoning == 0L) reasoning = asLong(usage.get("reasoning_tokens"));
        return new UsageRecord(source, model, p, c, reasoning, cached, 0d, "CNY", at);
    }

    private static long asLong(Object v) {
        if (v instanceof Number) return ((Number) v).longValue();
        if (v instanceof String) {
            try {
                return Long.parseLong(((String) v).trim());
            } catch (Throwable t) {
                return 0L;
            }
        }
        return 0L;
    }

    /** 按来源 + 模型聚合后的累计值。 */
    public static final class Total {
        public final String source;
        public final String model;
        public long promptTokens;
        public long completionTokens;
        public long reasoningTokens;
        public long cachedTokens;
        public double cost;
        public long calls;

        Total(String source, String model) {
            this.source = source;
            this.model = model;
        }

        void add(UsageRecord r) {
            promptTokens += r.promptTokens;
            completionTokens += r.completionTokens;
            reasoningTokens += r.reasoningTokens;
            cachedTokens += r.cachedTokens;
            cost += r.cost;
            calls++;
        }

        public long totalTokens() {
            return promptTokens + completionTokens + reasoningTokens;
        }

        /** 序列化成一个扁平 Map（给 MCP 工具返回，前端直接读）。 */
        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("source", source);
            m.put("model", model);
            m.put("calls", Long.valueOf(calls));
            m.put("promptTokens", Long.valueOf(promptTokens));
            m.put("completionTokens", Long.valueOf(completionTokens));
            m.put("reasoningTokens", Long.valueOf(reasoningTokens));
            m.put("cachedTokens", Long.valueOf(cachedTokens));
            m.put("totalTokens", Long.valueOf(totalTokens()));
            m.put("cost", Double.valueOf(cost));
            return m;
        }
    }

    /**
     * 把一批记录聚合成「来源 × 模型」的累计表。
     *
     * <p>顺序稳定（先出现先排），这样界面与导出的结果可比。</p>
     */
    public static List<Total> aggregate(List<UsageRecord> records) {
        Map<String, Total> map = new LinkedHashMap<String, Total>();
        if (records != null) {
            for (UsageRecord r : records) {
                if (r == null) continue;
                String key = r.source + "\u0000" + r.model;
                Total t = map.get(key);
                if (t == null) {
                    t = new Total(r.source, r.model);
                    map.put(key, t);
                }
                t.add(r);
            }
        }
        return new java.util.ArrayList<Total>(map.values());
    }
}
