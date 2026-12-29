/* SPDX-License-Identifier: GPL-3.0 */
package plus.xiaoi.module.hook;

import android.util.Log;

import java.io.File;
import java.util.Map;

import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;

import plus.xiaoi.module.core.config.ModelPreferences;
import plus.xiaoi.module.core.config.TargetConfig;
import plus.xiaoi.sdk.kernel.XiaoiCore;

/**
 * 模块入口（libxposed modern API 102）。
 *
 * <p>生命周期：</p>
 * <ol>
 *   <li>{@code onModuleLoaded} —— 框架已注入，记录 API 版本与内核状态</li>
 *   <li>{@code onPackageReady} —— 目标包（小爱）类加载完成，识别版本并安装 hook</li>
 * </ol>
 *
 * <p>版本匹配与改写决策都在 内核（{@link XiaoiCore}）；这里只做编排与日志。</p>
 */
public final class XiaoiHookModule extends XposedModule {

    private static final String TAG = "xiaoi+";

    @Override
    public void onModuleLoaded(XposedModuleInterface.ModuleLoadedParam param) {
        // 模块代码运行在小爱进程里，System.loadLibrary 找不到我们的 .so，
        // 必须从模块 APK 里提出来再按绝对路径加载。
        String apk = moduleApkPath();
        File work = workDir();
        boolean ok = XiaoiCore.load(apk, work);

        String core = ok ? ("ok v" + safeVersion()) : ("unavailable（" + XiaoiCore.loadError() + "）");
        log(Log.INFO, "模块已加载 api=" + getApiVersion()
                + " framework=" + getFrameworkName() + " " + getFrameworkVersion()
                + " 内核=" + core
                + " 已适配=" + XiaoiCore.safeSupportedList());
    }

    /** 模块自己的 APK 路径。 */
    private String moduleApkPath() {
        try {
            android.content.pm.ApplicationInfo info = getModuleApplicationInfo();
            return info == null ? "" : info.sourceDir;
        } catch (Throwable t) {
            return "";
        }
    }

    /**
     * 宿主的可写目录（我们是跑在它的进程里，用它自己的缓存目录最省事）。
     *
     * <p>{@code onModuleLoaded} 跑得比 {@code Application} 创建还早，那一刻
     * {@code currentApplication()} 是 null。回退到 {@code /data/local/tmp} 会失败
     * （app 进程写不了那个目录），于是内核加载不了、MCP 也起不来——真机实测过：
     * {@code 内核=unavailable（无法创建目录 /data/local/tmp/xiaoi_jni）}。
     * 所以这里先按 {@code ApplicationInfo.dataDir} 直接算出 cache 目录。</p>
     */
    private File workDir() {
        // ① 从模块自己的 ApplicationInfo 推：dataDir/cache，不依赖 Context 已创建
        try {
            android.content.pm.ApplicationInfo info = getModuleApplicationInfo();
            if (info != null && info.dataDir != null && info.dataDir.length() > 0) {
                File cache = new File(info.dataDir, "cache");
                if (cache.isDirectory() || cache.mkdirs()) return cache;
            }
        } catch (Throwable ignored) {
        }
        // ② Context 已经就绪时最稳
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object app = at.getMethod("currentApplication").invoke(null);
            if (app instanceof android.content.Context) {
                return ((android.content.Context) app).getCodeCacheDir();
            }
        } catch (Throwable ignored) {
        }
        return new File("/data/local/tmp");
    }

    /**
     * 当前安装的小爱版本；拿不到返回空串（此时由 {@link #probeVersion} 用类名指纹判定）。
     *
     * <p>为什么经常拿不到：{@code onPackageReady} 比 {@code Application} 创建还早，
     * {@code ActivityThread.currentApplication()} 那一刻还是 null；而 compileSdk 37 起
     * {@code ApplicationInfo} <b>已经没有</b> {@code versionName} 字段（版本只在
     * {@code PackageInfo} 里，需要 PackageManager，也就需要 Context）。三条路都试一遍，
     * 都不行就交给探测。</p>
     */
    private String installedVersion() {
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object app = at.getMethod("currentApplication").invoke(null);
            if (!(app instanceof android.content.Context)) return "";
            android.content.Context ctx = (android.content.Context) app;
            return ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionName;
        } catch (Throwable t) {
            return "";
        }
    }

    /**
     * 用**类名指纹**判定该用哪张映射表——不依赖版本号。
     *
     * <p>映射表里每个版本都记着几个混淆后的类名。哪一版的类名能在宿主的 ClassLoader
     * 里真的加载出来，那一版就是当前的实现。这比字符串比对更硬：版本号读不到、读错了、
     * 或者小爱只改了版本号没改混淆名，探测都给出正确结果。多个版本都命中时取最新的。</p>
     *
     * @return 命中的版本名；都不命中返回空串
     */
    private static String probeVersion(ClassLoader loader) {
        String list = XiaoiCore.safeSupportedList();
        if (list.length() == 0 || loader == null) return "";
        String best = "";
        for (String raw : list.split(",")) {
            String v = raw.trim();
            if (v.length() == 0) continue;
            if (!hasAnyConfigTarget(loader, v)) continue; // 这一版的配置类都不存在 → 不是当前版本
            if (newer(v, best)) best = v;
        }
        return best;
    }

    /**
     * 某个映射版本的任一配置目标类能否在宿主 ClassLoader 里加载出来。
     *
     * <p>8.4.x 同一版本有多个目标（ModelConfig 与 n9.a），只需命中其一；
     * 旧版只有一个 sm.a。</p>
     */
    private static boolean hasAnyConfigTarget(ClassLoader loader, String version) {
        if (loader == null || version == null) return false;
        int count = XiaoiCore.safeConfigTargetCount(version);
        for (int i = 0; i < count; i++) {
            String cls = XiaoiCore.safeConfigTargetClass(version, i);
            if (cls.length() == 0) continue;
            try {
                Class.forName(cls, false, loader);
                return true;
            } catch (Throwable ignored) {
            }
        }
        return false;
    }

    /** 版本号比较（点分数字，缺位按 0）：a 比 b 新返回 true。 */
    private static boolean newer(String a, String b) {
        if (b.length() == 0) return true;
        String[] as = a.split("\\.");
        String[] bs = b.split("\\.");
        int n = Math.max(as.length, bs.length);
        for (int i = 0; i < n; i++) {
            long x = i < as.length ? parseNum(as[i]) : 0L;
            long y = i < bs.length ? parseNum(bs[i]) : 0L;
            if (x != y) return x > y;
        }
        return false;
    }

    private static long parseNum(String s) {
        try {
            return Long.parseLong(s.trim());
        } catch (Throwable t) {
            return 0L;
        }
    }


    private String safeVersion() {
        try {
            return XiaoiCore.version();
        } catch (Throwable t) {
            return "?";
        }
    }

    @Override
    public void onPackageReady(XposedModuleInterface.PackageReadyParam param) {
        if (!ConfigScope.DEFAULT_TARGET.equals(param.getPackageName())) return;

        try {
            // 先定下配置目录：onPackageReady 早于 Application 创建，等 Context 会读不到配置。
            ConfigFile.init(param.getApplicationInfo().dataDir);

            if (!XiaoiCore.available()) {
                // onModuleLoaded 可能因 Context 还没起来、回退到 /data/local/tmp 而加载失败。
                // 这里已经拿得到 dataDir 了，用真实可写目录重试一次。
                File retry = new File(param.getApplicationInfo().dataDir, "cache");
                if (retry.isDirectory() || retry.mkdirs()) {
                    XiaoiCore.load(moduleApkPath(), retry);
                }
            }
            if (!XiaoiCore.available()) {
                log(Log.WARN, "内核不可用（" + XiaoiCore.loadError() + "），保持小爱默认行为");
                return;
            }

            // 记录目录：<小爱 filesDir>/xiaoi-plus/records（与 config.json 同根）。
            try {
                RecordGlue.init();
            } catch (Throwable t) {
                log(Log.WARN, "记录初始化异常（已忽略）：" + t);
            }

            Map<String, ?> fields = getRemotePreferences(ModelPreferences.GROUP).getAll();
            // 配置唯一真相：SDK 管的 config.json（首次启动会把旧 prefs 迁移过来）。
            plus.xiaoi.sdk.xiaoi.XiaoiConfig xcfg = ConfigFile.load(fields);
            TargetConfig config = ConfigFile.toTarget(xcfg);
            try {
                RecordGlue.syncSegment(config.baseUrl, config.model);
            } catch (Throwable ignored) {
            }

            // 协商：先算「本进程起不起 MCP 服务 / 装不装 hook」，再动手。顺序不能反——
            // 先启动 MCP 服务的话，探测会把自己刚起的端口当成「已有人提供」，于是永远不装 hook。
            XiaoiPlus.Result nx = XiaoiPlus.negotiate(this, xcfg, true);

            // MCP 独立于模型重定向：配置里开着就起（诊断通道不该依赖被诊断的链路）。
            // 只在小爱主进程起，且 8771 没被别人占。失败绝不影响后续 hook 安装。
            if (nx.startsBridge) {
                try {
                    Bridge.ensureStarted(this, config);
                } catch (Throwable t) {
                    log(Log.WARN, "MCP 启动异常（已忽略）：" + t);
                }
            } else if (config.bridge) {
                log(Log.INFO, "本进程不起 MCP（非主进程或端口已被占用）");
            }

            // 这里**只**看配置是否完整（端点 + 模型 + 密钥），不看 enabled。
            //
            // 为什么不看 enabled：三个 getter 的拦截器每条请求都读当前配置
            // （HookInstaller.sConfig），enabled=false 时 XiaoiCore 返回 null = 不改写。
            // 所以只要 hook 装着，用户在设置页把开关一拨就立刻切回官方模型、再拨回来
            // 立刻走第三方——都不需要重启小爱。
            //
            // 反过来如果按 enabled 决定装不装，那么「关掉」时 hook 是卸掉的，
            // 想再打开就必须重启小爱（hook 只在进程启动时装一次）。真机代价太高。
            // 端点 + 模型齐全就算「可配置」；不要求 apiKey——本地无鉴权端点也合法。
            if (config.baseUrl.length() == 0 || config.model.length() == 0) {
                log(Log.INFO, "配置不完整（端点/模型），暂不安装 hook");
                return;
            }
            if (!config.enabled) {
                log(Log.INFO, "重定向当前处于关闭态，但 hook 仍安装："
                        + "设置页打开开关即可热切换回第三方模型，无需重启小爱");
            }

            // 配置里记录的是保存时的版本与 APK 路径。小爱升级后这两项对不上，
            // 说明映射可能已过期，默认必须拒绝而不是拿旧映射硬套。
            //
            // 例外是用户显式打开的手动模式（FORCE_UNSUPPORTED）：那时用最新一条已适配
            // 的映射去尝试——小版本升级常常不改混淆名（8.2.90 就是），名字真变了的话
            // 各槽位会各自失败并逐条记日志，不会乱 hook。
            // 版本直接取「当前安装的小爱」，不再依赖保存时的快照（快照会过期，
            // 而这个判断的目的本来就是「现在这版适配吗」）。
            String installed = installedVersion();
            boolean force = xcfg.forceUnsupported;

            String version = XiaoiCore.safeEnsureVersion(installed);
            if (version.length() > 0 && !hasAnyConfigTarget(param.getClassLoader(), version)) {
                // 版本号对上了映射，但映射里的配置类在宿主里不存在：说明仅版本号相似、
                // 混淆名已经变了。不能硬套，交给类名指纹探测重新判定。
                log(Log.INFO, "版本号 " + installed + " 对应的映射 " + version
                        + " 配置类不在宿主里，改按类名指纹探测");
                version = "";
            }
            if (version.length() == 0) {
                // 版本号常常读不到（packageReady 太早、ApplicationInfo 已无 versionName 字段）：
                // 改用类名指纹判定映射表。
                String probed = probeVersion(param.getClassLoader());
                if (probed.length() > 0) {
                    version = probed;
                    log(Log.INFO, "版本号读不到或映射类不匹配（" + installed
                            + "），按类名指纹判定映射表：" + probed);
                }
            }
            if (version.length() == 0 && force) {
                version = XiaoiCore.safeNewestVersion();
                if (version.length() > 0) {
                    log(Log.WARN, "目标版本 " + installed + " 未适配，手动模式：按 "
                            + version + " 的映射尝试");
                }
            }
            if (version.length() == 0) {
                log(Log.WARN, "小爱的类名与已知映射表都对不上（版本号 " + installed + "）；"
                        + "如要强制尝试，在设置页打开「未适配版本手动安装」");
                return;
            }

            if (!nx.installsHook) {
                log(Log.INFO, "本进程不装 hook：" + nx.reason);
                return;
            }

            log(Log.INFO, "目标版本 " + version + "，开始安装"
                    + (force && !XiaoiCore.safeIsSupported(version) ? "（手动模式）" : ""));
            HookInstaller.install(this, param.getClassLoader(), version, config);
        } catch (Throwable t) {
            // 任何异常都不能抛回小爱
            log(Log.WARN, "hook 流程异常，保持默认行为：" + t);
        }
    }

    private void log(int priority, String msg) {
        plus.xiaoi.module.hook.bridge.BridgeLog.record(
                priority >= Log.WARN ? "W" : "I", msg);
        try {
            log(priority, TAG, msg);
        } catch (Throwable ignored) {
        }
    }
}
