/* SPDX-License-Identifier: GPL-3.0 */
package plus.xiaoi.module.hook;

import java.util.Map;

import plus.xiaoi.module.Json;
import plus.xiaoi.module.core.Contract;
import plus.xiaoi.module.core.ToolCatalog;
import plus.xiaoi.sdk.kernel.XiaoiCore;

/**
 * 超级岛的调用实现（跑在小爱进程里，用**小爱自己的**通知渠道投递）。
 *
 * <h3>为什么走通知渠道而不是某个「岛 API」</h3>
 * <p>设备上的 {@code miui.dynamicisland.IDynamicIslandService} 只做任务延展动画
 * （{@code setWillStartFreeFormAnim} / {@code clearDynamicIslandInfo} / 元素转场监听），
 * 不是「画一张卡片」的内容通道，调它画不出岛。真正的岛由 SystemUI 按**通知**渲染：
 * 普通原生通知 + 通知 extras 里的一段 {@code miui.focus.param} JSON。</p>
 *
 * <p>而 {@code super_island}（渠道名「小米超级岛」、importance 4）就是**小爱自己**
 * 注册的渠道（{@code adb shell dumpsys notification --noredact} 里
 * {@code AppSettings: com.miui.voiceassist} 下面能直接看到）。本模块的代码就跑在
 * 小爱进程里、拿的是小爱的 uid，所以投递出去的通知天然是「小爱发的」，
 * 不需要另申请开发者白名单。这是本实现能成立的全部前提。</p>
 *
 * <h3>参数结构以官方文档为准</h3>
 * <p>{@code miui.focus.param} 的内容按小米官方《开发指南》
 * （{@code dev.mi.com/xiaomihyperos/documentation/detail?pId=2131}）构建：</p>
 * <pre>
 * { "param_v2": { protocol, business, ticker, aodTitle,
 *                 param_island: { islandProperty, highlightColor,
 *                                 bigIslandArea, smallIslandArea },
 *                 baseInfo: { type, title, content, colorTitle } } }
 * </pre>
 * <p>{@code business} 与 {@code param_island}、{@code bigIslandArea}、{@code smallIslandArea}
 * 都是文档标注的必传项；内层组件字段取自《小米超级岛通知模板库》
 * （大岛 {@code imageTextInfoLeft} 的 {@code textInfo.title/content/showHighlightColor}，
 * 小岛 {@code picInfo}）。早期版本把 {@code param_island} 放在顶层、且漏了
 * {@code param_v2} 与 {@code business}，系统只当普通焦点通知收下、不画岛——那是本文件
 * 的结构性错误，已按文档修正。</p>
 *
 * <h3>参数由内核构造</h3>
 * <p>{@code param_v2} 的 JSON、预填样例与官方说明文本都在 {@code rust/xiaoi-core/src/island.rs}，
 * 经 {@code xiaoi-jni} → {@link plus.xiaoi.sdk.kernel.XiaoiCore} 暴露给这里。本文件只做
 * 「用小爱的 uid 把通知投出去」这一件事——它必须有 Android Context，进不了内核。
 * 内核不可用时**不投递**（不在这里留第二份 JSON 兜底，否则两份结构会各自漂移），
 * 并把原因写进返回。</p>
 *
 * <h3>诚实边界</h3>
 * <ul>
 *   <li>官方文档只保证「结构对了会被当岛渲染」；本模块拿不到「画没画出来」的回执，
 *       所以返回里 {@code visible} 一律 {@code unknown}；</li>
 *   <li>调用方可用 {@code rawParam} 原样投递一段 JSON（换模板、校准字段时不必重编模块）；</li>
 *   <li>文档里没有开发者白名单之外的本地前置条件，但焦点通知权限、通知总开关、
 *       系统岛开关都会让「投递成功」≠「看得见」，这些都在 {@link #probe()} 里查。</li>
 * </ul>
 *
 * <h3>为什么不走 {@code ErrorCatalog.islandBlocked}</h3>
 * <p>那个门禁是为「设置页经 HTTP 请求小爱」设计的：没有令牌/没连上控制面就发不出去。
 * 这里是进程内直接调用，前面那些前置条件一个都不存在，套上去只会让「MCP 触发岛」
 * 变成永远被拒。设备动作该有的幂等键这里保留（同 {@code id} = 更新同一条）。</p>
 */
final class IslandNotifier {

    /** 小爱注册的岛渠道；不存在时只用默认渠道，并在返回里说清楚。 */
    static final String CHANNEL_ISLAND = "super_island";

    private static final String TAG = "xiaoi-island";

    /** 通知 extras 的键（官方文档「客户端实现」）。 */
    static final String KEY_PARAM = "miui.focus.param";
    static final String KEY_PICS = "miui.focus.pics";

    /** 图片 key：{@code param_v2} 里所有 {@code picInfo.pic} 都引用它。 */
    static final String PIC_KEY = "miui.focus.pic_xiaoi";



    /** 焦点通知权限查询接口（官方「查询接口」第 3 节）。 */
    private static final String FOCUS_PROVIDER = "content://miui.statusbar.notification.public";

    private IslandNotifier() {}

    // ------------------------------------------------------------- 能力探测

    /** 只看能力，不投递。字段口径全部对齐官方「查询接口」一节。 */
    static Map<String, Object> probe() {
        Map<String, Object> m = Json.obj();
        m.put("op", ToolCatalog.OP_PROBE);

        android.content.Context ctx = context();
        m.put("hostReady", ctx != null);
        if (ctx == null) {
            m.put("note", "宿主 Context 还没就绪（小爱刚启动时会出现）；等它能拿到 Application 再试");
            return m;
        }
        m.put("app", ctx.getPackageName());

        boolean deviceOn = "1".equals(setting(ctx, "support_dynamic_island"));
        boolean featureOn = systemPropBool("persist.sys.feature.island");
        int focusProtocol = intSetting(ctx, "notification_focus_protocol");
        m.put("deviceIslandEnabled", deviceOn);
        m.put("deviceFeatureIsland", featureOn);
        m.put("focusProtocol", focusProtocol);
        m.put("focusProtocolMeaning", protocolMeaning(focusProtocol));

        android.app.NotificationManager nm = manager(ctx);
        boolean notifyOn = nm != null && nm.areNotificationsEnabled();
        m.put("notificationsEnabled", notifyOn);
        m.put("channel", CHANNEL_ISLAND);
        m.put("channelExists", channelImportance(nm, CHANNEL_ISLAND) >= 0);
        m.put("channelImportance", channelImportance(nm, CHANNEL_ISLAND));
        m.put("channels", channelIds(nm));

        String perm = canShowFocus(ctx);
        m.put("focusPermission", perm);

        java.util.List<Object> extras = Json.arr();
        extras.add(KEY_PARAM);
        extras.add(KEY_PICS);
        m.put("extras", extras);

        // 内核那份「知识」：官方说明 + 预填样例 + 文档地址。
        // MCP 客户端拿 spec 就知道怎么自己写 rawParam；界面拿 sampleParam 直接预填。
        String spec = XiaoiCore.safeIslandSpec();
        m.put("coreReady", spec.length() > 0);
        m.put("docUrl", XiaoiCore.safeIslandDocUrl());
        m.put("spec", spec);
        m.put("sampleParam", XiaoiCore.safeIslandSample());
        m.put("note", note(deviceOn, notifyOn, focusProtocol, perm));
        return m;
    }

    private static String protocolMeaning(int protocol) {
        switch (protocol) {
            case 1: return "OS1 焦点通知（无岛）";
            case 2: return "OS2 焦点通知（无岛）";
            case 3: return "OS3 超级岛";
            default: return "未知";
        }
    }

    private static String note(boolean deviceOn, boolean notifyOn, int protocol, String perm) {
        if (!deviceOn) {
            return "系统里 support_dynamic_island=0：这台设备没开超级岛，投递了也不会显示";
        }
        if (protocol > 0 && protocol < 3) {
            return "焦点通知协议是 " + protocol + "（OS" + protocol + "）：这一代还没有超级岛，最多显示焦点通知";
        }
        if (!notifyOn) {
            return "小爱的通知被系统关掉了：先打开小爱的通知，岛才有地方显示";
        }
        if ("denied".equals(perm)) {
            return "焦点通知权限没开：系统会退化成普通通知，不上岛（设置 → 通知管理 → 小爱 → 焦点通知）";
        }
        if ("unknown".equals(perm)) {
            return "查不到焦点通知权限（provider 不可用）；只能投递后直接看屏幕";
        }
        return "系统支持超级岛、焦点通知权限已开；投递按官方 param_v2 结构构建";
    }

    // ------------------------------------------------------------- 投递 / 收起

    /**
     * 投递一条岛通知。
     *
     * @param id       幂等键：同 id 重复调用更新同一条，不会叠一堆
     * @param title    大岛大字 / 通知标题
     * @param text     正文
     * @param rawParam 非空则原样当 {@code miui.focus.param} 用（换模板时用）
     * @param style    {@code plain} 不带任何 {@code miui.focus.*}；其余按 focus 处理
     */
    static Map<String, Object> show(String id, String title, String text, String rawParam,
                                   String style) {
        Map<String, Object> m = Json.obj();
        m.put("op", ToolCatalog.OP_SHOW);

        String key = id == null || id.trim().length() == 0 ? "default" : id.trim();
        String t = clamp(title, Contract.NOTIFY_ISLAND_TITLE_MAX);
        String body = clamp(text, Contract.NOTIFY_ISLAND_MAX);
        boolean given = rawParam != null && rawParam.trim().length() > 0;
        // 结构来自内核，Java 侧不留第二份
        String param = given ? rawParam.trim() : XiaoiCore.safeIslandParam(t, body);
        // plain：只靠渠道（小爱自己的通知工具就是这样发岛的）；
        // focus：额外带 miui.focus.param，让系统按岛 / 焦点通知处理
        boolean plain = ToolCatalog.STYLE_PLAIN.equalsIgnoreCase(
                style == null ? "" : style.trim());

        if (!plain && param.length() == 0) {
            m.put("ok", false);
            m.put("delivered", false);
            m.put("error", "内核不可用（" + XiaoiCore.loadError()
                    + "）：超级岛参数由内核构造，没有它就不投递");
            return m;
        }

        android.content.Context ctx = context();
        if (ctx == null) {
            m.put("ok", false);
            m.put("delivered", false);
            m.put("error", "宿主 Context 还没就绪，投递不了");
            return m;
        }
        android.app.NotificationManager nm = manager(ctx);
        if (nm == null) {
            m.put("ok", false);
            m.put("delivered", false);
            m.put("error", "拿不到 NotificationManager");
            return m;
        }

        int importance = channelImportance(nm, CHANNEL_ISLAND);
        String channel = importance >= 0 ? CHANNEL_ISLAND : "xiaoi_module_island";
        String perm = canShowFocus(ctx);

        try {
            android.app.Notification.Builder b = new android.app.Notification.Builder(ctx, channel);
            b.setSmallIcon(smallIcon());
            b.setContentTitle(t.length() == 0 ? "小爱plus" : t);
            b.setContentText(body);
            b.setAutoCancel(false);
            b.setOngoing(false);
            b.setShowWhen(true);
            b.setWhen(System.currentTimeMillis());

            if (!plain) {
                // 自己建 Bundle 再 addExtras：不依赖 Builder.getExtras() 的可见性
                android.os.Bundle extras = new android.os.Bundle();
                extras.putString(KEY_PARAM, param);
                // param_v2 里 picInfo.pic = PIC_KEY，必须真的有这张图，否则图标位空着
                extras.putBundle(KEY_PICS, pics());
                b.addExtras(extras);
            }

            nm.notify(TAG, notifyIdOf(key), b.build());

            m.put("ok", true);
            m.put("delivered", true);
            m.put("visible", "unknown");
            m.put("id", key);
            m.put("notifyId", notifyIdOf(key));
            m.put("channel", channel);
            m.put("channelExists", importance >= 0);
            m.put("focusPermission", perm);
            m.put("style", plain ? ToolCatalog.STYLE_PLAIN : ToolCatalog.STYLE_FOCUS);
            m.put("paramSource", plain ? "channel-only" : (given ? "raw" : "official"));
            m.put("param", plain ? "" : param);
            m.put("title", t);
            m.put("text", body);
            m.put("note", importance >= 0
                    ? (plain
                            ? "已投递到小爱的「小米超级岛」渠道，不带 miui.focus.param（普通通知形态）"
                            : "已按官方 param_v2 结构投递到小爱的「小米超级岛」渠道；"
                                    + "屏幕上看不见就先用 probe 看焦点通知权限，再用 rawParam 换模板")
                    : "小爱没有 super_island 渠道，退回本模块自建渠道：这种渠道系统不会渲染成岛，"
                            + "只用于确认通路");
        } catch (Throwable e) {
            m.put("ok", false);
            m.put("delivered", false);
            m.put("error", e.getClass().getSimpleName() + ": " + String.valueOf(e.getMessage()));
        }
        return m;
    }

    /** 收起。没投递过也返回成功——幂等。 */
    static Map<String, Object> clear(String id) {
        Map<String, Object> m = Json.obj();
        m.put("op", ToolCatalog.OP_CLEAR);
        String key = id == null || id.trim().length() == 0 ? "default" : id.trim();
        android.content.Context ctx = context();
        if (ctx == null) {
            m.put("ok", false);
            m.put("error", "宿主 Context 还没就绪");
            return m;
        }
        android.app.NotificationManager nm = manager(ctx);
        if (nm == null) {
            m.put("ok", false);
            m.put("error", "拿不到 NotificationManager");
            return m;
        }
        nm.cancel(TAG, notifyIdOf(key));
        m.put("ok", true);
        m.put("id", key);
        m.put("cancelled", true);
        return m;
    }

    // ------------------------------------------------------------- 内部

    /**
     * 幂等键 → 通知 id。
     *
     * <p>同一个 {@code id} 永远落在同一个通知 id 上，所以「重复触发」是更新而不是叠加；
     * {@code hashCode} 可能撞，但撞了也只是两条描述共用一个槽位，不会出错。</p>
     */
    private static int notifyIdOf(String key) {
        return 0x7A000000 | (key.hashCode() & 0x00FFFFFF);
    }

    /** {@code miui.focus.pics}：{@code param_v2} 里 {@code picInfo.pic} 引用的那张图。 */
    private static android.os.Bundle pics() {
        android.os.Bundle b = new android.os.Bundle();
        b.putParcelable(PIC_KEY, android.graphics.drawable.Icon.createWithBitmap(iconBitmap()));
        return b;
    }

    /**
     * 通知小图标与 {@code miui.focus.pics} 里的岛图标：**宿主的应用图标**。
     *
     * <p>本模块跑在小爱进程里，{@code context()} 拿到的 Application 就是小爱，所以
     * {@code getApplicationInfo().loadIcon(...)} 取到的正是小爱自己的图标——岛上
     * 左侧应该显示它（白牌圆点只作为取不到图标时的兜底）。</p>
     *
     * <p>为什么转成位图再用：{@code setSmallIcon(int)} 的资源 id 会按**发通知的包**
     * （小爱）解析；位图不涉及资源查找，也不受 adaptive icon 资源定位影响。取图标
     * 异常（个别 ROM 的图标加载问题）时退回自绘蓝圆，保证通知仍然发得出去。</p>
     */
    private static android.graphics.drawable.Icon smallIcon() {
        return android.graphics.drawable.Icon.createWithBitmap(iconBitmap());
    }

    private static android.graphics.Bitmap iconBitmap() {
        android.content.Context ctx = context();
        if (ctx != null) {
            try {
                android.graphics.drawable.Drawable icon =
                        ctx.getApplicationInfo().loadIcon(ctx.getPackageManager());
                if (icon != null) {
                    android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(
                            96, 96, android.graphics.Bitmap.Config.ARGB_8888);
                    android.graphics.Canvas canvas = new android.graphics.Canvas(bmp);
                    icon.setBounds(0, 0, 96, 96);
                    icon.draw(canvas);
                    return bmp;
                }
            } catch (Throwable ignored) {
                // 取不到宿主图标：走下面的兜底圆标
            }
        }
        android.graphics.Bitmap bmp = android.graphics.Bitmap.createBitmap(
                96, 96, android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas canvas = new android.graphics.Canvas(bmp);
        android.graphics.Paint paint = new android.graphics.Paint(
                android.graphics.Paint.ANTI_ALIAS_FLAG);
        paint.setColor(0xFF3482FF);
        canvas.drawCircle(48f, 48f, 46f, paint);
        paint.setColor(0xFFFFFFFF);
        canvas.drawCircle(48f, 48f, 26f, paint);
        return bmp;
    }

    /** 按字符上限截断并留省略号；上限来自 {@link Contract}。 */
    private static String clamp(String s, int max) {
        if (s == null) return "";
        String v = s.trim();
        if (v.length() <= max) return v;
        return v.substring(0, Math.max(1, max - 1)) + "…";
    }

    /** 拿宿主的 Application：本模块没有自己的 Context，只能用被注入进程的。 */
    private static android.content.Context context() {
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object app = at.getMethod("currentApplication").invoke(null);
            return app instanceof android.content.Context ? (android.content.Context) app : null;
        } catch (Throwable t) {
            return null;
        }
    }

    private static android.app.NotificationManager manager(android.content.Context ctx) {
        try {
            Object o = ctx.getSystemService(android.content.Context.NOTIFICATION_SERVICE);
            return o instanceof android.app.NotificationManager
                    ? (android.app.NotificationManager) o : null;
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 官方 {@code hasFocusPermission}：{@code content://miui.statusbar.notification.public}
     * 的 {@code canShowFocus} 调用。
     *
     * <p>官方注明这是**耗时操作**，且 OS1 之前一律 false。这里返回三态字符串：
     * {@code granted} / {@code denied} / {@code unknown}（provider 不可用、被拒、异常）。
     * 分不清「系统说不行」和「问不到」是两回事——后者不该被当成没权限。</p>
     */
    private static String canShowFocus(android.content.Context ctx) {
        try {
            android.net.Uri uri = android.net.Uri.parse(FOCUS_PROVIDER);
            android.os.Bundle extras = new android.os.Bundle();
            extras.putString("package", ctx.getPackageName());
            android.os.Bundle out = ctx.getContentResolver()
                    .call(uri, "canShowFocus", null, extras);
            if (out == null) return "unknown";
            out.setClassLoader(IslandNotifier.class.getClassLoader());
            if (!out.containsKey("canShowFocus")) return "unknown";
            return out.getBoolean("canShowFocus", false) ? "granted" : "denied";
        } catch (Throwable t) {
            return "unknown";
        }
    }

    /** 渠道重要度；渠道不存在返回 -1。 */
    private static int channelImportance(android.app.NotificationManager nm, String id) {
        if (nm == null) return -1;
        try {
            android.app.NotificationChannel ch = nm.getNotificationChannel(id);
            return ch == null ? -1 : ch.getImportance();
        } catch (Throwable t) {
            return -1;
        }
    }

    private static java.util.List<Object> channelIds(android.app.NotificationManager nm) {
        java.util.List<Object> out = Json.arr();
        if (nm == null) return out;
        try {
            java.util.List<android.app.NotificationChannel> list = nm.getNotificationChannels();
            for (android.app.NotificationChannel ch : list) out.add(ch.getId());
        } catch (Throwable t) {
            // 拿不到渠道列表不影响投递，静默降级
        }
        return out;
    }

    private static String setting(android.content.Context ctx, String key) {
        try {
            return android.provider.Settings.Global.getString(ctx.getContentResolver(), key);
        } catch (Throwable t) {
            return "";
        }
    }

    private static int intSetting(android.content.Context ctx, String key) {
        try {
            return android.provider.Settings.System.getInt(ctx.getContentResolver(), key, 0);
        } catch (Throwable t) {
            return 0;
        }
    }

    /** 官方 {@code isSupportIsland} 用的就是 {@code SystemProperties.getBoolean}。 */
    private static boolean systemPropBool(String key) {
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            Object v = sp.getMethod("getBoolean", String.class, boolean.class)
                    .invoke(null, key, false);
            return v instanceof Boolean && (Boolean) v;
        } catch (Throwable t) {
            return false;
        }
    }
}
