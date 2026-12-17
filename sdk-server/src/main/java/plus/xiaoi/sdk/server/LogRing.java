/* SPDX-License-Identifier: Apache-2.0 */
package plus.xiaoi.sdk.server;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * 进程内日志环形缓冲（纯 JVM，无 Android 依赖）。
 *
 * <p>存在的理由：{@code XposedBridge.log} 只写 logcat，MCP 客户端读不到。
 * MCP 要能回答「刚才那几个 hook 装上了吗、有没有生效」，就必须有一份
 * 可被读取的进程内副本。</p>
 *
 * <p>容量固定（{@code Contract.LOGS_CAPACITY}）：日志是诊断工具，不是审计
 * 数据，写满覆盖最老的即可，绝不能无限增长把小爱内存吃掉。</p>
 */
public final class LogRing {

    /** 一条日志。seq 单调递增，供客户端增量拉取（{@code since} 参数）。 */
    public static final class Entry {
        public final long seq;
        public final long t;
        public final String level;
        public final String msg;

        Entry(long seq, long t, String level, String msg) {
            this.seq = seq;
            this.t = t;
            this.level = level;
            this.msg = msg;
        }
    }

    private final int capacity;
    private final ArrayDeque<Entry> items = new ArrayDeque<Entry>();
    private long seq;

    public LogRing(int capacity) {
        // 不设人为下限：测试要用小容量验证淘汰，生产用 Contract.LOGS_CAPACITY。
        this.capacity = capacity < 1 ? 1 : capacity;
    }

    /** 追加一条；容量满时挤掉最旧的。返回新条目的 seq。 */
    public synchronized long record(String level, String msg, long nowMs) {
        Entry e = new Entry(++seq, nowMs, level == null ? "I" : level, msg == null ? "" : msg);
        items.addLast(e);
        while (items.size() > capacity) {
            items.removeFirst();
        }
        return e.seq;
    }

    /**
     * 取快照（从旧到新）。
     *
     * @param limit 最多返回多少条；{@code <=0} 表示不限
     * @param since 只返回 seq 大于该值的条目；{@code 0} 表示不限
     */
    public synchronized List<Entry> snapshot(int limit, long since) {
        List<Entry> all = new ArrayList<Entry>(items.size());
        for (Entry e : items) {
            if (e.seq > since) all.add(e);
        }
        if (limit > 0 && all.size() > limit) {
            return new ArrayList<Entry>(all.subList(all.size() - limit, all.size()));
        }
        return all;
    }

    /** 最新一条的 seq；空缓冲为 0。 */
    public synchronized long lastSeq() {
        return seq;
    }

    public synchronized int size() {
        return items.size();
    }

    public int capacity() {
        return capacity;
    }
}
