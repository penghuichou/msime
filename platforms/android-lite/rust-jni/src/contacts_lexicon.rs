// MSIME Lite - 本地通讯录姓名词库（仅保存姓名文本，绝不读取或存储任何联系方式）。
// - 关闭功能时立即清空内存与本地缓存文件，不污染 `msime_user.db`
// - 自动利用主词库 `msime-pinyin.db` 生成全拼、双拼（小鹤/自然码）及三字以上简拼索引
// - 默认不抢高频常用词第 1 位，用户手动选择达到词频阈值或置顶后自然前移至首位

use std::collections::{HashMap, HashSet};
use std::fs;
use std::path::{Path, PathBuf};

use msime_engine::host::encode_shuangpin;
use rusqlite::{Connection, OpenFlags};
use serde::{Deserialize, Serialize};

/// 通讯录姓名虚拟候选索引基址（与混合词表 900_000、简拼 920_000、RAW 999_999 隔离）。
pub const CONTACTS_INDEX_BASE: usize = 940_000;
const NAMES_FILE_NAME: &str = "contacts_names.json";
const FREQ_FILE_NAME: &str = "contacts_freq.json";
const MAX_CONTACTS: usize = 1000;

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
struct ContactFreqData {
    #[serde(default)]
    counts: HashMap<String, u32>,
    #[serde(default)]
    pinned: HashSet<String>,
    #[serde(default)]
    removed: HashSet<String>,
}

#[derive(Debug, Clone)]
pub struct ContactMatch {
    pub virtual_index: usize,
    pub name: String,
    pub promoted_to_first: bool,
    pub exact_full_spelling: bool,
}

pub struct ContactsLexiconStore {
    user_data_dir: PathBuf,
    main_db_path: PathBuf,
    scheme: String,
    shuangpin_profile: String,
    names: Vec<String>,
    /// 全拼或双拼完整编码 -> 姓名索引列表
    full_code_map: HashMap<String, Vec<usize>>,
    /// 三字及以上姓名的简拼索引 -> 姓名索引列表
    initial_code_map: HashMap<String, Vec<usize>>,
    freq: ContactFreqData,
}

impl ContactsLexiconStore {
    pub fn load(
        user_data_dir: &Path,
        main_db_path: &Path,
        scheme: &str,
        shuangpin_profile: &str,
        enabled: bool,
    ) -> Self {
        let mut store = Self {
            user_data_dir: user_data_dir.to_path_buf(),
            main_db_path: main_db_path.to_path_buf(),
            scheme: scheme.to_owned(),
            shuangpin_profile: shuangpin_profile.to_owned(),
            names: Vec::new(),
            full_code_map: HashMap::new(),
            initial_code_map: HashMap::new(),
            freq: ContactFreqData::default(),
        };
        if !enabled {
            return store;
        }
        let names_path = user_data_dir.join(NAMES_FILE_NAME);
        if let Ok(raw) = fs::read_to_string(&names_path) {
            if let Ok(parsed) = serde_json::from_str::<Vec<String>>(&raw) {
                store.names = Self::sanitize_names(parsed);
            }
        }
        let freq_path = user_data_dir.join(FREQ_FILE_NAME);
        if let Ok(raw) = fs::read_to_string(&freq_path) {
            if let Ok(parsed) = serde_json::from_str::<ContactFreqData>(&raw) {
                store.freq = parsed;
            }
        }
        store.rebuild_index();
        store
    }

    pub fn sync_names(&mut self, raw_names: Vec<String>) -> usize {
        self.names = Self::sanitize_names(raw_names);
        let names_path = self.user_data_dir.join(NAMES_FILE_NAME);
        if let Ok(json) = serde_json::to_string(&self.names) {
            let _ = fs::write(names_path, json);
        }
        self.rebuild_index();
        self.names.len()
    }

    /// 关闭开关或撤销权限时彻底清空内存与磁盘缓存文件。
    pub fn clear(&mut self) {
        self.names.clear();
        self.full_code_map.clear();
        self.initial_code_map.clear();
        self.freq = ContactFreqData::default();
        let _ = fs::remove_file(self.user_data_dir.join(NAMES_FILE_NAME));
        let _ = fs::remove_file(self.user_data_dir.join(FREQ_FILE_NAME));
    }

    pub fn count(&self) -> usize {
        self.names.len()
    }

    fn sanitize_names(raw_names: Vec<String>) -> Vec<String> {
        let mut seen = HashSet::new();
        let mut out = Vec::new();
        for raw in raw_names {
            let trimmed = raw.trim();
            let char_len = trimmed.chars().count();
            if !(2..=6).contains(&char_len) {
                continue;
            }
            if !trimmed.chars().all(Self::is_hanzi) {
                continue;
            }
            if seen.insert(trimmed.to_owned()) {
                out.push(trimmed.to_owned());
                if out.len() >= MAX_CONTACTS {
                    break;
                }
            }
        }
        out
    }

    fn is_hanzi(c: char) -> bool {
        let code = c as u32;
        (0x4E00..=0x9FFF).contains(&code)
            || (0x3400..=0x4DBF).contains(&code)
            || (0xF900..=0xFAFF).contains(&code)
    }

    fn rebuild_index(&mut self) {
        self.full_code_map.clear();
        self.initial_code_map.clear();
        if self.names.is_empty() || !self.main_db_path.is_file() {
            return;
        }
        let Ok(conn) = Connection::open_with_flags(
            &self.main_db_path,
            OpenFlags::SQLITE_OPEN_READ_ONLY | OpenFlags::SQLITE_OPEN_NO_MUTEX,
        ) else {
            return;
        };

        let single_map = Self::load_single_hanzi_pinyin(&conn);
        if single_map.is_empty() {
            return;
        }

        let is_shuangpin = self.scheme != "quanpin";
        let profile = self.shuangpin_profile.as_str();

        for (idx, name) in self.names.iter().enumerate() {
            let mut syllables: Vec<&str> = Vec::with_capacity(6);
            let mut all_found = true;
            for ch in name.chars() {
                if let Some(py) = single_map.get(&ch) {
                    syllables.push(py.as_str());
                } else {
                    all_found = false;
                    break;
                }
            }
            if !all_found || syllables.is_empty() {
                continue;
            }

            let joined_qp = syllables.join("'");
            if is_shuangpin {
                if let Some(sp_sep) = encode_shuangpin(&joined_qp, profile) {
                    let sp_flat = sp_sep.replace('\'', "");
                    if !sp_flat.is_empty() {
                        self.full_code_map.entry(sp_flat).or_default().push(idx);
                    }
                    // 3 字及以上姓名同时建立双拼声母与全拼首字母简拼索引
                    if syllables.len() >= 3 {
                        let sp_init: String = sp_sep
                            .split('\'')
                            .filter_map(|s| s.bytes().next().map(|b| b as char))
                            .collect();
                        if sp_init.len() >= 3 {
                            self.initial_code_map.entry(sp_init).or_default().push(idx);
                        }
                    }
                }
            } else {
                let qp_flat = syllables.concat();
                if !qp_flat.is_empty() {
                    self.full_code_map.entry(qp_flat).or_default().push(idx);
                }
            }

            if syllables.len() >= 3 {
                let qp_init: String = syllables
                    .iter()
                    .filter_map(|s| s.bytes().next().map(|b| b as char))
                    .collect();
                if qp_init.len() >= 3 {
                    let bucket = self.initial_code_map.entry(qp_init).or_default();
                    if !bucket.contains(&idx) {
                        bucket.push(idx);
                    }
                }
            }
        }
    }

    /// 一次性从 `tbl_1_a..tbl_1_z` 加载每个常用汉字的最高权重主读音，毫秒级完成数百联系人建索引。
    fn load_single_hanzi_pinyin(conn: &Connection) -> HashMap<char, String> {
        let mut best: HashMap<char, (i64, String)> = HashMap::with_capacity(8192);
        for letter in b'a'..=b'z' {
            let sql = format!(
                "SELECT \"value\", \"key\", \"weight\" FROM \"tbl_1_{}\"",
                letter as char
            );
            let Ok(mut stmt) = conn.prepare(&sql) else {
                continue;
            };
            let Ok(mut rows) = stmt.query([]) else {
                continue;
            };
            while let Ok(Some(row)) = rows.next() {
                let Ok(Some(val)) = row.get::<_, Option<String>>(0) else {
                    continue;
                };
                let mut chars = val.chars();
                let (Some(ch), None) = (chars.next(), chars.next()) else {
                    continue;
                };
                let Ok(Some(key)) = row.get::<_, Option<String>>(1) else {
                    continue;
                };
                let weight = row.get::<_, Option<i64>>(2).ok().flatten().unwrap_or(0);
                match best.get(&ch) {
                    Some((prev_w, _)) if *prev_w >= weight => {}
                    _ => {
                        best.insert(ch, (weight, key));
                    }
                }
            }
        }
        best.into_iter().map(|(ch, (_, py))| (ch, py)).collect()
    }

    pub fn lookup(
        &self,
        raw_lower: &str,
        learning_enabled: bool,
        frequency_mode: &str,
        trigger_count: i32,
    ) -> Vec<ContactMatch> {
        if raw_lower.is_empty() || self.names.is_empty() {
            return Vec::new();
        }
        let trigger = trigger_count.max(1) as u32;
        let allow_freq = learning_enabled && frequency_mode != "disabled";
        let mut seen = HashSet::new();
        let mut out = Vec::new();

        let mut push_bucket = |indices: &[usize], exact_full: bool| {
            for &idx in indices {
                if !seen.insert(idx) {
                    continue;
                }
                let Some(name) = self.names.get(idx) else {
                    continue;
                };
                if self.freq.removed.contains(name) {
                    continue;
                }
                let pinned = self.freq.pinned.contains(name);
                let count = self.freq.counts.get(name).copied().unwrap_or(0);
                let promoted = pinned || (exact_full && allow_freq && count >= trigger);
                out.push(ContactMatch {
                    virtual_index: CONTACTS_INDEX_BASE + idx,
                    name: name.clone(),
                    promoted_to_first: promoted,
                    exact_full_spelling: exact_full,
                });
            }
        };

        if let Some(full) = self.full_code_map.get(raw_lower) {
            push_bucket(full, true);
        }
        if let Some(init) = self.initial_code_map.get(raw_lower) {
            push_bucket(init, false);
        }

        out.sort_by(|a, b| {
            b.promoted_to_first
                .cmp(&a.promoted_to_first)
                .then_with(|| b.exact_full_spelling.cmp(&a.exact_full_spelling))
                .then_with(|| {
                    let ca = self.freq.counts.get(&a.name).copied().unwrap_or(0);
                    let cb = self.freq.counts.get(&b.name).copied().unwrap_or(0);
                    cb.cmp(&ca)
                })
        });
        out.truncate(6);
        out
    }

    pub fn record_selection(&mut self, virtual_index: usize, learning_enabled: bool) -> Option<String> {
        let idx = virtual_index.checked_sub(CONTACTS_INDEX_BASE)?;
        let name = self.names.get(idx)?.clone();
        if learning_enabled {
            let entry = self.freq.counts.entry(name.clone()).or_insert(0);
            *entry = entry.saturating_add(1);
            self.save_freq();
        }
        Some(name)
    }

    pub fn pin(&mut self, virtual_index: usize) -> bool {
        let Some(idx) = virtual_index.checked_sub(CONTACTS_INDEX_BASE) else {
            return false;
        };
        let Some(name) = self.names.get(idx).cloned() else {
            return false;
        };
        self.freq.removed.remove(&name);
        self.freq.pinned.insert(name);
        self.save_freq();
        true
    }

    pub fn remove(&mut self, virtual_index: usize) -> bool {
        let Some(idx) = virtual_index.checked_sub(CONTACTS_INDEX_BASE) else {
            return false;
        };
        let Some(name) = self.names.get(idx).cloned() else {
            return false;
        };
        self.freq.pinned.remove(&name);
        self.freq.counts.remove(&name);
        self.freq.removed.insert(name);
        self.save_freq();
        true
    }

    fn save_freq(&self) {
        let path = self.user_data_dir.join(FREQ_FILE_NAME);
        if let Ok(json) = serde_json::to_string(&self.freq) {
            let _ = fs::write(path, json);
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn indexes_chinese_contact_names_for_shuangpin_and_quanpin_and_clears_cleanly() {
        let dir = tempfile::tempdir().expect("tempdir");
        let db_path = dir.path().join("msime-pinyin.db");
        let conn = Connection::open(&db_path).expect("open db");
        conn.execute_batch(
            "CREATE TABLE tbl_1_z(key TEXT, jp TEXT, value TEXT, weight INTEGER);
             INSERT INTO tbl_1_z VALUES('zhang', 'z', '张', 10000);
             CREATE TABLE tbl_1_s(key TEXT, jp TEXT, value TEXT, weight INTEGER);
             INSERT INTO tbl_1_s VALUES('san', 's', '三', 10000);
             CREATE TABLE tbl_1_w(key TEXT, jp TEXT, value TEXT, weight INTEGER);
             INSERT INTO tbl_1_w VALUES('wang', 'w', '王', 10000);
             CREATE TABLE tbl_1_x(key TEXT, jp TEXT, value TEXT, weight INTEGER);
             INSERT INTO tbl_1_x VALUES('xiao', 'x', '小', 10000);
             CREATE TABLE tbl_1_m(key TEXT, jp TEXT, value TEXT, weight INTEGER);
             INSERT INTO tbl_1_m VALUES('ming', 'm', '明', 10000);",
        )
        .expect("seed db");
        drop(conn);

        let mut store = ContactsLexiconStore::load(dir.path(), &db_path, "shuangpin", "xiaohe", true);
        let synced = store.sync_names(vec![
            "张三".to_owned(),
            "王小明".to_owned(),
            "13800138000".to_owned(),
            "A".to_owned(),
        ]);
        assert_eq!(synced, 2);

        // 小鹤双拼：zhang'san -> vh'sj -> vhsj
        let hits = store.lookup("vhsj", true, "linear", 2);
        assert_eq!(hits.first().map(|m| m.name.as_str()), Some("张三"));
        assert!(!hits[0].promoted_to_first);

        // 三字姓名简拼：王小明 -> wxm
        let init_hits = store.lookup("wxm", true, "linear", 2);
        assert_eq!(init_hits.first().map(|m| m.name.as_str()), Some("王小明"));

        // 清理后内存与磁盘文件全部移除
        store.clear();
        assert_eq!(store.count(), 0);
        assert!(!dir.path().join(NAMES_FILE_NAME).exists());
    }
}
