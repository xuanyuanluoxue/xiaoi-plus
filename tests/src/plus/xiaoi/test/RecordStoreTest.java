/* SPDX-License-Identifier: Apache-2.0 */
package plus.xiaoi.test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import plus.xiaoi.module.core.UsageRecord;
import plus.xiaoi.sdk.xiaoi.RecordStore;

/**
 * 记录目录 I/O 的守护测试（纯 JVM，真文件系统）。
 *
 * <p>覆盖：目录与文件名约定、追加（文件锁 + 补换行 + 行内换行压平）、原子写无残留、
 * 半行截断、相对路径解析拒绝越界、列举排序、删除与计数、以及 {@code router}
 * 来源归一与 {@code official} 兼容别名。</p>
 */
public final class RecordStoreTest {

    private RecordStoreTest() {}

    public static int run() throws Exception {
        Path tmp = Files.createTempDirectory("xiaoi-records");
        try {
            File root = new File(tmp.toFile(), "records");
            RecordStore store = new RecordStore(root);

            // ---------------------------------------------------------- 目录
            T.ok("首次 ensureDirs", store.ensureDirs());
            T.ok("logs 目录", store.logsDir().isDirectory());
            T.ok("usage 目录", store.usageDir().isDirectory());
            T.ok("daily 目录", store.dailyDir().isDirectory());
            T.eq("meta 文件路径", "meta.json", store.metaFile().getName());

            // ---------------------------------------------------------- 命名
            File lf = store.logFile("main", "2026-12-18");
            T.eq("日志文件名", "main-2026-12-18.jsonl", lf.getName());
            T.eq("日志相对路径", "logs/main-2026-12-18.jsonl", store.relativePath(lf));
            T.eq("角色清洗", "a_b.jsonl",
                    store.logFile("A/B", "2026-12-18").getName().replace("-2026-12-18", ""));
            T.eq("用量文件名", "main-2026-12.jsonl",
                    store.usageFile("main", "2026-12").getName());
            T.eq("上游文件名", "upstream-2026-12.jsonl",
                    store.upstreamFile("2026-12").getName());
            T.eq("统计文件名", "stats-2026-12.jsonl",
                    store.statsFile("2026-12").getName());
            T.eq("日汇总文件名", "2026-12.jsonl", store.dailyFile("2026-12").getName());

            // ---------------------------------------------------------- 追加
            T.eq("追加第一行", null, store.appendLine(lf, "{\"v\":1,\"msg\":\"a\"}"));
            T.eq("追加第二行", null, store.appendLine(lf, "{\"v\":1,\"msg\":\"b\"}"));
            T.eq("行数", 2, RecordStore.countLines(lf));
            T.eq("读取两行", 2, store.readLines(lf).size());
            T.eq("第一行原样", "{\"v\":1,\"msg\":\"a\"}", store.readLines(lf).get(0));

            // 批量追加 + 行内换行压平
            T.eq("批量追加", null, store.appendLines(lf,
                    Arrays.asList("{\"m\":\"multi\nline\"}", "{\"m\":\"third\"}")));
            T.eq("批量后行数", 4, RecordStore.countLines(lf));
            T.ok("行内换行被压平",
                    store.readLines(lf).get(2).indexOf('\n') < 0
                            && store.readLines(lf).get(2).contains("multi line"));

            // 无末尾换行 → 追加时自动补换行，不粘行
            File noNl = store.logFile("core", "2026-12-18");
            T.eq("无换行写入", null, store.writeAtomic(noNl, "{\"k\":1}"));
            T.eq("续写", null, store.appendLine(noNl, "{\"k\":2}"));
            T.eq("续写后两行", 2, RecordStore.countLines(noNl));

            // ---------------------------------------------------------- 原子写
            File atom = store.logFile("voice", "2026-12-18");
            T.eq("原子写", null, store.writeAtomic(atom, "line1\nline2\n"));
            T.eq("原子写内容", "line1\nline2\n", store.readAll(atom));
            T.ok("无残留 tmp", !new File(atom.getParentFile(), atom.getName() + ".tmp").exists());

            // ---------------------------------------------------------- 半行截断
            File partial = store.logFile("main", "2026-12-19");
            T.eq("写半行", null, store.writeAtomic(partial, "{\"ok\":1}\n{\"half\""));
            T.eq("截断半行返回 null", null, store.truncatePartial(partial));
            T.eq("截断后剩一行", "{\"ok\":1}\n", store.readAll(partial));
            T.eq("完整文件无需截断", null, store.truncatePartial(partial));

            // ---------------------------------------------------------- 路径解析
            T.ok("resolve 正常", store.resolve("logs/main-2026-12-18.jsonl") != null);
            T.eq("resolve 拒绝越界", null, store.resolve("../evil.jsonl"));
            T.eq("resolve 拒绝空", null, store.resolve("  "));

            // ---------------------------------------------------------- 列举与排序
            T.eq("日志文件数", 4, store.logFiles().size());
            T.eq("日志文件按名排序", "core-2026-12-18.jsonl",
                    store.logFiles().get(0).getName());
            T.eq("日志文件末尾", "voice-2026-12-18.jsonl",
                    store.logFiles().get(store.logFiles().size() - 1).getName());
            File uf = store.usageFile("main", "2026-12");
            T.eq("写用量", null, store.appendLine(uf, "{\"t\":1}"));
            File up = store.upstreamFile("2026-12");
            T.eq("写上游", null, store.appendLine(up, "{\"t\":1}"));
            File sf = store.statsFile("2026-12");
            T.eq("写统计", null, store.appendLine(sf, "{\"t\":1}"));
            File df = store.dailyFile("2026-12");
            T.eq("写日汇总", null, store.appendLine(df, "{\"t\":1}"));
            T.eq("用量文件数", 1, store.usageFiles().size());
            T.eq("上游文件数", 1, store.upstreamFiles().size());
            T.eq("统计文件数", 1, store.statsFiles().size());
            T.eq("日汇总文件数", 1, store.dailyFiles().size());

            // ---------------------------------------------------------- 大小与删除
            T.ok("文件大小非 0", store.size(lf) > 0);
            T.ok("总字节 >= 单文件", store.totalBytes(store.logFiles()) >= store.size(lf));
            T.ok("删除用例文件", store.delete(noNl));
            T.ok("删除后不存在", !noNl.isFile());
            T.eq("删除后再计行", 0, RecordStore.countLines(noNl));

            // ---------------------------------------------------------- 来源归一
            T.eq("SRC_ROUTER 常量", "router", UsageRecord.SRC_ROUTER);
            UsageRecord old = new UsageRecord("official", "m", 1, 2, 0, 0, 0d, "CNY", 1L);
            T.eq("旧 official 归一为 router", "router", old.source);
            UsageRecord local = new UsageRecord("local", "m", 1, 2, 0, 0, 0d, "CNY", 1L);
            T.eq("local 保持 local", "local", local.source);
        } finally {
            deleteTree(tmp.toFile());
        }
        return T.report("RecordStoreTest");
    }

    private static void deleteTree(File f) {
        if (f == null || !f.exists()) return;
        File[] kids = f.listFiles();
        if (kids != null) {
            for (File k : kids) deleteTree(k);
        }
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }
}
