/* SPDX-License-Identifier: GPL-3.0 */
package plus.xiaoi.module.hook;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.libxposed.api.XposedInterface.HookHandle;
import io.github.libxposed.api.XposedModule;
import plus.xiaoi.module.core.config.TargetConfig;
import plus.xiaoi.sdk.kernel.XiaoiCore;

/**
 * 按版本映射表安装 hook。
 *
 * <p>类名与「是否改写」的判断全部来自 内核（{@link XiaoiCore}），
 * 这里只负责反射与 hook 注册。</p>
 *
 * <p>设计原则（每条都对应一次真实故障）：</p>
 * <ul>
 *   <li><b>核心原子安装</b>：三个配置 getter 必须全部装上才生效。装一半会让请求
 *       一半走新端点一半走旧的，比完全不装更糟。</li>
 *   <li><b>附加能力独立降级</b>：视觉、请求头标识、提示词注入任一失败只关闭该能力，
 *       不能把已经可用的模型重定向一起拖下水。</li>
 *   <li><b>可观测</b>：每次真实改写留下日志。区分「装上了」和「生效了」
 *       是排查这类问题的唯一依据。</li>
 *   <li><b>可撤销</b>：核心安装失败把已装的全部卸掉，不留半成品。</li>
 * </ul>
 */
final class HookInstaller {

    /** 旧版约定方法名（版本表未声明时兜底）；8.4.x 的方法名由 内核版本表给出。 */
    private static final String DEFAULT_VISION_METHOD = "getSupportsVision";
    /**
     * 上游响应里 usage 段的处理入口（8.2.90 实测签名：
     * {@code static access$handleUsage(?, ?, JsonObject, Continuation)}）。
     * 挂它是只读的——记完原样放行，不改变小爱的任何行为。
     */
    private static final String M_HANDLE_USAGE = "access$handleUsage";

    /** 请求头标识值。小爱本来就会把 getModelProviderId 写进请求头。 */
    private static final String PROVIDER_ID = "xiaoi-plus";

    /** 每个成员只记一次「生效」日志，避免高频调用刷屏。 */
    private static final AtomicInteger sAppliedMask = new AtomicInteger();
    /** 核心 getter 实际安装个数（3 = 完整生效）。给 MCP 的 xiaoai_status 用。 */
    private static final AtomicInteger sCore = new AtomicInteger();
    /** 提示词出口装了几个（给 xiaoai_prompt 用）。 */
    private static final AtomicInteger sPromptExits = new AtomicInteger();
    /** 提示词注入实际命中次数（getter 被调用且真的改写了内容）。 */
    private static final AtomicInteger sPromptHits = new AtomicInteger();
    /** 最近一次命中的时间戳（毫秒）。 */
    private static volatile long sPromptLastHit;
    /** 附加能力的日志也只记一次。 */
    private static final Set<String> sNoted = ConcurrentHashMap.newKeySet();

    private HookInstaller() {}

    /**
     * 当前生效配置。
     *
     * <p>getter 拦截器每次都读它，而不是捕获启动时的快照——这样
     * {@code xiaoai_switch_model} 写成功后更新它，新模型立刻生效，不用重启小爱。
     * （设置页改配置仍然要重启：那条路径没有通知到进程内。）</p>
     */
    private static final java.util.concurrent.atomic.AtomicReference<TargetConfig> sConfig =
            new java.util.concurrent.atomic.AtomicReference<TargetConfig>();

    /** 更新生效配置。 */
    static void setConfig(TargetConfig config) {
        if (config == null) return;
        sConfig.set(config);
        // 重置「已生效」日志掩码：配置变了，下一次取值应该重新留一行证据，
        // 否则热切换在日志里看不出来（会以为没生效）。
        sAppliedMask.set(0);
    }

    /** 某个槽位对外的当前值（0=BASE_URL 1=API_KEY 2=MODEL）。 */
    private static String valueFor(int slot) {
        TargetConfig c = sConfig.get();
        if (c == null) return "";
        return slot == 0 ? c.baseUrl : slot == 1 ? c.apiKey : c.model;
    }

    private static boolean marker() {
        TargetConfig c = sConfig.get();
        return c != null && c.marker;
    }

    /**
     * 当前是否启用重定向（每条请求都现读 sConfig）。
     *
     * <p>热切换的关键：hook 在配置完整时**一直装着**，但 enabled=false 时
     * {@code safeOverride} 返回 null → 不改写 → 走小爱官方模型。设置页拨一下开关即生效，
     * 不需要重启小爱。</p>
     */
    static boolean enabled() {
        TargetConfig c = sConfig.get();
        return c != null && c.enabled;
    }

    private static boolean promptEnabled() {
        // 关掉重定向时提示词注入也应停（否则官方模型会被塞我们的提示词）
        return enabled() && promptText().length() > 0;
    }

    private static String promptText() {
        TargetConfig c = sConfig.get();
        return c == null || c.promptText == null ? "" : c.promptText;
    }

    private static String promptMode() {
        TargetConfig c = sConfig.get();
        return c == null ? TargetConfig.MODE_APPEND : c.promptMode;
    }

    private static String modelName() {
        TargetConfig c = sConfig.get();
        return c == null ? "" : c.model;
    }

    /** 核心 hook 是否完整生效；MCP 据此区分「装上了」和「配置没开」。 */
    static boolean coreActive() {
        return sCore.get() >= 3;
    }

    /** 提示词注入出口安装数。 */
    static int promptExits() {
        return sPromptExits.get();
    }

    /** 提示词注入命中次数。 */
    static int promptHits() {
        return sPromptHits.get();
    }

    /** 最近一次提示词注入命中的时间；从未命中为 0。 */
    static long promptLastHitMs() {
        return sPromptLastHit;
    }

    /** 记一次命中（只在真的改写了内容时调用）。 */
    private static void notePromptHit() {
        sPromptHits.incrementAndGet();
        sPromptLastHit = System.currentTimeMillis();
    }

    /**
     * 安装全部 hook。
     *
     * @return 核心 getter 成功安装的个数；3 表示模型重定向完整生效，其余表示已回滚
     */
    static int install(XposedModule module, ClassLoader loader,
                       String versionName, TargetConfig config) {
        sCore.set(0);
        sConfig.set(config);
        if (!XiaoiCore.available()) {
            log(module, "内核不可用（" + XiaoiCore.loadError() + "），不安装");
            return 0;
        }
        // 同上：只看配置是否完整，不看 enabled——这样开关能热切换（不需要重启小爱）。
        // 端点 + 模型齐全即装；不要求 apiKey（本地无鉴权端点也合法）。
        if (config.baseUrl.length() == 0 || config.model.length() == 0) {
            log(module, "配置不完整（端点/模型），不安装（保持小爱默认行为）");
            return 0;
        }

        AtomicBoolean ready = new AtomicBoolean(false);
        List<HookHandle> handles = new ArrayList<HookHandle>();
        List<String> configClasses = new ArrayList<String>();
        int targetCount = XiaoiCore.safeConfigTargetCount(versionName);
        if (targetCount <= 0) {
            log(module, "映射表里没有 " + versionName + " 的配置目标，不安装");
            return 0;
        }
        // 一个版本可能有多个配置目标（8.4.x：解析前的 ModelConfig 与解析后的 n9.a）。
        // 每个目标内部三个 getter 必须原子装上；某个目标失败只卸载它自己，不影响其它目标。
        for (int t = 0; t < targetCount; t++) {
            String className = XiaoiCore.safeConfigTargetClass(versionName, t);
            if (className.length() == 0) {
                continue;
            }
            String[] getters = {
                    XiaoiCore.safeConfigTargetMethod(versionName, t, 0),
                    XiaoiCore.safeConfigTargetMethod(versionName, t, 1),
                    XiaoiCore.safeConfigTargetMethod(versionName, t, 2),
            };
            if (getters[0].length() == 0 || getters[1].length() == 0 || getters[2].length() == 0) {
                log(module, "配置目标 " + className + " 的方法映射不完整，跳过");
                continue;
            }
            Class<?> type;
            try {
                type = Class.forName(className, false, loader);
            } catch (Throwable t1) {
                log(module, "找不到配置类 " + className + "（版本映射可能过期）：" + t1);
                continue;
            }
            List<HookHandle> targetHandles = new ArrayList<HookHandle>();
            try {
                for (int i = 0; i < getters.length; i++) {
                    Method m = findStringMethod(type, getters[i]);
                    if (m == null) {
                        throw new IllegalArgumentException(className + "#" + getters[i]
                                + " 不存在或返回类型不是 String");
                    }
                    final int slot = i;
                    targetHandles.add(module.hook(m).intercept(chain -> {
                        if (!ready.get()) {
                            return chain.proceed();
                        }
                        // 判断交给 Rust：空值 / 暂停态都返回 null，表示「不覆盖」
                        // 每次取值都读当前配置：switch_model 热切换后无需重启小爱
                        String applied = XiaoiCore.safeOverride(enabled(), valueFor(slot));
                        if (applied == null) {
                            return chain.proceed();
                        }
                        noteApplied(module, slot, applied);
                        return applied;
                    }));
                }
                handles.addAll(targetHandles);
                configClasses.add(className);
                log(module, "配置目标已挂钩 " + className + "（"
                        + getters[0] + "/" + getters[1] + "/" + getters[2] + "）");
            } catch (Throwable t2) {
                for (HookHandle handle : targetHandles) {
                    try {
                        handle.unhook();
                    } catch (Throwable ignored) {
                        // 卸不掉也不影响：ready 还没置位
                    }
                }
                log(module, "配置目标 " + className + " 安装失败已回滚（"
                        + targetHandles.size() + " 个已卸载）：" + t2);
            }
        }
        if (configClasses.isEmpty()) {
            log(module, "核心 hook 安装失败：没有可用的配置目标（版本 " + versionName + "）");
            return 0;
        }
        // 至少一个配置目标完整装好之后才允许改写，保证原子性。
        ready.set(true);

        // 附加能力：各自独立，失败只降级该能力。
        boolean vision = installVision(module, loader, versionName, ready, config.vision);
        boolean provider = installProvider(module, loader, versionName, ready, config);
        // token 计数：只读采集，与重定向完全独立，失败只降级统计
        boolean usage = UsageHook.install(module, loader, versionName);
        log(module, usage ? "用量采集已挂上（本地 token 计数生效）"
                : "用量采集未挂上（只影响本地统计，其余功能正常）");
        int prompt = installPrompt(module, loader, versionName, ready, config);

        log(module, "hook 已生效 3/3（配置类 " + String.join(",", configClasses)
                + "，内核 " + XiaoiCore.version()
                + "）+ 视觉=" + (vision ? "on" : "off")
                + " 标识=" + (provider ? "on" : "off")
                + " 提示词=" + (prompt > 0 ? prompt + " 处" : "off"));
        sCore.set(3);
        return 3;
    }

    /**
     * 视觉开关：让第三方模型拿得到图片。
     *
     * <p>不挂这个，小爱会把图片换成占位文本，多模态能力等于被砍掉。
     * 暂停态由 Rust 返回 false，保持小爱自身判断。</p>
     */
    private static boolean installVision(XposedModule module, ClassLoader loader,
                                         String versionName, AtomicBoolean ready, boolean enabled) {
        if (!enabled) {
            log(module, "视觉开关在配置里关着，跳过（图片会被小爱换成占位文本）");
            return false;
        }
        String className = XiaoiCore.safeClassFor(versionName, XiaoiCore.SLOT_VISION);
        if (className.length() == 0) {
            log(module, "映射表里没有 " + versionName + " 的 VISION，视觉开关跳过");
            return false;
        }
        String methodName = XiaoiCore.safeVisionMethod(versionName, DEFAULT_VISION_METHOD);
        try {
            Class<?> type = Class.forName(className, false, loader);
            Method m = findBooleanMethod(type, methodName);
            if (m == null) {
                throw new IllegalArgumentException(methodName + " 不存在或返回类型不是 boolean");
            }
            module.hook(m).intercept(chain -> {
                if (!ready.get() || !XiaoiCore.safeSupportsVision(enabled())) {
                    return chain.proceed();
                }
                noteOnce(module, "vision", "视觉开关已改写 " + methodName + "=true");
                return Boolean.TRUE;
            });
            return true;
        } catch (Throwable t) {
            log(module, "视觉 hook 跳过（" + className + "#" + methodName + "）：" + t);
            return false;
        }
    }

    /**
     * 请求头标识：`X-Model-Provider-Id`。
     *
     * <p>小爱本来就会把 {@code getModelProviderId()} 写进请求头，所以用它声明
     * 「这条请求来自第三方 provider」是最原生的非文本渠道：模型看不到，
     * 上游与日志能看到。默认关闭，由配置里的 marker 开关控制。</p>
     */
    private static boolean installProvider(XposedModule module, ClassLoader loader,
                                           String versionName, AtomicBoolean ready,
                                           TargetConfig config) {
        int targetCount = XiaoiCore.safeConfigTargetCount(versionName);
        boolean any = false;
        for (int t = 0; t < targetCount; t++) {
            String className = XiaoiCore.safeConfigTargetClass(versionName, t);
            String methodName = XiaoiCore.safeConfigTargetMethod(versionName, t, 3);
            if (className.length() == 0 || methodName.length() == 0) {
                continue;
            }
            try {
                Class<?> type = Class.forName(className, false, loader);
                Method m = findStringMethod(type, methodName);
                if (m == null) {
                    log(module, "请求头标识 hook 跳过（" + className + "#" + methodName
                            + " 不存在或返回类型不是 String）");
                    continue;
                }
                module.hook(m).intercept(chain -> {
                    if (!ready.get()) {
                        return chain.proceed();
                    }
                    String id = XiaoiCore.safeProviderId(enabled(), marker(), PROVIDER_ID);
                    if (id == null) {
                        return chain.proceed();
                    }
                    noteOnce(module, "provider",
                            "模型标识已改走请求头 X-Model-Provider-Id=" + id);
                    return id;
                });
                any = true;
            } catch (Throwable t1) {
                log(module, "请求头标识 hook 跳过（" + className + "#" + methodName + "）：" + t1);
            }
        }
        return any;
    }

    /** 在类及其父类里找无参、返回 String 的方法。 */
    private static Method findStringMethod(Class<?> type, String name) {
        if (type == null || name == null || name.length() == 0) return null;
        for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
            try {
                for (Method m : c.getDeclaredMethods()) {
                    if (name.equals(m.getName()) && m.getParameterTypes().length == 0
                            && m.getReturnType() == String.class) {
                        return m;
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    /** 在类及其父类里找无参、返回 boolean/Boolean 的方法。 */
    private static Method findBooleanMethod(Class<?> type, String name) {
        if (type == null || name == null || name.length() == 0) return null;
        for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
            try {
                for (Method m : c.getDeclaredMethods()) {
                    if (name.equals(m.getName()) && m.getParameterTypes().length == 0) {
                        Class<?> rt = m.getReturnType();
                        if (rt == boolean.class || rt == Boolean.class) return m;
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    /**
     * 系统提示词注入。
     *
     * <p>注入出口来自 Rust 版本表：不同版本混淆名不同，Java 不硬编码。
     * AgentDefinition 的 {@code systemPrompt} 还可能被直接读字段，
     * 所以额外挂构造器，在对象建好后补写。</p>
     */
    private static int installPrompt(XposedModule module, ClassLoader loader, String versionName,
                                     AtomicBoolean ready, TargetConfig config) {
        // 只要配置了提示词就挂上（不看 enabled）：关掉重定向时由拦截器内的
        // promptEnabled() 决定是否注入，这样开关能热切换。
        if (promptText().length() == 0) {
            return 0;
        }
        int installed = 0;
        int count = XiaoiCore.safePromptExitCount(versionName);
        for (int i = 0; i < count; i++) {
            String className = XiaoiCore.safePromptExitClass(versionName, i);
            String method = XiaoiCore.safePromptExitMethod(versionName, i);
            if (className.length() == 0 || method.length() == 0) {
                continue;
            }
            if (hookPromptGetter(module, loader, className, method, ready, config)) {
                installed++;
            }
        }
        if (hookAgentDefinitionField(module, loader, versionName, config)) {
            installed++;
        }
        if (installed == 0) {
            log(module, "提示词注入未挂上任何出口（版本 " + versionName + "）");
        }
        sPromptExits.set(installed);
        return installed;
    }

    /** 挂一个返回 String 的系统提示词出口。 */
    private static boolean hookPromptGetter(XposedModule module, ClassLoader loader,
                                            String className, String method,
                                            AtomicBoolean ready, TargetConfig config) {
        try {
            Class<?> type = Class.forName(className, false, loader);
            Method target = null;
            for (Method m : type.getDeclaredMethods()) {
                if (method.equals(m.getName()) && m.getReturnType() == String.class) {
                    target = m;
                    break;
                }
            }
            if (target == null) {
                return false;
            }
            module.hook(target).intercept(chain -> {
                Object original = chain.proceed();
                if (!ready.get() || !promptEnabled() || !(original instanceof String)) {
                    return original;
                }
                String merged = XiaoiCore.safePromptMerge(
                        (String) original, renderPrompt(module), promptMode());
                if (merged == null || merged.equals(original)) {
                    return original;
                }
                notePromptHit();
                notePrompt(module, className + "#" + method, ((String) original).length(), merged.length());
                return merged;
            });
            return true;
        } catch (Throwable t) {
            log(module, "提示词出口跳过（" + className + "#" + method + "）：" + t);
            return false;
        }
    }

    /**
     * AgentDefinition 的 systemPrompt 是字段，请求组装时可能直接 GETFIELD 读取。
     * 构造完成后写入合并结果，覆盖「getter 从不被调用」的那条路径。
     */
    private static boolean hookAgentDefinitionField(XposedModule module, ClassLoader loader,
                                                    String versionName, TargetConfig config) {
        String className = XiaoiCore.safeClassFor(versionName, XiaoiCore.SLOT_AGENT_DEFINITION);
        if (className.length() == 0) {
            return false;
        }
        try {
            Class<?> type = Class.forName(className, false, loader);
            final Field field = stringField(type, "systemPrompt");
            if (field == null) {
                return false;
            }
            field.setAccessible(true);
            int hooked = 0;
            for (final Constructor<?> ctor : type.getDeclaredConstructors()) {
                try {
                    module.hook(ctor).intercept(chain -> {
                        Object result = chain.proceed();
                        applyAgentDefinition(module, chain.getThisObject(), field, config);
                        return result;
                    });
                    hooked++;
                } catch (Throwable ignored) {
                }
            }
            return hooked > 0;
        } catch (Throwable t) {
            log(module, "AgentDefinition 字段 hook 跳过：" + t);
            return false;
        }
    }

    private static void applyAgentDefinition(XposedModule module, Object target,
                                             Field field, TargetConfig config) {
        try {
            if (target == null || !promptEnabled()) {
                return;
            }
            Object value = field.get(target);
            if (!(value instanceof String)) {
                return;
            }
            String original = (String) value;
            String merged = XiaoiCore.safePromptMerge(original, renderPrompt(module), promptMode());
            if (merged == null || merged.equals(original)) {
                return;
            }
            field.set(target, merged);
            notePromptHit();
            notePrompt(module, "AgentDefinition.systemPrompt", original.length(), merged.length());
        } catch (Throwable t) {
            noteOnce(module, "agent-field-fail",
                    "AgentDefinition 字段注入失败（已忽略）：" + t.getClass().getSimpleName());
        }
    }

    /** 按名字找 String 字段；找不到返回 null。 */
    private static Field stringField(Class<?> type, String name) {
        try {
            Field f = type.getDeclaredField(name);
            return f.getType() == String.class ? f : null;
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 注入时求值的提示词：占位符在这里渲染成真实值。
     *
     * <p>只在注入那一刻渲染一次——日期、时间、模型名都是「当时」的，
     * 这正是用户期望的语义（写 {@code {{date}}} 就是想要当天的日期）。</p>
     */
    private static String renderPrompt(XposedModule module) {
        String text = promptText();
        if (text.length() == 0 || text.indexOf('{') < 0) {
            return text;
        }
        java.util.Date now = new java.util.Date();
        java.text.SimpleDateFormat day =
                new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT);
        java.text.SimpleDateFormat clock =
                new java.text.SimpleDateFormat("HH:mm", java.util.Locale.ROOT);
        String rendered = XiaoiCore.safePromptRender(text, day.format(now), clock.format(now),
                modelName(), deviceName());
        if (rendered != null && !rendered.equals(text)) {
            // 留证据：占位符确实被替换了（只记长度，不记正文）
            noteOnce(module, "prompt-render", "提示词占位符已渲染（配置 "
                    + text.length() + " 字 → 注入 " + rendered.length() + " 字）");
        }
        return rendered;
    }

    /** 设备名（`Brand Model`）；取不到时返回空串，占位符渲染成空。 */
    private static String deviceName() {
        try {
            String model = android.os.Build.MODEL;
            if (model == null || model.length() == 0) {
                return "";
            }
            String brand = android.os.Build.BRAND;
            if (brand == null || brand.length() == 0) {
                return model;
            }
            return brand.substring(0, 1).toUpperCase(java.util.Locale.ROOT)
                    + brand.substring(1) + " " + model;
        } catch (Throwable t) {
            return "";
        }
    }

    private static void notePrompt(XposedModule module, String source, int before, int after) {        noteOnce(module, "prompt:" + source,
                "system 注入源 " + source + "：原始=" + before + " 注入后=" + after);
    }

    /** 首次改写时记一行日志；密钥只记长度，端点只记 host。 */
    private static void noteApplied(XposedModule module, int slot, String value) {
        int bit = 1 << slot;
        int prev = sAppliedMask.getAndUpdate(v -> v | bit);
        if ((prev & bit) != 0) {
            return;
        }
        String name = slot == 0 ? "BASE_URL" : slot == 1 ? "API_KEY" : "MODEL";
        String shown;
        if (slot == 1) {
            shown = "已设置(" + value.length() + " 字符)";
        } else if (slot == 0) {
            shown = hostOf(value);
        } else {
            shown = value;
        }
        log(module, "生效 " + name + " = " + shown);
    }

    /** 同一 key 只记一次，避免每次模型请求刷屏。 */
    private static void noteOnce(XposedModule module, String key, String message) {
        if (sNoted.add(key)) {
            log(module, message);
        }
    }

    /** 只取 scheme://host，不泄露路径与参数。 */
    private static String hostOf(String url) {
        if (url == null || url.length() == 0) return "(空)";
        int scheme = url.indexOf("://");
        int start = scheme >= 0 ? scheme + 3 : 0;
        int end = url.indexOf('/', start);
        return end > 0 ? url.substring(0, start + (end - start)) : url;
    }

    private static void log(XposedModule module, String msg) {
        // 同时进 logcat 与进程内环形缓冲：前者给开发者，后者给 xiaoai_logs。
        plus.xiaoi.module.hook.bridge.BridgeLog.record("I", msg);
        try {
            module.log(android.util.Log.INFO, "xiaoi+", msg);
        } catch (Throwable ignored) {
        }
    }
}
