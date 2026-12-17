/* SPDX-License-Identifier: GPL-3.0 */
package plus.xiaoi.module.hook;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import io.github.libxposed.api.XposedModule;
import plus.xiaoi.module.core.UsageRecord;
import plus.xiaoi.sdk.kernel.XiaoiCore;

/**
 * token 计数的采集点：挂小爱 LLM 客户端里"读 usage"的那几个入口，只读。
 *
 * <p>真机核对（8.2.90.11316，dexdump 逐方法）：上游响应/SSE 每行被解析成
 * {@code kotlinx.serialization.json.JsonObject}，再交给 {@code qm.i} 上的一串
 * {@code handle*} 方法。其中读 usage 的是</p>
 *
 * <pre>
 * qm.i.q:(Lb92/j;Lkotlinx/serialization/json/JsonObject;Lkotlin/coroutines/Continuation;)Ljava/lang/Object;
 *     jsonObject.get("usage") → prompt_tokens / completion_tokens /
 *     prompt_tokens_details.cached_tokens
 * </pre>
 *
 * <p>历史上 PLAN 记的 {@code access$handleUsage(?, ?, org.json.JSONObject, Continuation)}
 * 有两处不准：参数是 <b>kotlinx 的 JsonObject</b>（不是 org.json），而且这个 synthetic
 * 访问器在本版<b>没有任何调用点</b>——真正被调的是它转发到的 {@code q}。按 org.json
 * 去匹配的结果是三条进程都"未挂上"（见 docs/release-1.0.6.md 的真机日志）。</p>
 *
 * <p>所以这里不写死某个混淆名，而是按<b>形状</b>找入口：参数里恰好有一个 kotlinx
 * JsonObject、并且是 {@code (模型, JSON, Continuation)} 这种三参形态（或名字就叫
 * {@code access$handleUsage}）。命中多个就都挂上，再用"同一个 JSON 对象只记一次"
 * 去重——usage 那一段与 choices 共用同一个 JsonObject，不去重会重复计数。</p>
 *
 * <p>失败只降级：挂不上就记一行日志，重定向照常工作；用量页显示「本地暂无数据」。
 * 版本升级后方法名/形状可能变，那时返回 false，不影响任何既有功能。</p>
 */
final class UsageHook {

    /** Kotlin 序列化库的 JSON 对象（小爱的 LLM 客户端用它，不是 org.json）。 */
    private static final String KOTLIN_JSON_OBJECT = "kotlinx.serialization.json.JsonObject";
    /** 协程挂起点参数（suspend 函数在字节码里就是多一个 Continuation）。 */
    private static final String KOTLIN_CONTINUATION = "kotlin.coroutines.Continuation";
    /** 老版本入口名字；有就一起挂上（当前版本它没被调用）。 */
    private static final String ACCESSOR = "access$handleUsage";

    /** 同一份 JSON 的去重窗口：一次流式请求里 usage 段只会出现一次。 */
    private static final long DEDUPE_MS = 3000L;

    private static volatile Object sLastArg;
    private static volatile long sLastAt;

    private UsageHook() {}

    /**
     * 安装采集点。
     *
     * @return 至少挂上一个入口才算成功
     */
    static boolean install(XposedModule module, ClassLoader loader, String versionName) {
        String className = XiaoiCore.safeClassFor(versionName, XiaoiCore.SLOT_REQUEST_BUILDER);
        if (className.length() == 0) return false;

        Class<?> type;
        try {
            type = Class.forName(className, false, loader);
        } catch (Throwable t) {
            Bridge.log("用量采集：找不到 " + className + "（" + t + "）");
            return false;
        }

        List<Method> targets = candidates(type);
        if (targets.isEmpty()) {
            Bridge.log("用量采集： " + className + " 里没有 usage 入口（"
                    + "映射表可能过期；只影响本地统计）");
            return false;
        }

        int hooked = 0;
        for (Method target : targets) {
            final int argIndex = indexOfJson(target);
            try {
                module.hook(target).intercept(chain -> {
                    try {
                        capture(chain.getArg(argIndex));
                    } catch (Throwable ignored) {
                        // 记账失败绝不能影响小爱的对话
                    }
                    return chain.proceed();
                });
                hooked++;
                Bridge.log("用量采集：已挂 " + describe(target));
            } catch (Throwable t) {
                Bridge.log("用量采集：" + describe(target) + " 挂载失败（只影响本地统计）：" + t);
            }
        }
        return hooked > 0;
    }

    /**
     * 找所有可能携带 usage 的入口。
     *
     * <p>两种形态都收：</p>
     * <ul>
     *   <li>名字是 {@code access$handleUsage} 的 synthetic 访问器（老版本靠它）；</li>
     *   <li>{@code (?, JsonObject, Continuation)} 三参形态——本版是 {@code q}，
     *       旁边还有一个同形状的 delta 处理入口，一并挂上靠去重兜住。</li>
     * </ul>
     */
    private static List<Method> candidates(Class<?> type) {
        List<Method> out = new ArrayList<Method>();
        Method[] declared;
        try {
            declared = type.getDeclaredMethods();
        } catch (Throwable t) {
            return out;
        }
        for (Method m : declared) {
            int index = indexOfJson(m);
            if (index < 0) continue;
            boolean accessor = ACCESSOR.equals(m.getName());
            boolean threeArg = m.getParameterTypes().length == 3 && hasContinuation(m);
            if (accessor || threeArg) out.add(m);
        }
        return out;
    }

    /** 参数里那个 JSON 对象的下标；没有返回 -1。 */
    private static int indexOfJson(Method m) {
        Class<?>[] ps = m.getParameterTypes();
        int found = -1;
        for (int i = 0; i < ps.length; i++) {
            String name = ps[i].getName();
            if (KOTLIN_JSON_OBJECT.equals(name) || "org.json.JSONObject".equals(name)) {
                if (found >= 0) return -1; // 有多个 JSON 参数：形状不确定，不动它
                found = i;
            }
        }
        return found;
    }

    private static boolean hasContinuation(Method m) {
        for (Class<?> p : m.getParameterTypes()) {
            if (KOTLIN_CONTINUATION.equals(p.getName())) return true;
        }
        return false;
    }

    /** 从 JSON 里读一条记录。只读，绝不改入参。 */
    private static void capture(Object arg) {
        if (arg == null) return;
        boolean kotlin = KOTLIN_JSON_OBJECT.equals(arg.getClass().getName());
        if (!kotlin && !(arg instanceof org.json.JSONObject)) return;

        // 同一个对象被多个入口看到（choices 与 usage 共用一个 JsonObject）：只记一次
        if (duplicate(arg)) return;

        Object usage = member(arg, "usage");
        boolean usageIsObject = usage != null
                && (KOTLIN_JSON_OBJECT.equals(usage.getClass().getName())
                    || usage instanceof org.json.JSONObject);
        if (!usageIsObject) usage = arg; // 有的版本直接把 usage 段传进来

        Long prompt = number(usage, "prompt_tokens");
        Long completion = number(usage, "completion_tokens");
        // 两个都没有 → 这不是 usage（delta / choices 走的也是这条路径），不记
        if (prompt == null && completion == null) return;

        Object completionDetails = member(usage, "completion_tokens_details");
        Object promptDetails = member(usage, "prompt_tokens_details");
        long reasoning = longOf(completionDetails, "reasoning_tokens");
        long cached = longOf(promptDetails, "cached_tokens");
        if (reasoning == 0L) reasoning = longOf(usage, "reasoning_tokens");

        // 官方模型与第三方走的是同一个 LLM 客户端：按「此刻是否启用第三方」分桶。
        String source = HookInstaller.enabled()
                ? UsageRecord.SRC_LOCAL : UsageRecord.SRC_ROUTER;

        UsageStore.record(new UsageRecord(
                source,
                text(arg, "model"),
                prompt == null ? 0L : prompt.longValue(),
                completion == null ? 0L : completion.longValue(),
                reasoning,
                cached,
                0d,
                "CNY",
                System.currentTimeMillis()));
    }

    /** 同一个 JSON 对象在窗口内只处理一次。 */
    private static boolean duplicate(Object arg) {
        long now = System.currentTimeMillis();
        if (sLastArg == arg && now - sLastAt < DEDUPE_MS) return true;
        sLastArg = arg;
        sLastAt = now;
        return false;
    }

    /** 读一个成员；两种 JSON 对象都支持。 */
    private static Object member(Object container, String key) {
        if (container == null) return null;
        if (container instanceof org.json.JSONObject) {
            return ((org.json.JSONObject) container).opt(key);
        }
        try {
            // kotlinx JsonObject 是 Map<String, JsonElement>：get(Object) → JsonElement
            Method get = container.getClass().getMethod("get", Object.class);
            return get.invoke(container, key);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 读一个整数成员；缺字段/不是数字返回 null（宁可没有，也不编造）。 */
    private static Long number(Object container, String key) {
        return toLong(member(container, key));
    }

    private static long longOf(Object container, String key) {
        Long v = number(container, key);
        return v == null ? 0L : Math.max(0L, v.longValue());
    }

    /** 读一个字符串成员（模型名可直接取响应顶层的 model）。 */
    private static String text(Object container, String key) {
        Object element = member(container, key);
        if (element == null) return "";
        String s = content(element);
        return s == null ? "" : s;
    }

    /** JsonElement / org.json 值 → 字符串；不是标量时返回 null。 */
    private static String content(Object element) {
        if (element == null) return null;
        if (element instanceof String) return (String) element;
        if (element instanceof org.json.JSONObject) return null;
        try {
            Method getContent = element.getClass().getMethod("getContent");
            Object v = getContent.invoke(element);
            return v == null ? null : String.valueOf(v);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Long toLong(Object element) {
        String s = content(element);
        if (s == null) return null;
        String t = s.trim();
        if (t.length() == 0) return null;
        try {
            return Long.valueOf(Long.parseLong(t));
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 日志里只写类名 + 方法名 + 参数个数，够定位即可。 */
    private static String describe(Method m) {
        return m.getDeclaringClass().getSimpleName() + "#" + m.getName()
                + "/" + m.getParameterTypes().length + "参";
    }
}
