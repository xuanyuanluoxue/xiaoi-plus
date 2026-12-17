/* SPDX-License-Identifier: GPL-3.0 */
package plus.xiaoi.module.hook;

import java.io.File;
import java.util.List;
import java.util.Map;

import plus.xiaoi.module.core.config.TargetConfig;
import plus.xiaoi.module.hook.bridge.ConfigChannel;
import plus.xiaoi.module.hook.bridge.ConfigWrite;
import plus.xiaoi.sdk.xiaoi.ConfigStore;
import plus.xiaoi.sdk.xiaoi.XiaoiConfig;

/**
 * 配置文件的宿主胶水（跑在小爱进程里）。
 *
 * <p>SDK 只认识「一个目录」，本类负责回答「目录在哪、旧配置怎么迁、改完怎么热更新」：</p>
 * <ul>
 *   <li>目录：{@code <小爱 filesDir>/xiaoi-plus}——我们与小爱同 uid，可读写；</li>
 *   <li>迁移：文件不存在且旧 {@code RemotePreferences} 里有值 → 一次性写成新文件；</li>
 *   <li>热更新：写完立刻把新值推给 {@link HookInstaller#setConfig}，无需重启小爱。</li>
 * </ul>
 */
final class ConfigFile {

    private static final String DIR = "xiaoi-plus";

    /**
     * 已知的配置目录（由宿主在 {@code onPackageReady} 里用
     * {@code ApplicationInfo.dataDir} 定下来）。
     *
     * <p>为什么需要它：{@code onPackageReady} 跑得比 {@code Application} 创建还早，
     * 那时 {@code ActivityThread.currentApplication()} 还是 null——只靠 Context 定位
     * 会在这个最关键的时机读不到配置（实测：冷启动时 hook 因此装不上）。
     * {@code dataDir} 是现成的，不必等 Context。</p>
     */
    private static volatile File sDir;

    private ConfigFile() {}

    /** 由宿主在最早期定下配置目录（{@code dataDir} 为 null 时忽略）。 */
    static void init(String dataDir) {
        if (dataDir != null && dataDir.length() > 0) {
            sDir = new File(dataDir, "files/" + DIR);
        }
    }

    /** 配置目录；两者都拿不到时返回 null（此时退回旧 prefs）。 */
    static File dir() {
        File known = sDir;
        if (known != null) return known;
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object app = at.getMethod("currentApplication").invoke(null);
            if (!(app instanceof android.content.Context)) return null;
            File fromContext = new File(((android.content.Context) app).getFilesDir(), DIR);
            sDir = fromContext;
            return fromContext;
        } catch (Throwable t) {
            return null;
        }
    }

    /** 配置存储；目录不可用返回 null。 */
    static ConfigStore store() {
        File d = dir();
        return d == null ? null : new ConfigStore(d);
    }

    /**
     * 读配置：文件优先；文件不存在时用旧 prefs 做一次性迁移（失败也不抛）。
     *
     * @param legacy 旧 {@code RemotePreferences} 的全量键值；可为 null
     */
    static XiaoiConfig load(Map<String, ?> legacy) {
        ConfigStore s = store();
        if (s == null) return XiaoiConfig.decode(legacy);
        if (!s.exists()) {
            XiaoiConfig migrated = XiaoiConfig.decode(legacy);
            if (!isEmpty(migrated)) {
                String err = s.write(migrated);
                if (err != null) {
                    Bridge.log("配置迁移失败（继续用内存值）：" + err);
                    return migrated;
                }
                Bridge.log("配置已从旧 prefs 迁移到 " + s.file());
            }
        }
        XiaoiConfig cfg = s.read();
        if (s.lastError().length() > 0) {
            Bridge.log("读取配置文件失败，使用默认值：" + s.lastError());
        }
        // 通道自身的开关（bridge / token）以 App 侧 prefs 为准，见 ConfigChannel。
        return ConfigChannel.overlay(cfg, legacy);
    }

    /** 配置目录是否可写；可写返回 null，否则是原因（给 {@link ConfigPort} 用）。 */
    static String writable() {
        File dir = dir();
        if (dir == null) return "拿不到小爱的 filesDir";
        if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) return "无法创建 " + dir;
        return dir.canWrite() ? null : "目录不可写：" + dir;
    }

    /**
     * 保存配置：写文件 + 立刻热更新。
     *
     * @return null 表示成功，否则是失败原因
     */
    static String save(XiaoiConfig cfg) {
        ConfigStore s = store();
        if (s == null) return "小爱配置目录不可用";
        String err = s.write(cfg);
        if (err != null) return err;
        TargetConfig target = toTarget(cfg);
        HookInstaller.setConfig(target);
        try {
            RecordGlue.syncSegment(target.baseUrl, target.model);
        } catch (Throwable ignored) {
        }
        Bridge.log("配置已写入并热更新：" + s.file());
        return null;
    }

    /** 把 SDK 的配置形态映射成 hook 一直用的 {@link TargetConfig}。 */
    static TargetConfig toTarget(XiaoiConfig c) {
        return new TargetConfig(c.baseUrl, c.apiKey, c.model, c.enabled, c.marker,
                c.bridgeEnabled, c.token, c.promptText, c.promptMode, c.updatedAt, c.vision);
    }

    /**
     * 把一组「写操作」应用到当前配置上。
     *
     * <p>键与值已在 {@link ConfigWrite} 校验过，这里只做搬运；未知键忽略。</p>
     */
    static XiaoiConfig apply(XiaoiConfig base, List<ConfigWrite.Op> ops) {
        XiaoiConfig c = base;
        for (ConfigWrite.Op op : ops) {
            if (ConfigWrite.K_MODEL.equals(op.key)) {
                c = c.withModel(c.enabled, c.baseUrl, c.apiKey, op.stringValue);
            } else if (ConfigWrite.K_BASE_URL.equals(op.key)) {
                c = c.withModel(c.enabled, op.stringValue, c.apiKey, c.model);
            } else if (ConfigWrite.K_API_KEY.equals(op.key)) {
                c = c.withModel(c.enabled, c.baseUrl, op.stringValue, c.model);
            } else if (ConfigWrite.K_ENABLED.equals(op.key)) {
                c = c.withModel(op.boolValue, c.baseUrl, c.apiKey, c.model);
            } else if (ConfigWrite.K_MARKER.equals(op.key)) {
                c = c.withFlags(op.boolValue, c.vision, c.forceUnsupported);
            } else if (ConfigWrite.K_VISION.equals(op.key)) {
                c = c.withFlags(c.marker, op.boolValue, c.forceUnsupported);
            } else if (ConfigWrite.K_FORCE.equals(op.key)) {
                c = c.withFlags(c.marker, c.vision, op.boolValue);
            } else if (ConfigWrite.K_PROMPT_TEXT.equals(op.key)) {
                c = c.withPrompt(c.promptMode, op.stringValue);
            } else if (ConfigWrite.K_PROMPT_MODE.equals(op.key)) {
                c = c.withPrompt(op.stringValue, c.promptText);
            } else if (ConfigWrite.K_BRIDGE.equals(op.key)) {
                c = c.withBridge(op.boolValue, c.token);
            } else if (ConfigWrite.K_TOKEN.equals(op.key)) {
                c = c.withBridge(c.bridgeEnabled, op.stringValue);
            }
        }
        return c;
    }

    /** 是否「什么都没配」——用来判断旧 prefs 值不值得迁移。 */
    private static boolean isEmpty(XiaoiConfig c) {
        return !c.enabled && !c.bridgeEnabled && c.baseUrl.length() == 0
                && c.model.length() == 0 && c.token.length() == 0;
    }
}
