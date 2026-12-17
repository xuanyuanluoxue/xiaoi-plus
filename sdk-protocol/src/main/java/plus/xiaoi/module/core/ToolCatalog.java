/* SPDX-License-Identifier: Apache-2.0 */
package plus.xiaoi.module.core;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * 工具与参数的稳定名字（纯 JVM，无 android 依赖）。
 *
 * <p>工具名、参数名、档位、记忆操作这些「文档、App、服务端、第三方客户端都会引用」的
 * 字符串只在这里定义一次。散落在调用方手写的字符串是上一版最大的问题：改一个参数名
 * 要翻五处，漏一处就是运行时失败。</p>
 *
 * <p>稳定性承诺：这些值属于对外契约，<b>只增不改</b>。真要改名，旧名保留为别名。</p>
 */
public final class ToolCatalog {

    private ToolCatalog() {}

    // ------------------------------------------------------------- 档位

    /** 只读档：默认档位，小爱自动注册到自身 MCP 时用它（语音助手不该能改自己的配置）。 */
    public static final String PROFILE_READONLY = "readonly";

    /** 完整档：额外暴露写类工具（记忆写、热切换模型）。 */
    public static final String PROFILE_FULL = "full";

    // ------------------------------------------------------------- 工具名

    public static final String STATUS = "xiaoai_status";
    public static final String CONFIG = "xiaoai_config";
    public static final String LOGS = "xiaoai_logs";
    public static final String STATS = "xiaoai_stats";
    public static final String PROMPT = "xiaoai_prompt";
    /** token 消耗计数（本地 / 上游账本 / 官方差值）。只读档也有。 */
    public static final String USAGE = "xiaoai_usage";
    public static final String MEMORY = "xiaoai_memory";
    /** 模型连通性测试：发一次最小 chat 请求。不写配置，但会消耗一次极小额度。 */
    public static final String TEST_MODEL = "xiaoai_test_model";
    public static final String SWITCH_MODEL = "xiaoai_switch_model";
    /**
     * 超级岛：探活 / 显示 / 收起。
     *
     * <p>不是设备控制类工具（不关机、不改设置），只是一条本地通知：跑在小爱进程里，
     * 用小爱自己的 {@code super_island} 通知渠道投递。可见性由系统决定，工具如实回报
     * 「投递了什么、系统认没认」，不假装成功。</p>
     */
    public static final String ISLAND = "xiaoai_island";
    /** 记录管理（完整档写）：保留策略、落盘开关、清空日志/用量。 */
    public static final String RECORDS = "xiaoai_records";

    // ------------------------------------------------------------- 记忆操作

    public static final String OP_GET = "get";
    public static final String OP_APPEND = "append";
    public static final String OP_REPLACE = "replace";

    // ------------------------------------------------------------- 超级岛操作

    /** 只看能力，不投递。 */
    public static final String OP_PROBE = "probe";
    /** 投递（同 id 重复调用即更新同一条岛，不是叠一堆）。 */
    public static final String OP_SHOW = "show";
    /** 收起。 */
    public static final String OP_CLEAR = "clear";

    // ------------------------------------------------------------- 记录操作

    public static final String OP_STATUS = "status";
    public static final String OP_CLEAR_LOGS = "clearLogs";
    public static final String OP_CLEAR_USAGE = "clearUsage";
    public static final String OP_SET_RETENTION = "setRetention";
    public static final String OP_SET_ENABLED = "setEnabled";

    // ------------------------------------------------------------- 参数名

    public static final String ARG_OP = "op";
    public static final String ARG_SECTION = "section";
    public static final String ARG_TEXT = "text";
    public static final String ARG_FILE = "file";
    public static final String ARG_LIMIT = "limit";
    public static final String ARG_SINCE = "since";
    public static final String ARG_DAYS = "days";
    public static final String ARG_MODEL = "model";
    /** 两步确认的令牌参数名。 */
    public static final String ARG_CONFIRM = "confirmToken";
    /** 超级岛的幂等键：同 id 重复投递 = 更新同一条。 */
    public static final String ARG_ID = "id";
    /** 超级岛右侧大字。 */
    public static final String ARG_TITLE = "title";
    /** 超级岛 JSON 原文；给了就原样投递，用来在不重编的前提下校准结构。 */
    public static final String ARG_RAW = "rawParam";
    /** 投递形态：plain=普通通知（只靠渠道），focus=带 miui.focus.param。 */
    public static final String ARG_STYLE = "style";

    // ------------------------------------------------------------- 记录参数

    public static final String ARG_SCOPE = "scope";
    public static final String ARG_LEVEL = "level";
    public static final String ARG_Q = "q";
    public static final String ARG_BEFORE = "before";
    public static final String ARG_CURSOR = "cursor";
    public static final String ARG_RANGE = "range";
    public static final String ARG_FROM = "from";
    public static final String ARG_TO = "to";
    public static final String ARG_GROUP_BY = "groupBy";
    public static final String ARG_BUCKET = "bucket";
    public static final String ARG_SEG = "seg";
    public static final String ARG_LOGS_DAYS = "logsDays";
    public static final String ARG_LOGS_MAX_BYTES = "logsMaxBytes";
    public static final String ARG_USAGE_DAYS = "usageDays";
    public static final String ARG_USAGE_MAX_ROWS = "usageMaxRows";
    public static final String ARG_DAILY_DAYS = "dailyDays";
    public static final String ARG_UPSTREAM_DAYS = "upstreamDays";
    public static final String ARG_UPSTREAM_ROWS = "upstreamRows";
    public static final String ARG_STATS_DAYS_KEEP = "statsDays";
    public static final String ARG_LOGS_ENABLED = "logs";
    public static final String ARG_USAGE_ENABLED = "usage";
    public static final String ARG_UPSTREAM_ENABLED = "upstream";
    public static final String ARG_STATS_ENABLED = "stats";

    // ------------------------------------------------------------- 记录枚举

    public static final String SCOPE_LIVE = "live";
    public static final String SCOPE_SAVED = "saved";
    public static final String SCOPE_ALL = "all";
    public static final String RANGE_SESSION = "session";
    public static final String RANGE_TODAY = "today";
    public static final String RANGE_7D = "7d";
    public static final String RANGE_30D = "30d";
    public static final String RANGE_ALL = "all";
    public static final String SEG_CURRENT = "current";
    public static final String SEG_ALL = "all";

    // ------------------------------------------------------------- 超级岛投递形态

    /**
     * 普通通知，只靠 {@code super_island} 渠道让系统渲染成岛（小爱自己的通知工具就是这样）。
     */
    public static final String STYLE_PLAIN = "plain";
    /** 带 {@code miui.focus.param} 的焦点通知。 */
    public static final String STYLE_FOCUS = "focus";

    // ------------------------------------------------------------- 记忆文件

    /** 记忆正文文件（按 {@code ##} 小节）。 */
    public static final String FILE_MEMORY = "MEMORY";
    /** 记忆摘要/大纲文件。 */
    public static final String FILE_OUTLINE = "outline";

    // ------------------------------------------------------------- 分档清单

    /** 只读档暴露的工具。 */
    public static final List<String> READONLY = Collections.unmodifiableList(Arrays.asList(
            STATUS, CONFIG, LOGS, STATS, PROMPT, USAGE));

    /** 完整档在只读档之外额外暴露的工具（写类 + 有副作用但只在本机的）。 */
    public static final List<String> WRITE_EXTRA = Collections.unmodifiableList(Arrays.asList(
            MEMORY, TEST_MODEL, SWITCH_MODEL, RECORDS, ISLAND));

    /**
     * 给工具名加命名空间前缀。
     *
     * <p>小爱把本模块注册到自身 MCP 时会在名字前加「服务名__」，第三方若把本模块的
     * bridge 再包一层，也会遇到同样的前缀问题。前缀由调用方给全（含分隔符），
     * SDK 不猜分隔符。</p>
     */
    public static String withPrefix(String prefix, String tool) {
        if (prefix == null || prefix.length() == 0) return tool;
        if (tool == null || tool.length() == 0) return prefix;
        return prefix + tool;
    }

    /** MCP 端点路径；档位为空时用服务端默认（只读）。 */
    public static String mcpPath(String profile) {
        String p = profile == null ? "" : profile.trim();
        return p.length() == 0 ? "/mcp" : "/mcp?profile=" + p;
    }
}
