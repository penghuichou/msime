// MSIME Lite - Pure-Rust engine bridge wrapping `msime-engine`.
// Licensed under GPL-3.0-only.

use std::fs;
use std::path::{Path, PathBuf};
use std::sync::Mutex;

use msime_engine::{
    prepare_runtime_paths_for, CandidateEdge, Command, DictionaryAccess, FuzzyPinyinOptions,
    KeyResult, RuntimePaths, SchemeSet, SchemeType, SentenceAssociationOptions, Session,
    SessionOptions, ShuangpinHelpcodeModes, ShuangpinProfileKind,
};
use serde::{Deserialize, Serialize};

const MAX_CANDIDATES: usize = 48;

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
        opts.autocorrect_types = if cfg.autocorrect {
            msime_engine::request_autocorrect_mask(true, true)
        } else {
            0
        };
        // Keep word lattice sentence decoding enabled, but disable heavy neural models.
        opts.sentence_association = SentenceAssociationOptions {
            word_lattice: true,
            neural_keyboard: false,
            ..SentenceAssociationOptions::default()
        };
        opts.next_word_prediction = true;
        opts.first_page_rows = 8;
        opts
    }

    fn snapshot_dto(session: &Session, show_helpcode_hint: bool) -> EngineStateDto {
        let snap = session.display_snapshot();
        let composing = !snap.preedit.is_empty() || !snap.editing_text.is_empty();
        let candidates = snap
            .candidates
            .iter()
            .enumerate()
            .take(MAX_CANDIDATES)
            .map(|(idx, item)| {
                let ann = if show_helpcode_hint {
                    snap.candidate_annotations
                        .get(idx)
                        .map(|s| s.to_ascii_lowercase())
                        .unwrap_or_default()
                } else {
                    String::new()
                };
                CandidateDto {
                    index: idx,
                    word: item.word.to_string(),
                    annotation: ann,
                }
            })
            .collect();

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
        show_helpcode_hint: bool,
    ) -> EngineResponse {
        EngineResponse::ok(
            result.handled,
            result.commit,
            Self::snapshot_dto(session, show_helpcode_hint),
        )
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
        let session = match Session::new(opts) {
            Ok(s) => s,
            Err(e) => return EngineResponse::err(format!("session creation failed: {e}")),
        };

        let state = Self::snapshot_dto(&session, cfg.show_helpcode_hint);
        *guard = Some(ActiveEngine {
            session,
            _access: access,
            paths,
            resources_dir: res_path,
            user_data_dir: user_path,
            cache_dir: cache_path,
            content_id: content_id.to_owned(),
            config: cfg,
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

        let (res_path, user_path, cache_path, content_id, prev_english) = match guard.as_ref() {
            Some(a) => (
                a.resources_dir.clone(),
                a.user_data_dir.clone(),
                a.cache_dir.clone(),
                a.content_id.clone(),
                a.session.display_snapshot().dedicated_english,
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

        let state = Self::snapshot_dto(&session, cfg.show_helpcode_hint);
        *guard = Some(ActiveEngine {
            session,
            _access: access,
            paths,
            resources_dir: res_path,
            user_data_dir: user_path,
            cache_dir: cache_path,
            content_id,
            config: cfg,
        });

        EngineResponse::ok(true, None, state)
    }

    pub fn input_char(&self, ch: u8, shift_only: bool) -> EngineResponse {
        let mut guard = match self.active.lock() {
            Ok(g) => g,
            Err(_) => return EngineResponse::err("engine mutex poisoned"),
        };
        let Some(active) = guard.as_mut() else {
            return EngineResponse::err("engine not initialized");
        };
        let res = active.session.character(ch, shift_only);
        Self::from_key_result(&active.session, res, active.config.show_helpcode_hint)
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
        Self::from_key_result(&active.session, res, active.config.show_helpcode_hint)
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
        let res = active.session.command(cmd);
        Self::from_key_result(&active.session, res, active.config.show_helpcode_hint)
    }

    pub fn select_candidate(&self, index: usize) -> EngineResponse {
        let mut guard = match self.active.lock() {
            Ok(g) => g,
            Err(_) => return EngineResponse::err("engine mutex poisoned"),
        };
        let Some(active) = guard.as_mut() else {
            return EngineResponse::err("engine not initialized");
        };
        let res = active.session.select(index);
        Self::from_key_result(&active.session, res, active.config.show_helpcode_hint)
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
        Self::from_key_result(&active.session, res, active.config.show_helpcode_hint)
    }

    pub fn finish_composition(&self) -> EngineResponse {
        let mut guard = match self.active.lock() {
            Ok(g) => g,
            Err(_) => return EngineResponse::err("engine mutex poisoned"),
        };
        let Some(active) = guard.as_mut() else {
            return EngineResponse::err("engine not initialized");
        };
        let res = active.session.finish(0);
        Self::from_key_result(&active.session, res, active.config.show_helpcode_hint)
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
            Self::snapshot_dto(&active.session, active.config.show_helpcode_hint),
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
            Self::snapshot_dto(&active.session, active.config.show_helpcode_hint),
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
            Self::snapshot_dto(&active.session, active.config.show_helpcode_hint),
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
            Self::snapshot_dto(&active.session, active.config.show_helpcode_hint),
        )
    }

    /// Replace `msime_user.db` from `src_path` and replay learned words into the active generation.
    pub fn import_user_dictionary(&self, src_path: &str) -> EngineResponse {
        let mut guard = match self.active.lock() {
            Ok(g) => g,
            Err(_) => return EngineResponse::err("engine mutex poisoned"),
        };
        let (res_path, user_path, cache_path, content_id, cfg) = match guard.as_ref() {
            Some(a) => (
                a.resources_dir.clone(),
                a.user_data_dir.clone(),
                a.cache_dir.clone(),
                a.content_id.clone(),
                a.config.clone(),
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
        let session = match Session::new(opts) {
            Ok(s) => s,
            Err(e) => return EngineResponse::err(format!("session creation failed: {e}")),
        };
        let state = Self::snapshot_dto(&session, cfg.show_helpcode_hint);
        *guard = Some(ActiveEngine {
            session,
            _access: access,
            paths,
            resources_dir: res_path,
            user_data_dir: user_path,
            cache_dir: cache_path,
            content_id,
            config: cfg,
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

        mgr.shutdown();
        let _ = fs::remove_dir_all(&tmp_root);
    }
}
