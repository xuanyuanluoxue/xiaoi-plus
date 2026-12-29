/* SPDX-License-Identifier: Apache-2.0 */
package plus.xiaoi.sdk.kernel;

import android.os.Build;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 内核的 JNI 入口（SDK 的一部分，随 SDK 一起发版）。
 *
 * <p>版本映射表与改写决策在 {@code rust/xiaoi-core}（Rust），通过
 * {@code libxiaoi_jni.so} 暴露给这里。Java 侧只做三件事：
 * 拿类名、{@code Class.forName}、{@code hook()}。</p>
 *
 * <h3>为什么不能直接 System.loadLibrary</h3>
 *
 * <p>模块代码运行在<b>小爱进程</b>里，`System.loadLibrary` 会按<b>宿主</b>的
 * native 库搜索路径查找，那里没有我们的 .so，结果就是
 * {@code UnsatisfiedLinkError: No implementation found}——符号其实都在，
 * 是库根本没被加载。</p>
 *
 * <p>正确做法：从<b>模块自己的 APK</b> 里取出对应 ABI 的 .so，释放到可写目录，
 * 再用绝对路径 {@code System.load}。</p>
 *
 * <h3>失败即降级</h3>
 *
 * <p>提取或加载失败时 {@link #available()} 为 false，调用方必须放弃安装 hook
 * 并保持小爱默认行为——绝不能因为内核加载失败就崩掉宿主。</p>
 */
public final class XiaoiCore {

    private XiaoiCore() {}

    /** 混淆名槽位，与 Rust 侧 {@code xiaoi_core::Slot} 严格一一对应。 */
    public static final int SLOT_CONFIG = 0;
    public static final int SLOT_SYSTEM_PROMPT = 1;
    public static final int SLOT_VISION = 2;
    public static final int SLOT_REQUEST_BUILDER = 3;
    public static final int SLOT_LLM_CLIENT = 4;
    public static final int SLOT_FACADE = 5;
    public static final int SLOT_AGENT_DEFINITION = 6;
    public static final int SLOT_CLI_SERVICE = 7;

    private static final String LIB = "xiaoi_jni";
    private static final String LIB_FILE = "lib" + LIB + ".so";

    private static volatile boolean sLoaded;
    private static volatile String sError = "未初始化";

    /**
     * 从模块 APK 加载 内核。幂等，可重复调用。
     *
     * @param apkPath 模块自己的 APK 路径（{@code ApplicationInfo.sourceDir}）
     * @param workDir 可写目录（宿主进程的 codeCacheDir 即可）
     * @return 是否可用
     */
    public static synchronized boolean load(String apkPath, File workDir) {
        if (sLoaded) return true;
        if (workDir == null) {
            sError = "可写目录为空";
            return false;
        }

        // 1) 先试标准加载：某些框架会帮忙把模块库加进搜索路径
        try {
            System.loadLibrary(LIB);
            sLoaded = true;
            sError = "";
            return true;
        } catch (Throwable first) {
            // 继续尝试从 APK 提取
        }

        // 2) 从 APK 提取对应 ABI 的 .so，再用绝对路径加载
        sError = "未初始化";
        try {
            if (apkPath == null || apkPath.length() == 0) {
                sError = "APK 路径为空";
                return false;
            }
            File dir = new File(workDir, "xiaoi_jni");
            if (!dir.isDirectory() && !dir.mkdirs()) {
                sError = "无法创建目录 " + dir;
                return false;
            }

            File so = extract(apkPath, dir);
            if (so == null) {
                sError = "APK 里没有匹配 ABI 的 " + LIB_FILE;
                return false;
            }
            System.load(so.getAbsolutePath());
            sLoaded = true;
            sError = "";
            return true;
        } catch (Throwable t) {
            sLoaded = false;
            sError = t.getClass().getSimpleName() + ": " + t.getMessage();
            return false;
        }
    }

    /**
     * 从 APK 里取出当前设备 ABI 的 .so。
     *
     * <p>按 {@link Build#SUPPORTED_ABIS} 顺序尝试，命中即返回。
     * 已存在且大小一致时直接复用，避免每次重启都解压。</p>
     */
    private static File extract(String apkPath, File dir) throws Exception {
        String[] abis = Build.SUPPORTED_ABIS != null && Build.SUPPORTED_ABIS.length > 0
                ? Build.SUPPORTED_ABIS
                : new String[]{Build.CPU_ABI};

        ZipFile zip = null;
        try {
            zip = new ZipFile(apkPath);
            for (String abi : abis) {
                String entryName = "lib/" + abi + "/" + LIB_FILE;
                ZipEntry entry = zip.getEntry(entryName);
                if (entry == null) continue;

                File out = new File(dir, LIB_FILE);
                if (out.isFile() && out.length() == entry.getSize()) {
                    return out;
                }

                InputStream in = zip.getInputStream(entry);
                FileOutputStream fos = null;
                try {
                    fos = new FileOutputStream(out);
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        fos.write(buf, 0, n);
                    }
                } finally {
                    try {
                        if (fos != null) fos.close();
                    } catch (Throwable ignored) {
                    }
                    try {
                        in.close();
                    } catch (Throwable ignored) {
                    }
                }
                // 可执行位对 System.load 不是必须，但失败也不影响
                try {
                    out.setReadable(true, false);
                    out.setExecutable(true, false);
                } catch (Throwable ignored) {
                }
                return out;
            }
            return null;
        } finally {
            try {
                if (zip != null) zip.close();
            } catch (Throwable ignored) {
            }
        }
    }

    /** 内核是否可用。false 时所有方法返回安全默认值。 */
    public static boolean available() {
        return sLoaded;
    }

    /** 加载失败原因，用于日志诊断；成功时为空串。 */
    public static String loadError() {
        return sError;
    }

    // ------------------------------------------------------------- native
    //
    // ⚠️ 方法名必须与 Rust 的导出符号严格对应：
    //   Java  `nativeVersion()` → Rust `Java_plus_xiaoi_sdk_kernel_XiaoiCore_nativeVersion`
    // 早前把 Java 方法写成 `version()` 而 Rust 导出 `nativeVersion`，
    // 结果库能加载但符号找不到，报 "No implementation found"。

    /** 内核版本，用于核对 .so 与 Java 是否配套。 */
    private static native String nativeVersion();

    /** 逗号分隔的已适配版本。 */
    private static native String nativeSupportedList();

    /** 精确匹配（含小版本号）。 */
    private static native boolean nativeIsSupported(String versionName);

    /** 解析版本：精确命中回原值，宽松命中回表中的版本名，都不命中回空串。 */
    private static native String nativeEnsureVersion(String versionName);

    /** 取某版本下某槽位的混淆名；未知返回空串。 */
    private static native String nativeClassFor(String versionName, int slot);

    /** 模型配置目标数量（旧版 1，8.4.x 2）。 */
    private static native int nativeConfigTargetCount(String versionName);

    /** 第 index 个模型配置目标的类名。 */
    private static native String nativeConfigTargetClass(String versionName, int index);

    /** getter 方法名；kind: 0=baseUrl 1=apiKey 2=model 3=providerId。 */
    private static native String nativeConfigTargetMethod(String versionName, int index, int kind);

    /** 视觉开关方法名（旧版 getSupportsVision / 8.4.x d）。 */
    private static native String nativeVisionMethod(String versionName);

    /** 决定是否改写：返回目标值，null 表示不改写。 */
    private static native String nativeOverride(boolean enabled, String configured);

    /** 整体是否生效。 */
    private static native boolean nativeIsActive(boolean enabled, String baseUrl, String model);

    /** 槽位总数。 */
    private static native int nativeSlotCount();

    /** 第三方模型是否支持看图。 */
    private static native boolean nativeSupportsVision(boolean enabled);

    /** 请求头 provider 标识；null 表示不改写。 */
    private static native String nativeProviderId(boolean enabled, boolean marker, String id);

    /** 幂等合并系统提示词。 */
    private static native String nativePromptMerge(String current, String addition, String mode);

    /** 渲染提示词模板占位符。 */
    private static native String nativePromptRender(String text, String date, String time,
                                                    String model, String device);

    /** 该版本的提示词注入出口数量。 */
    private static native int nativePromptExitCount(String versionName);

    /** 第 index 个提示词出口的类名。 */
    private static native String nativePromptExitClass(String versionName, int index);

    /** 第 index 个提示词出口的方法名。 */
    private static native String nativePromptExitMethod(String versionName, int index);

    /** 超级岛：按官方 param_v2 结构构造 miui.focus.param 的值。 */
    private static native String nativeIslandParam(String title, String content);

    /** 超级岛：预填样例 JSON（直接用就能上岛）。 */
    private static native String nativeIslandSample();

    /** 超级岛：官方 JSON 调用说明（MCP 工具描述与界面共用）。 */
    private static native String nativeIslandSpec();

    /** 超级岛：官方开发指南地址。 */
    private static native String nativeIslandDocUrl();

    // 记录（日志 / 用量 / 导出）
    private static native String nativeRedact(String input);
    private static native String nativeLogLine(long t, String role, long seq, String level, String msg);
    private static native String nativeLogFilter(String lines, String level, String q,
            long sinceMs, long untilMs, String beforeId, int limit);
    private static native String nativeUsageLine(long t, String role, long seq, long seg,
            String source, String model, long prompt, long completion, long reasoning,
            long cached, double cost, String cur);
    private static native String nativeUsageAggregate(String lines, String opts);
    private static native String nativeUsageDetail(String lines, String opts);
    private static native String nativeUsageArchive(String lines, String opts);
    private static native String nativeUpstreamLine(long t, double used, double remaining,
            String plan, String host);
    private static native String nativeStatLine(long t, String tool);
    private static native String nativeRetentionPlan(String files, String opts);
    private static native String nativeExportMarkdown(String logs, String usage, String meta);

    // ------------------------------------------------------------- 安全包装

    /** 内核版本；不可用时返回空串。 */
    public static String version() {
        if (!sLoaded) return "";
        try {
            String v = nativeVersion();
            return v == null ? "" : v;
        } catch (Throwable t) {
            return "";
        }
    }

    public static String safeSupportedList() {
        if (!sLoaded) return "";
        try {
            String v = nativeSupportedList();
            return v == null ? "" : v;
        } catch (Throwable t) {
            return "";
        }
    }

    public static boolean safeIsSupported(String versionName) {
        if (!sLoaded || versionName == null) return false;
        try {
            return nativeIsSupported(versionName);
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 版本是否命中映射表：精确命中，或前三段（如 8.4.30.x）宽松命中。
     *
     * <p>界面与保存门禁用它判断「版本检测通过」；真正的安装目标仍以宿主里的
     * 类名指纹为准（见 XiaoiHookModule）。</p>
     */
    public static boolean safeMatches(String versionName) {
        if (!sLoaded || versionName == null) return false;
        try {
            return nativeIsSupported(versionName) || safeEnsureVersion(versionName).length() > 0;
        } catch (Throwable t) {
            return false;
        }
    }

    public static String safeEnsureVersion(String versionName) {
        if (!sLoaded || versionName == null) return "";
        try {
            String v = nativeEnsureVersion(versionName);
            return v == null ? "" : v;
        } catch (Throwable t) {
            return "";
        }
    }

    public static String safeClassFor(String versionName, int slot) {
        if (!sLoaded || versionName == null) return "";
        try {
            String v = nativeClassFor(versionName, slot);
            return v == null ? "" : v;
        } catch (Throwable t) {
            return "";
        }
    }

    /** 模型配置目标数量；内核不可用返回 0。 */
    public static int safeConfigTargetCount(String versionName) {
        if (!sLoaded || versionName == null) return 0;
        try {
            return Math.max(0, nativeConfigTargetCount(versionName));
        } catch (Throwable t) {
            return 0;
        }
    }

    /** 配置目标类名；未知返回空串。 */
    public static String safeConfigTargetClass(String versionName, int index) {
        if (!sLoaded || versionName == null) return "";
        try {
            String v = nativeConfigTargetClass(versionName, index);
            return v == null ? "" : v;
        } catch (Throwable t) {
            return "";
        }
    }

    /** 配置目标 getter 方法名；未知返回空串。 */
    public static String safeConfigTargetMethod(String versionName, int index, int kind) {
        if (!sLoaded || versionName == null) return "";
        try {
            String v = nativeConfigTargetMethod(versionName, index, kind);
            return v == null ? "" : v;
        } catch (Throwable t) {
            return "";
        }
    }

    /** 视觉开关方法名；内核不可用或为空时返回 fallback。 */
    public static String safeVisionMethod(String versionName, String fallback) {
        if (!sLoaded || versionName == null) return fallback;
        try {
            String v = nativeVisionMethod(versionName);
            return v == null || v.length() == 0 ? fallback : v;
        } catch (Throwable t) {
            return fallback;
        }
    }

    /**
     * 决定某个 getter 的改写值。
     *
     * @return 需要替换的值；{@code null} = 不改写（含内核不可用）
     */
    public static String safeOverride(boolean enabled, String configured) {
        if (!sLoaded) return null;
        try {
            return nativeOverride(enabled, configured);
        } catch (Throwable t) {
            // 内核异常时保守处理：不改写，避免把小爱指向未知端点
            return null;
        }
    }

    public static boolean safeIsActive(boolean enabled, String baseUrl, String model) {
        if (!sLoaded) return false;
        try {
            return nativeIsActive(enabled, baseUrl, model);
        } catch (Throwable t) {
            return false;
        }
    }

    /** 是否声明支持看图；内核不可用时 false（不覆盖小爱判断）。 */
    public static boolean safeSupportsVision(boolean enabled) {
        if (!sLoaded) return false;
        try {
            return nativeSupportsVision(enabled);
        } catch (Throwable t) {
            return false;
        }
    }

    /** provider 标识；null = 不改写。 */
    public static String safeProviderId(boolean enabled, boolean marker, String id) {
        if (!sLoaded) return null;
        try {
            return nativeProviderId(enabled, marker, id);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 合并系统提示词；null = 内核不可用，调用方保持原值。 */
    public static String safePromptMerge(String current, String addition, String mode) {
        if (!sLoaded) return null;
        try {
            return nativePromptMerge(current, addition, mode);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 渲染提示词占位符；内核不可用时返回原文。
     *
     * <p>返回原文而不是 null：占位符渲染是「锦上添花」，失败不该让整段
     * 提示词注入跳过。</p>
     */
    public static String safePromptRender(String text, String date, String time,
                                   String model, String device) {
        if (!sLoaded || text == null) return text;
        try {
            String v = nativePromptRender(text, nz(date), nz(time), nz(model), nz(device));
            return v == null ? text : v;
        } catch (Throwable t) {
            return text;
        }
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    /**
     * 超级岛参数；内核不可用时返回空串（调用方必须判空并放弃投递）。
     *
     * <p>这里**不**在 Java 侧留一份 JSON 兜底：结构是知识资产，只有内核一份。
     * 宁可报「内核不可用」，也不要两处各写一遍 JSON 然后慢慢漂移。</p>
     */
    public static String safeIslandParam(String title, String content) {
        if (!sLoaded) return "";
        try {
            String v = nativeIslandParam(nz(title), nz(content));
            return v == null ? "" : v;
        } catch (Throwable t) {
            return "";
        }
    }

    /** 预填样例；内核不可用时返回空串。 */
    public static String safeIslandSample() {
        if (!sLoaded) return "";
        try {
            String v = nativeIslandSample();
            return v == null ? "" : v;
        } catch (Throwable t) {
            return "";
        }
    }

    /** 官方 JSON 调用说明；内核不可用时返回空串。 */
    public static String safeIslandSpec() {
        if (!sLoaded) return "";
        try {
            String v = nativeIslandSpec();
            return v == null ? "" : v;
        } catch (Throwable t) {
            return "";
        }
    }

    /** 官方文档地址；内核不可用时返回空串。 */
    public static String safeIslandDocUrl() {
        if (!sLoaded) return "";
        try {
            String v = nativeIslandDocUrl();
            return v == null ? "" : v;
        } catch (Throwable t) {
            return "";
        }
    }

    // ------------------------------------------------------------- 记录（安全包装）

    /** 脱敏；内核不可用时原样返回（调用方在不可用时本就不落盘）。 */
    public static String safeRedact(String input) {
        if (input == null) return "";
        if (!sLoaded) return input;
        try {
            String v = nativeRedact(input);
            return v == null ? input : v;
        } catch (Throwable t) {
            return input;
        }
    }

    /** 编码一条日志行；内核不可用返回空串。 */
    public static String safeLogLine(long t, String role, long seq, String level, String msg) {
        if (!sLoaded) return "";
        try {
            String v = nativeLogLine(t, nz(role), seq, nz(level), nz(msg));
            return v == null ? "" : v;
        } catch (Throwable e) {
            return "";
        }
    }

    public static String safeLogFilter(String lines, String level, String q,
            long sinceMs, long untilMs, String beforeId, int limit) {
        if (!sLoaded) return "";
        try {
            String v = nativeLogFilter(nz(lines), nz(level), nz(q), sinceMs, untilMs, nz(beforeId), limit);
            return v == null ? "" : v;
        } catch (Throwable e) {
            return "";
        }
    }

    public static String safeUsageLine(long t, String role, long seq, long seg, String source,
            String model, long prompt, long completion, long reasoning, long cached,
            double cost, String cur) {
        if (!sLoaded) return "";
        try {
            String v = nativeUsageLine(t, nz(role), seq, seg, nz(source), nz(model),
                    prompt, completion, reasoning, cached, cost, nz(cur));
            return v == null ? "" : v;
        } catch (Throwable e) {
            return "";
        }
    }

    public static String safeUsageAggregate(String lines, String opts) {
        if (!sLoaded) return "";
        try {
            String v = nativeUsageAggregate(nz(lines), nz(opts));
            return v == null ? "" : v;
        } catch (Throwable e) {
            return "";
        }
    }

    public static String safeUsageDetail(String lines, String opts) {
        if (!sLoaded) return "";
        try {
            String v = nativeUsageDetail(nz(lines), nz(opts));
            return v == null ? "" : v;
        } catch (Throwable e) {
            return "";
        }
    }

    public static String safeUsageArchive(String lines, String opts) {
        if (!sLoaded) return "";
        try {
            String v = nativeUsageArchive(nz(lines), nz(opts));
            return v == null ? "" : v;
        } catch (Throwable e) {
            return "";
        }
    }

    public static String safeUpstreamLine(long t, double used, double remaining,
            String plan, String host) {
        if (!sLoaded) return "";
        try {
            String v = nativeUpstreamLine(t, used, remaining, nz(plan), nz(host));
            return v == null ? "" : v;
        } catch (Throwable e) {
            return "";
        }
    }

    public static String safeStatLine(long t, String tool) {
        if (!sLoaded) return "";
        try {
            String v = nativeStatLine(t, nz(tool));
            return v == null ? "" : v;
        } catch (Throwable e) {
            return "";
        }
    }

    public static String safeRetentionPlan(String files, String opts) {
        if (!sLoaded) return "";
        try {
            String v = nativeRetentionPlan(nz(files), nz(opts));
            return v == null ? "" : v;
        } catch (Throwable e) {
            return "";
        }
    }

    public static String safeExportMarkdown(String logs, String usage, String meta) {
        if (!sLoaded) return "";
        try {
            String v = nativeExportMarkdown(nz(logs), nz(usage), nz(meta));
            return v == null ? "" : v;
        } catch (Throwable e) {
            return "";
        }
    }

    public static int safePromptExitCount(String versionName) {
        if (!sLoaded || versionName == null) return 0;
        try {
            return nativePromptExitCount(versionName);
        } catch (Throwable t) {
            return 0;
        }
    }

    public static String safePromptExitClass(String versionName, int index) {
        if (!sLoaded || versionName == null) return "";
        try {
            String v = nativePromptExitClass(versionName, index);
            return v == null ? "" : v;
        } catch (Throwable t) {
            return "";
        }
    }

    public static String safePromptExitMethod(String versionName, int index) {
        if (!sLoaded || versionName == null) return "";
        try {
            String v = nativePromptExitMethod(versionName, index);
            return v == null ? "" : v;
        } catch (Throwable t) {
            return "";
        }
    }

    /**
     * 最新一条已适配版本。
     *
     * <p>未适配的新版本可以用它当「手动模式」的兜底映射：名字对不上时各槽位
     * 会各自失败并记日志，不会乱 hook；名字恰好没变（常见于小版本升级）就正好能用。</p>
     */
    public static String safeNewestVersion() {
        String list = safeSupportedList();
        if (list.length() == 0) return "";
        String[] parts = list.split(",");
        return parts[parts.length - 1].trim();
    }
    /** 已适配版本列表（保持顺序）。 */
    public static Map<String, String> supportedWithSummary() {
        Map<String, String> out = new LinkedHashMap<String, String>();
        String list = safeSupportedList();
        if (list.length() == 0) return out;
        for (String v : list.split(",")) {
            String name = v.trim();
            if (name.length() > 0) out.put(name, "");
        }
        return out;
    }
}
