/* SPDX-License-Identifier: Apache-2.0 */
package plus.xiaoi.sdk.xiaoi;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * 记录目录的 I/O（纯 JVM，无 Android 依赖）。
 *
 * <p>只负责「文件在哪里、怎么安全地追加/原子写/删除/读回」，不认识日志或用量语义——
 * 编码、脱敏、过滤、聚合、裁剪决策都在内核（rust/xiaoi-core）。</p>
 *
 * <p>目录结构：root 下 logs/、usage/、daily/、upstream-YYYY-MM.jsonl、
 * stats-YYYY-MM.jsonl、meta.json。</p>
 */
public final class RecordStore {

    private final File root;

    public RecordStore(File root) {
        if (root == null) throw new IllegalArgumentException("记录目录不能为空");
        this.root = root;
    }

    public File root() {
        return root;
    }

    public File logsDir() {
        return new File(root, "logs");
    }

    public File usageDir() {
        return new File(root, "usage");
    }

    public File dailyDir() {
        return new File(root, "daily");
    }

    public File metaFile() {
        return new File(root, "meta.json");
    }

    public boolean ensureDirs() {
        return mkdirs(root) && mkdirs(logsDir()) && mkdirs(usageDir()) && mkdirs(dailyDir());
    }

    private static boolean mkdirs(File d) {
        return d.isDirectory() || d.mkdirs() || d.isDirectory();
    }

    // ------------------------------------------------------------- 路径约定

    public File logFile(String role, String date) {
        return new File(logsDir(), safe(role) + "-" + date + ".jsonl");
    }

    public File usageFile(String role, String month) {
        return new File(usageDir(), safe(role) + "-" + month + ".jsonl");
    }

    public File upstreamFile(String month) {
        return new File(root, "upstream-" + month + ".jsonl");
    }

    public File statsFile(String month) {
        return new File(root, "stats-" + month + ".jsonl");
    }

    public File dailyFile(String month) {
        return new File(dailyDir(), month + ".jsonl");
    }

    /** 相对 root 的路径（统一用 / 分隔），给内核保留决策当文件标识。 */
    public String relativePath(File file) {
        try {
            String rel = root.toPath().toAbsolutePath().normalize()
                    .relativize(file.toPath().toAbsolutePath().normalize()).toString();
            return rel.replace('\\', '/');
        } catch (Throwable t) {
            return file.getName();
        }
    }

    /** 把相对路径解析回 root 内的文件；越界或为空返回 null。 */
    public File resolve(String relative) {
        if (relative == null) return null;
        String rel = relative.trim();
        if (rel.length() == 0 || rel.indexOf("..") >= 0) return null;
        return new File(root, rel);
    }

    private static String safe(String s) {
        if (s == null || s.length() == 0) return "main";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length() && sb.length() < 16; i++) {
            char c = Character.toLowerCase(s.charAt(i));
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_' || c == '-') {
                sb.append(c);
            } else {
                sb.append('_');
            }
        }
        return sb.toString();
    }

    // ------------------------------------------------------------- 写入

    /**
     * 追加一条 JSONL 行。返回 null 表示成功，否则是失败原因。
     */
    public synchronized String appendLine(File file, String line) {
        if (line == null) return null;
        return appendLines(file, Collections.singletonList(line));
    }

    /** 批量追加；用文件锁防止多进程交错，行内换行会被压成空格。 */
    public synchronized String appendLines(File file, List<String> lines) {
        if (file == null) return "文件为空";
        if (lines == null || lines.isEmpty()) return null;
        File parent = file.getParentFile();
        if (parent != null && !mkdirs(parent)) return "无法创建目录 " + parent;

        RandomAccessFile raf = null;
        try {
            raf = new RandomAccessFile(file, "rw");
            java.nio.channels.FileLock lock = raf.getChannel().lock();
            try {
                long len = raf.length();
                if (len > 0) {
                    raf.seek(len - 1);
                    if (raf.read() != '\n') {
                        raf.seek(len);
                        raf.write('\n');
                        len++;
                    }
                }
                raf.seek(len);
                StringBuilder sb = new StringBuilder();
                for (String l : lines) {
                    if (l == null) continue;
                    String one = l.replace("\r", " ").replace("\n", " ");
                    sb.append(one).append('\n');
                }
                raf.write(sb.toString().getBytes(StandardCharsets.UTF_8));
                return null;
            } finally {
                lock.release();
            }
        } catch (Throwable t) {
            return t.getClass().getSimpleName() + ": " + t.getMessage();
        } finally {
            if (raf != null) {
                try {
                    raf.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    /**
     * 原子写（tmp -> fsync -> rename）。返回 null 表示成功。
     */
    public String writeAtomic(File file, String content) {
        if (file == null) return "文件为空";
        File dir = file.getParentFile();
        if (dir != null && !mkdirs(dir)) return "无法创建目录 " + dir;
        File tmp = new File(dir, file.getName() + ".tmp");
        try {
            OutputStream out = new FileOutputStream(tmp);
            try {
                out.write((content == null ? "" : content).getBytes(StandardCharsets.UTF_8));
                out.flush();
                if (out instanceof FileOutputStream) {
                    ((FileOutputStream) out).getFD().sync();
                }
            } finally {
                try {
                    out.close();
                } catch (Throwable ignored) {
                }
            }
            try {
                Files.move(tmp.toPath(), file.toPath(),
                        StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (Throwable t) {
                Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            return null;
        } catch (Throwable t) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            return t.getClass().getSimpleName() + ": " + t.getMessage();
        }
    }

    // ------------------------------------------------------------- 读取

    public String readAll(File file) {
        if (file == null || !file.isFile()) return "";
        try {
            return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        } catch (Throwable t) {
            return "";
        }
    }

    public List<String> readLines(File file) {
        List<String> out = new ArrayList<String>();
        String text = readAll(file);
        if (text.length() == 0) return out;
        int start = 0;
        int n = text.length();
        for (int i = 0; i < n; i++) {
            if (text.charAt(i) == '\n') {
                String line = text.substring(start, i).trim();
                if (line.length() > 0) out.add(line);
                start = i + 1;
            }
        }
        if (start < n) {
            String line = text.substring(start).trim();
            if (line.length() > 0) out.add(line);
        }
        return out;
    }

    /** 启动时截断最后一行不完整内容（半行）；无半行返回 null。 */
    public String truncatePartial(File file) {
        if (file == null || !file.isFile()) return null;
        RandomAccessFile raf = null;
        try {
            raf = new RandomAccessFile(file, "rw");
            long len = raf.length();
            if (len == 0) return null;
            raf.seek(len - 1);
            if (raf.read() == '\n') return null;
            long keep = 0;
            byte[] buf = new byte[4096];
            long pos = len;
            outer:
            while (pos > 0) {
                int chunk = (int) Math.min(buf.length, pos);
                pos -= chunk;
                raf.seek(pos);
                raf.readFully(buf, 0, chunk);
                for (int i = chunk - 1; i >= 0; i--) {
                    if (buf[i] == '\n') {
                        keep = pos + i + 1;
                        break outer;
                    }
                }
            }
            raf.setLength(keep);
            return null;
        } catch (Throwable t) {
            return t.getClass().getSimpleName() + ": " + t.getMessage();
        } finally {
            if (raf != null) {
                try {
                    raf.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    // ------------------------------------------------------------- 列举与清理

    public List<File> listJsonl(File dir) {
        List<File> out = new ArrayList<File>();
        File[] files = dir == null ? null : dir.listFiles();
        if (files == null) return out;
        for (File f : files) {
            if (f != null && f.isFile() && f.getName().endsWith(".jsonl")) out.add(f);
        }
        Collections.sort(out, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return a.getName().compareTo(b.getName());
            }
        });
        return out;
    }

    public List<File> logFiles() {
        return listJsonl(logsDir());
    }

    public List<File> usageFiles() {
        return listJsonl(usageDir());
    }

    public List<File> dailyFiles() {
        return listJsonl(dailyDir());
    }

    public List<File> upstreamFiles() {
        return listPrefix("upstream-");
    }

    public List<File> statsFiles() {
        return listPrefix("stats-");
    }

    private List<File> listPrefix(String prefix) {
        List<File> out = new ArrayList<File>();
        File[] files = root.listFiles();
        if (files == null) return out;
        for (File f : files) {
            if (f != null && f.isFile() && f.getName().startsWith(prefix)
                    && f.getName().endsWith(".jsonl")) {
                out.add(f);
            }
        }
        Collections.sort(out, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return a.getName().compareTo(b.getName());
            }
        });
        return out;
    }

    public boolean delete(File file) {
        return file == null || !file.isFile() || file.delete();
    }

    public long size(File file) {
        return file != null && file.isFile() ? file.length() : 0L;
    }

    public long totalBytes(List<File> files) {
        long sum = 0L;
        if (files == null) return 0L;
        for (File f : files) sum += size(f);
        return sum;
    }

    public static int countLines(File file) {
        if (file == null || !file.isFile()) return 0;
        java.io.InputStream in = null;
        try {
            in = new java.io.BufferedInputStream(new java.io.FileInputStream(file));
            byte[] buf = new byte[8192];
            int n;
            int lines = 0;
            boolean lastNewline = true;
            while ((n = in.read(buf)) > 0) {
                for (int i = 0; i < n; i++) {
                    if (buf[i] == '\n') lines++;
                }
                lastNewline = buf[n - 1] == '\n';
            }
            if (!lastNewline) lines++;
            return lines;
        } catch (Throwable t) {
            return 0;
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }
}
