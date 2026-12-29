// MSIME Lite - 双拼三/四字词语与成语常态简拼查询器。
// 复用主词库 `msime-pinyin.db` 中已有的 `jp` 简拼索引列（零额外词库体积）：
// - 同时兼容双拼声母键（如小鹤/自然码 `zmhu` -> 怎么回事）与全拼首字母习惯（如 `zmhs` -> 怎么回事）
// - 若输入本身是合法 2 字双拼整词，严守双拼词在第 1 位，简拼仅作补充候选；
//   若输入拼不出合法双拼整词，则高频三/四字词直接前移至首位。

use std::collections::HashSet;
use std::path::{Path, PathBuf};

use msime_engine::host::encode_shuangpin;
use rusqlite::{Connection, OpenFlags};

/// 简拼虚拟候选索引基址（与引擎真实索引、混合词表 900_000、联系人 940_000、RAW 999_999 隔离）。
pub const JIANPIN_INDEX_BASE: usize = 920_000;
const MAX_JIANPIN_ROWS: usize = 6;
const SCAN_LIMIT: i64 = 180;

#[derive(Debug, Clone)]
pub struct JianpinMatch {
    pub virtual_index: usize,
    pub word: String,
}

pub struct ShuangpinJianpinStore {
    main_db_path: PathBuf,
    profile: String,
    conn: Option<Connection>,
    last_code: String,
    last_words: Vec<String>,
}

impl ShuangpinJianpinStore {
    pub fn new(main_db_path: PathBuf, profile: &str) -> Self {
        let conn = Self::open_read_only(&main_db_path);
        Self {
            main_db_path,
            profile: profile.to_owned(),
            conn,
            last_code: String::new(),
            last_words: Vec::new(),
        }
    }

    fn open_read_only(path: &Path) -> Option<Connection> {
        if !path.is_file() {
            return None;
        }
        Connection::open_with_flags(
            path,
            OpenFlags::SQLITE_OPEN_READ_ONLY | OpenFlags::SQLITE_OPEN_NO_MUTEX,
        )
        .ok()
    }

    fn connection(&mut self) -> Option<&Connection> {
        if self.conn.is_none() {
            self.conn = Self::open_read_only(&self.main_db_path);
        }
        self.conn.as_ref()
    }

    /// 判断 `code` 是否能被当前双拼方案完整切分成合法的双拼音节（用于决定简拼是否让出第 1 位）。
    /// - 3 字母：前 2 字母为合法双拼音节时，可能是「单字+1位直接辅助码」或「单字+声母」，保守视为已有合法双拼基座。
    /// - 4 字母：前后两对均能解出合法双拼音节（如 `nihc`、`yryu`）时，严守双拼第 1 位。
    pub fn is_valid_shuangpin_base(&self, code: &str) -> bool {
        let bytes = code.as_bytes();
        match bytes.len() {
            3 => Self::is_valid_two_key(&code[..2], &self.profile),
            4 => {
                Self::is_valid_two_key(&code[..2], &self.profile)
                    && Self::is_valid_two_key(&code[2..4], &self.profile)
            }
            _ => false,
        }
    }

    pub fn is_valid_two_key_code(&self, pair: &str) -> bool {
        Self::is_valid_two_key(pair, &self.profile)
    }

    /// 通过 `encode_shuangpin` 无法直接逆解，这里利用小鹤/自然码的合法零声母与声韵表快速判定两键是否为合法音节。
    fn is_valid_two_key(pair: &str, profile: &str) -> bool {
        if pair.len() != 2 || !pair.bytes().all(|b| b.is_ascii_lowercase()) {
            return false;
        }
        let b = pair.as_bytes();
        // 零声母两键（小鹤与自然码完全一致）
        if matches!(
            pair,
            "aa" | "ai"
                | "an"
                | "ah"
                | "ao"
                | "ee"
                | "ei"
                | "en"
                | "eg"
                | "er"
                | "oo"
                | "ou"
        ) {
            return true;
        }
        let initial = match b[0] {
            b'u' => "sh",
            b'i' => "ch",
            b'v' => "zh",
            b'a' | b'e' | b'o' => return false,
            _ => &pair[..1],
        };
        let finals = Self::finals_for_key(b[1], profile);
        for fin in finals {
            let mut syl = String::with_capacity(initial.len() + fin.len());
            syl.push_str(initial);
            syl.push_str(fin);
            if msime_engine::host::is_shuangpin_syllable(&syl) {
                // 反向编码验证该音节确实由当前 pair 编码而来
                if encode_shuangpin(&syl, profile).as_deref() == Some(pair) {
                    return true;
                }
            }
        }
        false
    }

    fn finals_for_key(key: u8, profile: &str) -> &'static [&'static str] {
        let is_zrm = profile == "ziranma";
        match key {
            b'a' => &["a"],
            b'o' => &["o", "uo"],
            b'e' => &["e"],
            b'i' => &["i"],
            b'u' => &["u"],
            b'v' => &["v", "ui"],
            b'q' => &["iu"],
            b'w' => if is_zrm { &["ia", "ua"] } else { &["ei"] },
            b'r' => &["uan"],
            b't' => &["ue", "ve"],
            b'y' => if is_zrm { &["uai", "ing"] } else { &["un"] },
            b'p' => if is_zrm { &["un"] } else { &["ie"] },
            b's' => &["ong", "iong"],
            b'd' => if is_zrm { &["iang", "uang"] } else { &["ai"] },
            b'f' => &["en"],
            b'g' => &["eng"],
            b'h' => &["ang"],
            b'j' => &["an"],
            b'k' => if is_zrm { &["ao"] } else { &["ing", "uai"] },
            b'l' => if is_zrm { &["ai"] } else { &["iang", "uang"] },
            b'z' => if is_zrm { &["ei"] } else { &["ou"] },
            b'x' => if is_zrm { &["ie"] } else { &["ia", "ua"] },
            b'c' => if is_zrm { &["iao"] } else { &["ao"] },
            b'b' => if is_zrm { &["ou"] } else { &["in"] },
            b'n' => if is_zrm { &["in"] } else { &["iao"] },
            b'm' => &["ian"],
            _ => &[],
        }
    }

    /// 查询 3~4 字母的双拼简拼候选，兼容：
    /// 1) 双拼声母键位（如 `zmhu` -> `z'm'h'sh` -> 怎么回事）
    /// 2) 全拼首字母习惯（如 `zmhs` -> 怎么回事）
    pub fn lookup(&mut self, raw_code: &str) -> Vec<JianpinMatch> {
        let len = raw_code.len();
        if !(len == 3 || len == 4) || !raw_code.bytes().all(|b| b.is_ascii_lowercase()) {
            return Vec::new();
        }
        if self.last_code == raw_code {
            return self
                .last_words
                .iter()
                .enumerate()
                .map(|(i, w)| JianpinMatch {
                    virtual_index: JIANPIN_INDEX_BASE + i,
                    word: w.clone(),
                })
                .collect();
        }

        let words = self.query_db(raw_code);
        self.last_code.clear();
        self.last_code.push_str(raw_code);
        self.last_words = words;

        self.last_words
            .iter()
            .enumerate()
            .map(|(i, w)| JianpinMatch {
                virtual_index: JIANPIN_INDEX_BASE + i,
                word: w.clone(),
            })
            .collect()
    }

    pub fn word_for_index(&self, index: usize) -> Option<&str> {
        let offset = index.checked_sub(JIANPIN_INDEX_BASE)?;
        self.last_words.get(offset).map(String::as_str)
    }

    fn query_db(&mut self, code: &str) -> Vec<String> {
        let Some(conn) = self.connection() else {
            return Vec::new();
        };
        let len = code.len();
        let mut results: Vec<String> = Vec::with_capacity(MAX_JIANPIN_ROWS);
        let mut seen: HashSet<String> = HashSet::new();

        // 若包含双拼翘舌声母键（u->sh / i->ch / v->zh，如 zmhu），按双拼声母精确匹配；
        // 否则（纯全拼首字母习惯，如 zmhs / zmy / wsm）直接按词频查 `jp` 索引（z/c/s 同时覆盖平翘舌），确保高频成语排首位。
        let has_sp_retroflex_key = code.bytes().any(|b| matches!(b, b'u' | b'i' | b'v'));
        if has_sp_retroflex_key {
            let sp_initials_owned: Vec<String> = code
                .bytes()
                .map(|b| match b {
                    b'u' => "sh".to_owned(),
                    b'i' => "ch".to_owned(),
                    b'v' => "zh".to_owned(),
                    other => (other as char).to_string(),
                })
                .collect();
            let sp_jp: String = sp_initials_owned
                .iter()
                .filter_map(|s| s.bytes().next().map(|b| b as char))
                .collect();
            if let Some(first_ch) = sp_jp.bytes().next() {
                let table = format!("tbl_{len}_{}", first_ch as char);
                Self::query_table(
                    conn,
                    &table,
                    &sp_jp,
                    Some(&sp_initials_owned),
                    MAX_JIANPIN_ROWS,
                    &mut seen,
                    &mut results,
                );
            }
        } else {
            let table = format!("tbl_{len}_{}", code.as_bytes()[0] as char);
            Self::query_table(
                conn,
                &table,
                code,
                None,
                MAX_JIANPIN_ROWS,
                &mut seen,
                &mut results,
            );
        }

        results
    }

    fn query_table(
        conn: &Connection,
        table: &str,
        jp: &str,
        strict_initials: Option<&[String]>,
        limit: usize,
        seen: &mut HashSet<String>,
        out: &mut Vec<String>,
    ) {
        if out.len() >= limit {
            return;
        }
        let sql = format!(
            "SELECT \"key\", \"value\" FROM \"{table}\" WHERE \"jp\" = ?1 ORDER BY \"weight\" DESC LIMIT ?2"
        );
        let Ok(mut stmt) = conn.prepare_cached(&sql) else {
            return;
        };
        let scan = if strict_initials.is_some() {
            SCAN_LIMIT
        } else {
            (limit as i64) * 3
        };
        let Ok(mut rows) = stmt.query(rusqlite::params![jp, scan]) else {
            return;
        };
        while let Ok(Some(row)) = rows.next() {
            let Ok(Some(value)) = row.get::<_, Option<String>>(1) else {
                continue;
            };
            if value.is_empty() || seen.contains(&value) {
                continue;
            }
            if let Some(expected) = strict_initials {
                let key = row.get::<_, Option<String>>(0).ok().flatten().unwrap_or_default();
                if !Self::key_matches_initials(&key, expected) {
                    continue;
                }
            }
            seen.insert(value.clone());
            out.push(value);
            if out.len() >= limit {
                break;
            }
        }
    }

    fn key_matches_initials(key: &str, expected: &[String]) -> bool {
        let mut syllables = key.split('\'');
        for want in expected {
            let Some(syl) = syllables.next() else {
                return false;
            };
            let actual = match syl.get(..2) {
                Some(p @ ("zh" | "ch" | "sh")) => p,
                _ => syl.get(..1).unwrap_or(""),
            };
            if actual != want.as_str() {
                return false;
            }
        }
        syllables.next().is_none()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn validates_shuangpin_bases_accurately() {
        let store = ShuangpinJianpinStore::new(PathBuf::new(), "xiaohe");
        // zm 在小鹤双拼里不是合法音节 -> 简拼可直接占第 1 位
        assert!(!store.is_valid_shuangpin_base("zmhs"));
        assert!(!store.is_valid_shuangpin_base("zmhu"));
        assert!(!store.is_valid_shuangpin_base("zmy"));
        // nihc (你好) 是合法 2 字双拼 -> 双拼必须保第 1 位
        assert!(store.is_valid_shuangpin_base("nihc"));
        assert!(store.is_valid_shuangpin_base("nih"));
    }

    #[test]
    fn dual_habit_jianpin_hits_both_zmhu_and_zmhs() {
        let dir = tempfile::tempdir().expect("tempdir");
        let db_path = dir.path().join("msime-pinyin.db");
        let conn = Connection::open(&db_path).expect("open db");
        conn.execute_batch(
            "CREATE TABLE tbl_4_z(key TEXT, jp TEXT, value TEXT, weight INTEGER);
             INSERT INTO tbl_4_z VALUES('zen''me''hui''shi', 'zmhs', '怎么回事', 50000);
             CREATE TABLE tbl_3_z(key TEXT, jp TEXT, value TEXT, weight INTEGER);
             INSERT INTO tbl_3_z VALUES('zen''me''yang', 'zmy', '怎么样', 60000);",
        )
        .expect("seed db");
        drop(conn);

        let mut store = ShuangpinJianpinStore::new(db_path, "xiaohe");
        let by_sp = store.lookup("zmhu");
        assert_eq!(by_sp.first().map(|m| m.word.as_str()), Some("怎么回事"));

        let by_qp = store.lookup("zmhs");
        assert_eq!(by_qp.first().map(|m| m.word.as_str()), Some("怎么回事"));

        let by_3 = store.lookup("zmy");
        assert_eq!(by_3.first().map(|m| m.word.as_str()), Some("怎么样"));
    }
}
