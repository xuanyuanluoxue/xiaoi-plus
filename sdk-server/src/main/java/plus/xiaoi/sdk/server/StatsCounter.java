/* SPDX-License-Identifier: Apache-2.0 */
package plus.xiaoi.sdk.server;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * MCP 的工具调用量统计（纯 JVM）。
 *
 * <p><b>口径说明</b>：这里统计的是「MCP 被调用了多少次、调了哪个工具」，
 * 不是「小爱发起过多少次模型请求」。两者含义不同，文档与 UI 都按前者描述，
 * 不要混着讲。</p>
 *
 * <p>只保留最近 {@link #RETAIN_DAYS} 天，按天聚合、按工具名分桶。内存上限
 * 是「天数 × 工具数」，四个工具跑三个月也就几百个整数。</p>
 */
public final class StatsCounter {

    /** 保留天数（查询上限是 90，留一点余量）。 */
    static final int RETAIN_DAYS = 120;

    private final Map<String, Map<String, Integer>> byDay =
            new LinkedHashMap<String, Map<String, Integer>>();
    private long total;
    private long firstCallMs;
    private long lastCallMs;

    /** 调用监听器：宿主用它把调用记录落盘（sdk-server 不碰文件 I/O）。 */
    public interface Listener {
        void onCall(String tool, long at);
    }

    private volatile Listener listener;

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    /** 记一次调用（并通知监听器）。 */
    public void record(String tool, long nowMs) {
        add(tool, nowMs);
        Listener l = listener;
        if (l != null) {
            try {
                l.onCall(tool, nowMs);
            } catch (Throwable ignored) {
            }
        }
    }

    /** 仅记入内存（启动时从持久记录回灌用，不再触发监听器）。 */
    public synchronized void importCall(String tool, long nowMs) {
        add(tool, nowMs);
    }

    private synchronized void add(String tool, long nowMs) {
        String day = day(nowMs);
        Map<String, Integer> bucket = byDay.get(day);
        if (bucket == null) {
            bucket = new LinkedHashMap<String, Integer>();
            byDay.put(day, bucket);
        }
        Integer c = bucket.get(tool);
        bucket.put(tool, c == null ? 1 : c + 1);
        total++;
        if (firstCallMs == 0) firstCallMs = nowMs;
        lastCallMs = nowMs;
        trim(nowMs);
    }

    /**
     * 最近 {@code days} 天的按天统计（从旧到新）。
     *
     * @return 每项 {@code {date, total, tools:{名称:次数}}}
     */
    public synchronized List<Map<String, Object>> snapshot(int days, long nowMs) {
        int n = days <= 0 ? 1 : Math.min(days, RETAIN_DAYS);
        List<String> wanted = lastDays(n, nowMs);
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>(n);
        for (String day : wanted) {
            Map<String, Integer> bucket = byDay.get(day);
            Map<String, Object> row = new LinkedHashMap<String, Object>();
            row.put("date", day);
            int sum = 0;
            Map<String, Object> tools = new LinkedHashMap<String, Object>();
            if (bucket != null) {
                for (Map.Entry<String, Integer> e : bucket.entrySet()) {
                    tools.put(e.getKey(), e.getValue());
                    sum += e.getValue();
                }
            }
            row.put("total", sum);
            row.put("tools", tools);
            out.add(row);
        }
        return out;
    }

    /** 总量与时间跨度，给 {@code xiaoai_stats} 的头部字段用。 */
    public synchronized Map<String, Object> summary() {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("total", total);
        out.put("days", byDay.size());
        out.put("firstCallMs", firstCallMs);
        out.put("lastCallMs", lastCallMs);
        return out;
    }

    // ------------------------------------------------------------- 内部

    /** 生成最近 n 天的日期串（升序）。 */
    private static List<String> lastDays(int n, long nowMs) {
        List<String> out = new ArrayList<String>(n);
        long dayMs = 24L * 60L * 60L * 1000L;
        // 用「当天 0 点」做锚点，避免夏令时/跨月导致跳天
        long base = nowMs - (nowMs % dayMs);
        for (int i = n - 1; i >= 0; i--) {
            out.add(day(base - i * dayMs));
        }
        return out;
    }

    private static String day(long ms) {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date(ms));
    }

    private void trim(long nowMs) {
        if (byDay.size() <= RETAIN_DAYS) return;
        List<String> keys = new ArrayList<String>(byDay.keySet());
        int drop = keys.size() - RETAIN_DAYS;
        for (int i = 0; i < drop; i++) {
            byDay.remove(keys.get(i));
        }
    }
}
