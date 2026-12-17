/* SPDX-License-Identifier: GPL-3.0 */
package plus.xiaoi.module.hook;

import io.github.libxposed.api.XposedModule;
import plus.xiaoi.module.core.Contract;
import plus.xiaoi.module.core.config.TargetConfig;
import plus.xiaoi.module.hook.bridge.BridgeLog;
import plus.xiaoi.module.hook.bridge.XiaoiHost;
import plus.xiaoi.module.hook.bridge.XiaoiToolSet;
import plus.xiaoi.sdk.server.BridgeServer;
import plus.xiaoi.sdk.server.McpBridge;
import plus.xiaoi.sdk.server.StatsCounter;
import plus.xiaoi.sdk.kernel.XiaoiCore;

/**
 * MCP 的生命周期（起/停/注册）。
 *
 * <p>三个决定：</p>
 * <ul>
 *   <li><b>与模型重定向解耦</b>：MCP 是否启动只看 {@code bridge} 开关和令牌，
 *       不看 {@code enabled}。这样「重定向坏了」时还能通过 MCP 查日志——诊断
 *       能力不能依赖被诊断的那条链路是通的。</li>
 *   <li><b>只在主进程启动</b>：小爱有多个进程，每个进程都会收到
 *       {@code onPackageReady}。都去 bind 8771 会让第二个进程顺延到 8772，
 *       出现两个不知道该连哪个的端口。</li>
 *   <li><b>令牌变了就重启</b>：换令牌后旧端口还认旧令牌，等于鉴权失效。</li>
 * </ul>
 */
final class Bridge {

    private static final StatsCounter STATS = new StatsCounter();

    /** 统计/记录的启动接线只做一次（避免重连时重复导入统计）。 */
    private static volatile boolean sStatsWired;

    private static volatile BridgeServer sServer;
    private static volatile String sToken = "";
    private static volatile XposedModule sModule;
    private static volatile ConfigPort sPort;

    private Bridge() {}

    /**
     * 按当前配置确保 MCP 的运行状态。幂等，可反复调用。
     */
    static void ensureStarted(XposedModule module, TargetConfig config) {
        sModule = module;
        String name = processName();
        if (name != null && name.length() > 0 && !name.equals(ConfigScope.DEFAULT_TARGET)) {
            // 非主进程：不占端口、不写配置，交给主进程做
            log("MCP 只在主进程启动（当前 " + name + "）");
            return;
        }

        if (!config.bridge || config.token.length() == 0) {
            stop();
            McpServerConfig.sync(false, 0, "");
            return;
        }

        BridgeServer current = sServer;
        if (current != null && current.running() && sToken.equals(config.token)) {
            // 已按同一令牌运行：只需确保注册（宿主可能刚重装过配置）
            registerAsync(config.token);
            return;
        }

        stop();

        // 配置写入能力决定写类工具能不能做，启动时探一次并如实上报。
        // 现在写的是本进程自己的配置文件（与 App 无关），探的就是那个目录。
        ConfigPort configPort = sPort;
        if (configPort == null) {
            configPort = new ConfigPort();
            sPort = configPort;
        }
        configPort.probe();

        if (!sStatsWired) {
            sStatsWired = true;
            try {
                RecordGlue.hydrateStats(STATS);
                STATS.setListener(new StatsCounter.Listener() {
                    @Override
                    public void onCall(String tool, long at) {
                        RecordGlue.recordStat(tool, at);
                    }
                });
            } catch (Throwable t) {
                log("记录接线异常（已忽略）：" + t);
            }
        }
        try {
            RecordGlue.cleanupIfDue(false);
        } catch (Throwable ignored) {
        }

        HostTools tools = new HostTools(module, config, STATS, configPort);
        // /health 的 version 是「对外版本」= SDK 版本（版本只有一个）；内核版本只在关于页与诊断里出现
        XiaoiHost host = new XiaoiHost(tools, plus.xiaoi.module.core.SdkInfo.VERSION);
        // 超级岛工具的「官方 JSON 说明」来自内核；bridge 包本身保持纯 JVM，由这里注入
        McpBridge mcp = new McpBridge(XiaoiToolSet.build(tools, XiaoiCore.safeIslandSpec()),
                host, STATS, config.token);
        BridgeServer server = new BridgeServer(mcp, BridgeLog.ring(), Bridge::log,
                Contract.BRIDGE_PORT);
        int port = server.start();
        if (port <= 0) {
            log("MCP 启动失败：端口 " + Contract.BRIDGE_PORT + " 起的 10 个候选全被占用");
            return;
        }
        sServer = server;
        sToken = config.token;
        registerAsync(config.token);
    }

    /**
     * 注册进小爱的「个人 MCP 服务」。
     *
     * <p>放后台线程并重试：{@code onPackageReady} 回调可能早于
     * {@code Application} 创建完成，此时拿不到宿主的 filesDir。重试几次
     * 比在这里 sleep 或放弃更稳。</p>
     */
    private static void registerAsync(String token) {
        final int port = port();
        Thread t = new Thread(() -> {
            for (int i = 0; i < 5; i++) {
                if (McpServerConfig.sync(true, port, token)) {
                    return;
                }
                try {
                    Thread.sleep(2000L);
                } catch (InterruptedException e) {
                    return;
                }
            }
            Bridge.log("注册到小爱个人 MCP 服务失败（重试 5 次），"
                    + "可用 adb forward tcp:8771 tcp:" + port + " 直接访问");
        }, "xiaoi-bridge-register");
        t.setDaemon(true);
        t.start();
    }

    /** 停止 MCP 服务（端口释放）。不负责卸载注册。 */
    static void stop() {
        BridgeServer s = sServer;
        sServer = null;
        sToken = "";
        if (s != null) {
            s.stop();
        }
    }

    /** 当前端口；未启动返回 0。 */
    static int port() {
        BridgeServer s = sServer;
        return s == null ? 0 : s.port();
    }

    /** 是否在监听。 */
    static boolean running() {
        BridgeServer s = sServer;
        return s != null && s.running();
    }

    static void log(String msg) {
        BridgeLog.record("I", msg);
        XposedModule module = sModule;
        if (module != null) {
            try {
                module.log(android.util.Log.INFO, "xiaoi+", msg);
            } catch (Throwable ignored) {
            }
        }
    }

    /** 是否小爱主进程（进程名等于包名，或取不到进程名时按主进程处理）。 */
    static boolean isMainProcess() {
        String name = processName();
        return name == null || name.length() == 0 || name.equals(ConfigScope.DEFAULT_TARGET);
    }

    /** 当前进程名；取不到返回空串（视为主进程，宁可多试也不要完全不起）。 */
    private static String processName() {
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object name = at.getMethod("currentProcessName").invoke(null);
            return name instanceof String ? (String) name : "";
        } catch (Throwable t) {
            return "";
        }
    }
}
