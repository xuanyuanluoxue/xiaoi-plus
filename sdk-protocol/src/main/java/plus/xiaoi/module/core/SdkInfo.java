/* SPDX-License-Identifier: Apache-2.0 */
package plus.xiaoi.module.core;

/**
 * SDK 自身的版本信息（纯 JVM）。
 *
 * <p>为什么要一个常量而不是让界面写死：版本号是**每次发版都变**的信息，
 * 写在界面上必然忘记更新（上一版关于页就因为写死/或读错字段，在 SDK 升到 0.3.0 后
 * 仍显示 0.2.0）。这里作为唯一来源，界面与导出都读它。</p>
 *
 * <p>一致性由测试保证：{@code ContractTest} 会读 {@code gradle.properties} 里的
 * {@code sdkVersion} 与这里的 {@link #VERSION} 比对，改了一个忘了另一个会直接失败。</p>
 */
public final class SdkInfo {

    private SdkInfo() {}

    /** SDK 版本，必须与 {@code gradle.properties} 的 {@code sdkVersion} 一致。 */
    public static final String VERSION = "0.7.0";

    /** 本 SDK 实现的 MCP 协议版本（与 {@link Contract#MCP_PROTOCOL} 同源）。 */
    public static final String MCP_PROTOCOL = Contract.MCP_PROTOCOL;

    /** 形如 {@code xiaoi-sdk 0.3.0}，给界面/导出直接显示用。 */
    public static String display() {
        return "xiaoi-sdk " + VERSION;
    }
}
