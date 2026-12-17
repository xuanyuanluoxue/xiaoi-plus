//! 超级岛（miui.focus.param）的参数构造与官方说明。
//!
//! 小米的超级岛不是一套 API，而是「普通原生通知 + 通知 extras 里的一段 JSON」：
//! key 是 miui.focus.param，值是 {"param_v2": {...}}。这里承载的是「这段 JSON 长什么样」
//! 这一份知识，Java 侧不再复写第二份判断。
//!
//! 权威来源：小米官方《开发指南》 https://dev.mi.com/xiaomihyperos/documentation/detail?pId=2131
//! 内层组件字段以《小米超级岛通知模板库》为准——textInfo 的强调色开关叫 showHighlightColor，
//! 开发指南示例里写的 useHighLight 是旧名。
//!
//! 本模块是纯计算：不读文件、不碰 Android、无第三方依赖，可以 cargo test 秒级验证。

/// 官方开发指南地址（界面与 MCP 说明共用，避免两处写死不同 URL）。
pub const DOC_URL: &str = "https://dev.mi.com/xiaomihyperos/documentation/detail?pId=2131";

/// 岛属性里的「运营场景」字段；官方标注必传 String（用于数据统计）。
pub const BUSINESS: &str = "xiaoi";

/// 强调色：与小爱自己 buildIslandParam 里用的同一个值。
pub const HIGHLIGHT: &str = "#3482FF";

/// miui.focus.pics 里那张图的 key；参数里所有 picInfo.pic 都引用它。
pub const PIC_KEY: &str = "miui.focus.pic_xiaoi";

/// JSON 字符串转义（只处理 JSON 必需的那几个）。
fn escape(s: &str) -> String {
    let mut out = String::with_capacity(s.len() + 8);
    for ch in s.chars() {
        match ch {
            '"' => out.push_str("\\\""),
            '\\' => out.push_str("\\\\"),
            '\n' => out.push_str("\\n"),
            '\r' => out.push_str("\\r"),
            '\t' => out.push_str("\\t"),
            c if (c as u32) < 0x20 => out.push(' '),
            c => out.push(c),
        }
    }
    out
}

/// 构造官方 param_v2 参数。
///
/// 模板取「文本组件1（baseInfo.type=1）+ 大岛组合2：A 区（摄像头左侧）只放
/// imageTextInfoLeft 的图标 + B 区（摄像头右侧）textInfo 放标题/正文 + 小岛图标
/// （picInfo）」：图标在左、内容在右；输入只有一行标题和一行正文时，这组模板只需要
/// textInfo.title/content，不需要计时器、进度条、Action 这些调用方给不出的东西。
///
/// 必传项一个不少：business / param_island / bigIslandArea / smallIslandArea。
///
/// 轻通知形态：`enableFloat` 与 `islandFirstFloat` 都置 false——首次出现和后续更新
/// 都不自动展开成大岛，只以状态栏小岛 / 轻通知呈现（点按才展开）。需要自动浮出大岛时，
/// 调用方用 rawParam 覆盖这两个字段。
pub fn param(title: &str, content: &str) -> String {
    let t = escape(title);
    let c = escape(content);
    format!(
        concat!(
            "{{\"param_v2\":{{",
            "\"protocol\":1,",
            "\"business\":\"{business}\",",
            "\"enableFloat\":false,",
            "\"updatable\":true,",
            "\"islandFirstFloat\":false,",
            "\"ticker\":\"{t}\",",
            "\"aodTitle\":\"{t}\",",
            "\"param_island\":{{",
            "\"islandProperty\":1,",
            "\"highlightColor\":\"{hi}\",",
            "\"bigIslandArea\":{{",
            "\"imageTextInfoLeft\":{{\"type\":1,",
            "\"picInfo\":{{\"type\":1,\"pic\":\"{pic}\"}}}},",
            "\"textInfo\":{{\"title\":\"{t}\",\"content\":\"{c}\",",
            "\"showHighlightColor\":false}}}},",
            "\"smallIslandArea\":{{\"picInfo\":{{\"type\":1,\"pic\":\"{pic}\"}}}}",
            "}},",
            "\"baseInfo\":{{\"type\":1,\"title\":\"{t}\",\"content\":\"{c}\",",
            "\"colorTitle\":\"{hi}\"}}",
            "}}}}",
        ),
        business = BUSINESS,
        hi = HIGHLIGHT,
        pic = PIC_KEY,
        t = t,
        c = c,
    )
}

/// 预填样例：界面「高级 → 自定义 miui.focus.param」与 op=probe 的 sampleParam 都用它。
pub fn sample() -> String {
    param("小爱plus", "超级岛测试")
}

/// 官方 JSON 调用说明（MCP 工具描述与界面共用同一份文本）。
pub fn spec() -> &'static str {
    SPEC
}

const SPEC: &str = r##"超级岛 = 一条普通原生通知 + 通知 extras 里的一段 JSON（key: miui.focus.param）。
不需要任何「岛 API」；清除就是 NotificationManager.cancel 同一条通知。

接法三步：
1) 用应用自己的通知渠道发一条原生通知，小图标必须属于本应用（不能用 android.R.drawable 的 id）；
2) notification.extras.putString("miui.focus.param", <下面这段 JSON>)；
3) 参数里引用的图片放进 notification.extras.putBundle("miui.focus.pics", { "<pic key>": Icon })。

官方结构（《开发指南》pId=2131）：
{"param_v2":{
  "protocol":1,
  "business":"<运营场景，必传>",
  "enableFloat":false, "updatable":true, "islandFirstFloat":false,
  "ticker":"<状态栏文案>", "aodTitle":"<息屏文案>",
  "param_island":{                          // 必传
    "islandProperty":1,                     // 1=信息展示为主，2=操作为主
    "highlightColor":"#3482FF",
    "bigIslandArea":{                       // 必传：大岛 A区（摄像头左）+ B区（摄像头右）
      "imageTextInfoLeft":{"type":1,         // A区：只放图标（图标在左）
        "picInfo":{"type":1,"pic":"<miui.focus.pics 的 key>"}},
      "textInfo":{"title":"<右侧大字>","content":"<后置小字>","showHighlightColor":false}
    },
    "smallIslandArea":{"picInfo":{"type":1,"pic":"<同上>"}}   // 必传：小岛
  },
  "baseInfo":{"type":1,"title":"<大字>","content":"<小字>","colorTitle":"#3482FF"}
}}

换模板时可手写的其它组件（都用 rawParam 原样投递）：
- 大岛：imageTextInfoRight(type 2/3/4/6)、textInfo、progressTextInfo、
  fixedWidthDigitInfo、sameWidthDigitInfo、picInfo
- 小岛：combinePicInfo、imageTextInfoRight(type=6)
- 互动按钮：hintInfo.actionInfo.action 指向 miui.focus.actions 里某个 Notification.Action

填写要点：
- 轻通知：enableFloat / islandFirstFloat 置 false 时首次与更新都不自动展开（param() 默认即此形态），置 true 才会自动浮出大岛；
- bigIslandArea 由 A 区与 B 区组成，每区各放一个组件（如 imageTextInfoLeft + textInfo）；smallIslandArea 只放一个组件；
- pic 是 miui.focus.pics 这个 Bundle 里的 key，既不是资源 id 也不是 URL（URL 只用于 MIPUSH）；
- 参数被系统接受不等于屏幕上会出现岛：还要 op=probe 里的 focusPermission=granted 与岛开关。
"##;

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn param_has_mandatory_fields() {
        let p = param("标题", "正文");
        assert!(p.starts_with("{\"param_v2\":{"));
        assert!(p.ends_with("}}"));
        assert!(p.contains("\"business\":\"xiaoi\""));
        assert!(p.contains("\"param_island\":{"));
        assert!(p.contains("\"bigIslandArea\":{"));
        assert!(p.contains("\"smallIslandArea\":{"));
        assert!(p.contains("\"title\":\"标题\""));
        assert!(p.contains("\"content\":\"正文\""));
    }

    #[test]
    fn title_is_in_right_area() {
        let p = param("标题", "正文");
        // A 区（左侧）只放图标，不塞文字
        assert!(p.contains("\"imageTextInfoLeft\":{\"type\":1,\"picInfo\":{\"type\":1,\"pic\":\"miui.focus.pic_xiaoi\"}}"));
        assert!(!p.contains("\"imageTextInfoLeft\":{\"type\":1,\"picInfo\":{\"type\":1,\"pic\":\"miui.focus.pic_xiaoi\"},\"textInfo\""));
        // B 区（右侧）放标题/正文
        assert!(p.contains("\"textInfo\":{\"title\":\"标题\",\"content\":\"正文\""));
    }

    #[test]
    fn braces_are_balanced() {
        let p = param("a", "b");
        let open = p.chars().filter(|c| *c == '{').count();
        let close = p.chars().filter(|c| *c == '}').count();
        assert_eq!(open, close, "花括号不配对：{p}");
    }

    #[test]
    fn quotes_and_newlines_are_escaped() {
        let p = param("a\"b", "c\nd");
        assert!(p.contains("a\\\"b"));
        assert!(p.contains("c\\nd"));
        assert!(!p.contains("c\nd"));
    }

    #[test]
    fn sample_is_a_full_param() {
        let s = sample();
        assert!(s.contains("\"param_v2\""));
        assert!(s.contains("小爱plus"));
    }

    #[test]
    fn param_is_light_notification_by_default() {
        let p = param("标题", "正文");
        assert!(p.contains("\"enableFloat\":false"));
        assert!(p.contains("\"islandFirstFloat\":false"));
        assert!(p.contains("\"updatable\":true"));
        assert!(!p.contains("\"enableFloat\":true"));
        assert!(!p.contains("\"islandFirstFloat\":true"));
    }

    #[test]
    fn spec_mentions_doc_and_key() {
        let s = spec();
        assert!(s.contains("pId=2131"));
        assert!(s.contains("miui.focus.param"));
        assert!(s.contains("showHighlightColor"));
    }
}
