// MSIME Lite - 高频中英混合词表与用户自选词频记忆。
// 支持按当前方案（小鹤双拼 / 自然码双拼 / 全拼）自动生成纯小写键码，
// 不抢中文首选（默认放第 2 位），用户手动点选达到词频阈值或置顶后自然前移至第 1 位。

use std::collections::{HashMap, HashSet};
use std::fs;
use std::path::{Path, PathBuf};

use serde::{Deserialize, Serialize};

/// 混合词表虚拟候选索引基址（与引擎真实候选索引 0..120 及 RAW 索引 999_999 互不冲突）。
pub const MIXED_LEXICON_INDEX_BASE: usize = 900_000;
const FREQ_FILE_NAME: &str = "mixed_lexicon_freq.json";

#[derive(Debug, Clone, Copy)]
enum Token {
    /// 原样拼接的纯小写英文字母段（如 "c"、"up"、"wifi"）
    Ascii(&'static str),
    /// 标准全拼音节（自动按当前方案转成小鹤双拼 / 自然码双拼 / 全拼）
    Pinyin(&'static str),
}

struct LexiconEntry {
    word: &'static str,
    tokens: &'static [Token],
}

use Token::{Ascii as A, Pinyin as P};

/// 日常高频「字母/缩写 + 汉字」中英混合词表（纯小写 26 键可达，免按 Shift）。
const ENTRIES: &[LexiconEntry] = &[
    // 盘符与存储介质
    LexiconEntry { word: "C盘", tokens: &[A("c"), P("pan")] },
    LexiconEntry { word: "D盘", tokens: &[A("d"), P("pan")] },
    LexiconEntry { word: "E盘", tokens: &[A("e"), P("pan")] },
    LexiconEntry { word: "F盘", tokens: &[A("f"), P("pan")] },
    LexiconEntry { word: "G盘", tokens: &[A("g"), P("pan")] },
    LexiconEntry { word: "U盘", tokens: &[A("u"), P("pan")] },
    LexiconEntry { word: "SD卡", tokens: &[A("sd"), P("ka")] },
    LexiconEntry { word: "TF卡", tokens: &[A("tf"), P("ka")] },
    LexiconEntry { word: "SIM卡", tokens: &[A("sim"), P("ka")] },
    LexiconEntry { word: "NFC卡", tokens: &[A("nfc"), P("ka")] },
    // 互联网、社交与日常高频
    LexiconEntry { word: "UP主", tokens: &[A("up"), P("zhu")] },
    LexiconEntry { word: "B站", tokens: &[A("b"), P("zhan")] },
    LexiconEntry { word: "A站", tokens: &[A("a"), P("zhan")] },
    LexiconEntry { word: "C位", tokens: &[A("c"), P("wei")] },
    LexiconEntry { word: "P图", tokens: &[A("p"), P("tu")] },
    LexiconEntry { word: "K歌", tokens: &[A("k"), P("ge")] },
    LexiconEntry { word: "T恤", tokens: &[A("t"), P("xu")] },
    LexiconEntry { word: "T恤衫", tokens: &[A("t"), P("xu"), P("shan")] },
    LexiconEntry { word: "V领", tokens: &[A("v"), P("ling")] },
    LexiconEntry { word: "Q弹", tokens: &[A("q"), P("tan")] },
    LexiconEntry { word: "Q版", tokens: &[A("q"), P("ban")] },
    LexiconEntry { word: "T台", tokens: &[A("t"), P("tai")] },
    LexiconEntry { word: "A股", tokens: &[A("a"), P("gu")] },
    LexiconEntry { word: "H股", tokens: &[A("h"), P("gu")] },
    LexiconEntry { word: "AA制", tokens: &[A("aa"), P("zhi")] },
    LexiconEntry { word: "N次", tokens: &[A("n"), P("ci")] },
    LexiconEntry { word: "N个", tokens: &[A("n"), P("ge")] },
    LexiconEntry { word: "N年", tokens: &[A("n"), P("nian")] },
    LexiconEntry { word: "N多", tokens: &[A("n"), P("duo")] },
    LexiconEntry { word: "QQ号", tokens: &[A("qq"), P("hao")] },
    LexiconEntry { word: "QQ群", tokens: &[A("qq"), P("qun")] },
    LexiconEntry { word: "VX号", tokens: &[A("vx"), P("hao")] },
    LexiconEntry { word: "WX号", tokens: &[A("wx"), P("hao")] },
    LexiconEntry { word: "ID号", tokens: &[A("id"), P("hao")] },
    LexiconEntry { word: "IP地址", tokens: &[A("ip"), P("di"), P("zhi")] },
    LexiconEntry { word: "IP属地", tokens: &[A("ip"), P("shu"), P("di")] },
    LexiconEntry { word: "VIP卡", tokens: &[A("vip"), P("ka")] },
    LexiconEntry { word: "VIP会员", tokens: &[A("vip"), P("hui"), P("yuan")] },
    LexiconEntry { word: "SVIP会员", tokens: &[A("svip"), P("hui"), P("yuan")] },
    LexiconEntry { word: "PK赛", tokens: &[A("pk"), P("sai")] },
    LexiconEntry { word: "KTV包厢", tokens: &[A("ktv"), P("bao"), P("xiang")] },
    // 医疗与理化常识
    LexiconEntry { word: "X光", tokens: &[A("x"), P("guang")] },
    LexiconEntry { word: "X射线", tokens: &[A("x"), P("she"), P("xian")] },
    LexiconEntry { word: "B超", tokens: &[A("b"), P("chao")] },
    LexiconEntry { word: "CT片", tokens: &[A("ct"), P("pian")] },
    LexiconEntry { word: "CT检查", tokens: &[A("ct"), P("jian"), P("cha")] },
    LexiconEntry { word: "ICU病房", tokens: &[A("icu"), P("bing"), P("fang")] },
    LexiconEntry { word: "DNA检测", tokens: &[A("dna"), P("jian"), P("ce")] },
    LexiconEntry { word: "pH值", tokens: &[A("ph"), P("zhi")] },
    LexiconEntry { word: "A型血", tokens: &[A("a"), P("xing"), P("xie")] },
    LexiconEntry { word: "B型血", tokens: &[A("b"), P("xing"), P("xie")] },
    LexiconEntry { word: "O型血", tokens: &[A("o"), P("xing"), P("xie")] },
    LexiconEntry { word: "AB型血", tokens: &[A("ab"), P("xing"), P("xie")] },
    LexiconEntry { word: "Vc片", tokens: &[A("vc"), P("pian")] },
    LexiconEntry { word: "UV防晒", tokens: &[A("uv"), P("fang"), P("shai")] },
    // 数码、AI 与软件开发
    LexiconEntry { word: "AI助手", tokens: &[A("ai"), P("zhu"), P("shou")] },
    LexiconEntry { word: "AI模型", tokens: &[A("ai"), P("mo"), P("xing")] },
    LexiconEntry { word: "AI工具", tokens: &[A("ai"), P("gong"), P("ju")] },
    LexiconEntry { word: "AI搜索", tokens: &[A("ai"), P("sou"), P("suo")] },
    LexiconEntry { word: "AI绘图", tokens: &[A("ai"), P("hui"), P("tu")] },
    LexiconEntry { word: "App商店", tokens: &[A("app"), P("shang"), P("dian")] },
    LexiconEntry { word: "Wi-Fi密码", tokens: &[A("wifi"), P("mi"), P("ma")] },
    LexiconEntry { word: "Wi-Fi网络", tokens: &[A("wifi"), P("wang"), P("luo")] },
    LexiconEntry { word: "UI设计", tokens: &[A("ui"), P("she"), P("ji")] },
    LexiconEntry { word: "UI界面", tokens: &[A("ui"), P("jie"), P("mian")] },
    LexiconEntry { word: "UX设计", tokens: &[A("ux"), P("she"), P("ji")] },
    LexiconEntry { word: "HR面试", tokens: &[A("hr"), P("mian"), P("shi")] },
    LexiconEntry { word: "KPI考核", tokens: &[A("kpi"), P("kao"), P("he")] },
    LexiconEntry { word: "OKR目标", tokens: &[A("okr"), P("mu"), P("biao")] },
    LexiconEntry { word: "PPT模板", tokens: &[A("ppt"), P("mo"), P("ban")] },
    LexiconEntry { word: "PDF文件", tokens: &[A("pdf"), P("wen"), P("jian")] },
    LexiconEntry { word: "Word文档", tokens: &[A("word"), P("wen"), P("dang")] },
    LexiconEntry { word: "Excel表格", tokens: &[A("excel"), P("biao"), P("ge")] },
    LexiconEntry { word: "URL链接", tokens: &[A("url"), P("lian"), P("jie")] },
    LexiconEntry { word: "API接口", tokens: &[A("api"), P("jie"), P("kou")] },
    LexiconEntry { word: "APK包", tokens: &[A("apk"), P("bao")] },
    LexiconEntry { word: "SDK包", tokens: &[A("sdk"), P("bao")] },
    LexiconEntry { word: "CPU温度", tokens: &[A("cpu"), P("wen"), P("du")] },
    LexiconEntry { word: "GPU算力", tokens: &[A("gpu"), P("suan"), P("li")] },
    LexiconEntry { word: "SSD硬盘", tokens: &[A("ssd"), P("ying"), P("pan")] },
    LexiconEntry { word: "USB接口", tokens: &[A("usb"), P("jie"), P("kou")] },
    LexiconEntry { word: "Type-C接口", tokens: &[A("typec"), P("jie"), P("kou")] },
    LexiconEntry { word: "HDMI线", tokens: &[A("hdmi"), P("xian")] },
    LexiconEntry { word: "LED灯", tokens: &[A("led"), P("deng")] },
    LexiconEntry { word: "OLED屏", tokens: &[A("oled"), P("ping")] },
    LexiconEntry { word: "LCD屏", tokens: &[A("lcd"), P("ping")] },
    LexiconEntry { word: "HDR模式", tokens: &[A("hdr"), P("mo"), P("shi")] },
    LexiconEntry { word: "NFC功能", tokens: &[A("nfc"), P("gong"), P("neng")] },
    LexiconEntry { word: "GPS定位", tokens: &[A("gps"), P("ding"), P("wei")] },
    LexiconEntry { word: "VPN节点", tokens: &[A("vpn"), P("jie"), P("dian")] },
    LexiconEntry { word: "DNS解析", tokens: &[A("dns"), P("jie"), P("xi")] },
    LexiconEntry { word: "SSH连接", tokens: &[A("ssh"), P("lian"), P("jie")] },
    LexiconEntry { word: "Git仓库", tokens: &[A("git"), P("cang"), P("ku")] },
    LexiconEntry { word: "GitHub仓库", tokens: &[A("github"), P("cang"), P("ku")] },
    LexiconEntry { word: "Docker容器", tokens: &[A("docker"), P("rong"), P("qi")] },
    LexiconEntry { word: "Linux系统", tokens: &[A("linux"), P("xi"), P("tong")] },
    LexiconEntry { word: "Windows系统", tokens: &[A("windows"), P("xi"), P("tong")] },
    LexiconEntry { word: "Mac电脑", tokens: &[A("mac"), P("dian"), P("nao")] },
    LexiconEntry { word: "iOS系统", tokens: &[A("ios"), P("xi"), P("tong")] },
    LexiconEntry { word: "iPhone手机", tokens: &[A("iphone"), P("shou"), P("ji")] },
    LexiconEntry { word: "iPad平板", tokens: &[A("ipad"), P("ping"), P("ban")] },
    LexiconEntry { word: "VR眼镜", tokens: &[A("vr"), P("yan"), P("jing")] },
    LexiconEntry { word: "AR眼镜", tokens: &[A("ar"), P("yan"), P("jing")] },
    // 编程语言
    LexiconEntry { word: "C语言", tokens: &[A("c"), P("yu"), P("yan")] },
    LexiconEntry { word: "Go语言", tokens: &[A("go"), P("yu"), P("yan")] },
    LexiconEntry { word: "R语言", tokens: &[A("r"), P("yu"), P("yan")] },
    LexiconEntry { word: "Python代码", tokens: &[A("python"), P("dai"), P("ma")] },
    LexiconEntry { word: "Java代码", tokens: &[A("java"), P("dai"), P("ma")] },
    LexiconEntry { word: "JS代码", tokens: &[A("js"), P("dai"), P("ma")] },
    LexiconEntry { word: "SQL语句", tokens: &[A("sql"), P("yu"), P("ju")] },
    LexiconEntry { word: "JSON格式", tokens: &[A("json"), P("ge"), P("shi")] },
    // 出行与生活
    LexiconEntry { word: "A口", tokens: &[A("a"), P("kou")] },
    LexiconEntry { word: "B口", tokens: &[A("b"), P("kou")] },
    LexiconEntry { word: "C口", tokens: &[A("c"), P("kou")] },
    LexiconEntry { word: "D口", tokens: &[A("d"), P("kou")] },
    LexiconEntry { word: "E口", tokens: &[A("e"), P("kou")] },
    LexiconEntry { word: "F口", tokens: &[A("f"), P("kou")] },
    LexiconEntry { word: "ATM机", tokens: &[A("atm"), P("ji")] },
    LexiconEntry { word: "ETC卡", tokens: &[A("etc"), P("ka")] },
    LexiconEntry { word: "SUV车型", tokens: &[A("suv"), P("che"), P("xing")] },
    LexiconEntry { word: "MPV车型", tokens: &[A("mpv"), P("che"), P("xing")] },
    LexiconEntry { word: "GDP增长", tokens: &[A("gdp"), P("zeng"), P("zhang")] },
    LexiconEntry { word: "NBA比赛", tokens: &[A("nba"), P("bi"), P("sai")] },
    // 常见英文 + 数字混合词（协议、格式、硬件、开发与生活高频）
    LexiconEntry { word: "IPv4", tokens: &[A("ipv")] },
    LexiconEntry { word: "IPv6", tokens: &[A("ipv")] },
    LexiconEntry { word: "IPv4", tokens: &[A("ipv"), P("si")] },
    LexiconEntry { word: "IPv6", tokens: &[A("ipv"), P("liu")] },
    LexiconEntry { word: "Web3", tokens: &[A("web")] },
    LexiconEntry { word: "Web2", tokens: &[A("web")] },
    LexiconEntry { word: "Web3", tokens: &[A("web"), P("san")] },
    LexiconEntry { word: "HTTP2", tokens: &[A("http")] },
    LexiconEntry { word: "HTTP3", tokens: &[A("http")] },
    LexiconEntry { word: "HTML5", tokens: &[A("html")] },
    LexiconEntry { word: "CSS3", tokens: &[A("css")] },
    LexiconEntry { word: "Vue3", tokens: &[A("vue")] },
    LexiconEntry { word: "Python3", tokens: &[A("python")] },
    LexiconEntry { word: "UTF-8", tokens: &[A("utf")] },
    LexiconEntry { word: "Base64", tokens: &[A("base")] },
    LexiconEntry { word: "SHA256", tokens: &[A("sha")] },
    LexiconEntry { word: "MD5", tokens: &[A("md"), P("wu")] },
    LexiconEntry { word: "MP4", tokens: &[A("mp")] },
    LexiconEntry { word: "MP3", tokens: &[A("mp")] },
    LexiconEntry { word: "MP4", tokens: &[A("mp"), P("si")] },
    LexiconEntry { word: "MP3", tokens: &[A("mp"), P("san")] },
    LexiconEntry { word: "H264", tokens: &[A("h"), P("er"), P("si")] },
    LexiconEntry { word: "H265", tokens: &[A("h"), P("er"), P("wu")] },
    LexiconEntry { word: "Wi-Fi 6", tokens: &[A("wifi")] },
    LexiconEntry { word: "Wi-Fi 7", tokens: &[A("wifi")] },
    LexiconEntry { word: "USB-C", tokens: &[A("usb")] },
    LexiconEntry { word: "USB3", tokens: &[A("usb")] },
    LexiconEntry { word: "GPT-4", tokens: &[A("gpt")] },
    LexiconEntry { word: "GPT-4o", tokens: &[A("gpt")] },
    LexiconEntry { word: "GPT-5", tokens: &[A("gpt")] },
    LexiconEntry { word: "Win11", tokens: &[A("win")] },
    LexiconEntry { word: "Win10", tokens: &[A("win")] },
    LexiconEntry { word: "TLS1.3", tokens: &[A("tls")] },
    LexiconEntry { word: "OAuth2", tokens: &[A("oauth")] },
    LexiconEntry { word: "PS5", tokens: &[A("ps")] },
    LexiconEntry { word: "K8s", tokens: &[A("kbs")] },
    LexiconEntry { word: "B2B", tokens: &[A("btb")] },
    LexiconEntry { word: "B2C", tokens: &[A("btc")] },
    LexiconEntry { word: "C2C", tokens: &[A("ctc")] },
    LexiconEntry { word: "O2O", tokens: &[A("oto")] },
    LexiconEntry { word: "5G", tokens: &[P("wu"), A("g")] },
    LexiconEntry { word: "4G", tokens: &[P("si"), A("g")] },
    LexiconEntry { word: "6G", tokens: &[P("liu"), A("g")] },
    LexiconEntry { word: "4K", tokens: &[P("si"), A("k")] },
    LexiconEntry { word: "8K", tokens: &[P("ba"), A("k")] },
    LexiconEntry { word: "2K", tokens: &[P("er"), A("k")] },
    LexiconEntry { word: "3D", tokens: &[P("san"), A("d")] },
    LexiconEntry { word: "2D", tokens: &[P("er"), A("d")] },
    LexiconEntry { word: "A4", tokens: &[A("a"), P("si")] },
];

/// 按方案将单个全拼音节转为对应键码（与 `crates/engine/src/shuangpin/profile.rs` 严格一致）。
fn encode_pinyin_syllable(syllable: &str, scheme: &str, profile: &str) -> String {
    if scheme == "quanpin" {
        return syllable.to_owned();
    }

    // 零声母音节（小鹤与自然码完全一致）
    match syllable {
        "a" => return "aa".to_owned(),
        "ai" => return "ai".to_owned(),
        "an" => return "an".to_owned(),
        "ao" => return "ao".to_owned(),
        "ang" => return "ah".to_owned(),
        "e" => return "ee".to_owned(),
        "ei" => return "ei".to_owned(),
        "en" => return "en".to_owned(),
        "eng" => return "eg".to_owned(),
        "er" => return "er".to_owned(),
        "o" => return "oo".to_owned(),
        "ou" => return "ou".to_owned(),
        _ => {}
    }

    let (init_key, final_part) = if let Some(rest) = syllable.strip_prefix("zh") {
        ('v', rest)
    } else if let Some(rest) = syllable.strip_prefix("ch") {
        ('i', rest)
    } else if let Some(rest) = syllable.strip_prefix("sh") {
        ('u', rest)
    } else {
        let mut chars = syllable.chars();
        let first = chars.next().unwrap_or('a');
        (first, chars.as_str())
    };

    let final_key = if profile == "ziranma" {
        match final_part {
            "iu" => 'q',
            "ia" | "ua" => 'w',
            "e" => 'e',
            "uan" => 'r',
            "ue" | "ve" => 't',
            "ing" | "uai" => 'y',
            "u" => 'u',
            "i" => 'i',
            "o" | "uo" => 'o',
            "un" => 'p',
            "a" => 'a',
            "iong" | "ong" => 's',
            "iang" | "uang" => 'd',
            "en" => 'f',
            "eng" => 'g',
            "ang" => 'h',
            "an" => 'j',
            "ao" => 'k',
            "ai" => 'l',
            "ei" => 'z',
            "ie" => 'x',
            "iao" => 'c',
            "ui" | "v" => 'v',
            "ou" => 'b',
            "in" => 'n',
            "ian" => 'm',
            _ => final_part.chars().next().unwrap_or('a'),
        }
    } else {
        // 小鹤双拼（默认）
        match final_part {
            "iu" => 'q',
            "ei" => 'w',
            "e" => 'e',
            "uan" => 'r',
            "ue" | "ve" => 't',
            "un" => 'y',
            "u" => 'u',
            "i" => 'i',
            "uo" | "o" => 'o',
            "ie" => 'p',
            "a" => 'a',
            "ong" | "iong" => 's',
            "ai" => 'd',
            "en" => 'f',
            "eng" => 'g',
            "ang" => 'h',
            "an" => 'j',
            "uai" | "ing" => 'k',
            "uang" | "iang" => 'l',
            "ou" => 'z',
            "ua" | "ia" => 'x',
            "ao" => 'c',
            "ui" | "v" => 'v',
            "in" => 'b',
            "iao" => 'n',
            "ian" => 'm',
            _ => final_part.chars().next().unwrap_or('a'),
        }
    };

    let mut out = String::with_capacity(2);
    out.push(init_key);
    out.push(final_key);
    out
}

fn encode_entry(entry: &LexiconEntry, scheme: &str, profile: &str) -> String {
    let mut out = String::new();
    for tok in entry.tokens {
        match tok {
            Token::Ascii(s) => out.push_str(s),
            Token::Pinyin(p) => out.push_str(&encode_pinyin_syllable(p, scheme, profile)),
        }
    }
    out
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
struct PersistedState {
    #[serde(default)]
    counts: HashMap<String, u32>,
    #[serde(default)]
    pinned: HashSet<String>,
    #[serde(default)]
    removed: HashSet<String>,
}

#[derive(Debug, Clone)]
pub struct MixedLexiconMatch {
    /// 虚拟索引：`MIXED_LEXICON_INDEX_BASE + index_in_table`
    pub virtual_index: usize,
    pub word: &'static str,
    pub promoted_to_first: bool,
    pub count: u32,
}

pub struct MixedLexiconStore {
    scheme: String,
    profile: String,
    /// `encoded_key -> Vec<entry_index>`
    index: HashMap<String, Vec<usize>>,
    freq_path: PathBuf,
    state: PersistedState,
}

impl MixedLexiconStore {
    pub fn load(user_data_dir: &Path, scheme: &str, profile: &str) -> Self {
        let freq_path = user_data_dir.join(FREQ_FILE_NAME);
        let state: PersistedState = fs::read_to_string(&freq_path)
            .ok()
            .and_then(|s| serde_json::from_str(&s).ok())
            .unwrap_or_default();

        let mut index: HashMap<String, Vec<usize>> = HashMap::with_capacity(ENTRIES.len());
        for (i, entry) in ENTRIES.iter().enumerate() {
            let code = encode_entry(entry, scheme, profile);
            index.entry(code).or_default().push(i);
        }

        Self {
            scheme: scheme.to_owned(),
            profile: profile.to_owned(),
            index,
            freq_path,
            state,
        }
    }

    fn key_for(code: &str, word: &str) -> String {
        format!("{code}:{word}")
    }

    /// 查询与 `raw_lower` 精确匹配的高频中英混合词，按置顶 > 词频 > 默认顺序排列。
    pub fn lookup(
        &self,
        raw_lower: &str,
        learning: bool,
        frequency_mode: &str,
        trigger_count: i32,
    ) -> Vec<MixedLexiconMatch> {
        let Some(indices) = self.index.get(raw_lower) else {
            return Vec::new();
        };
        let trigger = trigger_count.clamp(1, 10) as u32;
        let allow_freq_promote = learning && frequency_mode != "disabled";

        let mut matches: Vec<MixedLexiconMatch> = indices
            .iter()
            .filter_map(|&entry_idx| {
                let word = ENTRIES[entry_idx].word;
                let k = Self::key_for(raw_lower, word);
                if self.state.removed.contains(&k) {
                    return None;
                }
                let is_pinned = self.state.pinned.contains(&k);
                let count = self.state.counts.get(&k).copied().unwrap_or(0);
                let promoted = is_pinned || (allow_freq_promote && count >= trigger);
                Some(MixedLexiconMatch {
                    virtual_index: MIXED_LEXICON_INDEX_BASE + entry_idx,
                    word,
                    promoted_to_first: promoted,
                    count,
                })
            })
            .collect();

        matches.sort_by(|a, b| {
            b.promoted_to_first
                .cmp(&a.promoted_to_first)
                .then_with(|| b.count.cmp(&a.count))
        });
        matches
    }

    pub fn word_for_virtual_index(&self, virtual_index: usize) -> Option<&'static str> {
        let idx = virtual_index.checked_sub(MIXED_LEXICON_INDEX_BASE)?;
        ENTRIES.get(idx).map(|e| e.word)
    }

    pub fn record_selection(&mut self, virtual_index: usize, learning: bool) -> Option<&'static str> {
        let idx = virtual_index.checked_sub(MIXED_LEXICON_INDEX_BASE)?;
        let entry = ENTRIES.get(idx)?;
        if learning {
            let code = encode_entry(entry, &self.scheme, &self.profile);
            let k = Self::key_for(&code, entry.word);
            let counter = self.state.counts.entry(k).or_insert(0);
            *counter = counter.saturating_add(1);
            self.persist();
        }
        Some(entry.word)
    }

    pub fn pin(&mut self, virtual_index: usize) -> bool {
        let Some(idx) = virtual_index.checked_sub(MIXED_LEXICON_INDEX_BASE) else {
            return false;
        };
        let Some(entry) = ENTRIES.get(idx) else {
            return false;
        };
        let code = encode_entry(entry, &self.scheme, &self.profile);
        let k = Self::key_for(&code, entry.word);
        self.state.removed.remove(&k);
        self.state.pinned.insert(k);
        self.persist();
        true
    }

    pub fn remove(&mut self, virtual_index: usize) -> bool {
        let Some(idx) = virtual_index.checked_sub(MIXED_LEXICON_INDEX_BASE) else {
            return false;
        };
        let Some(entry) = ENTRIES.get(idx) else {
            return false;
        };
        let code = encode_entry(entry, &self.scheme, &self.profile);
        let k = Self::key_for(&code, entry.word);
        self.state.pinned.remove(&k);
        self.state.counts.remove(&k);
        self.state.removed.insert(k);
        self.persist();
        true
    }

    fn persist(&self) {
        if let Ok(json) = serde_json::to_string(&self.state) {
            let _ = fs::write(&self.freq_path, json);
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn encodes_xiaohe_ziranma_and_quanpin_accurately() {
        let dir = std::env::temp_dir().join("msime-lite-mixed-lexicon-test");
        let _ = fs::remove_dir_all(&dir);
        fs::create_dir_all(&dir).unwrap();

        let xh = MixedLexiconStore::load(&dir, "shuangpin", "xiaohe");
        assert_eq!(xh.lookup("cpj", true, "linear", 2)[0].word, "C盘");
        assert_eq!(xh.lookup("upvu", true, "linear", 2)[0].word, "UP主");
        assert_eq!(xh.lookup("bvj", true, "linear", 2)[0].word, "B站");
        assert_eq!(xh.lookup("txu", true, "linear", 2)[0].word, "T恤");
        assert_eq!(xh.lookup("cww", true, "linear", 2)[0].word, "C位");
        assert_eq!(xh.lookup("xgl", true, "linear", 2)[0].word, "X光");
        let ipv_hits: Vec<&str> = xh
            .lookup("ipv", true, "linear", 2)
            .into_iter()
            .map(|m| m.word)
            .collect();
        assert!(ipv_hits.contains(&"IPv4") && ipv_hits.contains(&"IPv6"));
        assert!(xh
            .lookup("web", true, "linear", 2)
            .iter()
            .any(|m| m.word == "Web3"));

        let zrm = MixedLexiconStore::load(&dir, "shuangpin", "ziranma");
        assert_eq!(zrm.lookup("cpj", true, "linear", 2)[0].word, "C盘");
        assert_eq!(zrm.lookup("cwz", true, "linear", 2)[0].word, "C位");
        assert_eq!(zrm.lookup("xgd", true, "linear", 2)[0].word, "X光");

        let qp = MixedLexiconStore::load(&dir, "quanpin", "xiaohe");
        assert_eq!(qp.lookup("cpan", true, "linear", 2)[0].word, "C盘");
        assert_eq!(qp.lookup("upzhu", true, "linear", 2)[0].word, "UP主");
        assert_eq!(qp.lookup("bzhan", true, "linear", 2)[0].word, "B站");

        // 所有词条编码必须是纯小写 ASCII 字母（26 键可直接打出）
        for scheme in ["shuangpin", "quanpin"] {
            for profile in ["xiaohe", "ziranma"] {
                for entry in ENTRIES {
                    let code = encode_entry(entry, scheme, profile);
                    assert!(
                        !code.is_empty() && code.bytes().all(|b| b.is_ascii_lowercase()),
                        "invalid code {code:?} for {} ({scheme}/{profile})",
                        entry.word
                    );
                }
            }
        }

        // 默认不抢第 1 位，选满 trigger_count 次后自动升至第 1 位
        let mut store = MixedLexiconStore::load(&dir, "shuangpin", "xiaohe");
        let first = &store.lookup("cpj", true, "linear", 2)[0];
        assert!(!first.promoted_to_first);
        let vidx = first.virtual_index;
        store.record_selection(vidx, true);
        assert!(!store.lookup("cpj", true, "linear", 2)[0].promoted_to_first);
        store.record_selection(vidx, true);
        assert!(store.lookup("cpj", true, "linear", 2)[0].promoted_to_first);

        // 持久化生效
        let reloaded = MixedLexiconStore::load(&dir, "shuangpin", "xiaohe");
        assert!(reloaded.lookup("cpj", true, "linear", 2)[0].promoted_to_first);

        let _ = fs::remove_dir_all(&dir);
    }
}
