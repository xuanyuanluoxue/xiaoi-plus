//! 小爱版本映射表（纯逻辑，无 I/O、无 unsafe）。
//!
//! 背景：小爱每个版本都会重新混淆，同一个逻辑类在不同版本里名字不同：
//!
//! ```text
//!   8.2.65  → 配置 sm.a、请求 qm.j
//!   8.2.70  → 配置 sm.a、视觉 sm.f、请求 qm.i
//!   8.2.81  → 配置 sm.a（已核对）
//! ```
//!
//! 这些名字以前散落在 hook 代码的 `Class.forName("sm.a")` 里，新增版本要改十几处。
//! 集中成数据之后，**新增一个版本 = 加一条 Profile**。

/// 需要定位的 hook 点。每个槽位对应一个语义角色，不同版本可以映射到不同的混淆名。
///
/// 用 `#[repr(u8)]` 固定取值，因为要通过 JNI 传给 Kotlin/Java 侧做下标访问。
#[repr(u8)]
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Slot {
    /// 模型配置对象：提供 baseUrl / apiKey / model 的 getter
    Config = 0,
    /// 系统提示词提供方
    SystemPrompt = 1,
    /// 视觉能力开关
    Vision = 2,
    /// 请求构建器
    RequestBuilder = 3,
    /// LLM 客户端基类
    LlmClient = 4,
    /// facade 实现（MCP 要用）
    Facade = 5,
    /// Agent 定义（提示词注入点）
    AgentDefinition = 6,
    /// CLI 命令服务（MCP 要用）
    CliService = 7,
}

impl Slot {
    /// 槽位总数。数组长度必须与它一致，否则构造时 panic。
    pub const COUNT: usize = 8;

    /// 从下标还原；越界返回 None。
    pub fn from_index(i: usize) -> Option<Slot> {
        Some(match i {
            0 => Slot::Config,
            1 => Slot::SystemPrompt,
            2 => Slot::Vision,
            3 => Slot::RequestBuilder,
            4 => Slot::LlmClient,
            5 => Slot::Facade,
            6 => Slot::AgentDefinition,
            7 => Slot::CliService,
            _ => return None,
        })
    }
}

/// 模型配置对象上的一个可 hook 目标：类名 + 四个 getter 的方法名。
///
/// 混淆版本里 getter 名字会变（8.2.x 是 getBaseUrl/getApiKey/getModel，
/// 8.4.x 解析后的 n9.a 是 d/c/i），所以方法名和类名一样属于版本表，
/// 不能散落在 Java 侧。声明 `config_targets` 为空时回退到旧约定：
/// `names[Config]` + getBaseUrl/getApiKey/getModel/getModelProviderId。
#[derive(Debug, Clone, Copy)]
pub struct ConfigTarget {
    pub class: &'static str,
    pub base_url: &'static str,
    pub api_key: &'static str,
    pub model: &'static str,
    pub provider_id: &'static str,
}

/// 单个版本的完整映射。不可变。
#[derive(Debug, Clone, Copy)]
pub struct Profile {
    /// 目标 App 的 versionName，精确匹配（含最后一段）
    pub version_name: &'static str,
    /// 该版本已验证过的能力摘要，用于界面展示
    pub verified: &'static str,
    /// 按 `Slot` 下标排列的混淆名
    names: [&'static str; Slot::COUNT],
    /// 系统提示词的注入出口（类名, 方法名）。按顺序尝试，缺失的跳过。
    prompt_exits: &'static [(&'static str, &'static str)],
    /// 模型配置目标；空表示按旧约定使用 names[Config] 与默认 getter 名。
    config_targets: &'static [ConfigTarget],
    /// 视觉开关方法名；旧版是 getSupportsVision，8.4.x 是 d。
    vision_method: &'static str,
}

/// 系统提示词出口：配置对象 getter / AgentDefinition getter / facade 解析值 / 短名实现。
///
/// 旧项目实测这四处都要挂才稳（其中 AgentDefinition 的 `systemPrompt` 还被直接读字段）。
const PROMPT_EXITS: &[(&str, &str)] = &[
    ("sm.a", "getSystemPrompt"),
    ("com.aios.osbot.agent.unified.AgentDefinition", "getSystemPrompt"),
    ("com.aios.osbot.facade.b$a", "getResolvedSystemPrompt"),
    ("rj.d0", "getResolvedSystemPrompt"),
];

/// 8.4.x 提示词出口：解析后的配置对象 n9.a#o() + AgentDefinition getter/字段。
/// （8.4.30.1022 方法表里已没有 b$a / rj.d0 的 getResolvedSystemPrompt。）
const MODERN_PROMPT_EXITS: &[(&str, &str)] = &[
    ("n9.a", "o"),
    ("com.aios.osbot.agent.unified.AgentDefinition", "getSystemPrompt"),
];

/// 8.4.x 模型配置：router 未混淆 ModelConfig（解析前）与解析后的 n9.a 都要挂。
const CONFIG_8_4: &[ConfigTarget] = &[
    ConfigTarget {
        class: "com.aios.osbot.llm.router.ModelConfig",
        base_url: "getBaseUrl",
        api_key: "getApiKey",
        model: "getModelName",
        provider_id: "getModelProviderId",
    },
    ConfigTarget {
        class: "n9.a",
        base_url: "d",
        api_key: "c",
        model: "i",
        provider_id: "j",
    },
];

impl Profile {
    const fn new(
        version_name: &'static str,
        verified: &'static str,
        names: [&'static str; Slot::COUNT],
    ) -> Self {
        Profile {
            version_name,
            verified,
            names,
            prompt_exits: PROMPT_EXITS,
            config_targets: &[],
            vision_method: "getSupportsVision",
        }
    }

    /// 8.4.x 新形态：配置目标、视觉方法名与提示词出口都按版本表声明。
    const fn modern(
        version_name: &'static str,
        verified: &'static str,
        names: [&'static str; Slot::COUNT],
        prompt_exits: &'static [(&'static str, &'static str)],
        config_targets: &'static [ConfigTarget],
        vision_method: &'static str,
    ) -> Self {
        Profile {
            version_name,
            verified,
            names,
            prompt_exits,
            config_targets,
            vision_method,
        }
    }

    /// 系统提示词注入出口列表。
    pub fn prompt_exits(&self) -> &'static [(&'static str, &'static str)] {
        self.prompt_exits
    }

    /// 需要挂的模型配置目标数量（旧版约定下为 1）。
    pub fn config_target_count(&self) -> usize {
        if self.config_targets.is_empty() {
            1
        } else {
            self.config_targets.len()
        }
    }

    /// 第 index 个模型配置目标的类名；越界返回空串。
    pub fn config_target_class(&self, index: usize) -> &'static str {
        if self.config_targets.is_empty() {
            if index == 0 {
                self.name_of(Slot::Config)
            } else {
                ""
            }
        } else {
            self.config_targets.get(index).map(|c| c.class).unwrap_or("")
        }
    }

    /// 第 index 个模型配置目标上某类 getter 的方法名。
    /// kind: 0=baseUrl, 1=apiKey, 2=model, 3=providerId。
    pub fn config_target_method(&self, index: usize, kind: usize) -> &'static str {
        if self.config_targets.is_empty() {
            if index != 0 {
                return "";
            }
            match kind {
                0 => "getBaseUrl",
                1 => "getApiKey",
                2 => "getModel",
                3 => "getModelProviderId",
                _ => "",
            }
        } else {
            match self.config_targets.get(index) {
                Some(c) => match kind {
                    0 => c.base_url,
                    1 => c.api_key,
                    2 => c.model,
                    3 => c.provider_id,
                    _ => "",
                },
                None => "",
            }
        }
    }

    /// 视觉开关的方法名。
    pub fn vision_method(&self) -> &'static str {
        self.vision_method
    }

    /// 取某个槽位在此版本里的混淆名；未知返回空串。
    pub fn name_of(&self, slot: Slot) -> &'static str {
        self.names[slot as usize]
    }

    /// 按名字取（给 JNI 用，避免在 Java 侧维护 Slot 枚举）。
    pub fn name_by_index(&self, index: usize) -> &'static str {
        match Slot::from_index(index) {
            Some(s) => self.name_of(s),
            None => "",
        }
    }
}

/// 已适配版本表。
///
/// **新增版本只改这里**：
/// 1. 反编译目标版本，定位每个 Slot 对应的类/方法
/// 2. 追加一条 Profile
/// 3. 真机验证模型重定向实际生效
const KNOWN: &[Profile] = &[
    Profile::new(
        "8.2.65.4714",
        "模型重定向 / 请求头标识",
        [
            "sm.a",                                      // Config
            "sm.a#getSystemPrompt",                      // SystemPrompt
            "sm.f",                                      // Vision
            "qm.j",                                      // RequestBuilder
            "qm.j",                                      // LlmClient
            "com.aios.osbot.facade.OsbotFacadeImpl",     // Facade
            "com.aios.osbot.agent.unified.AgentDefinition", // AgentDefinition
            "com.aios.osbot.external.CliCommandService", // CliService
        ],
    ),
    Profile::new(
        "8.2.70.8421",
        "模型重定向 / 请求头标识 / 调用统计 / MCP",
        [
            "sm.a",
            "sm.a#getSystemPrompt",
            "sm.f",
            "qm.i",
            "qm.j",
            "com.aios.osbot.facade.OsbotFacadeImpl",
            "com.aios.osbot.agent.unified.AgentDefinition",
            "com.aios.osbot.external.CliCommandService",
        ],
    ),
    // 2026-12-11 实机核对：8.2.81.10409 的 apk 已拆成 32 个 dex。
    // 扫描方法表逐槽位确认：Config=sm.a（含三个 getter 与 getModelProviderId /
    // getSystemPrompt）、Vision=sm.f（getSupportsVision）、RequestBuilder/LlmClient=
    // qm.i/qm.j（buildOpenAIRequest / buildResponsesRequest / streamCompletion）、
    // Facade / AgentDefinition / CliService 类名都在，提示词四个出口也都在。
    Profile::new(
        "8.2.81.10409",
        "模型重定向 / 视觉开关 / 请求头标识 / 系统提示词（全槽位已核对）",
        [
            "sm.a",
            "sm.a#getSystemPrompt",
            "sm.f",
            "qm.i",
            "qm.j",
            "com.aios.osbot.facade.OsbotFacadeImpl",
            "com.aios.osbot.agent.unified.AgentDefinition",
            "com.aios.osbot.external.CliCommandService",
        ],
    ),
    // 2026-12-12 实机核对：8.2.90.11316（32 个 dex，方法表逐槽位扫描）。
    // 与 8.2.81 的混淆名**完全一致**：sm.a 仍带 getBaseUrl/getApiKey/getModel/
    // getModelProviderId/getSystemPrompt，Vision=sm.f，qm.i/qm.j 仍含 buildOpenAIRequest/
    // buildResponsesRequest/streamCompletion，facade / AgentDefinition / CliService 都在，
    // 提示词出口 rj.d0#getResolvedSystemPrompt 与 facade.b$a#getResolvedSystemPrompt 也在。
    Profile::new(
        "8.2.90.11316",
        "模型重定向 / 视觉开关 / 请求头标识 / 系统提示词（混淆名与 8.2.81 相同）",
        [
            "sm.a",
            "sm.a#getSystemPrompt",
            "sm.f",
            "qm.i",
            "qm.j",
            "com.aios.osbot.facade.OsbotFacadeImpl",
            "com.aios.osbot.agent.unified.AgentDefinition",
            "com.aios.osbot.external.CliCommandService",
        ],
    ),
    // 2026-12-26 静态核对：8.4.30.1022（从 xiaoi-plus 逆向的类表）。
    // 8.4.x 配置链拆成两段：router.ModelConfig（未混淆，解析前）与解析后的
    // n9.a（getter 为 d/c/i/j，systemPrompt 为 o()）。视觉 n9.f#d()，
    // 请求构造 l9.g#x / l9.h#B / l9.b#s，客户端 l9.g/l9.h/l9.b/p9.i#a。
    // 提示词出口已没有 getResolvedSystemPrompt，改挂 n9.a#o()。
    Profile::modern(
        "8.4.30.1022",
        "模型重定向 / 视觉开关 / 请求头标识 / 系统提示词（8.4.30.1022 静态核对）",
        [
            "com.aios.osbot.llm.router.ModelConfig",
            "n9.a#o",
            "n9.f",
            "l9.g",
            "l9.g",
            "com.aios.osbot.facade.OsbotFacadeImpl",
            "com.aios.osbot.agent.unified.AgentDefinition",
            "com.aios.osbot.external.CliCommandService",
        ],
        MODERN_PROMPT_EXITS,
        CONFIG_8_4,
        "d",
    ),
];

/// 最新一条已适配版本。未适配的新版本可以拿它当「手动模式」的兜底映射。
pub fn newest() -> Option<&'static Profile> {
    KNOWN.last()
}

/// 所有已适配版本。
pub fn known() -> &'static [Profile] {
    KNOWN
}

/// 精确匹配（含小版本号）。未适配返回 None，调用方必须自行降级。
pub fn match_exact(version_name: &str) -> Option<&'static Profile> {
    let v = version_name.trim();
    if v.is_empty() {
        return None;
    }
    KNOWN.iter().find(|p| p.version_name == v)
}

/// 取版本号前三段：`8.2.70.8421 → 8.2.70`。
pub fn major_minor(version_name: &str) -> String {
    let v = version_name.trim();
    let parts: Vec<&str> = v.split('.').collect();
    if parts.len() < 3 {
        return v.to_string();
    }
    format!("{}.{}.{}", parts[0], parts[1], parts[2])
}

/// 宽松匹配：只比前三段，用于小版本补丁。
///
/// 仍然可能失败；调用方必须把「猜」标出来，不得当作已验证。
pub fn match_major_minor(version_name: &str) -> Option<&'static Profile> {
    let key = major_minor(version_name);
    if key.is_empty() {
        return None;
    }
    KNOWN.iter().find(|p| major_minor(p.version_name) == key)
}

/// 是否已精确适配。
pub fn is_supported(version_name: &str) -> bool {
    match_exact(version_name).is_some()
}

/// 诊断用：所有已适配版本名，逗号分隔。
pub fn supported_list() -> String {
    KNOWN.iter().map(|p| p.version_name).collect::<Vec<_>>().join(",")
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn known_versions_are_supported() {
        assert!(is_supported("8.2.65.4714"));
        assert!(is_supported("8.2.70.8421"));
        assert!(is_supported("8.2.81.10409"));
    }

    #[test]
    fn unknown_versions_are_not_supported() {
        assert!(!is_supported("9.9.9.9999"));
        assert!(!is_supported(""));
        assert!(!is_supported("   "));
    }

    #[test]
    fn config_slot_is_sm_a_across_legacy_versions() {
        for p in known() {
            if p.version_name.starts_with("8.2.") {
                assert_eq!(p.name_of(Slot::Config), "sm.a", "{}", p.version_name);
            }
        }
    }

    #[test]
    fn modern_8430_config_targets_are_declared() {
        let p = match_exact("8.4.30.1022").expect("8.4.30.1022 必须在映射表里");
        assert_eq!(p.config_target_count(), 2);
        assert_eq!(p.config_target_class(0), "com.aios.osbot.llm.router.ModelConfig");
        assert_eq!(p.config_target_method(0, 0), "getBaseUrl");
        assert_eq!(p.config_target_method(0, 2), "getModelName");
        assert_eq!(p.config_target_class(1), "n9.a");
        assert_eq!(p.config_target_method(1, 0), "d");
        assert_eq!(p.config_target_method(1, 1), "c");
        assert_eq!(p.config_target_method(1, 2), "i");
        assert_eq!(p.config_target_method(1, 3), "j");
        assert_eq!(p.vision_method(), "d");
        assert_eq!(p.prompt_exits().len(), 2);
        assert_eq!(p.prompt_exits()[0], ("n9.a", "o"));
        assert_eq!(p.config_target_class(9), "");
        assert!(!is_supported("8.4.30.1023"));
        assert!(match_major_minor("8.4.30.1023").is_some());
    }

    #[test]
    fn legacy_versions_keep_default_config_target_contract() {
        let p = match_exact("8.2.90.11316").unwrap();
        assert_eq!(p.config_target_count(), 1);
        assert_eq!(p.config_target_class(0), "sm.a");
        assert_eq!(p.config_target_method(0, 0), "getBaseUrl");
        assert_eq!(p.config_target_method(0, 1), "getApiKey");
        assert_eq!(p.config_target_method(0, 2), "getModel");
        assert_eq!(p.config_target_method(0, 3), "getModelProviderId");
        assert_eq!(p.vision_method(), "getSupportsVision");
    }

    #[test]
    fn vision_slot_is_sm_f_for_881() {
        let p = match_exact("8.2.81.10409").unwrap();
        assert_eq!(p.name_of(Slot::Vision), "sm.f");
        assert_eq!(p.name_of(Slot::RequestBuilder), "qm.i");
        assert_eq!(p.name_of(Slot::LlmClient), "qm.j");
    }

    #[test]
    fn newest_is_last_profile() {
        let n = newest().expect("至少有一条");
        assert_eq!(n.version_name, "8.4.30.1022");
        assert_eq!(n.name_of(Slot::Config), "com.aios.osbot.llm.router.ModelConfig");
    }
    #[test]
    fn every_profile_has_prompt_exits() {
        for p in known() {
            let exits = p.prompt_exits();
            assert!(!exits.is_empty(), "{} 没有提示词出口", p.version_name);
            for (class, method) in exits {
                assert!(!class.is_empty());
                assert!(!method.is_empty());
            }
        }
    }

    #[test]
    fn request_builder_differs_between_65_and_70() {
        let p65 = match_exact("8.2.65.4714").unwrap();
        let p70 = match_exact("8.2.70.8421").unwrap();
        assert_eq!(p65.name_of(Slot::RequestBuilder), "qm.j");
        assert_eq!(p70.name_of(Slot::RequestBuilder), "qm.i");
        assert_ne!(
            p65.name_of(Slot::RequestBuilder),
            p70.name_of(Slot::RequestBuilder)
        );
    }

    #[test]
    fn every_slot_is_non_empty() {
        for p in known() {
            for i in 0..Slot::COUNT {
                assert!(
                    !p.name_by_index(i).is_empty(),
                    "{} slot {} 为空",
                    p.version_name,
                    i
                );
            }
        }
    }

    #[test]
    fn out_of_range_slot_returns_empty() {
        let p = match_exact("8.2.70.8421").unwrap();
        assert_eq!(p.name_by_index(Slot::COUNT), "");
        assert_eq!(p.name_by_index(999), "");
    }

    #[test]
    fn slot_roundtrip() {
        for i in 0..Slot::COUNT {
            assert_eq!(Slot::from_index(i).unwrap() as usize, i);
        }
        assert!(Slot::from_index(Slot::COUNT).is_none());
    }

    #[test]
    fn major_minor_extracts_first_three_segments() {
        assert_eq!(major_minor("8.2.70.8421"), "8.2.70");
        assert_eq!(major_minor("8.2"), "8.2");
        assert_eq!(major_minor(""), "");
    }

    #[test]
    fn lenient_match_accepts_patch_versions() {
        assert!(match_major_minor("8.2.70.9999").is_some());
        assert_eq!(
            match_major_minor("8.2.70.9999").unwrap().version_name,
            "8.2.70.8421"
        );
        assert!(match_major_minor("9.0.0.1").is_none());
    }

    #[test]
    fn exact_match_rejects_patch_versions() {
        assert!(match_exact("8.2.70.9999").is_none());
    }

    #[test]
    fn supported_list_contains_all() {
        let list = supported_list();
        assert!(list.contains("8.2.65.4714"));
        assert!(list.contains("8.2.70.8421"));
        assert!(list.contains("8.2.81.10409"));
        assert_eq!(list.matches(',').count(), known().len() - 1);
    }
}
