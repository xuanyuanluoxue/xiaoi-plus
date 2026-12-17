/* SPDX-License-Identifier: GPL-3.0 */
package plus.xiaoi.module.hook.bridge;

import java.util.Map;

import plus.xiaoi.sdk.server.Host;

/**
 * 小爱这套服务端的「宿主信息」（{@link Host} 的实现）。
 *
 * <p>协议层需要的服务端级信息都在这里：名字、版本、探活状态、说明文案、
 * {@code /logs} 与 {@code /stats} 的数据。数据本身仍由 {@link XiaoiTools} 提供，
 * 本类只做转接——协议层因此完全不需要认识小爱。</p>
 */
public final class XiaoiHost implements Host {

    static final String SERVER_NAME = "xiaoi-plus";

    static final String INSTRUCTIONS_READONLY =
            "这是本机小米超级小爱（XiaoAI）的模块诊断接口，只读档。"
            + "xiaoai_status 看模块是否生效与配置可否写入；xiaoai_config 看当前配置（密钥已脱敏）；"
            + "xiaoai_logs 看运行日志（支持落盘查询/过滤/翻页）；xiaoai_usage 看 token 用量与聚合趋势；"
            + "xiaoai_stats 看本 MCP 服务调用次数；xiaoai_prompt 看系统提示词与注入命中情况。"
            + "本档位不含任何写操作。";

    static final String INSTRUCTIONS_FULL =
            "这是本机小米超级小爱（XiaoAI）的模块接口，完整档（含写操作）。"
            + "只读工具：xiaoai_status / xiaoai_config / xiaoai_logs / xiaoai_usage / xiaoai_stats / xiaoai_prompt。"
            + "记录管理：xiaoai_records 查看记录状态、清空日志/用量、调整保留策略与落盘开关（写操作两步确认）。"
            + "记忆工具：xiaoai_memory 按小节读写 MEMORY.md 与 outline.md。"
            + "配置工具：xiaoai_switch_model 写模型/端点/密钥/开关/标识/视觉/提示词，写完立即生效。"
            + "所有写操作都必须先拿确认令牌（两步调用）。"
            + "MCP 开关与令牌存在 App 侧，本接口不接受（通道不能改自己的开关）。";

    private final XiaoiTools tools;
    private final String version;

    public XiaoiHost(XiaoiTools tools, String version) {
        if (tools == null) throw new IllegalArgumentException("tools 不能为空");
        this.tools = tools;
        this.version = version == null ? "" : version;
    }

    @Override
    public String serverName() {
        return SERVER_NAME;
    }

    @Override
    public String serverVersion() {
        return version;
    }

    @Override
    public boolean hooksActive() {
        return tools.hooksActive();
    }

    @Override
    public boolean writable() {
        return tools.prefsWritable();
    }

    @Override
    public String instructions(boolean full) {
        return full ? INSTRUCTIONS_FULL : INSTRUCTIONS_READONLY;
    }

    /** 小爱侧的 agent 通道还没接，固定报 down（客户端据此提示「能力未上线」）。 */
    @Override
    public String extraHealth() {
        return "agent=down";
    }

    @Override
    public Map<String, Object> logs(int limit, long since) {
        return tools.logs(limit, since);
    }

    @Override
    public Map<String, Object> stats(int days) {
        return tools.stats(days);
    }
}
