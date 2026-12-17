/* SPDX-License-Identifier: Apache-2.0 */
package plus.xiaoi.module.core;

/**
 * 协议契约常量（纯 JVM，无 Android 依赖）。
 *
 * <p>限流 / 上限 / TTL / 端口这些「文档与代码都会引用」的数字只在这里定义一次，
 * 服务端、客户端、测试、文档表格都引用同一份，避免文档与实现漂移。</p>
 *
 * <p>分两类：</p>
 * <ul>
 *   <li><b>传输层</b>：HTTP 线协议与端口，任何 MCP 端点都适用</li>
 *   <li><b>工具参数</b>：具体工具的上限，宿主可裁剪但要与工具 schema 一致</li>
 * </ul>
 *
 * <p>改这里的值等于改对外契约：需要同时更新 {@code docs/} 与测试断言。</p>
 */
public final class Contract {

    private Contract() {}

    // ------------------------------------------------------------- HTTP 线协议

    /** 单次请求体上限（字节）。超过返回 413，不解析、不猜测。 */
    public static final int MAX_BODY_BYTES = 64 * 1024;

    /** 单行（请求行/header）上限。 */
    public static final int MAX_HEADER_LINE = 8192;

    /** header 行数上限。 */
    public static final int MAX_HEADER_LINES = 128;

    // ------------------------------------------------------------- 端口

    /** 本模块自己的包名。用于进程级归属协商（{@code Owner.claim}）与日志。 */
    public static final String MODULE_PACKAGE = "plus.xiaoi.module";

    /** MCP 的首选端口；被占用时顺延。 */
    public static final int BRIDGE_PORT = 8771;


    // ------------------------------------------------------------- MCP 协议

    /** MCP Streamable HTTP 的最小协议版本。 */
    public static final String MCP_PROTOCOL = "2025-03-26";

    // ------------------------------------------------------------- 工具参数上限
    //
    // 以下为宿主工具的取值上限。客户端可用它们在本地预校验，
    // 避免把明显超限的参数发到手机再被拒。
    //
    // ⚠️ 分组说明：本段里**只有 MEMORY_* / PROMPT_TEXT_MAX / MODEL_MAX / LOGS_* / STATS_*
    // 与 NOTIFY_ISLAND_* 有对应实现**（见 ToolCatalog；NOTIFY_ISLAND_* 由
    // {@code xiaoai_island} 使用）。SUBMIT/ASK/NOTIFY_TEXT/TODO 属于重写前的完整计划，
    // 目前没有任何工具实现它们——保留这些常量是为了将来新增工具时不必改签名，
    // 但**不要据此假设工具存在**。

    /** 提交给小爱的一句话上限（字符）。 */
    public static final int SUBMIT_TEXT_MAX = 4000;
    /** 代问小爱的文本上限（字符）。 */
    public static final int ASK_TEXT_MAX = 8000;
    /** 代问上下文的 UTF-8 字节上限。 */
    public static final int ASK_CONTEXT_MAX_BYTES = 8 * 1024;
    /** 通知正文上限（字符）。 */
    public static final int NOTIFY_TEXT_MAX = 2000;
    /** 超级岛正文建议上限；超出截断并标记 truncated。 */
    public static final int NOTIFY_ISLAND_MAX = 60;
    /** 超级岛右侧大字建议上限。 */
    public static final int NOTIFY_ISLAND_TITLE_MAX = 22;
    /** 待办标题上限。 */
    public static final int TODO_TITLE_MAX = 200;
    /** 待办正文上限。 */
    public static final int TODO_CONTENT_MAX = 8192;
    /** 模型名上限。 */
    public static final int MODEL_MAX = 200;

    // ------------------------------------------------------------- 提示词与记忆

    /** 系统提示词正文上限（字符）。超长在注入时截断。 */
    public static final int PROMPT_TEXT_MAX = 8192;
    /** 记忆注入默认取多少行 outline。 */
    public static final int MEMORY_INJECT_LINES_DEFAULT = 20;
    /** 记忆注入行数上限。 */
    public static final int MEMORY_INJECT_LINES_MAX = 100;
    /** 单次追加/替换的正文上限（UTF-8 字节）。 */
    public static final int MEMORY_APPEND_MAX_BYTES = 4 * 1024;
    /** 记忆文件总量上限（UTF-8 字节）；超过一律拒绝写入。 */
    public static final int MEMORY_FILE_MAX_BYTES = 512 * 1024;
    /** 小节标题长度上限（字符）。 */
    public static final int MEMORY_SECTION_MAX = 64;
    /** 读记忆每个小节默认返回多少条。 */
    public static final int MEMORY_GET_LIMIT_DEFAULT = 50;
    /** 读记忆每个小节的返回上限。 */
    public static final int MEMORY_GET_LIMIT_MAX = 200;
    /** 官方记忆写入的自然语言入参上限（字符）。 */
    public static final int OFFICIAL_MEMORY_QUERY_MAX = 500;
    /** 实时记忆查询默认条数。 */
    public static final int MEMORY_LIVE_LIMIT_DEFAULT = 20;
    /** 实时记忆查询条数上限。 */
    public static final int MEMORY_LIVE_LIMIT_MAX = 200;
    /** 实时记忆单条值的截断长度（字符）。 */
    public static final int MEMORY_LIVE_VALUE_CHARS = 300;
    /** 记忆同步每张表返回的待同步行数上限。 */
    public static final int MEMORY_SYNC_LIMIT_MAX = 100;

    // ------------------------------------------------------------- 查询上限

    /** 日志默认返回条数。 */
    public static final int LOGS_LIMIT_DEFAULT = 80;
    /** 日志返回条数上限。 */
    public static final int LOGS_LIMIT_MAX = 300;
    /** 进程内日志环形缓冲容量。 */
    public static final int LOGS_CAPACITY = 300;
    /** 历史日志默认查询天数。 */
    public static final int LOGS_SAVED_DAYS_DEFAULT = 7;
    /** 历史日志查询天数上限。 */
    public static final int LOGS_SAVED_DAYS_MAX = 90;
    /** 单条日志消息落盘前的字符上限。 */
    public static final int LOG_MSG_MAX_CHARS = 1024;
    /** 记录 schema 版本。 */
    public static final int RECORD_SCHEMA = 1;
    /** 日志保留天数默认值。 */
    public static final int RECORDS_LOGS_DAYS_DEFAULT = 7;
    /** 日志总字节上限默认值（2 MB）。 */
    public static final long RECORDS_LOGS_MAX_BYTES_DEFAULT = 2L * 1024L * 1024L;
    /** 用量明细保留天数默认值。 */
    public static final int RECORDS_USAGE_DAYS_DEFAULT = 90;
    /** 用量明细保留天数上限。 */
    public static final int RECORDS_USAGE_DAYS_MAX = 366;
    /** 用量明细总行数上限默认值。 */
    public static final int RECORDS_USAGE_ROWS_MAX_DEFAULT = 20000;
    /** 日汇总归档保留天数默认值。 */
    public static final int RECORDS_DAILY_DAYS_DEFAULT = 366;
    /** 上游账本快照保留天数默认值。 */
    public static final int RECORDS_UPSTREAM_DAYS_DEFAULT = 90;
    /** 上游账本快照行数上限默认值。 */
    public static final int RECORDS_UPSTREAM_ROWS_MAX_DEFAULT = 2000;
    /** MCP 调用统计保留天数默认值。 */
    public static final int RECORDS_STATS_DAYS_DEFAULT = 120;
    /** 用量统计默认天数。 */
    public static final int STATS_DAYS_DEFAULT = 7;
    /** 用量统计天数上限。 */
    public static final int STATS_DAYS_MAX = 90;
    /** 审计默认返回条数。 */
    public static final int AUDIT_LIMIT_DEFAULT = 50;
    /** 审计返回条数上限。 */
    public static final int AUDIT_LIMIT_MAX = 200;

    // ------------------------------------------------------------- 确认与超时

    /** 确认令牌有效期；响应里的 expiresInMs 必须等于这个值。 */
    public static final long CONFIRM_TTL_MS = 60_000L;
    /** 幂等键有效期。（预留：当前没有任何写工具使用幂等键） */
    public static final long IDEMPOTENCY_TTL_MS = 24L * 60L * 60L * 1000L;
    /** 代问默认超时。 */
    public static final long ASK_TIMEOUT_DEFAULT_MS = 120_000L;
    /** 代问超时上限。 */
    public static final long ASK_TIMEOUT_MAX_MS = 180_000L;
}
