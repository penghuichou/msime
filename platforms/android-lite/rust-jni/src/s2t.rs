// MSIME Lite - 轻量纯 Rust 简繁转换器（读取 OpenCC STCharacters / STPhrases 词表）。
// Licensed under GPL-3.0-only.

use std::collections::HashMap;
use std::fs;
use std::path::Path;

/// 基于 OpenCC `STPhrases.txt` + `STCharacters.txt` 的正向最大匹配简繁转换器。
/// 词表缺失时退化为空表（原样返回），不阻塞引擎初始化。
#[derive(Debug, Default)]
pub struct S2tConverter {
    phrases: HashMap<String, String>,
    chars: HashMap<char, String>,
    max_phrase_chars: usize,
}

impl S2tConverter {
    /// 从资源目录加载 OpenCC 简繁词表：优先读取 `opencc/` 子目录，兼容平铺路径。
    pub fn load_from_dir(resources_dir: &Path) -> Self {
        let mut conv = Self::default();
        let opencc_dir = resources_dir.join("opencc");
        let base = if opencc_dir.is_dir() {
            opencc_dir.as_path()
        } else {
            resources_dir
        };

        if let Ok(text) = fs::read_to_string(base.join("STPhrases.txt")) {
            conv.load_phrases_str(&text, false);
        }
        if let Ok(text) = fs::read_to_string(base.join("STPhrases_GeneratedFromRegionalPhrases.txt"))
        {
            conv.load_phrases_str(&text, true);
        }
        if let Ok(text) = fs::read_to_string(base.join("STCharacters.txt")) {
            conv.load_chars_str(&text);
        }
        conv
    }

    /// 供测试或内存构造使用的词表加载接口。
    pub fn from_tables(phrases_tsv: &str, chars_tsv: &str) -> Self {
        let mut conv = Self::default();
        conv.load_phrases_str(phrases_tsv, false);
        conv.load_chars_str(chars_tsv);
        conv
    }

    pub fn is_empty(&self) -> bool {
        self.phrases.is_empty() && self.chars.is_empty()
    }

    fn parse_opencc_line(line: &str) -> Option<(&str, &str)> {
        let trimmed = line.trim();
        if trimmed.is_empty() || trimmed.starts_with('#') {
            return None;
        }
        let (src, dst_all) = trimmed.split_once('\t')?;
        let src = src.trim();
        // OpenCC 一对多候选按空格分隔，取首个主转换字形
        let dst = dst_all.split_whitespace().next()?.trim();
        if src.is_empty() || dst.is_empty() {
            return None;
        }
        Some((src, dst))
    }

    fn load_phrases_str(&mut self, content: &str, keep_existing: bool) {
        for line in content.lines() {
            let Some((src, dst)) = Self::parse_opencc_line(line) else {
                continue;
            };
            let char_len = src.chars().count();
            if char_len < 2 {
                continue;
            }
            if keep_existing && self.phrases.contains_key(src) {
                continue;
            }
            self.phrases.insert(src.to_owned(), dst.to_owned());
            if char_len > self.max_phrase_chars {
                self.max_phrase_chars = char_len;
            }
        }
    }

    fn load_chars_str(&mut self, content: &str) {
        for line in content.lines() {
            let Some((src, dst)) = Self::parse_opencc_line(line) else {
                continue;
            };
            let mut it = src.chars();
            let Some(ch) = it.next() else {
                continue;
            };
            if it.next().is_some() {
                continue;
            }
            self.chars.entry(ch).or_insert_with(|| dst.to_owned());
        }
    }

    /// 将输入字符串转换为繁体中文；纯 ASCII / 无可转换字符时走零开销快路径。
    pub fn convert(&self, input: &str) -> String {
        if input.is_empty() || self.is_empty() || input.is_ascii() {
            return input.to_owned();
        }
        let chars: Vec<char> = input.chars().collect();
        let len = chars.len();
        let mut out = String::with_capacity(input.len() + 8);
        let mut buf = String::new();
        let mut i = 0;

        while i < len {
            let mut matched = false;
            if self.max_phrase_chars >= 2 {
                let max_span = self.max_phrase_chars.min(len - i);
                for span in (2..=max_span).rev() {
                    buf.clear();
                    for &c in &chars[i..i + span] {
                        buf.push(c);
                    }
                    if let Some(mapped) = self.phrases.get(buf.as_str()) {
                        out.push_str(mapped);
                        i += span;
                        matched = true;
                        break;
                    }
                }
            }
            if !matched {
                let ch = chars[i];
                if let Some(mapped) = self.chars.get(&ch) {
                    out.push_str(mapped);
                } else {
                    out.push(ch);
                }
                i += 1;
            }
        }
        out
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn phrase_first_maximal_match_handles_context_sensitive_words() {
        let phrases = "头发\t頭髮\n发展\t發展\n皇后\t皇后\n后面\t後面\n";
        let chars = "发\t發 髮\n头\t頭\n后\t後 后\n简\t簡\n盘\t盤\n";
        let conv = S2tConverter::from_tables(phrases, chars);

        assert_eq!(conv.convert("头发"), "頭髮");
        assert_eq!(conv.convert("发展"), "發展");
        assert_eq!(conv.convert("皇后在后面"), "皇后在後面");
        assert_eq!(conv.convert("C盘和简体"), "C盤和簡体");
        assert_eq!(conv.convert("GitHub 123"), "GitHub 123");
    }

    #[test]
    fn empty_converter_is_passthrough() {
        let conv = S2tConverter::default();
        assert!(conv.is_empty());
        assert_eq!(conv.convert("简体中文"), "简体中文");
    }
}
