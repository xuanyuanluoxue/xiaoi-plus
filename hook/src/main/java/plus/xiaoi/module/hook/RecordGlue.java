/* SPDX-License-Identifier: GPL-3.0 */
package plus.xiaoi.module.hook;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import plus.xiaoi.module.Json;
import plus.xiaoi.module.core.Contract;
import plus.xiaoi.module.core.ToolCatalog;
import plus.xiaoi.module.core.UsageRecord;
import plus.xiaoi.module.hook.bridge.BridgeLog;
import plus.xiaoi.sdk.kernel.XiaoiCore;
import plus.xiaoi.sdk.server.LogRing;
import plus.xiaoi.sdk.server.StatsCounter;
import plus.xiaoi.sdk.xiaoi.RecordStore;
import plus.xiaoi.sdk.xiaoi.UsageLedger;

/**
 * 记录持久化的宿主胶水：把 BridgeLog / UsageStore / StatsCounter 接到「内核编码 + RecordStore I/O」。
 *
 * <p>本类跑在小爱进程里（每个进程各一份）。内核不可用或目录不可写时整体降级：
 * 记录仍进内存环 / 内存账本，但不在磁盘留文件，并在 status 里如实报告原因。</p>
 */
final class RecordGlue {

    private static final Object LOCK = new Object();
    private static final Object QLOCK = new Object();
    private static final AtomicLong USAGE_SEQ = new AtomicLong();

    private static volatile boolean sKernel;
    private static volatile RecordStore sStore;
    private static volatile String sRole = "main";
    private static volatile String sReason = "未初始化";
    private static volatile boolean sLogsOn = true;
    private static volatile boolean sUsageOn = true;
    private static volatile boolean sUpstreamOn = true;
    private static volatile boolean sStatsOn = true;
    private static volatile Map<String, Object> sRetention = defaultRetention();
    private static volatile List<Object> sSegments = new ArrayList<Object>();
    private static volatile long sCurrentSeg = 1L;
    private static volatile long sNextSeg = 1L;
    private static volatile double sOfficialDelta;
    private static volatile long sLastCleanupMs;

    private static final ArrayDeque<Object[]> LOG_QUEUE = new ArrayDeque<Object[]>();
    private static volatile ScheduledExecutorService sExecutor;
    private static volatile String sLastError = "";

    private RecordGlue() {}

    // ------------------------------------------------------------- 初始化

    static void init() {
        synchronized (LOCK) {
            if (sStore != null) return;
            File dir = ConfigFile.dir();
            if (dir == null) {
                sReason = "拿不到小爱配置目录";
                return;
            }
            sKernel = XiaoiCore.available();
            if (!sKernel) {
                sReason = "内核不可用：" + XiaoiCore.loadError();
                return;
            }
            RecordStore store = new RecordStore(new File(dir, "records"));
            if (!store.ensureDirs()) {
                sReason = "无法创建记录目录";
                return;
            }
            sStore = store;
            sRole = currentRole();
            loadMeta();
            BridgeLog.install(new BridgeLog.Sink() {
                @Override
                public void onLog(long t, long seq, String level, String msg) {
                    enqueueLog(t, seq, level, msg);
                }
            });
            try {
                store.truncatePartial(store.logFile(sRole, dayStamp(System.currentTimeMillis())));
            } catch (Throwable ignored) {
            }
            startFlush();
            sReason = "ok";
            UsageStore.restore();
        }
    }

    static boolean persisted() {
        return sKernel && sStore != null;
    }

    static String persistReason() {
        return persisted() ? "" : sReason;
    }

    static String role() {
        return sRole;
    }

    private static String currentRole() {
        String name = "";
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object app = at.getMethod("currentApplication").invoke(null);
            if (app instanceof android.content.Context) {
                name = ((android.content.Context) app).getApplicationInfo().processName;
            }
        } catch (Throwable ignored) {
        }
        if (name == null || name.length() == 0) {
            try {
                Class<?> at = Class.forName("android.app.ActivityThread");
                Object pn = at.getMethod("currentProcessName").invoke(null);
                if (pn instanceof String) name = (String) pn;
            } catch (Throwable ignored) {
            }
        }
        if (name == null || name.length() == 0) return "main";
        int i = name.indexOf(':');
        if (i < 0) return "main";
        String suffix = name.substring(i + 1).toLowerCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder();
        for (int k = 0; k < suffix.length() && sb.length() < 16; k++) {
            char c = suffix.charAt(k);
            sb.append((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_' ? c : '_');
        }
        return sb.length() == 0 ? "other" : sb.toString();
    }

    // ------------------------------------------------------------- meta

    private static Map<String, Object> defaultRetention() {
        Map<String, Object> r = Json.obj();
        r.put("logsDays", Long.valueOf(Contract.RECORDS_LOGS_DAYS_DEFAULT));
        r.put("logsMaxBytes", Long.valueOf(Contract.RECORDS_LOGS_MAX_BYTES_DEFAULT));
        r.put("usageDays", Long.valueOf(Contract.RECORDS_USAGE_DAYS_DEFAULT));
        r.put("usageMaxRows", Long.valueOf(Contract.RECORDS_USAGE_ROWS_MAX_DEFAULT));
        r.put("dailyDays", Long.valueOf(Contract.RECORDS_DAILY_DAYS_DEFAULT));
        r.put("upstreamDays", Long.valueOf(Contract.RECORDS_UPSTREAM_DAYS_DEFAULT));
        r.put("upstreamRows", Long.valueOf(Contract.RECORDS_UPSTREAM_ROWS_MAX_DEFAULT));
        r.put("statsDays", Long.valueOf(Contract.RECORDS_STATS_DAYS_DEFAULT));
        return r;
    }

    private static void loadMeta() {
        RecordStore store = sStore;
        if (store == null) return;
        Map<?, ?> m = null;
        try {
            String text = store.readAll(store.metaFile());
            if (text.length() > 0) {
                Object parsed = Json.read(text);
                if (parsed instanceof Map) m = (Map<?, ?>) parsed;
            }
        } catch (Throwable ignored) {
        }
        if (m == null) {
            sRetention = defaultRetention();
            sCurrentSeg = 1L;
            sNextSeg = 2L;
            sSegments = new ArrayList<Object>();
            Map<String, Object> seg = Json.obj();
            seg.put("id", Long.valueOf(sCurrentSeg));
            seg.put("startAt", Long.valueOf(System.currentTimeMillis()));
            seg.put("reason", "start");
            seg.put("host", "");
            seg.put("model", "");
            sSegments.add(seg);
            saveMeta();
            return;
        }
        Map<?, ?> en = asMap(m.get("enabled"));
        if (en != null) {
            sLogsOn = boolOf(en, "logs", true);
            sUsageOn = boolOf(en, "usage", true);
            sUpstreamOn = boolOf(en, "upstream", true);
            sStatsOn = boolOf(en, "stats", true);
        }
        Map<String, Object> ret = defaultRetention();
        Map<?, ?> saved = asMap(m.get("retention"));
        if (saved != null) {
            String[] keys = {"logsDays", "logsMaxBytes", "usageDays", "usageMaxRows",
                    "dailyDays", "upstreamDays", "upstreamRows", "statsDays"};
            for (String k : keys) {
                if (saved.get(k) instanceof Number) {
                    ret.put(k, Long.valueOf(longOf(saved, k, longOf(ret, k, 0L))));
                }
            }
        }
        sRetention = ret;
        sCurrentSeg = longOf(m, "currentSeg", 1L);
        sNextSeg = longOf(m, "nextSeg", sCurrentSeg + 1L);
        List<Object> segs = new ArrayList<Object>();
        Object rawSegs = m.get("segments");
        if (rawSegs instanceof List) {
            for (Object o : (List<?>) rawSegs) {
                if (o instanceof Map) segs.add(copyMap((Map<?, ?>) o));
            }
        }
        if (segs.isEmpty()) {
            Map<String, Object> seg = Json.obj();
            seg.put("id", Long.valueOf(sCurrentSeg));
            seg.put("startAt", Long.valueOf(System.currentTimeMillis()));
            seg.put("reason", "start");
            seg.put("host", "");
            seg.put("model", "");
            segs.add(seg);
        }
        sSegments = segs;
        sOfficialDelta = doubleOf(m, "officialDelta", 0d);
        sLastCleanupMs = longOf(m, "lastCleanupMs", 0L);
    }

    private static void saveMeta() {
        RecordStore store = sStore;
        if (store == null) return;
        try {
            Map<String, Object> m = Json.obj();
            m.put("v", Long.valueOf(Contract.RECORD_SCHEMA));
            m.put("enabled", enabledMap());
            m.put("retention", sRetention);
            m.put("nextSeg", Long.valueOf(sNextSeg));
            m.put("currentSeg", Long.valueOf(sCurrentSeg));
            m.put("segments", sSegments);
            m.put("officialDelta", Double.valueOf(sOfficialDelta));
            m.put("lastCleanupMs", Long.valueOf(sLastCleanupMs));
            String err = store.writeAtomic(store.metaFile(), Json.write(m));
            if (err != null) sLastError = "meta 写入失败：" + err;
        } catch (Throwable t) {
            sLastError = "meta 写入异常：" + t;
        }
    }

    private static Map<String, Object> enabledMap() {
        Map<String, Object> m = Json.obj();
        m.put("logs", Boolean.valueOf(sLogsOn));
        m.put("usage", Boolean.valueOf(sUsageOn));
        m.put("upstream", Boolean.valueOf(sUpstreamOn));
        m.put("stats", Boolean.valueOf(sStatsOn));
        return m;
    }

    // ------------------------------------------------------------- segment

    /**
     * 配置变化时同步 segment：host / model 没变就什么都不做；变了就开新 segment，旧账保留。
     */
    static void syncSegment(String baseUrl, String model) {
        if (!persisted()) return;
        String host = hostOf(baseUrl);
        String md = model == null ? "" : model.trim();
        synchronized (LOCK) {
            Map<?, ?> last = null;
            if (!sSegments.isEmpty()) {
                Object o = sSegments.get(sSegments.size() - 1);
                if (o instanceof Map) last = (Map<?, ?>) o;
            }
            if (last == null) {
                Map<String, Object> seg = Json.obj();
                seg.put("id", Long.valueOf(sCurrentSeg));
                seg.put("startAt", Long.valueOf(System.currentTimeMillis()));
                seg.put("reason", "start");
                seg.put("host", host);
                seg.put("model", md);
                sSegments.add(seg);
                if (sNextSeg <= sCurrentSeg) sNextSeg = sCurrentSeg + 1L;
            } else {
                String lastHost = strOf(last, "host", "");
                String lastModel = strOf(last, "model", "");
                if (lastHost.equals(host) && lastModel.equals(md)) return;
                // 首次同步：「start」占位段还没有 host/model，直接补全，不另开新段
                if (lastHost.length() == 0 && lastModel.length() == 0
                        && "start".equals(strOf(last, "reason", ""))) {
                    Map<String, Object> upd = copyMap(last);
                    upd.put("host", host);
                    upd.put("model", md);
                    sSegments.set(sSegments.size() - 1, upd);
                    saveMeta();
                    return;
                }
                long id = sNextSeg++;
                Map<String, Object> seg = Json.obj();
                seg.put("id", Long.valueOf(id));
                seg.put("startAt", Long.valueOf(System.currentTimeMillis()));
                seg.put("reason", lastHost.equals(host) ? "model" : "endpoint");
                seg.put("host", host);
                seg.put("model", md);
                sSegments.add(seg);
                sCurrentSeg = id;
            }
            saveMeta();
        }
        Bridge.log("记录：配置变化，开启新 segment #" + sCurrentSeg);
    }

    static void resetSegment(String reason) {
        if (!persisted()) return;
        synchronized (LOCK) {
            long id = sNextSeg++;
            Map<String, Object> seg = Json.obj();
            seg.put("id", Long.valueOf(id));
            seg.put("startAt", Long.valueOf(System.currentTimeMillis()));
            seg.put("reason", reason == null ? "manual" : reason);
            seg.put("host", "");
            seg.put("model", "");
            sSegments.add(seg);
            sCurrentSeg = id;
            saveMeta();
        }
    }

    static long currentSeg() {
        return sCurrentSeg;
    }

    static long currentSegId() {
        return sCurrentSeg;
    }

    static String hostOf(String baseUrl) {
        String s = baseUrl == null ? "" : baseUrl.trim();
        int i = s.indexOf("://");
        if (i >= 0) s = s.substring(i + 3);
        int cut = s.length();
        for (int k = 0; k < s.length(); k++) {
            char c = s.charAt(k);
            if (c == '/' || c == '?' || c == '#') {
                cut = k;
                break;
            }
        }
        return s.substring(0, cut);
    }

    // ------------------------------------------------------------- 日志落盘

    private static void enqueueLog(long t, long seq, String level, String msg) {
        if (!persisted() || !sLogsOn) return;
        boolean flushNow = false;
        synchronized (QLOCK) {
            if (LOG_QUEUE.size() >= 500) LOG_QUEUE.pollFirst();
            LOG_QUEUE.addLast(new Object[]{Long.valueOf(t), Long.valueOf(seq), level, msg});
            flushNow = LOG_QUEUE.size() >= 50;
        }
        if (flushNow) {
            ScheduledExecutorService ex = sExecutor;
            if (ex != null) {
                try {
                    ex.execute(new Runnable() {
                        @Override
                        public void run() {
                            flushLogs();
                        }
                    });
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static void startFlush() {
        if (sExecutor != null) return;
        ScheduledExecutorService ex = Executors.newSingleThreadScheduledExecutor(new ThreadFactory() {
            @Override
            public Thread newThread(Runnable r) {
                Thread th = new Thread(r, "xiaoi-records-flush");
                th.setDaemon(true);
                return th;
            }
        });
        ex.scheduleWithFixedDelay(new Runnable() {
            @Override
            public void run() {
                try {
                    flushLogs();
                    cleanupIfDue(false);
                } catch (Throwable ignored) {
                }
            }
        }, 2L, 2L, TimeUnit.SECONDS);
        sExecutor = ex;
    }

    static void flushLogs() {
        RecordStore store = sStore;
        if (store == null || !sLogsOn) {
            synchronized (QLOCK) {
                LOG_QUEUE.clear();
            }
            return;
        }
        List<Object[]> batch = new ArrayList<Object[]>();
        synchronized (QLOCK) {
            while (batch.size() < 200 && !LOG_QUEUE.isEmpty()) {
                batch.add(LOG_QUEUE.pollFirst());
            }
        }
        if (batch.isEmpty()) return;
        List<String> lines = new ArrayList<String>(batch.size());
        long lastT = System.currentTimeMillis();
        for (Object[] it : batch) {
            long t = ((Long) it[0]).longValue();
            long seq = ((Long) it[1]).longValue();
            String line = XiaoiCore.safeLogLine(t, sRole, seq, (String) it[2], (String) it[3]);
            if (line.length() > 0) {
                lines.add(line);
                lastT = t;
            }
        }
        if (lines.isEmpty()) return;
        String err = store.appendLines(store.logFile(sRole, dayStamp(lastT)), lines);
        if (err != null) sLastError = "日志落盘失败：" + err;
    }

    // ------------------------------------------------------------- 用量 / 上游 / 统计落盘

    static void recordUsage(UsageRecord r) {
        RecordStore store = sStore;
        if (store == null || !sUsageOn || r == null) return;
        long seq = USAGE_SEQ.incrementAndGet();
        String line = XiaoiCore.safeUsageLine(r.at, sRole, seq, sCurrentSeg, r.source, r.model,
                r.promptTokens, r.completionTokens, r.reasoningTokens, r.cachedTokens,
                r.cost, r.currency);
        if (line.length() == 0) return;
        String err = store.appendLine(store.usageFile(sRole, monthStamp(r.at)), line);
        if (err != null) sLastError = "用量落盘失败：" + err;
    }

    static void recordUpstream(long t, double used, double remaining, String plan, String host) {
        RecordStore store = sStore;
        if (store == null || !sUpstreamOn) return;
        String line = XiaoiCore.safeUpstreamLine(t, used, remaining, plan, host);
        if (line.length() == 0) return;
        String err = store.appendLine(store.upstreamFile(monthStamp(t)), line);
        if (err != null) sLastError = "上游快照落盘失败：" + err;
    }

    static void setOfficialDelta(double value) {
        sOfficialDelta = value;
        if (persisted()) saveMeta();
    }

    static double officialDelta() {
        return sOfficialDelta;
    }

    /** 最近一条上游快照（重启后恢复内存账本用）；没有返回 null。 */
    static Map<String, Object> latestUpstream() {
        RecordStore store = sStore;
        if (store == null) return null;
        Map<String, Object> best = null;
        long bestT = -1L;
        for (File f : store.upstreamFiles()) {
            for (String line : store.readLines(f)) {
                try {
                    Object parsed = Json.read(line);
                    if (!(parsed instanceof Map)) continue;
                    Map<?, ?> m = (Map<?, ?>) parsed;
                    long t = longOf(m, "t", 0L);
                    if (t >= bestT) {
                        bestT = t;
                        best = copyMap(m);
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        return best;
    }

    static void recordStat(String tool, long t) {
        RecordStore store = sStore;
        if (store == null || !sStatsOn) return;
        String line = XiaoiCore.safeStatLine(t, tool);
        if (line.length() == 0) return;
        String err = store.appendLine(store.statsFile(monthStamp(t)), line);
        if (err != null) sLastError = "统计落盘失败：" + err;
    }

    static void hydrateStats(StatsCounter stats) {
        RecordStore store = sStore;
        if (store == null || stats == null) return;
        for (File f : store.statsFiles()) {
            for (String line : store.readLines(f)) {
                try {
                    Object parsed = Json.read(line);
                    if (!(parsed instanceof Map)) continue;
                    Map<?, ?> m = (Map<?, ?>) parsed;
                    long t = longOf(m, "t", 0L);
                    String tool = strOf(m, "tool", "");
                    if (t > 0L && tool.length() > 0) stats.importCall(tool, t);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    // ------------------------------------------------------------- 查询辅助

    static String usageLines() {
        RecordStore store = sStore;
        if (store == null) return "";
        StringBuilder sb = new StringBuilder();
        for (File f : store.usageFiles()) appendFile(sb, store, f);
        for (File f : store.dailyFiles()) appendFile(sb, store, f);
        return sb.toString();
    }

    private static void appendFile(StringBuilder sb, RecordStore store, File f) {
        String text = store.readAll(f);
        if (text.length() == 0) return;
        sb.append(text);
        if (!text.endsWith("\n")) sb.append('\n');
    }

    static String usageAggregate(String optsJson) {
        return XiaoiCore.safeUsageAggregate(usageLines(), optsJson);
    }

    static String usageDetail(String optsJson) {
        return XiaoiCore.safeUsageDetail(usageLines(), optsJson);
    }

    static Map<String, Object> queryLogs(int limit, String level, String q, int days,
                                         String before, boolean includeLive) {
        Map<String, Object> out = Json.obj();
        out.put("persisted", persistedInfo());
        out.put("redacted", Boolean.TRUE);
        RecordStore store = sStore;
        if (store == null) {
            out.put("entries", Json.arr());
            out.put("count", Long.valueOf(0L));
            out.put("hasMore", Boolean.FALSE);
            out.put("nextBefore", "");
            return out;
        }
        long now = System.currentTimeMillis();
        int d = days <= 0 ? Contract.LOGS_SAVED_DAYS_DEFAULT : Math.min(days, Contract.LOGS_SAVED_DAYS_MAX);
        long since = now - d * 24L * 3600L * 1000L;
        StringBuilder sb = new StringBuilder();
        for (File f : store.logFiles()) appendFile(sb, store, f);
        if (includeLive) {
            for (LogRing.Entry e : BridgeLog.ring().snapshot(0, 0L)) {
                String line = XiaoiCore.safeLogLine(e.t, sRole, e.seq, e.level, e.msg);
                if (line.length() > 0) sb.append(line).append('\n');
            }
        }
        String json = XiaoiCore.safeLogFilter(sb.toString(),
                level == null ? "" : level, q == null ? "" : q,
                since, 0L, before == null ? "" : before, limit);
        Object parsed = null;
        if (json.length() > 0) {
            try {
                parsed = Json.read(json);
            } catch (Throwable ignored) {
            }
        }
        List<Object> rows = Json.arr();
        boolean hasMore = false;
        String nextBefore = "";
        long lastSeq = 0L;
        if (parsed instanceof Map) {
            Map<?, ?> pm = (Map<?, ?>) parsed;
            Object es = pm.get("entries");
            if (es instanceof List) {
                for (Object o : (List<?>) es) {
                    if (!(o instanceof Map)) continue;
                    Map<?, ?> e = (Map<?, ?>) o;
                    Map<String, Object> row = Json.obj();
                    long seq = longOf(e, "seq", 0L);
                    row.put("seq", Long.valueOf(seq));
                    row.put("t", Long.valueOf(longOf(e, "t", 0L)));
                    row.put("level", strOf(e, "lvl", "I"));
                    row.put("msg", strOf(e, "msg", ""));
                    row.put("id", strOf(e, "id", ""));
                    row.put("role", strOf(e, "p", ""));
                    rows.add(row);
                    if (seq > lastSeq) lastSeq = seq;
                }
            }
            hasMore = boolOf(pm, "hasMore", false);
            nextBefore = strOf(pm, "nextBefore", "");
        }
        out.put("entries", rows);
        out.put("count", Long.valueOf(rows.size()));
        out.put("lastSeq", Long.valueOf(lastSeq));
        out.put("hasMore", Boolean.valueOf(hasMore));
        out.put("nextBefore", nextBefore);
        return out;
    }

    static List<Object> segments() {
        return new ArrayList<Object>(sSegments);
    }

    static Map<String, Object> retention() {
        Map<String, Object> m = Json.obj();
        for (Map.Entry<String, Object> e : sRetention.entrySet()) m.put(e.getKey(), e.getValue());
        return m;
    }

    static Map<String, Object> persistedInfo() {
        Map<String, Object> m = Json.obj();
        m.put("enabled", Boolean.valueOf(persisted()));
        m.put("reason", persisted() ? "" : sReason);
        RecordStore store = sStore;
        long bytes = 0L;
        long rows = 0L;
        int files = 0;
        if (store != null) {
            List<File> all = new ArrayList<File>();
            all.addAll(store.logFiles());
            all.addAll(store.usageFiles());
            all.addAll(store.dailyFiles());
            all.addAll(store.upstreamFiles());
            all.addAll(store.statsFiles());
            files = all.size();
            for (File f : all) {
                bytes += store.size(f);
                rows += RecordStore.countLines(f);
            }
        }
        m.put("bytes", Long.valueOf(bytes));
        m.put("rows", Long.valueOf(rows));
        m.put("files", Integer.valueOf(files));
        if (sLastError.length() > 0) m.put("lastError", sLastError);
        return m;
    }

    // ------------------------------------------------------------- 记录管理（写操作）

    static Map<String, Object> records(String op, Map<String, Object> args) {
        String o = op == null ? "status" : op.trim();
        if (ToolCatalog.OP_STATUS.equals(o)) return recordsStatus();
        if (!persisted()) {
            Map<String, Object> err = Json.obj();
            err.put("ok", Boolean.FALSE);
            err.put("error", sReason);
            return err;
        }
        if (ToolCatalog.OP_CLEAR_LOGS.equals(o)) return clearLogs();
        if (ToolCatalog.OP_CLEAR_USAGE.equals(o)) {
            return clearUsage(argLong(args, ToolCatalog.ARG_BEFORE, 0L));
        }
        if (ToolCatalog.OP_SET_RETENTION.equals(o)) return setRetention(args);
        if (ToolCatalog.OP_SET_ENABLED.equals(o)) return setEnabled(args);
        Map<String, Object> err = Json.obj();
        err.put("ok", Boolean.FALSE);
        err.put("error", "未知 op：" + o);
        return err;
    }

    private static Map<String, Object> recordsStatus() {
        Map<String, Object> m = Json.obj();
        m.put("ok", Boolean.TRUE);
        m.put("schema", Long.valueOf(Contract.RECORD_SCHEMA));
        m.put("persisted", persistedInfo());
        m.put("enabled", enabledMap());
        m.put("retention", retention());
        m.put("currentSeg", Long.valueOf(sCurrentSeg));
        m.put("segments", segments());
        return m;
    }

    private static Map<String, Object> clearLogs() {
        RecordStore store = sStore;
        Map<String, Object> m = Json.obj();
        int files = 0;
        long rows = 0L;
        if (store != null) {
            synchronized (QLOCK) {
                LOG_QUEUE.clear();
            }
            for (File f : store.logFiles()) {
                rows += RecordStore.countLines(f);
                if (store.delete(f)) files++;
            }
        }
        m.put("ok", Boolean.TRUE);
        m.put("deletedFiles", Integer.valueOf(files));
        m.put("deletedRows", Long.valueOf(rows));
        return m;
    }

    private static Map<String, Object> clearUsage(long beforeMs) {
        RecordStore store = sStore;
        Map<String, Object> m = Json.obj();
        int files = 0;
        long rows = 0L;
        if (store != null) {
            if (beforeMs <= 0L) {
                for (File f : store.usageFiles()) {
                    rows += RecordStore.countLines(f);
                    if (store.delete(f)) files++;
                }
                for (File f : store.dailyFiles()) {
                    rows += RecordStore.countLines(f);
                    if (store.delete(f)) files++;
                }
                UsageStore.clearLedger();
            } else {
                for (File f : store.usageFiles()) {
                    rows += filterFileBefore(store, f, beforeMs);
                }
                for (File f : store.dailyFiles()) {
                    rows += filterFileBefore(store, f, beforeMs);
                }
                if (rows > 0) UsageStore.clearLedger();
            }
            files = store.usageFiles().size();
        }
        m.put("ok", Boolean.TRUE);
        m.put("deletedRows", Long.valueOf(rows));
        m.put("remainingFiles", Integer.valueOf(files));
        return m;
    }

    /** 删掉文件里 t < beforeMs 的行（beforeMs <= 0 时由调用方直接删文件）。 */
    private static long filterFileBefore(RecordStore store, File f, long beforeMs) {
        List<String> lines = store.readLines(f);
        List<String> keep = new ArrayList<String>();
        long removed = 0L;
        for (String line : lines) {
            long t = 0L;
            try {
                Object parsed = Json.read(line);
                if (parsed instanceof Map) t = longOf((Map<?, ?>) parsed, "t", 0L);
            } catch (Throwable ignored) {
            }
            if (t > 0L && t < beforeMs) {
                removed++;
            } else {
                keep.add(line);
            }
        }
        if (removed > 0L) {
            StringBuilder sb = new StringBuilder();
            for (String l : keep) sb.append(l).append('\n');
            store.writeAtomic(f, sb.toString());
        }
        return removed;
    }

    private static Map<String, Object> setRetention(Map<String, Object> args) {
        Map<String, Object> ret = retention();
        String[] keys = {"logsDays", "logsMaxBytes", "usageDays", "usageMaxRows",
                "dailyDays", "upstreamDays", "upstreamRows", "statsDays"};
        for (String k : keys) {
            if (args != null && args.get(k) instanceof Number) {
                long v = ((Number) args.get(k)).longValue();
                if (v <= 0L) {
                    Map<String, Object> err = Json.obj();
                    err.put("ok", Boolean.FALSE);
                    err.put("error", k + " 必须为正数");
                    return err;
                }
                ret.put(k, Long.valueOf(v));
            }
        }
        sRetention = ret;
        saveMeta();
        Map<String, Object> m = Json.obj();
        m.put("ok", Boolean.TRUE);
        m.put("retention", retention());
        return m;
    }

    private static Map<String, Object> setEnabled(Map<String, Object> args) {
        if (args != null) {
            if (args.get("logs") instanceof Boolean) sLogsOn = ((Boolean) args.get("logs")).booleanValue();
            if (args.get("usage") instanceof Boolean) sUsageOn = ((Boolean) args.get("usage")).booleanValue();
            if (args.get("upstream") instanceof Boolean) sUpstreamOn = ((Boolean) args.get("upstream")).booleanValue();
            if (args.get("stats") instanceof Boolean) sStatsOn = ((Boolean) args.get("stats")).booleanValue();
        }
        saveMeta();
        Map<String, Object> m = Json.obj();
        m.put("ok", Boolean.TRUE);
        m.put("enabled", enabledMap());
        return m;
    }

    // ------------------------------------------------------------- 清理

    static void cleanupIfDue(boolean force) {
        RecordStore store = sStore;
        if (store == null) return;
        long now = System.currentTimeMillis();
        if (!force && now - sLastCleanupMs < 6L * 3600L * 1000L) return;
        synchronized (LOCK) {
            if (!force && now - sLastCleanupMs < 6L * 3600L * 1000L) return;
            try {
                List<File> files = new ArrayList<File>();
                files.addAll(store.logFiles());
                files.addAll(store.usageFiles());
                files.addAll(store.dailyFiles());
                files.addAll(store.upstreamFiles());
                files.addAll(store.statsFiles());
                List<Object> arr = Json.arr();
                for (File f : files) {
                    Map<String, Object> row = Json.obj();
                    row.put("path", store.relativePath(f));
                    row.put("kind", kindOf(store.relativePath(f)));
                    row.put("size", Long.valueOf(store.size(f)));
                    row.put("rows", Long.valueOf(RecordStore.countLines(f)));
                    arr.add(row);
                }
                Map<String, Object> opts = Json.obj();
                opts.put("now", Long.valueOf(now));
                opts.put("tz", Long.valueOf(tzMinutes()));
                for (Map.Entry<String, Object> e : sRetention.entrySet()) opts.put(e.getKey(), e.getValue());
                String plan = XiaoiCore.safeRetentionPlan(Json.write(arr), Json.write(opts));
                if (plan.length() == 0) return;
                Object parsed = Json.read(plan);
                if (!(parsed instanceof Map)) return;
                Object dels = ((Map<?, ?>) parsed).get("delete");
                if (dels instanceof List) {
                    for (Object o : (List<?>) dels) {
                        if (!(o instanceof Map)) continue;
                        Map<?, ?> d = (Map<?, ?>) o;
                        String rel = strOf(d, "path", "");
                        boolean archive = boolOf(d, "archive", false);
                        File f = store.resolve(rel);
                        if (f == null || !f.isFile()) continue;
                        if (archive) {
                            String arch = XiaoiCore.safeUsageArchive(store.readAll(f),
                                    "{\"tz\":" + tzMinutes() + "}");
                            if (arch.length() > 0) {
                                String month = monthInName(f.getName());
                                List<String> lines = new ArrayList<String>();
                                for (String l : arch.split("\n")) {
                                    if (l.trim().length() > 0) lines.add(l.trim());
                                }
                                store.appendLines(store.dailyFile(month), lines);
                            }
                        }
                        store.delete(f);
                    }
                }
            } catch (Throwable t) {
                sLastError = "清理失败：" + t;
            } finally {
                sLastCleanupMs = now;
                if (persisted()) saveMeta();
            }
        }
    }

    private static String kindOf(String rel) {
        if (rel.startsWith("logs/")) return "log";
        if (rel.startsWith("usage/")) return "usage";
        if (rel.startsWith("daily/")) return "daily";
        if (rel.startsWith("upstream-")) return "upstream";
        if (rel.startsWith("stats-")) return "stats";
        return "other";
    }

    private static String monthInName(String name) {
        for (int i = 0; i + 7 <= name.length(); i++) {
            char c0 = name.charAt(i);
            char c1 = name.charAt(i + 1);
            char c2 = name.charAt(i + 2);
            char c3 = name.charAt(i + 3);
            char c4 = name.charAt(i + 4);
            char c5 = name.charAt(i + 5);
            char c6 = name.charAt(i + 6);
            if (Character.isDigit(c0) && Character.isDigit(c1) && Character.isDigit(c2)
                    && Character.isDigit(c3) && c4 == '-' && Character.isDigit(c5)
                    && Character.isDigit(c6)) {
                return name.substring(i, i + 7);
            }
        }
        return monthStamp(System.currentTimeMillis());
    }

    private static int tzMinutes() {
        return TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 60000;
    }

    // ------------------------------------------------------------- 小工具

    private static String dayStamp(long ms) {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date(ms));
    }

    private static String monthStamp(long ms) {
        return new SimpleDateFormat("yyyy-MM", Locale.ROOT).format(new Date(ms));
    }

    private static Map<?, ?> asMap(Object o) {
        return o instanceof Map ? (Map<?, ?>) o : null;
    }

    private static Map<String, Object> copyMap(Map<?, ?> m) {
        Map<String, Object> out = Json.obj();
        for (Map.Entry<?, ?> e : m.entrySet()) {
            if (e.getKey() != null) out.put(String.valueOf(e.getKey()), e.getValue());
        }
        return out;
    }

    private static boolean boolOf(Map<?, ?> m, String key, boolean def) {
        if (m == null) return def;
        Object v = m.get(key);
        return v instanceof Boolean ? ((Boolean) v).booleanValue() : def;
    }

    private static long longOf(Map<?, ?> m, String key, long def) {
        if (m == null) return def;
        Object v = m.get(key);
        if (v instanceof Number) return ((Number) v).longValue();
        if (v instanceof String) {
            try {
                return Long.parseLong(((String) v).trim());
            } catch (Throwable ignored) {
            }
        }
        return def;
    }

    private static double doubleOf(Map<?, ?> m, String key, double def) {
        if (m == null) return def;
        Object v = m.get(key);
        return v instanceof Number ? ((Number) v).doubleValue() : def;
    }

    private static String strOf(Map<?, ?> m, String key, String def) {
        if (m == null) return def;
        Object v = m.get(key);
        return v == null ? def : String.valueOf(v);
    }

    private static long argLong(Map<?, ?> m, String key, long def) {
        return longOf(m, key, def);
    }
}
