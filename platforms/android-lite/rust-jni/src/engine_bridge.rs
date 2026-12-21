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
    FrequencyAdjustmentOptions, FuzzyPinyinOptions, KeyResult, MixedExpressiveOptions,
    RuntimePaths, SchemeSet, SchemeType, SentenceAssociationOptions, Session, SessionOptions,
    ShuangpinHelpcodeModes, ShuangpinProfileKind,
};
use serde::{Deserialize, Serialize};

use crate::mixed_lexicon::{MixedLexiconStore, MIXED_LEXICON_INDEX_BASE};

const MAX_CANDIDATES: usize = 120;
const RAW_CANDIDATE_INDEX: usize = 999_999;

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
        }
    }
}

#[derive(Debug, Clone, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct CandidateDto {
    pub index: usize,
    pub word: String,
    pub annotation: String,
}

#[derive(Debug, Clone, Serialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct EngineStateDto {
    pub composing: bool,
    pub preedit: String,
    pub editing_text: String,
    pub dedicated_english: bool,
    pub scheme: String,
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
        // Mixed Emoji, English & guarded CJK-English multilingual sentence decoding in Chinese mode
        opts.mixed_candidates = cfg.mixed_emoji || cfg.mixed_english || cfg.mixed_cjk_english;
        opts.english = EnglishInputOptions {
            mixed_candidates: cfg.mixed_english,
            minimum_prefix: cfg.english_min_len.clamp(1, 8),
            first_page_count: 1,
        };
        opts.expressive = MixedExpressiveOptions {
            emoji_candidates: cfg.mixed_emoji,
            kaomoji_candidates: false,
            symbol_candidates: false,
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
        opts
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
    ) -> Vec<CandidateDto> {
        let dedicated_en = snap.dedicated_english;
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
                if !dedicated_en && source == CandidateSource::Emoji && !cfg.mixed_emoji {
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
                    },
                    source,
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
                            },
                            source: CandidateSource::Generated,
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
                        },
                        source: CandidateSource::Generated,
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

        // Rule 3: 注入高频中英混合词（C盘 / UP主 / B站 / T恤 等）。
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
                    },
                    source: CandidateSource::Multilingual,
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

        rows.into_iter()
            .take(MAX_CANDIDATES)
            .map(|r| r.dto)
            .collect()
    }

    fn snapshot_dto(
        session: &Session,
        cfg: &LiteConfig,
        mixed_lexicon: &MixedLexiconStore,
    ) -> EngineStateDto {
        let snap = session.display_snapshot();
        let composing = !snap.preedit.is_empty() || !snap.editing_text.is_empty();
        let candidates = Self::display_candidates(&snap, cfg, mixed_lexicon);

        EngineStateDto {
            composing,
            preedit: snap.preedit,
            editing_text: snap.editing_text,
            dedicated_english: snap.dedicated_english,
            scheme: snap.scheme.name().to_owned(),
            candidates,
        }
    }

    fn from_key_result(
        session: &Session,
        result: KeyResult,
        cfg: &LiteConfig,
        mixed_lexicon: &MixedLexiconStore,
    ) -> EngineResponse {
        EngineResponse::ok(
            result.handled,
            result.commit,
            Self::snapshot_dto(session, cfg, mixed_lexicon),
        )
    }

    fn is_mixed_lexicon_index(index: usize) -> bool {
        index >= MIXED_LEXICON_INDEX_BASE && index < RAW_CANDIDATE_INDEX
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

        let mixed_lexicon = MixedLexiconStore::load(&user_path, &cfg.scheme, &cfg.shuangpin_profile);
        let state = Self::snapshot_dto(&session, &cfg, &mixed_lexicon);
        *guard = Some(ActiveEngine {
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
        });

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

        let (res_path, user_path, cache_path, content_id, prev_english, prev_geom) = match guard.as_ref() {
            Some(a) => (
                a.resources_dir.clone(),
                a.user_data_dir.clone(),
                a.cache_dir.clone(),
                a.content_id.clone(),
                a.session.display_snapshot().dedicated_english,
                a.geometry.clone(),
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

        let mixed_lexicon = MixedLexiconStore::load(&user_path, &cfg.scheme, &cfg.shuangpin_profile);
        let state = Self::snapshot_dto(&session, &cfg, &mixed_lexicon);
        *guard = Some(ActiveEngine {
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
        });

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
        if active.config.touch_correction && x.is_finite() && y.is_finite() && x >= 0.0 && y >= 0.0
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
        Self::from_key_result(&active.session, res, &active.config, &active.mixed_lexicon)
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
        EngineResponse::ok(
            true,
            None,
            Self::snapshot_dto(&active.session, &active.config, &active.mixed_lexicon),
        )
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
            return EngineResponse::ok(
                ok,
                None,
                Self::snapshot_dto(&active.session, &active.config, &active.mixed_lexicon),
            );
        }
        let res = active.session.pin(index);
        Self::from_key_result(&active.session, res, &active.config, &active.mixed_lexicon)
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
            return EngineResponse::ok(
                ok,
                None,
                Self::snapshot_dto(&active.session, &active.config, &active.mixed_lexicon),
            );
        }
        let res = active.session.remove(index);
        Self::from_key_result(&active.session, res, &active.config, &active.mixed_lexicon)
    }

    pub fn input_punctuation(&self, ch: u8) -> EngineResponse {
        let mut guard = match self.active.lock() {
            Ok(g) => g,
            Err(_) => return EngineResponse::err("engine mutex poisoned"),
        };
        let Some(active) = guard.as_mut() else {
            return EngineResponse::err("engine not initialized");
        };
        let res = active.session.punctuation(ch);
        Self::from_key_result(&active.session, res, &active.config, &active.mixed_lexicon)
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
        if cmd == Command::CommitCandidate {
            let snap = active.session.display_snapshot();
            let displayed = Self::display_candidates(&snap, &active.config, &active.mixed_lexicon);
            if let Some(first) = displayed.first() {
                if Self::is_mixed_lexicon_index(first.index) {
                    if let Some(word) = active
                        .mixed_lexicon
                        .record_selection(first.index, active.config.learning)
                    {
                        active.session.command(Command::Cancel);
                        return EngineResponse::ok(
                            true,
                            Some(word.to_owned()),
                            Self::snapshot_dto(
                                &active.session,
                                &active.config,
                                &active.mixed_lexicon,
                            ),
                        );
                    }
                }
            }
        }
        let mut res = if cmd == Command::CommitCandidate {
            let snap = active.session.display_snapshot();
            let displayed = Self::display_candidates(&snap, &active.config, &active.mixed_lexicon);
            if let Some(first) = displayed.first() {
                if first.index == RAW_CANDIDATE_INDEX {
                    active.session.command(Command::CommitRaw)
                } else {
                    active.session.select(first.index)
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
        Self::from_key_result(&active.session, res, &active.config, &active.mixed_lexicon)
    }

    pub fn select_candidate(&self, index: usize) -> EngineResponse {
        let mut guard = match self.active.lock() {
            Ok(g) => g,
            Err(_) => return EngineResponse::err("engine mutex poisoned"),
        };
        let Some(active) = guard.as_mut() else {
            return EngineResponse::err("engine not initialized");
        };
        if Self::is_mixed_lexicon_index(index) {
            if let Some(word) = active
                .mixed_lexicon
                .record_selection(index, active.config.learning)
            {
                active.session.command(Command::Cancel);
                return EngineResponse::ok(
                    true,
                    Some(word.to_owned()),
                    Self::snapshot_dto(&active.session, &active.config, &active.mixed_lexicon),
                );
            }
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
        Self::from_key_result(&active.session, res, &active.config, &active.mixed_lexicon)
    }

    pub fn select_edge(&self, index: usize, first_char: bool) -> EngineResponse {
        let mut guard = match self.active.lock() {
            Ok(g) => g,
            Err(_) => return EngineResponse::err("engine mutex poisoned"),
        };
        let Some(active) = guard.as_mut() else {
            return EngineResponse::err("engine not initialized");
        };
        let edge = if first_char {
            CandidateEdge::FirstHan
        } else {
            CandidateEdge::LastHan
        };
        let res = active.session.select_edge(index, edge);
        Self::from_key_result(&active.session, res, &active.config, &active.mixed_lexicon)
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
        Self::from_key_result(&active.session, res, &active.config, &active.mixed_lexicon)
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
        EngineResponse::ok(
            true,
            None,
            Self::snapshot_dto(&active.session, &active.config, &active.mixed_lexicon),
        )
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
        EngineResponse::ok(
            true,
            None,
            Self::snapshot_dto(&active.session, &active.config, &active.mixed_lexicon),
        )
    }

    pub fn get_state(&self) -> EngineResponse {
        let guard = match self.active.lock() {
            Ok(g) => g,
            Err(_) => return EngineResponse::err("engine mutex poisoned"),
        };
        let Some(active) = guard.as_ref() else {
            return EngineResponse::err("engine not initialized");
        };
        EngineResponse::ok(
            true,
            None,
            Self::snapshot_dto(&active.session, &active.config, &active.mixed_lexicon),
        )
    }

    /// Flush SQLite journal and copy `msime_user.db` to `dest_path` for backup.
    pub fn export_user_dictionary(&self, dest_path: &str) -> EngineResponse {
        let guard = match self.active.lock() {
            Ok(g) => g,
            Err(_) => return EngineResponse::err("engine mutex poisoned"),
        };
        let Some(active) = guard.as_ref() else {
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
        EngineResponse::ok(
            true,
            None,
            Self::snapshot_dto(&active.session, &active.config, &active.mixed_lexicon),
        )
    }

    /// Replace `msime_user.db` from `src_path` and replay learned words into the active generation.
    pub fn import_user_dictionary(&self, src_path: &str) -> EngineResponse {
        let mut guard = match self.active.lock() {
            Ok(g) => g,
            Err(_) => return EngineResponse::err("engine mutex poisoned"),
        };
        let (res_path, user_path, cache_path, content_id, cfg, prev_geom) = match guard.as_ref() {
            Some(a) => (
                a.resources_dir.clone(),
                a.user_data_dir.clone(),
                a.cache_dir.clone(),
                a.content_id.clone(),
                a.config.clone(),
                a.geometry.clone(),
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
        let mixed_lexicon = MixedLexiconStore::load(&user_path, &cfg.scheme, &cfg.shuangpin_profile);
        let state = Self::snapshot_dto(&session, &cfg, &mixed_lexicon);
        *guard = Some(ActiveEngine {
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
        });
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

        mgr.shutdown();
        let _ = fs::remove_dir_all(&tmp_root);
    }
}
