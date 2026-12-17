//! 小爱 SDK 核心逻辑（纯 Rust，无 I/O、无 Android 依赖）。
//!
//! 这个 crate 承载「必须与宿主无关」的部分：
//!
//! - [`version`]：版本映射表——哪个小爱版本对应哪些混淆类名
//! - [`policy`]：改写决策——什么时候该覆盖、什么时候该放手
//! - [`prompt`]：系统提示词合并——幂等追加/替换
//!
//! 三者都是纯函数/纯数据，可以在任何平台（Windows / Linux / Android）
//! 上编译和测试，也不需要 Android SDK 或 NDK。
//!
//! # 为什么这部分值得用 Rust
//!
//! 它们是本项目的「知识资产」：版本映射表和改写规则是踩坑踩出来的，
//! 而且会随小爱升级不断追加。用一个能 `cargo test` 秒级验证的语言承载，
//! 比每次都要装 APK 上真机试要可靠得多。
//!
//! # 与 Android 的关系
//!
//! Android 侧的 hook 入口必须是 Java（libxposed 要求 `XposedModule` 子类），
//! 所以这里不直接做 hook，而是提供**被 JNI 调用的决策层**：
//! Java 拿到类名和布尔判断，自己完成 `Class.forName` 与 `hook().intercept()`。

pub mod island;
pub mod policy;
pub mod prompt;
pub mod records;
pub mod version;

pub use island::{
    param as island_param, sample as island_sample, spec as island_spec, BUSINESS as ISLAND_BUSINESS,
    DOC_URL as ISLAND_DOC_URL, PIC_KEY as ISLAND_PIC_KEY,
};
pub use policy::{is_active, override_value, provider_id, supports_vision};
pub use prompt::{
    is_replace, merge as prompt_merge, render as prompt_render, Vars as PromptVars, MODE_APPEND,
    MODE_REPLACE,
};
pub use records::{
    export_markdown, export_markdown as export_records, log_filter, log_line, redact, retention_plan,
    stat_line,
    upstream_line, usage_aggregate, usage_archive, usage_detail, usage_line, LOG_MSG_MAX_CHARS,
    SCHEMA as RECORDS_SCHEMA,
};
pub use version::{
    is_supported, known, major_minor, match_exact, match_major_minor, newest, supported_list,
    Profile, Slot,
};

/// 本 crate 的语义版本，供 JNI 侧核对二进制是否与 Java 期望一致。
pub const VERSION: &str = env!("CARGO_PKG_VERSION");

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn version_is_not_empty() {
        assert!(!VERSION.is_empty());
    }

    #[test]
    fn public_api_is_reachable() {
        // 编译期验证 re-export 正确
        assert!(is_supported("8.2.81.10409"));
        assert!(is_active(true, Some("https://x"), Some("m")));
        assert_eq!(known().len(), 4);
        assert!(Slot::from_index(0).is_some());
        assert_eq!(major_minor("8.2.81.10409"), "8.2.81");
    }
}
