// MSIME Lite - Pure-Rust engine bridge wrapping `msime-engine`.
// Licensed under GPL-3.0-only.

use std::fs;
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex};

use msime_engine::multilingual::Language;
use msime_engine::touch::KeyGeometry;
use msime_engine::{
    prepare_runtime_paths_for, request_autocorrect_mask_with_missing_extra, CandidateEdge,
    CandidateSource, Command, DictionaryAccess, EnglishInputOptions, FrequencyAdjustmentMode,
    FrequencyAdjustmentOptions, FuzzyPinyinOptions, KeyResult, LocalInputMode, LocalModeOptions,
    MixedExpressiveOptions, RuntimePaths, SchemeSet, SchemeType, SentenceAssociationOptions,
    Session, SessionOptions, ShuangpinHelpcodeModes, ShuangpinProfileKind,
};
use serde::{Deserialize, Serialize};

use crate::contacts_lexicon::{ContactsLexiconStore, CONTACTS_INDEX_BASE};
use crate::misread_lexicon::{
    convert_display_text_s2t, MisreadLexiconStore, MISREAD_INDEX_BASE,
};
use crate::mixed_lexicon::{MixedLexiconStore, MIXED_LEXICON_INDEX_BASE};
use crate::s2t::S2tConverter;
use crate::shuangpin_jianpin::{ShuangpinJianpinStore, JIANPIN_INDEX_BASE};

const MAX_CANDIDATES: usize = 120;
/// 伴随数学符号虚拟候选索引基址（与混合词表 900_000、简拼 920_000、联系人 940_000、RAW 999_999 隔离）。
const SYMBOL_EXTRA_INDEX_BASE: usize = 960_000;
const RAW_CANDIDATE_INDEX: usize = 999_999;

/// 补充常见数学运算符号（不改动上游 `symbol_candidates.tsv`）：
/// - 「大于」在 `>` 后补充 `≥`，「小于」在 `<` 后补充 `≤`，「减号」在 `−` 后补充 `-`
/// - 单音节「加/减/乘/除」在第 4 位起补充 `+`/`-`/`×`/`÷`（不挤动前三个汉字）
const EXTRA_SYMBOL_TABLE: &[&str] = &["≥", "≤", "-", "+", "×", "÷"];

fn extra_symbol_index(sym: &str) -> Option<usize> {
    EXTRA_SYMBOL_TABLE
        .iter()
        .position(|&s| s == sym)
        .map(|offset| SYMBOL_EXTRA_INDEX_BASE + offset)
}

fn matches_single_syllable(raw_letters: &str, quanpin: &str, cfg: &LiteConfig) -> bool {
    if cfg.scheme == "quanpin" {
        raw_letters == quanpin
    } else {
        msime_engine::host::encode_shuangpin(quanpin, &cfg.shuangpin_profile)
            .is_some_and(|sp| sp == raw_letters)
    }
}

/// 判断全拼小写串能否完整切分为合法普通话音节串（用于区分中文拼音与 `ipv`/`web`/`rtx` 等非拼音字母前缀）。
fn is_complete_quanpin_spelling(lower: &str) -> bool {
    let n = lower.len();
    if n == 0 || !lower.is_ascii() {
        return false;
    }
    let mut dp = vec![false; n + 1];
    dp[0] = true;
    for i in 1..=n {
        let start = i.saturating_sub(6);
        for j in start..i {
            if dp[j] && msime_engine::host::is_shuangpin_syllable(&lower[j..i]) {
                dp[i] = true;
                break;
            }
        }
    }
    dp[n]
}

/// 判断组字态下用户滑动/长按输入数字时，是否应将原始字母串与数字直接无缝拼接（如 `ipv`+`4` -> `ipv4`、`web`+`3` -> `web3`）。
fn compute_raw_alnum_join_hint(
    snap: &msime_engine::SessionSnapshot,
    cfg: &LiteConfig,
    shuangpin_jianpin: &ShuangpinJianpinStore,
) -> bool {
    if snap.local_mode != LocalInputMode::None {
        return false;
    }
    let editing = snap.editing_text.as_str();
    if editing.is_empty() || !editing.bytes().all(|b| b.is_ascii_alphabetic()) {
        return false;
    }
    if snap.dedicated_english || editing.len() == 1 {
        return true;
    }
    let lower = editing.to_ascii_lowercase();
    if cfg.scheme == "quanpin" {
        !is_complete_quanpin_spelling(&lower)
    } else {
        let complete_sp = lower.len() % 2 == 0
            && lower.as_bytes().chunks_exact(2).all(|pair| {
                std::str::from_utf8(pair)
                    .is_ok_and(|p| shuangpin_jianpin.is_valid_two_key_code(p))
            });
        !complete_sp
    }
}

/// 按用户已输入的英文大小写形式同步调整英文候选词大小写：
/// - 全小写输入：保留词典原始形式（如 iPhone、Google、hello）
/// - 长度 > 1 且全大写（如 API、USB）：候选词全大写
/// - 含大写且候选词以输入前缀开头（忽略大小写）：保留用户精确大小写前缀（如 GitH -> GitHub、Hello -> Hello）
/// - 首字母大写且前缀未直接对齐（如纠错候选）：首字母大写
fn apply_dedicated_english_case(raw: &str, word: &mut String) {
    if raw.is_empty() || !raw.bytes().any(|b| b.is_ascii_uppercase()) {
        return;
    }
    if raw.len() > 1 && raw.bytes().all(|b| b.is_ascii_uppercase()) {
        word.make_ascii_uppercase();
    } else if word.len() >= raw.len()
        && word.is_char_boundary(raw.len())
        && word[..raw.len()].eq_ignore_ascii_case(raw)
    {
        word.replace_range(..raw.len(), raw);
    } else if raw.as_bytes().first().is_some_and(u8::is_ascii_uppercase) {
        if let Some(first) = word.get_mut(..1) {
            first.make_ascii_uppercase();
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct LiteConfig {
    /// "shuangpin" (双拼) or "quanpin" (全拼)
    #[serde(default = "default_scheme")]
    pub scheme: String,
    /// "xiaohe" (小鹤双拼) or "ziranma" (自然码双拼)
    #[serde(default = "default_shuangpin_profile")]
    pub shuangpin_profile: String,
    /// Master switch for auxiliary codes (辅助码总开关)
    #[serde(default = "default_true")]
    pub helpcode_enabled: bool,
    /// "xiaohe", "ziranma", or "custom/<stem>"
    #[serde(default = "default_helpcode_schema")]
    pub helpcode_schema: String,
    /// 万象式直接辅助码开关 (不需引导键，直接跟打辅码)
    #[serde(default = "default_true")]
    pub direct_helpcode: bool,
    /// 万象式四码后 '/' 收缩终止键 (手机端可由逗号映射发送 '/')
    #[serde(default = "default_true")]
    pub direct_helpcode_slash: bool,
    /// Show helpcode annotation beside candidates
    #[serde(default = "default_true")]
    pub show_helpcode_hint: bool,
    /// Chinese full-width punctuation
    #[serde(default = "default_true")]
    pub chinese_punctuation: bool,
    /// Fuzzy pinyin bitmask
    #[serde(default)]
    pub fuzzy_rules: u32,
    /// Basic neighbor/transposition autocorrect
    #[serde(default = "default_true")]
    pub autocorrect: bool,
    /// Local SQLite user learning & frequency adjustment
    #[serde(default = "default_true")]
    pub learning: bool,
    /// Show raw double-pinyin keys in preedit (true = ni'hc, false = ni'hao)
    #[serde(default = "default_true")]
    pub shuangpin_preedit_raw: bool,
    /// Show matching Emoji candidates alongside Chinese words (e.g. wwxn -> 微笑 + 😊)
    #[serde(default = "default_true")]
    pub mixed_emoji: bool,
    /// 输入拼音/双拼时在候选词中联想数学、数字序号、单位与标点符号（如 等于 -> ＝ =、大于 -> > ≥、一 -> ①）
    #[serde(default = "default_true")]
    pub mixed_symbol: bool,
    /// Show matching English word candidates in Chinese schemes (kept at slot #2 after Chinese #1)
    #[serde(default = "default_true")]
    pub mixed_english: bool,
    /// Enable guarded Chinese-English mixed words & multilingual sentence mixing (e.g. C盘 / UP主 / docker容器)
    #[serde(default = "default_true")]
    pub mixed_cjk_english: bool,
    /// Minimum number of letters typed before mixed English candidates appear (2..=6)
    #[serde(default = "default_english_min_len")]
    pub english_min_len: usize,
    /// Word frequency adjustment mode: "linear" | "halve" | "promote" | "pin" | "disabled"
    #[serde(default = "default_frequency_mode")]
    pub frequency_mode: String,
    /// Number of commits before frequency adjustment triggers (1..=10)
    #[serde(default = "default_frequency_trigger")]
    pub frequency_trigger_count: i32,
    /// Slots moved forward per trigger in "linear" mode (1..=10)
    #[serde(default = "default_frequency_step")]
    pub frequency_linear_step: i32,
    /// Post-commit next-word predictions
    #[serde(default = "default_true")]
    pub next_word_prediction: bool,
    /// Spatial touch-coordinate key correction on 26-key layout
    #[serde(default = "default_true")]
    pub touch_correction: bool,
    /// Fine-grained autocorrect flags (used when `autocorrect` is true)
    #[serde(default = "default_true")]
    pub autocorrect_transposition: bool,
    #[serde(default = "default_true")]
    pub autocorrect_neighbor: bool,
    #[serde(default = "default_true")]
    pub autocorrect_missing_extra: bool,
    /// 输出繁体中文（默认关闭，输出简体）
    #[serde(default)]
    pub traditional_chinese: bool,
    /// 双拼三/四字词语与成语常态简拼（同时兼容双拼声母 zmhu 与全拼首字母 zmhs，默认开）
    #[serde(default = "default_true")]
    pub shuangpin_jianpin: bool,
    /// 本地通讯录姓名词库开关（默认关闭，仅读取姓名，不读联系方式）
    #[serde(default)]
    pub contacts_enabled: bool,
    /// 常见误读拼音纠错开关（如 tengman / tgmj -> 藤蔓(wàn)，上屏仅词本身，默认开）
    #[serde(default = "default_true")]
    pub misread_correction: bool,
}

fn default_scheme() -> String {
    "shuangpin".to_owned()
}
fn default_shuangpin_profile() -> String {
    "xiaohe".to_owned()
}
fn default_helpcode_schema() -> String {
    "xiaohe".to_owned()
}
fn default_true() -> bool {
    true
}
fn default_english_min_len() -> usize {
    3
}
fn default_frequency_mode() -> String {
    "linear".to_owned()
}
fn default_frequency_trigger() -> i32 {
    2
}
fn default_frequency_step() -> i32 {
    1
}

impl Default for LiteConfig {
    fn default() -> Self {
        Self {
            scheme: default_scheme(),
            shuangpin_profile: default_shuangpin_profile(),
            helpcode_enabled: true,
            helpcode_schema: default_helpcode_schema(),
            direct_helpcode: true,
            direct_helpcode_slash: true,
            show_helpcode_hint: true,
            chinese_punctuation: true,
            fuzzy_rules: 0,
            autocorrect: true,
            learning: true,
            shuangpin_preedit_raw: true,
            mixed_emoji: true,
            mixed_symbol: true,
            mixed_english: true,
            mixed_cjk_english: true,
            english_min_len: default_english_min_len(),
            frequency_mode: default_frequency_mode(),
            frequency_trigger_count: default_frequency_trigger(),
            frequency_linear_step: default_frequency_step(),
            next_word_prediction: true,
            touch_correction: true,
            autocorrect_transposition: true,
            autocorrect_neighbor: true,
            autocorrect_missing_extra: true,
            traditional_chinese: false,
            shuangpin_jianpin: true,
            contacts_enabled: false,
            misread_correction: true,
        }
    }
}

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct CandidateDto {
    pub index: usize,
    pub word: String,
    pub annotation: String,
    #[serde(default, skip_serializing_if = "String::is_empty")]
    pub display_text: String,
}

#[derive(Debug, Clone, Serialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct EngineStateDto {
    pub composing: bool,
    pub preedit: String,
    pub editing_text: String,
    pub dedicated_english: bool,
    pub scheme: String,
    pub local_mode: String,
    pub spelling_symbols: String,
    pub raw_alnum_join_hint: bool,
    pub candidates: Vec<CandidateDto>,
}

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct EngineResponse {
    pub ok: bool,
    pub handled: bool,
    pub commit: Option<String>,
    pub error: Option<String>,
    pub state: EngineStateDto,
}

impl EngineResponse {
    fn ok(handled: bool, commit: Option<String>, state: EngineStateDto) -> Self {
        Self {
            ok: true,
            handled,
            commit,
            error: None,
            state,
        }
    }

    fn err(msg: impl Into<String>) -> Self {
        Self {
            ok: false,
            handled: false,
            commit: None,
            error: Some(msg.into()),
            state: EngineStateDto::default(),
        }
    }
}

/// Drop order matters: `session` MUST drop before `_access` so the shared
/// dictionary lease outlives the session.
struct ActiveEngine {
    session: Session,
    _access: DictionaryAccess,
    paths: RuntimePaths,
    resources_dir: PathBuf,
    user_data_dir: PathBuf,
    cache_dir: PathBuf,
    content_id: String,
    config: LiteConfig,
    geometry: Option<Arc<KeyGeometry>>,
    mixed_lexicon: MixedLexiconStore,
    misread_lexicon: MisreadLexiconStore,
    s2t: Arc<S2tConverter>,
    shuangpin_jianpin: ShuangpinJianpinStore,
    contacts: ContactsLexiconStore,
}

pub struct EngineManager {
    active: Mutex<Option<ActiveEngine>>,
}

impl EngineManager {
    pub const fn new() -> Self {
        Self {
            active: Mutex::new(None),
        }
    }

    fn enabled_schemes() -> SchemeSet {
        SchemeSet::of(&[SchemeType::Quanpin, SchemeType::Shuangpin])
    }

    fn build_session_options(
        paths: RuntimePaths,
        user_data_dir: &Path,
        cfg: &LiteConfig,
    ) -> SessionOptions {
        let mut opts = SessionOptions::new(paths);
        opts.enabled_schemes = Self::enabled_schemes();
        opts.scheme = match cfg.scheme.as_str() {
            "quanpin" => SchemeType::Quanpin,
            _ => SchemeType::Shuangpin,
        };
        opts.shuangpin_profile = match cfg.shuangpin_profile.as_str() {
            "ziranma" => ShuangpinProfileKind::Ziranma,
            _ => ShuangpinProfileKind::Xiaohe,
        };
        opts.shuangpin_preedit_uses_raw = cfg.shuangpin_preedit_raw;
        opts.shuangpin_preedit_separated = true;

        // Helpcode configuration (小鹤 / 自然码 / 用户导入 custom/*)
        opts.helpcode = cfg.helpcode_enabled;
        opts.helpcode_schema = cfg.helpcode_schema.clone();
        opts.custom_helpcode_root = Some(user_data_dir.to_path_buf());
        opts.shuangpin_helpcode_modes = ShuangpinHelpcodeModes {
            manual_tab: false,
            direct: cfg.helpcode_enabled && !cfg.direct_helpcode,
            trigger_backtick: false,
            trigger_semicolon: false,
            trigger_uppercase: false,
            mid_sentence: false,
            mid_sentence_backtick: false,
            mid_sentence_semicolon: false,
            mid_sentence_uppercase: false,
            direct_helpcode: cfg.helpcode_enabled && cfg.direct_helpcode,
            direct_helpcode_slash: cfg.helpcode_enabled
                && cfg.direct_helpcode
                && cfg.direct_helpcode_slash,
            direct_helpcode_uppercase: false,
        };

        opts.chinese_punctuation = cfg.chinese_punctuation;
        opts.paired_punctuation = true;
        opts.learning = cfg.learning;
        opts.personal_context = cfg.learning;
        opts.learn_english_on_enter = cfg.learning;
        opts.fuzzy_pinyin = FuzzyPinyinOptions {
            rules: cfg.fuzzy_rules,
        };
        opts.frequency = FrequencyAdjustmentOptions {
            mode: FrequencyAdjustmentMode::from_name(&cfg.frequency_mode)
                .unwrap_or(FrequencyAdjustmentMode::Linear),
            trigger_count: cfg.frequency_trigger_count.clamp(1, 10),
            linear_step: cfg.frequency_linear_step.clamp(1, 10),
        };
        opts.autocorrect_types = if cfg.autocorrect {
            request_autocorrect_mask_with_missing_extra(
                cfg.autocorrect_transposition,
                cfg.autocorrect_neighbor,
                cfg.autocorrect_missing_extra,
                cfg.autocorrect_missing_extra,
            )
        } else {
            0
        };
        // Mixed Emoji, Symbol, English & guarded CJK-English multilingual sentence decoding in Chinese mode
        opts.mixed_candidates =
            cfg.mixed_emoji || cfg.mixed_symbol || cfg.mixed_english || cfg.mixed_cjk_english;
        opts.english = EnglishInputOptions {
            mixed_candidates: cfg.mixed_english,
            minimum_prefix: cfg.english_min_len.clamp(1, 8),
            first_page_count: 1,
        };
        opts.expressive = MixedExpressiveOptions {
            emoji_candidates: cfg.mixed_emoji,
            kaomoji_candidates: false,
            symbol_candidates: cfg.mixed_symbol,
        };
        opts.multilingual_languages = if cfg.mixed_cjk_english {
            vec![Language::Chinese, Language::English]
        } else {
            Vec::new()
        };

        // Keep word lattice sentence decoding enabled, but disable heavy neural models.
        opts.sentence_association = SentenceAssociationOptions {
            word_lattice: true,
            neural_keyboard: false,
            ..SentenceAssociationOptions::default()
        };
        opts.next_word_prediction = cfg.next_word_prediction;
        opts.first_page_rows = 8;
        // 仅启用 V（数字/日期/单位换算）与 C（拆字反查）本地模式，通过功能抽屉显式进入，不干扰常规 Shift+字母
        opts.local_modes = LocalModeOptions {
            unicode: false,
            date_time: false,
            date_time_inline: false,
            date_time_menu: false,
            quick_phrase: false,
            emoji: false,
            kaomoji: false,
            super_jianpin: false,
            super_jianpin_slash: false,
            temporary_english: false,
            temporary_japanese: false,
            expression: true,
            command: false,
            mention: false,
            chaizi: true,
            symbol: false,
            shift_letter_entry: true,
        };
        opts.chaizi_traditional_output = cfg.traditional_chinese;
        opts
    }

    fn local_mode_name(mode: LocalInputMode) -> &'static str {
        match mode {
            LocalInputMode::Expression => "expression",
            LocalInputMode::Chaizi => "chaizi",
            _ => "none",
        }
    }

    /// V 模式仅保留中文数字/大写金额、日期农历和单位换算，拦截纯算式运算（+-*/%^()）。
    fn is_v_mode_arithmetic_code(code: &str) -> bool {
        if code.bytes().any(|b| matches!(b, b'+' | b'*' | b'/' | b'%' | b'^' | b'(' | b')')) {
            return true;
        }
        code.contains('-') && !code.bytes().any(|b| b.is_ascii_alphabetic())
    }

    /// 护栏：当整串本身能合法拼出纯中文（如双拼 `gojx`=国家、`isxn`=重新、`ifmo`=沉默）时，
    /// 过滤掉仅包含 2 字母全小写英文段的多语言混输行（如 `go家`、`is新`、`if默`），防止干扰双拼 4 码重码位。
    fn is_noisy_short_multilingual(snap: &msime_engine::SessionSnapshot) -> bool {
        let Some(conv) = snap.multilingual_conversion.as_ref() else {
            return false;
        };
        if !conv.chinese_complete {
            return false;
        }
        let mut saw_english = false;
        for seg in &conv.segments {
            if seg.language != Language::English {
                continue;
            }
            saw_english = true;
            let typed = snap.editing_text.get(seg.input.clone()).unwrap_or_default();
            let has_upper = typed.bytes().any(|b| b.is_ascii_uppercase());
            if seg.input.len() >= 3 || has_upper {
                return false;
            }
        }
        saw_english
    }

    fn display_candidates(
        snap: &msime_engine::SessionSnapshot,
        cfg: &LiteConfig,
        mixed_lexicon: &MixedLexiconStore,
        misread_lexicon: &MisreadLexiconStore,
        s2t: &S2tConverter,
        shuangpin_jianpin: &mut ShuangpinJianpinStore,
        contacts: &ContactsLexiconStore,
    ) -> Vec<CandidateDto> {
        let dedicated_en = snap.dedicated_english;
        let in_local_mode = snap.local_mode != LocalInputMode::None;

        if in_local_mode {
            if snap.local_mode == LocalInputMode::Expression {
                let code = snap.editing_text.strip_prefix('V').unwrap_or("");
                if Self::is_v_mode_arithmetic_code(code) {
                    return Vec::new();
                }
            }
            let mut out: Vec<CandidateDto> = Vec::with_capacity(snap.candidates.len());
            for (idx, item) in snap.candidates.iter().enumerate() {
                let word = if cfg.traditional_chinese {
                    s2t.convert(&item.word)
                } else {
                    item.word.to_string()
                };
                if out.iter().any(|existing| existing.word == word) {
                    continue;
                }
                let annotation = if snap.local_mode == LocalInputMode::Chaizi {
                    snap.candidate_annotations
                        .get(idx)
                        .cloned()
                        .unwrap_or_default()
                } else {
                    String::new()
                };
                out.push(CandidateDto {
                    index: idx,
                    word,
                    annotation,
                    display_text: String::new(),
                });
                if out.len() >= MAX_CANDIDATES {
                    break;
                }
            }
            return out;
        }

        let raw_letters: String = snap
            .editing_text
            .bytes()
            .filter(|b| b.is_ascii_alphabetic())
            .map(|b| (b as char).to_ascii_lowercase())
            .collect();
        let min_en_len = cfg.english_min_len.clamp(1, 8);
        let allow_english = dedicated_en || (cfg.mixed_english && raw_letters.len() >= min_en_len);
        let drop_noisy_multilingual = !dedicated_en && Self::is_noisy_short_multilingual(snap);

        struct Row {
            dto: CandidateDto,
            source: CandidateSource,
            skip_s2t: bool,
        }

        let mut rows: Vec<Row> = snap
            .candidates
            .iter()
            .enumerate()
            .filter_map(|(idx, item)| {
                let source = snap
                    .candidate_sources
                    .get(idx)
                    .copied()
                    .unwrap_or(CandidateSource::Database);
                if !dedicated_en && source == CandidateSource::EnglishDictionary && !allow_english {
                    return None;
                }
                if !dedicated_en
                    && source == CandidateSource::Emoji
                    && !cfg.mixed_emoji
                    && !cfg.mixed_symbol
                {
                    return None;
                }
                if !dedicated_en
                    && source == CandidateSource::Multilingual
                    && (!cfg.mixed_cjk_english || drop_noisy_multilingual)
                {
                    return None;
                }
                let ann = if cfg.show_helpcode_hint
                    && !matches!(
                        source,
                        CandidateSource::EnglishDictionary
                            | CandidateSource::Emoji
                            | CandidateSource::Multilingual
                    ) {
                    snap.candidate_annotations
                        .get(idx)
                        .map(|s| s.to_ascii_lowercase())
                        .unwrap_or_default()
                } else {
                    String::new()
                };
                let mut word = item.word.to_string();
                if dedicated_en {
                    apply_dedicated_english_case(&snap.editing_text, &mut word);
                }
                Some(Row {
                    dto: CandidateDto {
                        index: idx,
                        word,
                        annotation: ann,
                        display_text: String::new(),
                    },
                    source,
                    skip_s2t: false,
                })
            })
            .collect();

        if dedicated_en && !snap.editing_text.is_empty() {
            let typed = snap.editing_text.as_str();
            let exact_pos = rows
                .iter()
                .position(|r| r.dto.word.eq_ignore_ascii_case(typed));
            if typed.len() == 1 {
                // 单字母（如 Shift+X 后直接按空格）：保证精确字母排在第 1 位
                if let Some(pos) = exact_pos {
                    let mut exact = rows.remove(pos);
                    exact.dto.word = typed.to_owned();
                    rows.insert(0, exact);
                } else {
                    rows.insert(
                        0,
                        Row {
                            dto: CandidateDto {
                                index: RAW_CANDIDATE_INDEX,
                                word: typed.to_owned(),
                                annotation: String::new(),
                                display_text: String::new(),
                            },
                            source: CandidateSource::Generated,
                            skip_s2t: true,
                        },
                    );
                }
            } else if exact_pos.is_none() {
                // 词典未精确命中当前输入（如 Gbo / Msime）时，在第 2 位保留原样可点击项
                let insert_at = if rows.is_empty() { 0 } else { 1 };
                rows.insert(
                    insert_at,
                    Row {
                        dto: CandidateDto {
                            index: RAW_CANDIDATE_INDEX,
                            word: typed.to_owned(),
                            annotation: String::new(),
                            display_text: String::new(),
                        },
                        source: CandidateSource::Generated,
                        skip_s2t: true,
                    },
                );
            }
        }

        if !dedicated_en && !rows.is_empty() {
            // Rule 1: 默认始终保护中文候选在第 1 位（多语言混输、英文、Emoji 默认不抢首选）。
            if matches!(
                rows[0].source,
                CandidateSource::EnglishDictionary
                    | CandidateSource::Emoji
                    | CandidateSource::Multilingual
            ) {
                if let Some(ch_pos) = rows.iter().position(|r| {
                    !matches!(
                        r.source,
                        CandidateSource::EnglishDictionary
                            | CandidateSource::Emoji
                            | CandidateSource::Multilingual
                    )
                }) {
                    let chinese_first = rows.remove(ch_pos);
                    rows.insert(0, chinese_first);
                }
            }

            // Rule 2: If mixed English is active, make sure an exact-match or top-ranked
            // English word sits immediately at slot #2 (or right after a matched Emoji at slot #2).
            if allow_english && rows.len() > 1 {
                let target_slot = if rows[1].source == CandidateSource::Emoji {
                    2.min(rows.len())
                } else {
                    1
                };
                if let Some(en_pos) = rows
                    .iter()
                    .position(|r| r.source == CandidateSource::EnglishDictionary)
                {
                    let is_exact = rows[en_pos].dto.word.eq_ignore_ascii_case(&raw_letters);
                    if en_pos > target_slot && (is_exact || en_pos <= 6) {
                        let en_row = rows.remove(en_pos);
                        rows.insert(target_slot, en_row);
                    }
                }
            }
        }

        // Rule 3: 双拼三/四字词语与成语常态简拼（同时兼容双拼声母 zmhu 与全拼首字母 zmhs）。
        // 放在中英混合词之前执行：若输入拼不出合法双拼整词（如 zmhs/zmhu/zmy），高频成语置顶；
        // 若已是合法双拼词，严守双拼首位；同时不会把随后的 C盘/UP主 等混合词挤出第 2 位。
        if !dedicated_en
            && cfg.shuangpin_jianpin
            && cfg.scheme == "shuangpin"
            && (raw_letters.len() == 3 || raw_letters.len() == 4)
            && snap.editing_text.bytes().all(|b| b.is_ascii_lowercase())
        {
            let jp_hits = shuangpin_jianpin.lookup(&raw_letters);
            if !jp_hits.is_empty() {
                let valid_sp_base = shuangpin_jianpin.is_valid_shuangpin_base(&raw_letters);
                let mut cursor = if !valid_sp_base || rows.is_empty() {
                    0usize
                } else {
                    // 合法双拼基座：保留前 3 个重码及首页内已锚定的 Emoji/符号候选（如 小雨/小鱼/小于/< ≤），
                    // 防止偶然命中的 4 字简拼插在锚定词与符号中间或把符号挤出首屏。
                    let last_expressive = rows
                        .iter()
                        .take(8)
                        .rposition(|r| r.source == CandidateSource::Emoji)
                        .map(|idx| idx + 1)
                        .unwrap_or(0);
                    last_expressive.max(3).min(rows.len())
                };
                for m in jp_hits {
                    if let Some(dup_pos) = rows.iter().position(|r| r.dto.word == m.word) {
                        if dup_pos <= cursor {
                            continue;
                        }
                        rows.remove(dup_pos);
                    }
                    let pos = cursor.min(rows.len());
                    rows.insert(
                        pos,
                        Row {
                            dto: CandidateDto {
                                index: m.virtual_index,
                                word: m.word,
                                annotation: String::new(),
                                display_text: String::new(),
                            },
                            source: CandidateSource::Database,
                            skip_s2t: false,
                        },
                    );
                    cursor += 1;
                }
            }
        }

        // Rule 4: 注入高频中英混合词（C盘 / UP主 / B站 / T恤 等）。
        // 默认不抢第 1 位（放在第 2 位）；只有用户手动点选达到词频触发次数或置顶后才前移到第 1 位。
        if !dedicated_en && cfg.mixed_cjk_english && !raw_letters.is_empty() {
            let lexicon_matches = mixed_lexicon.lookup(
                &raw_letters,
                cfg.learning,
                &cfg.frequency_mode,
                cfg.frequency_trigger_count,
            );
            let mut promoted_cursor = 0usize;
            let mut normal_cursor = if rows.is_empty() { 0 } else { 1 };
            for m in lexicon_matches {
                // 若原生多语言已产出大小写不同的同名项（如 up主），先去重再放入规范大写词条（UP主）
                if let Some(dup_pos) = rows
                    .iter()
                    .position(|r| r.dto.word.eq_ignore_ascii_case(m.word))
                {
                    rows.remove(dup_pos);
                    if dup_pos < normal_cursor {
                        normal_cursor = normal_cursor.saturating_sub(1);
                    }
                }
                let row = Row {
                    dto: CandidateDto {
                        index: m.virtual_index,
                        word: m.word.to_owned(),
                        annotation: String::new(),
                        display_text: String::new(),
                    },
                    source: CandidateSource::Multilingual,
                    skip_s2t: false,
                };
                if m.promoted_to_first || rows.is_empty() {
                    let pos = promoted_cursor.min(rows.len());
                    rows.insert(pos, row);
                    promoted_cursor += 1;
                    normal_cursor = normal_cursor.max(promoted_cursor);
                } else {
                    let pos = normal_cursor.min(rows.len());
                    rows.insert(pos, row);
                    normal_cursor += 1;
                }
            }
        }

        // Rule 5: 本地通讯录姓名词库（仅姓名，默认不抢高频词首位，选满词频或置顶后自然前移）。
        if !dedicated_en && cfg.contacts_enabled && !raw_letters.is_empty() {
            let contact_hits = contacts.lookup(
                &raw_letters,
                cfg.learning,
                &cfg.frequency_mode,
                cfg.frequency_trigger_count,
            );
            let mut promoted_cursor = 0usize;
            let mut exact_cursor = if rows.is_empty() { 0 } else { 1 };
            let mut init_cursor = rows.len().min(2);
            for m in contact_hits {
                if let Some(dup_pos) = rows.iter().position(|r| r.dto.word == m.name) {
                    rows.remove(dup_pos);
                    if dup_pos < exact_cursor {
                        exact_cursor = exact_cursor.saturating_sub(1);
                    }
                    if dup_pos < init_cursor {
                        init_cursor = init_cursor.saturating_sub(1);
                    }
                }
                let row = Row {
                    dto: CandidateDto {
                        index: m.virtual_index,
                        word: m.name,
                        annotation: "联系人".to_owned(),
                        display_text: String::new(),
                    },
                    source: CandidateSource::Generated,
                    skip_s2t: true,
                };
                if m.promoted_to_first || rows.is_empty() {
                    let pos = promoted_cursor.min(rows.len());
                    rows.insert(pos, row);
                    promoted_cursor += 1;
                    exact_cursor = exact_cursor.max(promoted_cursor);
                    init_cursor = init_cursor.max(exact_cursor);
                } else if m.exact_full_spelling {
                    let pos = exact_cursor.min(rows.len());
                    rows.insert(pos, row);
                    exact_cursor += 1;
                    init_cursor = init_cursor.max(exact_cursor);
                } else {
                    let pos = init_cursor.min(rows.len());
                    rows.insert(pos, row);
                    init_cursor += 1;
                }
            }
        }

        // Rule 5.5: 候选词符号联想补充（仅在开启 mixed_symbol 时生效，不抢首位）：
        // - 引擎已为「大于 / 小于 / 减号」命中主符号时，紧随补充常用伴随符号 `≥` / `≤` / `-`
        // - 单音节「加 / 减 / 乘 / 除」在第 4 位起补充 `+` / `-` / `×` / `÷`，不挤动前三个汉字
        if !dedicated_en
            && cfg.mixed_symbol
            && !rows.is_empty()
            && !raw_letters.is_empty()
            && snap
                .editing_text
                .bytes()
                .all(|b| b.is_ascii_lowercase() || b == b'\'')
        {
            for &(anchor, base_sym, companion) in &[
                ("大于", ">", "≥"),
                ("小于", "<", "≤"),
                ("减号", "−", "-"),
            ] {
                if rows.iter().any(|r| r.dto.word == companion) {
                    continue;
                }
                if !rows.iter().any(|r| r.dto.word == anchor) {
                    continue;
                }
                if let (Some(sym_pos), Some(vidx)) = (
                    rows.iter()
                        .position(|r| r.source == CandidateSource::Emoji && r.dto.word == base_sym),
                    extra_symbol_index(companion),
                ) {
                    let pos = (sym_pos + 1).min(rows.len());
                    rows.insert(
                        pos,
                        Row {
                            dto: CandidateDto {
                                index: vidx,
                                word: companion.to_owned(),
                                annotation: String::new(),
                                display_text: String::new(),
                            },
                            source: CandidateSource::Emoji,
                            skip_s2t: true,
                        },
                    );
                }
            }

            for &(qp, anchor, sym) in &[
                ("jia", "加", "+"),
                ("jian", "减", "-"),
                ("cheng", "乘", "×"),
                ("chu", "除", "÷"),
            ] {
                if !matches_single_syllable(&raw_letters, qp, cfg) {
                    continue;
                }
                if rows.iter().any(|r| r.dto.word == sym) {
                    continue;
                }
                if let (Some(anchor_pos), Some(vidx)) = (
                    rows.iter().position(|r| r.dto.word == anchor),
                    extra_symbol_index(sym),
                ) {
                    let pos = (anchor_pos + 1).max(3).min(rows.len());
                    rows.insert(
                        pos,
                        Row {
                            dto: CandidateDto {
                                index: vidx,
                                word: sym.to_owned(),
                                annotation: String::new(),
                                display_text: String::new(),
                            },
                            source: CandidateSource::Emoji,
                            skip_s2t: true,
                        },
                    );
                }
            }
        }

        // Rule 5.6: 常见误读拼音纠错（如 tengman / tgmj -> 藤蔓(wàn)，上屏仅保留纯净词本身）。
        // 若当前首选已是覆盖整段输入的真实词典整词（如 faxiao -> 发小），放在第 2 位不抢首选；
        // 否则（如 tengman 无对应常用整词）直接排在第 1 位。
        if !dedicated_en
            && cfg.misread_correction
            && !raw_letters.is_empty()
            && snap
                .editing_text
                .bytes()
                .all(|b| b.is_ascii_lowercase() || b == b'\'')
        {
            let misread_hits = misread_lexicon.lookup(&raw_letters);
            if !misread_hits.is_empty() {
                let mut lead_cursor = 0usize;
                let mut second_cursor = if rows.is_empty() { 0 } else { 1 };
                for m in misread_hits {
                    if let Some(dup_pos) = rows.iter().position(|r| r.dto.word == m.word) {
                        rows.remove(dup_pos);
                        if dup_pos < second_cursor {
                            second_cursor = second_cursor.saturating_sub(1);
                        }
                    }
                    let target_len = m.word.chars().count();
                    let has_real_first = rows.first().is_some_and(|r| {
                        matches!(
                            r.source,
                            CandidateSource::Database | CandidateSource::UserDatabase
                        ) && r.dto.word.chars().count() == target_len
                    });
                    let row = Row {
                        dto: CandidateDto {
                            index: m.virtual_index,
                            word: m.word.to_owned(),
                            annotation: String::new(),
                            display_text: m.display_text.to_owned(),
                        },
                        source: CandidateSource::Generated,
                        skip_s2t: false,
                    };
                    if has_real_first && !rows.is_empty() {
                        let pos = second_cursor.min(rows.len());
                        rows.insert(pos, row);
                        second_cursor += 1;
                    } else {
                        let pos = lead_cursor.min(rows.len());
                        rows.insert(pos, row);
                        lead_cursor += 1;
                        second_cursor = second_cursor.max(lead_cursor);
                    }
                }
            }
        }

        if cfg.traditional_chinese && !dedicated_en {
            let mut deduped: Vec<CandidateDto> = Vec::with_capacity(rows.len().min(MAX_CANDIDATES));
            for mut r in rows {
                if !r.skip_s2t
                    && !matches!(
                        r.source,
                        CandidateSource::EnglishDictionary | CandidateSource::Emoji
                    )
                {
                    r.dto.word = s2t.convert(&r.dto.word);
                    if !r.dto.display_text.is_empty() {
                        r.dto.display_text =
                            convert_display_text_s2t(&r.dto.display_text, |s| s2t.convert(s));
                    }
                }
                if deduped.iter().any(|existing| existing.word == r.dto.word) {
                    continue;
                }
                deduped.push(r.dto);
                if deduped.len() >= MAX_CANDIDATES {
                    break;
                }
            }
            return deduped;
        }

        rows.into_iter()
            .take(MAX_CANDIDATES)
            .map(|r| r.dto)
            .collect()
    }

    fn snapshot_dto(active: &mut ActiveEngine) -> EngineStateDto {
        let snap = active.session.display_snapshot();
        let composing = !snap.preedit.is_empty() || !snap.editing_text.is_empty();
        let raw_alnum_join_hint =
            compute_raw_alnum_join_hint(&snap, &active.config, &active.shuangpin_jianpin);
        let candidates = Self::display_candidates(
            &snap,
            &active.config,
            &active.mixed_lexicon,
            &active.misread_lexicon,
            &active.s2t,
            &mut active.shuangpin_jianpin,
            &active.contacts,
        );

        EngineStateDto {
            composing,
            preedit: snap.preedit,
            editing_text: snap.editing_text,
            dedicated_english: snap.dedicated_english,
            scheme: snap.scheme.name().to_owned(),
            local_mode: Self::local_mode_name(snap.local_mode).to_owned(),
            spelling_symbols: snap.spelling_symbols,
            raw_alnum_join_hint,
            candidates,
        }
    }

    fn from_key_result(
        active: &mut ActiveEngine,
        result: KeyResult,
        apply_s2t_to_commit: bool,
    ) -> EngineResponse {
        let commit = result.commit.map(|text| {
            if apply_s2t_to_commit && active.config.traditional_chinese {
                active.s2t.convert(&text)
            } else {
                text
            }
        });
        EngineResponse::ok(result.handled, commit, Self::snapshot_dto(active))
    }

    fn is_mixed_lexicon_index(index: usize) -> bool {
        (MIXED_LEXICON_INDEX_BASE..JIANPIN_INDEX_BASE).contains(&index)
    }

    fn is_jianpin_index(index: usize) -> bool {
        (JIANPIN_INDEX_BASE..CONTACTS_INDEX_BASE).contains(&index)
    }

    fn is_contacts_index(index: usize) -> bool {
        (CONTACTS_INDEX_BASE..SYMBOL_EXTRA_INDEX_BASE).contains(&index)
    }

    fn is_symbol_extra_index(index: usize) -> bool {
        (SYMBOL_EXTRA_INDEX_BASE..MISREAD_INDEX_BASE).contains(&index)
    }

    fn is_misread_index(index: usize) -> bool {
        (MISREAD_INDEX_BASE..RAW_CANDIDATE_INDEX).contains(&index)
    }

    pub fn init(
        &self,
        resources_dir: &str,
        user_data_dir: &str,
        cache_dir: &str,
        content_id: &str,
        config_json: &str,
    ) -> EngineResponse {
        let cfg: LiteConfig = if config_json.trim().is_empty() {
            LiteConfig::default()
        } else {
            match serde_json::from_str(config_json) {
                Ok(c) => c,
                Err(e) => return EngineResponse::err(format!("invalid config JSON: {e}")),
            }
        };

        let mut guard = match self.active.lock() {
            Ok(g) => g,
            Err(_) => return EngineResponse::err("engine mutex poisoned"),
        };
        let prev_geom = guard.as_ref().and_then(|a| a.geometry.clone());
        // Release any previous session before preparing paths.
        *guard = None;

        let res_path = PathBuf::from(resources_dir);
        let user_path = PathBuf::from(user_data_dir);
        let cache_path = PathBuf::from(cache_dir);

        let paths = match prepare_runtime_paths_for(
            &res_path,
            &user_path,
            &cache_path,
            content_id,
            Self::enabled_schemes(),
        ) {
            Ok(p) => p,
            Err(e) => return EngineResponse::err(format!("prepare_runtime_paths failed: {e}")),
        };

        let access = match DictionaryAccess::try_session(&paths.user_data, &paths.dictionaries) {
            Ok(Some(a)) => a,
            Ok(None) => return EngineResponse::err("dictionaries are being maintained"),
            Err(e) => return EngineResponse::err(format!("dictionary access error: {e}")),
        };

        let opts = Self::build_session_options(paths.clone(), &user_path, &cfg);
        let mut session = match Session::new(opts) {
            Ok(s) => s,
            Err(e) => return EngineResponse::err(format!("session creation failed: {e}")),
        };
        if cfg.touch_correction {
            session.set_key_geometry(prev_geom.clone());
        }

        let main_db = paths.dictionary(msime_engine::assets::MAIN_DICTIONARY);
        let mixed_lexicon = MixedLexiconStore::load(&user_path, &cfg.scheme, &cfg.shuangpin_profile);
        let misread_lexicon = MisreadLexiconStore::build(&cfg.scheme, &cfg.shuangpin_profile);
        let s2t = Arc::new(S2tConverter::load_from_dir(&res_path));
        let shuangpin_jianpin = ShuangpinJianpinStore::new(main_db.clone(), &cfg.shuangpin_profile);
        let contacts = ContactsLexiconStore::load(
            &user_path,
            &main_db,
            &cfg.scheme,
            &cfg.shuangpin_profile,
            cfg.contacts_enabled,
        );
        let mut active = ActiveEngine {
            session,
            _access: access,
            paths,
            resources_dir: res_path,
            user_data_dir: user_path,
            cache_dir: cache_path,
            content_id: content_id.to_owned(),
            config: cfg,
            geometry: prev_geom,
            mixed_lexicon,
            misread_lexicon,
            s2t,
            shuangpin_jianpin,
            contacts,
        };
        let state = Self::snapshot_dto(&mut active);
        *guard = Some(active);

        EngineResponse::ok(true, None, state)
    }

    pub fn reconfigure(&self, config_json: &str) -> EngineResponse {
        let cfg: LiteConfig = match serde_json::from_str(config_json) {
            Ok(c) => c,
            Err(e) => return EngineResponse::err(format!("invalid config JSON: {e}")),
        };

        let mut guard = match self.active.lock() {
            Ok(g) => g,
            Err(_) => return EngineResponse::err("engine mutex poisoned"),
        };

        let (res_path, user_path, cache_path, content_id, prev_english, prev_geom, prev_s2t) =
            match guard.as_ref() {
                Some(a) => (
                    a.resources_dir.clone(),
                    a.user_data_dir.clone(),
                    a.cache_dir.clone(),
                    a.content_id.clone(),
                    a.session.display_snapshot().dedicated_english,
                    a.geometry.clone(),
                    a.s2t.clone(),
                ),
                None => return EngineResponse::err("engine not initialized"),
            };

        // Drop old session to flush pending writes cleanly.
        *guard = None;
        msime_engine::flush_personal_learning();

        let paths = match prepare_runtime_paths_for(
            &res_path,
            &user_path,
            &cache_path,
            &content_id,
            Self::enabled_schemes(),
        ) {
            Ok(p) => p,
            Err(e) => return EngineResponse::err(format!("re-prepare paths failed: {e}")),
        };

        let access = match DictionaryAccess::try_session(&paths.user_data, &paths.dictionaries) {
            Ok(Some(a)) => a,
            Ok(None) => return EngineResponse::err("dictionaries are being maintained"),
            Err(e) => return EngineResponse::err(format!("dictionary access error: {e}")),
        };

        let opts = Self::build_session_options(paths.clone(), &user_path, &cfg);
        let mut session = match Session::new(opts) {
            Ok(s) => s,
            Err(e) => return EngineResponse::err(format!("session rebuild failed: {e}")),
        };
        if prev_english {
            session.set_dedicated_english(true);
        }
        if cfg.touch_correction {
            session.set_key_geometry(prev_geom.clone());
        } else {
            session.set_key_geometry(None);
        }

        let main_db = paths.dictionary(msime_engine::assets::MAIN_DICTIONARY);
        let mixed_lexicon = MixedLexiconStore::load(&user_path, &cfg.scheme, &cfg.shuangpin_profile);
        let misread_lexicon = MisreadLexiconStore::build(&cfg.scheme, &cfg.shuangpin_profile);
        let shuangpin_jianpin = ShuangpinJianpinStore::new(main_db.clone(), &cfg.shuangpin_profile);
        let contacts = ContactsLexiconStore::load(
            &user_path,
            &main_db,
            &cfg.scheme,
            &cfg.shuangpin_profile,
            cfg.contacts_enabled,
        );
        let mut active = ActiveEngine {
            session,
            _access: access,
            paths,
            resources_dir: res_path,
            user_data_dir: user_path,
            cache_dir: cache_path,
            content_id,
            config: cfg,
            geometry: prev_geom,
            mixed_lexicon,
            misread_lexicon,
            s2t: prev_s2t,
            shuangpin_jianpin,
            contacts,
        };
        let state = Self::snapshot_dto(&mut active);
        *guard = Some(active);

        EngineResponse::ok(true, None, state)
    }

    pub fn input_char(&self, ch: u8, shift_only: bool) -> EngineResponse {
        self.input_touch_char(ch, shift_only, -1.0, -1.0)
    }

    pub fn input_touch_char(&self, ch: u8, shift_only: bool, x: f32, y: f32) -> EngineResponse {
        let mut guard = match self.active.lock() {
            Ok(g) => g,
            Err(_) => return EngineResponse::err("engine mutex poisoned"),
        };
        let Some(active) = guard.as_mut() else {
            return EngineResponse::err("engine not initialized");
        };
        let snap_before = active.session.display_snapshot();
        if snap_before.local_mode == LocalInputMode::Expression {
            // V 模式不开放纯算式运算符；负号仅允许出现在首位（用于负温度如 -10cf）
            let reject_arithmetic = matches!(ch, b'+' | b'*' | b'/' | b'%' | b'^' | b'(' | b')')
                || (ch == b'-' && snap_before.editing_text != "V");
            if reject_arithmetic {
                return EngineResponse::ok(false, None, Self::snapshot_dto(active));
            }
        }
        if snap_before.local_mode == LocalInputMode::None
            && active.config.touch_correction
            && x.is_finite()
            && y.is_finite()
            && x >= 0.0
            && y >= 0.0
        {
            let touch = active
                .geometry
                .as_deref()
                .and_then(|geom| geom.touch(ch, x, y));
            active.session.set_key_touch(touch);
        } else {
            active.session.set_key_touch(None);
        }
        let res = active.session.character(ch, shift_only);
        Self::from_key_result(active, res, !snap_before.dedicated_english)
    }

    pub fn set_key_geometry(&self, geometry_json: &str) -> EngineResponse {
        let parsed = match KeyGeometry::from_json(geometry_json.as_bytes()) {
            Ok(opt) => opt.map(Arc::new),
            Err(e) => return EngineResponse::err(e),
        };
        let mut guard = match self.active.lock() {
            Ok(g) => g,
            Err(_) => return EngineResponse::err("engine mutex poisoned"),
        };
        let Some(active) = guard.as_mut() else {
            return EngineResponse::err("engine not initialized");
        };
        active.geometry = parsed.clone();
        if active.config.touch_correction {
            active.session.set_key_geometry(parsed);
        } else {
            active.session.set_key_geometry(None);
        }
        EngineResponse::ok(true, None, Self::snapshot_dto(active))
    }

    pub fn balance_paired_punctuation(&self, opening: u8) {
        if let Ok(mut guard) = self.active.lock() {
            if let Some(active) = guard.as_mut() {
                active
                    .session
                    .balance_paired_punctuation_after_auto_close(opening);
            }
        }
    }

    pub fn pin_candidate(&self, index: usize) -> EngineResponse {
        let mut guard = match self.active.lock() {
            Ok(g) => g,
            Err(_) => return EngineResponse::err("engine mutex poisoned"),
        };
        let Some(active) = guard.as_mut() else {
            return EngineResponse::err("engine not initialized");
        };
        if Self::is_mixed_lexicon_index(index) {
            let ok = active.mixed_lexicon.pin(index);
            return EngineResponse::ok(ok, None, Self::snapshot_dto(active));
        }
        if Self::is_contacts_index(index) {
            let ok = active.contacts.pin(index);
            return EngineResponse::ok(ok, None, Self::snapshot_dto(active));
        }
        if Self::is_jianpin_index(index)
            || Self::is_symbol_extra_index(index)
            || Self::is_misread_index(index)
        {
            return EngineResponse::ok(false, None, Self::snapshot_dto(active));
        }
        let res = active.session.pin(index);
        Self::from_key_result(active, res, false)
    }

    pub fn remove_candidate(&self, index: usize) -> EngineResponse {
        let mut guard = match self.active.lock() {
            Ok(g) => g,
            Err(_) => return EngineResponse::err("engine mutex poisoned"),
        };
        let Some(active) = guard.as_mut() else {
            return EngineResponse::err("engine not initialized");
        };
        if Self::is_mixed_lexicon_index(index) {
            let ok = active.mixed_lexicon.remove(index);
            return EngineResponse::ok(ok, None, Self::snapshot_dto(active));
        }
        if Self::is_contacts_index(index) {
            let ok = active.contacts.remove(index);
            return EngineResponse::ok(ok, None, Self::snapshot_dto(active));
        }
        if Self::is_jianpin_index(index)
            || Self::is_symbol_extra_index(index)
            || Self::is_misread_index(index)
        {
            return EngineResponse::ok(false, None, Self::snapshot_dto(active));
        }
        let res = active.session.remove(index);
        Self::from_key_result(active, res, false)
    }

    pub fn input_punctuation(&self, ch: u8) -> EngineResponse {
        let mut guard = match self.active.lock() {
            Ok(g) => g,
            Err(_) => return EngineResponse::err("engine mutex poisoned"),
        };
        let Some(active) = guard.as_mut() else {
            return EngineResponse::err("engine not initialized");
        };
        let was_dedicated_en = active.session.display_snapshot().dedicated_english;
        let res = active.session.punctuation(ch);
        Self::from_key_result(active, res, !was_dedicated_en)
    }

    fn try_commit_virtual_candidate(active: &mut ActiveEngine, index: usize) -> Option<EngineResponse> {
        if Self::is_mixed_lexicon_index(index) {
            let word = active
                .mixed_lexicon
                .record_selection(index, active.config.learning)?;
            let out_word = if active.config.traditional_chinese {
                active.s2t.convert(word)
            } else {
                word.to_owned()
            };
            active.session.command(Command::Cancel);
            return Some(EngineResponse::ok(
                true,
                Some(out_word),
                Self::snapshot_dto(active),
            ));
        }
        if Self::is_jianpin_index(index) {
            let word = active.shuangpin_jianpin.word_for_index(index)?.to_owned();
            let out_word = if active.config.traditional_chinese {
                active.s2t.convert(&word)
            } else {
                word
            };
            active.session.command(Command::Cancel);
            return Some(EngineResponse::ok(
                true,
                Some(out_word),
                Self::snapshot_dto(active),
            ));
        }
        if Self::is_contacts_index(index) {
            let name = active
                .contacts
                .record_selection(index, active.config.learning)?;
            active.session.command(Command::Cancel);
            return Some(EngineResponse::ok(
                true,
                Some(name),
                Self::snapshot_dto(active),
            ));
        }
        if Self::is_symbol_extra_index(index) {
            let sym = EXTRA_SYMBOL_TABLE.get(index - SYMBOL_EXTRA_INDEX_BASE)?;
            active.session.command(Command::Cancel);
            return Some(EngineResponse::ok(
                true,
                Some((*sym).to_owned()),
                Self::snapshot_dto(active),
            ));
        }
        if Self::is_misread_index(index) {
            let word = active.misread_lexicon.word_for_index(index)?;
            let out_word = if active.config.traditional_chinese {
                active.s2t.convert(word)
            } else {
                word.to_owned()
            };
            active.session.command(Command::Cancel);
            return Some(EngineResponse::ok(
                true,
                Some(out_word),
                Self::snapshot_dto(active),
            ));
        }
        None
    }

    pub fn command(&self, cmd_id: i32) -> EngineResponse {
        let cmd = match cmd_id {
            0 => Command::Backspace,
            1 => Command::CommitCandidate,
            2 => Command::CommitRaw,
            3 => Command::Cancel,
            4 => Command::MoveLeft,
            5 => Command::MoveRight,
            6 => Command::MoveHome,
            7 => Command::MoveEnd,
            8 => Command::DeleteForward,
            14 => Command::CommitRawWithoutLearning,
            _ => return EngineResponse::err(format!("unsupported command id: {cmd_id}")),
        };
        let mut guard = match self.active.lock() {
            Ok(g) => g,
            Err(_) => return EngineResponse::err("engine mutex poisoned"),
        };
        let Some(active) = guard.as_mut() else {
            return EngineResponse::err("engine not initialized");
        };
        let (was_dedicated_en, raw_typed) = {
            let snap = active.session.display_snapshot();
            (snap.dedicated_english, snap.editing_text)
        };
        let first_idx = if cmd == Command::CommitCandidate {
            let snap = active.session.display_snapshot();
            let displayed = Self::display_candidates(
                &snap,
                &active.config,
                &active.mixed_lexicon,
                &active.misread_lexicon,
                &active.s2t,
                &mut active.shuangpin_jianpin,
                &active.contacts,
            );
            displayed.first().map(|c| c.index)
        } else {
            None
        };
        if let Some(idx) = first_idx {
            if let Some(virtual_resp) = Self::try_commit_virtual_candidate(active, idx) {
                return virtual_resp;
            }
        }
        let mut res = if cmd == Command::CommitCandidate {
            if let Some(idx) = first_idx {
                if idx == RAW_CANDIDATE_INDEX {
                    active.session.command(Command::CommitRaw)
                } else {
                    active.session.select(idx)
                }
            } else {
                active.session.command(cmd)
            }
        } else {
            active.session.command(cmd)
        };
        if was_dedicated_en {
            if let Some(ref mut commit) = res.commit {
                apply_dedicated_english_case(&raw_typed, commit);
            }
        }
        let apply_s2t = !was_dedicated_en
            && !matches!(cmd, Command::CommitRaw | Command::CommitRawWithoutLearning);
        Self::from_key_result(active, res, apply_s2t)
    }

    pub fn select_candidate(&self, index: usize) -> EngineResponse {
        let mut guard = match self.active.lock() {
            Ok(g) => g,
            Err(_) => return EngineResponse::err("engine mutex poisoned"),
        };
        let Some(active) = guard.as_mut() else {
            return EngineResponse::err("engine not initialized");
        };
        if let Some(virtual_resp) = Self::try_commit_virtual_candidate(active, index) {
            return virtual_resp;
        }
        let (was_dedicated_en, raw_typed) = {
            let snap = active.session.display_snapshot();
            (snap.dedicated_english, snap.editing_text)
        };
        let mut res = if index == RAW_CANDIDATE_INDEX {
            active.session.command(Command::CommitRaw)
        } else {
            active.session.select(index)
        };
        if was_dedicated_en {
            if let Some(ref mut commit) = res.commit {
                apply_dedicated_english_case(&raw_typed, commit);
            }
        }
        let apply_s2t = !was_dedicated_en && index != RAW_CANDIDATE_INDEX;
        Self::from_key_result(active, res, apply_s2t)
    }

    pub fn select_edge(&self, index: usize, first_char: bool) -> EngineResponse {
        let mut guard = match self.active.lock() {
            Ok(g) => g,
            Err(_) => return EngineResponse::err("engine mutex poisoned"),
        };
        let Some(active) = guard.as_mut() else {
            return EngineResponse::err("engine not initialized");
        };
        let was_dedicated_en = active.session.display_snapshot().dedicated_english;
        let edge = if first_char {
            CandidateEdge::FirstHan
        } else {
            CandidateEdge::LastHan
        };
        let res = active.session.select_edge(index, edge);
        Self::from_key_result(active, res, !was_dedicated_en)
    }

    pub fn finish_composition(&self) -> EngineResponse {
        let mut guard = match self.active.lock() {
            Ok(g) => g,
            Err(_) => return EngineResponse::err("engine mutex poisoned"),
        };
        let Some(active) = guard.as_mut() else {
            return EngineResponse::err("engine not initialized");
        };
        let (was_dedicated_en, raw_typed) = {
            let snap = active.session.display_snapshot();
            (snap.dedicated_english, snap.editing_text)
        };
        let mut res = active.session.finish(0);
        if was_dedicated_en {
            if let Some(ref mut commit) = res.commit {
                apply_dedicated_english_case(&raw_typed, commit);
            }
        }
        Self::from_key_result(active, res, !was_dedicated_en)
    }

    pub fn set_dedicated_english(&self, enabled: bool) -> EngineResponse {
        let mut guard = match self.active.lock() {
            Ok(g) => g,
            Err(_) => return EngineResponse::err("engine mutex poisoned"),
        };
        let Some(active) = guard.as_mut() else {
            return EngineResponse::err("engine not initialized");
        };
        active.session.set_dedicated_english(enabled);
        EngineResponse::ok(true, None, Self::snapshot_dto(active))
    }

    /// 显式进入本地轻量模式：`expression`/`v`（数字转换）或 `chaizi`/`c`（拆字反查）。
    pub fn enter_local_mode(&self, mode: &str) -> EngineResponse {
        let entry_byte = match mode {
            "expression" | "v" => b'V',
            "chaizi" | "c" => b'C',
            _ => return EngineResponse::err(format!("unsupported local mode: {mode}")),
        };
        let mut guard = match self.active.lock() {
            Ok(g) => g,
            Err(_) => return EngineResponse::err("engine mutex poisoned"),
        };
        let Some(active) = guard.as_mut() else {
            return EngineResponse::err("engine not initialized");
        };
        active.session.command(Command::Cancel);
        active.session.set_dedicated_english(false);
        active.session.set_key_touch(None);
        let res = active.session.character(entry_byte, true);
        Self::from_key_result(active, res, false)
    }

    /// 同步本地通讯录姓名列表（JSON 字符串数组，仅含姓名，不含任何联系方式）。
    pub fn sync_contacts(&self, names_json: &str) -> EngineResponse {
        let names: Vec<String> = match serde_json::from_str(names_json) {
            Ok(list) => list,
            Err(e) => return EngineResponse::err(format!("invalid contacts JSON: {e}")),
        };
        let mut guard = match self.active.lock() {
            Ok(g) => g,
            Err(_) => return EngineResponse::err("engine mutex poisoned"),
        };
        let Some(active) = guard.as_mut() else {
            return EngineResponse::err("engine not initialized");
        };
        let count = active.contacts.sync_names(names);
        EngineResponse::ok(true, Some(count.to_string()), Self::snapshot_dto(active))
    }

    /// 清空本地通讯录姓名缓存与词频记录。
    pub fn clear_contacts(&self) -> EngineResponse {
        let mut guard = match self.active.lock() {
            Ok(g) => g,
            Err(_) => return EngineResponse::err("engine mutex poisoned"),
        };
        let Some(active) = guard.as_mut() else {
            return EngineResponse::err("engine not initialized");
        };
        active.contacts.clear();
        EngineResponse::ok(true, None, Self::snapshot_dto(active))
    }

    pub fn reset_context(&self) -> EngineResponse {
        let mut guard = match self.active.lock() {
            Ok(g) => g,
            Err(_) => return EngineResponse::err("engine mutex poisoned"),
        };
        let Some(active) = guard.as_mut() else {
            return EngineResponse::err("engine not initialized");
        };
        active.session.reset_context();
        msime_engine::flush_personal_learning();
        EngineResponse::ok(true, None, Self::snapshot_dto(active))
    }

    pub fn get_state(&self) -> EngineResponse {
        let mut guard = match self.active.lock() {
            Ok(g) => g,
            Err(_) => return EngineResponse::err("engine mutex poisoned"),
        };
        let Some(active) = guard.as_mut() else {
            return EngineResponse::err("engine not initialized");
        };
        EngineResponse::ok(true, None, Self::snapshot_dto(active))
    }

    /// Flush SQLite journal and copy `msime_user.db` to `dest_path` for backup.
    pub fn export_user_dictionary(&self, dest_path: &str) -> EngineResponse {
        let mut guard = match self.active.lock() {
            Ok(g) => g,
            Err(_) => return EngineResponse::err("engine mutex poisoned"),
        };
        let Some(active) = guard.as_mut() else {
            return EngineResponse::err("engine not initialized");
        };
        msime_engine::flush_personal_learning();
        let journal = active.paths.user(msime_engine::assets::USER_JOURNAL);
        if !journal.is_file() {
            return EngineResponse::err("尚未产生个人词库记录");
        }
        if let Err(e) = fs::copy(&journal, dest_path) {
            return EngineResponse::err(format!("导出失败: {e}"));
        }
        EngineResponse::ok(true, None, Self::snapshot_dto(active))
    }

    /// Replace `msime_user.db` from `src_path` and replay learned words into the active generation.
    pub fn import_user_dictionary(&self, src_path: &str) -> EngineResponse {
        let mut guard = match self.active.lock() {
            Ok(g) => g,
            Err(_) => return EngineResponse::err("engine mutex poisoned"),
        };
        let (res_path, user_path, cache_path, content_id, cfg, prev_geom, prev_s2t) =
            match guard.as_ref() {
                Some(a) => (
                    a.resources_dir.clone(),
                    a.user_data_dir.clone(),
                    a.cache_dir.clone(),
                    a.content_id.clone(),
                    a.config.clone(),
                    a.geometry.clone(),
                    a.s2t.clone(),
                ),
                None => return EngineResponse::err("engine not initialized"),
            };

        // Close session and cached SQLite handles before replacing the journal file.
        *guard = None;
        msime_engine::flush_personal_learning();
        msime_engine::close_cached_databases();

        let journal_dest = user_path.join(msime_engine::assets::USER_JOURNAL);
        if let Err(e) = fs::copy(src_path, &journal_dest) {
            return EngineResponse::err(format!("导入词库失败: {e}"));
        }

        // Remove the staged generation directory so prepare_runtime_paths_for replays the imported journal cleanly.
        let gen_dir = user_path.join("dictionaries").join(&content_id);
        let _ = fs::remove_dir_all(&gen_dir);

        let paths = match prepare_runtime_paths_for(
            &res_path,
            &user_path,
            &cache_path,
            &content_id,
            Self::enabled_schemes(),
        ) {
            Ok(p) => p,
            Err(e) => return EngineResponse::err(format!("重放用户词库失败: {e}")),
        };
        let access = match DictionaryAccess::try_session(&paths.user_data, &paths.dictionaries) {
            Ok(Some(a)) => a,
            Ok(None) => return EngineResponse::err("dictionaries are being maintained"),
            Err(e) => return EngineResponse::err(format!("dictionary access error: {e}")),
        };
        let opts = Self::build_session_options(paths.clone(), &user_path, &cfg);
        let mut session = match Session::new(opts) {
            Ok(s) => s,
            Err(e) => return EngineResponse::err(format!("session creation failed: {e}")),
        };
        if cfg.touch_correction {
            session.set_key_geometry(prev_geom.clone());
        }
        let main_db = paths.dictionary(msime_engine::assets::MAIN_DICTIONARY);
        let mixed_lexicon = MixedLexiconStore::load(&user_path, &cfg.scheme, &cfg.shuangpin_profile);
        let misread_lexicon = MisreadLexiconStore::build(&cfg.scheme, &cfg.shuangpin_profile);
        let shuangpin_jianpin = ShuangpinJianpinStore::new(main_db.clone(), &cfg.shuangpin_profile);
        let contacts = ContactsLexiconStore::load(
            &user_path,
            &main_db,
            &cfg.scheme,
            &cfg.shuangpin_profile,
            cfg.contacts_enabled,
        );
        let mut active = ActiveEngine {
            session,
            _access: access,
            paths,
            resources_dir: res_path,
            user_data_dir: user_path,
            cache_dir: cache_path,
            content_id,
            config: cfg,
            geometry: prev_geom,
            mixed_lexicon,
            misread_lexicon,
            s2t: prev_s2t,
            shuangpin_jianpin,
            contacts,
        };
        let state = Self::snapshot_dto(&mut active);
        *guard = Some(active);
        EngineResponse::ok(true, None, state)
    }

    pub fn shutdown(&self) {
        if let Ok(mut guard) = self.active.lock() {
            *guard = None;
        }
        msime_engine::shutdown();
    }
}

#[cfg(test)]
mod smoke_tests {
    use super::*;

    #[test]
    fn dedicated_english_case_alignment() {
        let mut w = "google".to_owned();
        apply_dedicated_english_case("G", &mut w);
        assert_eq!(w, "Google");

        let mut w = "google".to_owned();
        apply_dedicated_english_case("Goog", &mut w);
        assert_eq!(w, "Google");

        let mut w = "github".to_owned();
        apply_dedicated_english_case("GitH", &mut w);
        assert_eq!(w, "GitHub");

        let mut w = "apis".to_owned();
        apply_dedicated_english_case("API", &mut w);
        assert_eq!(w, "APIS");

        let mut w = "iPhone".to_owned();
        apply_dedicated_english_case("iphone", &mut w);
        assert_eq!(w, "iPhone");
    }

    /// Runs only when `MSIME_SMOKE_DICT_DIR` is provided (used by CI's weekly upstream
    /// dictionary sync workflow to prove the current Rust engine cleanly opens and queries
    /// newly released upstream dictionaries before committing them).
    #[test]
    fn smoke_test_dictionary_compat_when_env_set() {
        let Ok(res_dir) = std::env::var("MSIME_SMOKE_DICT_DIR") else {
            return;
        };
        if res_dir.trim().is_empty() {
            return;
        }

        let tmp_root = std::env::temp_dir().join("msime-lite-dict-smoke");
        let _ = fs::remove_dir_all(&tmp_root);
        let user_dir = tmp_root.join("user");
        let cache_dir = tmp_root.join("cache");
        fs::create_dir_all(&user_dir).expect("create user_dir");
        fs::create_dir_all(&cache_dir).expect("create cache_dir");

        let mgr = EngineManager::new();
        let init_resp = mgr.init(
            &res_dir,
            user_dir.to_str().expect("utf8 user_dir"),
            cache_dir.to_str().expect("utf8 cache_dir"),
            "smoke-compat",
            "",
        );
        assert!(
            init_resp.ok,
            "Engine failed to open upstream dictionary: {:?}",
            init_resp.error
        );

        let mut last = init_resp;
        for ch in b"nihc" {
            last = mgr.input_char(*ch, false);
            assert!(last.ok, "input_char failed: {:?}", last.error);
        }
        assert!(
            last.state.candidates.iter().any(|c| c.word == "你好"),
            "Expected '你好' in Xiaohe Shuangpin candidates for 'nihc', got: {:?}",
            last.state.candidates
        );

        // Verify Emoji candidate (wwxn -> 微笑 + emoji right after)
        mgr.command(3); // Cancel
        for ch in b"wwxn" {
            last = mgr.input_char(*ch, false);
            assert!(last.ok);
        }
        assert_eq!(
            last.state.candidates.first().map(|c| c.word.as_str()),
            Some("微笑"),
            "Expected '微笑' at #1 for 'wwxn', got: {:?}",
            last.state.candidates
        );
        assert!(
            last.state.candidates.iter().take(4).any(|c| {
                !c.word.chars().any(|ch| ('\u{4E00}'..='\u{9FFF}').contains(&ch))
                    && c.word.chars().any(|ch| ch as u32 >= 0x2600)
            }),
            "Expected an emoji candidate near top for 'wwxn', got: {:?}",
            last.state.candidates
        );

        // Verify mixed English trigger length = 3: 'he' (2 letters) must NOT show 'he', 'hello' must have Chinese #1 & 'hello' #2
        mgr.command(3);
        for ch in b"he" {
            last = mgr.input_char(*ch, false);
            assert!(last.ok);
        }
        assert!(
            !last.state.candidates.iter().any(|c| c.word.eq_ignore_ascii_case("he")),
            "english_min_len=3 must NOT show 'he' for 2-letter input, got: {:?}",
            last.state.candidates
        );
        for ch in b"llo" {
            last = mgr.input_char(*ch, false);
            assert!(last.ok);
        }
        assert!(
            last.state.candidates.len() >= 2
                && !last.state.candidates[0].word.eq_ignore_ascii_case("hello")
                && last.state.candidates[1].word.eq_ignore_ascii_case("hello"),
            "Expected Chinese #1 and 'hello' #2 for 'hello', got: {:?}",
            last.state.candidates
        );

        // Verify mixed English trigger length = 2: 'he' shows Chinese #1 & 'he' #2
        mgr.command(3);
        let cfg2 = serde_json::json!({
            "mixedEnglish": true,
            "englishMinLen": 2,
            "mixedEmoji": true
        })
        .to_string();
        assert!(mgr.reconfigure(&cfg2).ok);
        for ch in b"he" {
            last = mgr.input_char(*ch, false);
            assert!(last.ok);
        }
        assert!(
            last.state.candidates.len() >= 2
                && !last.state.candidates[0].word.eq_ignore_ascii_case("he")
                && last.state.candidates[1].word.eq_ignore_ascii_case("he"),
            "Expected Chinese #1 and 'he' #2 for 'he' with englishMinLen=2, got: {:?}",
            last.state.candidates
        );

        // Verify dedicated/temporary English case alignment:
        // 1) 'Hell' -> capitalized 'Hello' candidate & commit
        mgr.command(3);
        assert!(mgr.set_dedicated_english(true).ok);
        for ch in b"Hell" {
            last = mgr.input_char(*ch, false);
            assert!(last.ok);
        }
        assert!(
            last.state.candidates.iter().any(|c| c.word == "Hello"),
            "Expected capitalized 'Hello' in dedicated English candidates for 'Hell', got: {:?}",
            last.state.candidates
        );
        let hello_idx = last
            .state
            .candidates
            .iter()
            .find(|c| c.word == "Hello")
            .unwrap()
            .index;
        let committed = mgr.select_candidate(hello_idx);
        assert_eq!(committed.commit.as_deref(), Some("Hello"));

        // 2) Single uppercase letter 'X' -> slot #1 is 'X', Space commits 'X'
        last = mgr.input_char(b'X', false);
        assert_eq!(
            last.state.candidates.first().map(|c| c.word.as_str()),
            Some("X"),
            "Expected single letter 'X' at #1, got: {:?}",
            last.state.candidates
        );
        let committed_x = mgr.command(1); // CommitCandidate
        assert_eq!(committed_x.commit.as_deref(), Some("X"));

        // 3) All-caps 'HELLO' -> uppercased candidate & commit
        for ch in b"HELLO" {
            last = mgr.input_char(*ch, false);
            assert!(last.ok);
        }
        assert!(
            last.state
                .candidates
                .first()
                .is_some_and(|c| c.word == "HELLO"),
            "Expected uppercase 'HELLO' at #1 for 'HELLO', got: {:?}",
            last.state.candidates
        );
        let committed_upper = mgr.command(1);
        assert_eq!(committed_upper.commit.as_deref(), Some("HELLO"));
        assert!(mgr.set_dedicated_english(false).ok);

        // Verify mixed CJK-English words (C盘 / UP主) never steal slot #1 by default,
        // and promote to slot #1 after manual selection reaches frequencyTriggerCount (default 2).
        mgr.command(3);
        for ch in b"cpj" {
            last = mgr.input_char(*ch, false);
            assert!(last.ok);
        }
        assert!(
            last.state.candidates.len() >= 2
                && last.state.candidates[0].word != "C盘"
                && last.state.candidates[1].word == "C盘",
            "Expected Chinese #1 and 'C盘' at #2 for 'cpj' before promotion, got: {:?}",
            last.state.candidates
        );
        let cpan_idx = last.state.candidates[1].index;
        assert_eq!(mgr.select_candidate(cpan_idx).commit.as_deref(), Some("C盘"));

        for ch in b"cpj" {
            last = mgr.input_char(*ch, false);
            assert!(last.ok);
        }
        assert_eq!(last.state.candidates[1].word, "C盘");
        assert_eq!(mgr.select_candidate(cpan_idx).commit.as_deref(), Some("C盘"));

        // After 2 manual selections, 'C盘' promotes to slot #1 and Space commits it
        for ch in b"cpj" {
            last = mgr.input_char(*ch, false);
            assert!(last.ok);
        }
        assert_eq!(
            last.state.candidates.first().map(|c| c.word.as_str()),
            Some("C盘"),
            "Expected 'C盘' promoted to #1 after 2 selections, got: {:?}",
            last.state.candidates
        );
        assert_eq!(mgr.command(1).commit.as_deref(), Some("C盘"));

        // Verify 'upvu' -> 'UP主' at #2 by default (never steals #1)
        for ch in b"upvu" {
            last = mgr.input_char(*ch, false);
            assert!(last.ok);
        }
        assert!(
            last.state.candidates.iter().any(|c| c.word == "UP主")
                && last.state.candidates.first().map(|c| c.word.as_str()) != Some("UP主"),
            "Expected 'UP主' in candidates without stealing #1 for 'upvu', got: {:?}",
            last.state.candidates
        );

        // Verify 2-letter lowercase Shuangpin guardrail: 'isxn' (重新) must NOT produce noisy 'is新'
        mgr.command(3);
        for ch in b"isxn" {
            last = mgr.input_char(*ch, false);
            assert!(last.ok);
        }
        assert!(
            !last
                .state
                .candidates
                .iter()
                .any(|c| c.word.to_ascii_lowercase().starts_with("is")),
            "Expected no noisy 2-letter 'is*' multilingual candidate for 'isxn', got: {:?}",
            last.state.candidates
        );

        // 验证 V 模式（中文数字/大写金额、日期农历、单位换算，且禁止纯算式运算）
        let v_enter = mgr.enter_local_mode("expression");
        assert!(v_enter.ok && v_enter.state.local_mode == "expression");
        for ch in b"123" {
            last = mgr.input_char(*ch, false);
            assert!(last.ok);
        }
        assert!(
            last.state.candidates.iter().any(|c| c.word == "壹佰贰拾叁元整"),
            "Expected uppercase amount in V mode for '123', got: {:?}",
            last.state.candidates
        );
        // 算式运算符 '+' 应被拦截，不进入算式计算
        let rejected_plus = mgr.input_char(b'+', false);
        assert!(!rejected_plus.handled);

        // V 模式日期与农历
        mgr.enter_local_mode("expression");
        for ch in b"2026.10.1" {
            last = mgr.input_char(*ch, false);
            assert!(last.ok);
        }
        assert!(
            last.state.candidates.iter().any(|c| c.word == "2026年10月1日")
                && last.state.candidates.iter().any(|c| c.word.contains("年") && c.word.contains("月")),
            "Expected date/lunar rows in V mode for '2026.10.1', got: {:?}",
            last.state.candidates
        );

        // V 模式单位换算
        mgr.enter_local_mode("expression");
        for ch in b"3jin'g" {
            last = mgr.input_char(*ch, false);
            assert!(last.ok);
        }
        assert!(
            last.state.candidates.iter().any(|c| c.word.contains("1500")),
            "Expected unit conversion '1500' in V mode for \"3jin'g\", got: {:?}",
            last.state.candidates
        );

        // 验证 C 模式（拆字反查 + 读音注释）
        let c_enter = mgr.enter_local_mode("chaizi");
        assert!(c_enter.ok && c_enter.state.local_mode == "chaizi");
        for ch in b"huohuohuo" {
            last = mgr.input_char(*ch, false);
            assert!(last.ok);
        }
        assert!(
            last.state
                .candidates
                .iter()
                .any(|c| c.word == "焱" && !c.annotation.is_empty()),
            "Expected '焱' with reading annotation in C mode, got: {:?}",
            last.state.candidates
        );

        // 验证简繁切换（存在 OpenCC 词表时验证实际繁体输出）
        if Path::new(&res_dir).join("opencc/STCharacters.txt").is_file() {
            let cfg_trad = serde_json::json!({
                "traditionalChinese": true,
                "mixedCjkEnglish": true
            })
            .to_string();
            assert!(mgr.reconfigure(&cfg_trad).ok);
            for ch in b"favj" {
                last = mgr.input_char(*ch, false);
                assert!(last.ok);
            }
            assert!(
                last.state.candidates.iter().any(|c| c.word == "發展"),
                "Expected traditional '發展' for 'favj', got: {:?}",
                last.state.candidates
            );
            let dev_idx = last
                .state
                .candidates
                .iter()
                .find(|c| c.word == "發展")
                .unwrap()
                .index;
            assert_eq!(mgr.select_candidate(dev_idx).commit.as_deref(), Some("發展"));

            // V 模式大写金额也随繁体开关转换（123 -> 壹佰貳拾叄元整）
            mgr.enter_local_mode("expression");
            for ch in b"123" {
                last = mgr.input_char(*ch, false);
                assert!(last.ok);
            }
            assert!(
                last.state.candidates.iter().any(|c| c.word == "壹佰貳拾叄元整"),
                "Expected traditional amount '壹佰貳拾叄元整', got: {:?}",
                last.state.candidates
            );
        }

        // 验证双拼三/四字词语简拼（同时支持 zmhu 与 zmhs，且不破坏合法双拼词 nihc）
        let cfg_sp = serde_json::json!({
            "scheme": "shuangpin",
            "shuangpinProfile": "xiaohe",
            "shuangpinJianpin": true,
            "contactsEnabled": true
        })
        .to_string();
        assert!(mgr.reconfigure(&cfg_sp).ok);
        for code in ["zmhu", "zmhs"] {
            mgr.command(3);
            for ch in code.as_bytes() {
                last = mgr.input_char(*ch, false);
                assert!(last.ok);
            }
            assert!(
                last.state.candidates.iter().take(4).any(|c| c.word == "怎么回事"),
                "Expected '怎么回事' in top Shuangpin jianpin candidates for {code}, got: {:?}",
                last.state.candidates
            );
        }
        mgr.command(3);
        for ch in b"nihc" {
            last = mgr.input_char(*ch, false);
            assert!(last.ok);
        }
        assert_eq!(
            last.state.candidates.first().map(|c| c.word.as_str()),
            Some("你好"),
            "Valid 2-char Shuangpin 'nihc' must keep '你好' at #1"
        );

        // 验证通讯录姓名词库（同步、命中与清空）
        mgr.command(3);
        let sync_resp = mgr.sync_contacts(r#"["张三","王小明"]"#);
        assert!(sync_resp.ok && sync_resp.commit.as_deref() == Some("2"));
        for ch in b"vhsj" {
            last = mgr.input_char(*ch, false);
            assert!(last.ok);
        }
        assert!(
            last.state.candidates.iter().any(|c| c.word == "张三"),
            "Expected synced contact '张三' for Xiaohe 'vhsj', got: {:?}",
            last.state.candidates
        );
        mgr.command(3);
        assert!(mgr.clear_contacts().ok);
        for ch in b"vhsj" {
            last = mgr.input_char(*ch, false);
            assert!(last.ok);
        }
        assert!(
            !last.state.candidates.iter().any(|c| c.annotation == "联系人"),
            "Expected no contact candidates after clear_contacts"
        );

        // 验证候选词符号联想（等于 -> =、大于 -> > ≥、小于 -> < ≤、一 -> ①）及与 Emoji 开关相互独立
        let cfg_sym = serde_json::json!({
            "scheme": "shuangpin",
            "shuangpinProfile": "xiaohe",
            "mixedEmoji": false,
            "mixedSymbol": true
        })
        .to_string();
        assert!(mgr.reconfigure(&cfg_sym).ok);
        // 等于 (dgyu) -> 包含 = 与 ＝
        mgr.command(3);
        for ch in b"dgyu" {
            last = mgr.input_char(*ch, false);
            assert!(last.ok);
        }
        assert!(
            last.state.candidates.iter().take(6).any(|c| c.word == "="),
            "Expected '=' in top 6 candidates for 'dgyu', got: {:?}",
            last.state.candidates
        );
        // 大于 (dayu) -> 同时包含 > 与 ≥，且 ≥ 可正常上屏
        mgr.command(3);
        for ch in b"dayu" {
            last = mgr.input_char(*ch, false);
            assert!(last.ok);
        }
        assert!(
            last.state.candidates.iter().take(8).any(|c| c.word == ">")
                && last.state.candidates.iter().take(8).any(|c| c.word == "≥"),
            "Expected '>' and '≥' in top 8 candidates for 'dayu', got: {:?}",
            last.state.candidates
        );
        let ge_idx = last
            .state
            .candidates
            .iter()
            .find(|c| c.word == "≥")
            .unwrap()
            .index;
        assert_eq!(mgr.select_candidate(ge_idx).commit.as_deref(), Some("≥"));
        // 小于 (xnyu) -> 同时包含 < 与 ≤
        for ch in b"xnyu" {
            last = mgr.input_char(*ch, false);
            assert!(last.ok);
        }
        assert!(
            last.state.candidates.iter().take(8).any(|c| c.word == "<")
                && last.state.candidates.iter().take(8).any(|c| c.word == "≤"),
            "Expected '<' and '≤' in top 8 candidates for 'xnyu', got: {:?}",
            last.state.candidates
        );
        // 单音节 加 (jx) -> 包含 +，且不抢占第 1 位
        mgr.command(3);
        for ch in b"jx" {
            last = mgr.input_char(*ch, false);
            assert!(last.ok);
        }
        assert!(
            last.state.candidates.first().map(|c| c.word.as_str()) != Some("+")
                && last.state.candidates.iter().take(8).any(|c| c.word == "+"),
            "Expected '+' in top 8 without stealing #1 for 'jx', got: {:?}",
            last.state.candidates
        );
        // 一 (yi) -> 包含 ①，且不抢占第 1 位
        mgr.command(3);
        for ch in b"yi" {
            last = mgr.input_char(*ch, false);
            assert!(last.ok);
        }
        assert!(
            last.state.candidates.first().map(|c| c.word.as_str()) != Some("①")
                && last.state.candidates.iter().take(8).any(|c| c.word == "①"),
            "Expected '①' in top 8 without stealing #1 for 'yi', got: {:?}",
            last.state.candidates
        );
        // mixedEmoji=false 时 微笑 (wwxn) 不出 Emoji
        mgr.command(3);
        for ch in b"wwxn" {
            last = mgr.input_char(*ch, false);
            assert!(last.ok);
        }
        assert!(
            !last.state.candidates.iter().take(4).any(|c| {
                !c.word.chars().any(|ch| ('\u{4E00}'..='\u{9FFF}').contains(&ch))
                    && c.word.chars().any(|ch| ch as u32 >= 0x2600)
            }),
            "mixedEmoji=false must NOT emit emoji for 'wwxn', got: {:?}",
            last.state.candidates
        );
        // mixedSymbol=false, mixedEmoji=true 时 大于 不出 > / ≥，而 微笑 仍出 Emoji
        let cfg_nosym = serde_json::json!({
            "scheme": "shuangpin",
            "shuangpinProfile": "xiaohe",
            "mixedEmoji": true,
            "mixedSymbol": false
        })
        .to_string();
        assert!(mgr.reconfigure(&cfg_nosym).ok);
        for ch in b"dayu" {
            last = mgr.input_char(*ch, false);
            assert!(last.ok);
        }
        assert!(
            !last
                .state
                .candidates
                .iter()
                .any(|c| c.word == ">" || c.word == "≥"),
            "mixedSymbol=false must NOT emit '>' or '≥' for 'dayu', got: {:?}",
            last.state.candidates
        );
        mgr.command(3);
        for ch in b"wwxn" {
            last = mgr.input_char(*ch, false);
            assert!(last.ok);
        }
        assert!(
            last.state.candidates.iter().take(4).any(|c| {
                !c.word.chars().any(|ch| ('\u{4E00}'..='\u{9FFF}').contains(&ch))
                    && c.word.chars().any(|ch| ch as u32 >= 0x2600)
            }),
            "mixedEmoji=true must still emit emoji when mixedSymbol=false, got: {:?}",
            last.state.candidates
        );

        // 验证常见误读拼音纠错（tgmj -> 藤蔓(wàn)，上屏仅藤蔓；faxn -> 发小 #1，发酵(jiào) #2）
        let cfg_misread = serde_json::json!({
            "scheme": "shuangpin",
            "shuangpinProfile": "xiaohe",
            "misreadCorrection": true,
            "mixedCjkEnglish": true
        })
        .to_string();
        assert!(mgr.reconfigure(&cfg_misread).ok);
        for ch in b"tgmj" {
            last = mgr.input_char(*ch, false);
            assert!(last.ok);
        }
        assert!(
            last.state.candidates.iter().take(2).any(|c| c.word == "藤蔓" && c.display_text == "藤蔓(wàn)"),
            "Expected '藤蔓(wàn)' in top 2 for Xiaohe 'tgmj', got: {:?}",
            last.state.candidates
        );
        let tm_idx = last
            .state
            .candidates
            .iter()
            .find(|c| c.word == "藤蔓")
            .unwrap()
            .index;
        assert_eq!(mgr.select_candidate(tm_idx).commit.as_deref(), Some("藤蔓"));

        for ch in b"faxn" {
            last = mgr.input_char(*ch, false);
            assert!(last.ok);
        }
        assert!(
            last.state.candidates.iter().take(3).any(|c| c.word == "发酵" && c.display_text == "发酵(jiào)"),
            "Expected '发酵(jiào)' in top 3 for Xiaohe 'faxn', got: {:?}",
            last.state.candidates
        );

        // 关闭 misreadCorrection 后不再出现误读纠错项
        let cfg_no_misread = serde_json::json!({
            "scheme": "shuangpin",
            "shuangpinProfile": "xiaohe",
            "misreadCorrection": false
        })
        .to_string();
        assert!(mgr.reconfigure(&cfg_no_misread).ok);
        for ch in b"tgmj" {
            last = mgr.input_char(*ch, false);
            assert!(last.ok);
        }
        assert!(
            !last.state.candidates.iter().any(|c| c.display_text == "藤蔓(wàn)"),
            "misreadCorrection=false must not emit misread candidates"
        );

        // 验证英数混合词（ipv -> IPv4/IPv6 + raw_alnum_join_hint=true，web -> Web3，nihc -> raw_alnum_join_hint=false）
        mgr.command(3);
        for ch in b"ipv" {
            last = mgr.input_char(*ch, false);
            assert!(last.ok);
        }
        assert!(
            last.state.raw_alnum_join_hint
                && last.state.candidates.iter().any(|c| c.word == "IPv4")
                && last.state.candidates.iter().any(|c| c.word == "IPv6"),
            "Expected IPv4/IPv6 and raw_alnum_join_hint=true for 'ipv', got: {:?}",
            last.state
        );
        mgr.command(3);
        for ch in b"web" {
            last = mgr.input_char(*ch, false);
            assert!(last.ok);
        }
        assert!(
            last.state.raw_alnum_join_hint && last.state.candidates.iter().any(|c| c.word == "Web3"),
            "Expected Web3 and raw_alnum_join_hint=true for 'web', got: {:?}",
            last.state
        );
        mgr.command(3);
        for ch in b"nihc" {
            last = mgr.input_char(*ch, false);
            assert!(last.ok);
        }
        assert!(
            !last.state.raw_alnum_join_hint,
            "Expected raw_alnum_join_hint=false for valid Shuangpin 'nihc'"
        );

        mgr.shutdown();
        let _ = fs::remove_dir_all(&tmp_root);
    }
}
