// MSIME Lite - 常见误读拼音纠错词库（全拼 / 小鹤双拼 / 自然码双拼通用）。
// 按常见误读输入也能出词，并在候选展示中于错字后标出带调正音（如 tengman / tgmj -> 藤蔓(wàn)）；
// 上屏仅输出纯净词本身（如 藤蔓），不带括号和注音。

use std::collections::HashMap;

use msime_engine::host::encode_shuangpin;

/// 误读纠错虚拟候选索引基址（与混合词表 900_000、简拼 920_000、联系人 940_000、伴随符号 960_000、RAW 999_999 隔离）。
pub const MISREAD_INDEX_BASE: usize = 970_000;

pub struct MisreadEntry {
    /// 上屏时的纯净词语文本
    pub word: &'static str,
    /// 候选栏展示文本（错字后紧跟带调正音，如 "藤蔓(wàn)"、"给(jǐ)予"）
    pub display_text: &'static str,
    /// 常见误读的全拼音节串（撇号分隔，ü 用 v 表示），启动时自动转为当前方案编码
    pub misread_pinyins: &'static [&'static str],
}

#[derive(Debug, Clone)]
pub struct MisreadMatch {
    pub virtual_index: usize,
    pub word: &'static str,
    pub display_text: &'static str,
}

/// 精选高频「音段误读」常用词、成语与地名（不含仅声调不同的同拼词，确保每次触发都有实际救词价值）。
const ENTRIES: &[MisreadEntry] = &[
    // ---- 日常高频易误读词 ----
    MisreadEntry { word: "藤蔓", display_text: "藤蔓(wàn)", misread_pinyins: &["teng'man"] },
    MisreadEntry { word: "瓜蔓", display_text: "瓜蔓(wàn)", misread_pinyins: &["gua'man"] },
    MisreadEntry { word: "发酵", display_text: "发酵(jiào)", misread_pinyins: &["fa'xiao"] },
    MisreadEntry { word: "酵母", display_text: "酵(jiào)母", misread_pinyins: &["xiao'mu"] },
    MisreadEntry { word: "角色", display_text: "角(jué)色", misread_pinyins: &["jiao'se"] },
    MisreadEntry { word: "主角", display_text: "主角(jué)", misread_pinyins: &["zhu'jiao"] },
    MisreadEntry { word: "配角", display_text: "配角(jué)", misread_pinyins: &["pei'jiao"] },
    MisreadEntry { word: "口角", display_text: "口角(jué)", misread_pinyins: &["kou'jiao"] },
    MisreadEntry { word: "给予", display_text: "给(jǐ)予", misread_pinyins: &["gei'yu"] },
    MisreadEntry { word: "供给", display_text: "供给(jǐ)", misread_pinyins: &["gong'gei"] },
    MisreadEntry { word: "说服", display_text: "说(shuō)服", misread_pinyins: &["shui'fu"] },
    MisreadEntry { word: "游说", display_text: "游说(shuì)", misread_pinyins: &["you'shuo"] },
    MisreadEntry { word: "粗糙", display_text: "粗糙(cāo)", misread_pinyins: &["cu'zao"] },
    MisreadEntry { word: "畸形", display_text: "畸(jī)形", misread_pinyins: &["qi'xing"] },
    MisreadEntry { word: "胚胎", display_text: "胚(pēi)胎", misread_pinyins: &["pi'tai"] },
    MisreadEntry { word: "倔强", display_text: "倔强(jiàng)", misread_pinyins: &["jue'qiang"] },
    MisreadEntry { word: "殷红", display_text: "殷(yān)红", misread_pinyins: &["yin'hong"] },
    MisreadEntry { word: "挑衅", display_text: "挑衅(xìn)", misread_pinyins: &["tiao'pan"] },
    MisreadEntry { word: "联袂", display_text: "联袂(mèi)", misread_pinyins: &["lian'jue", "lian'kuai"] },
    MisreadEntry { word: "媲美", display_text: "媲(pì)美", misread_pinyins: &["bi'mei"] },
    MisreadEntry { word: "哺育", display_text: "哺(bǔ)育", misread_pinyins: &["pu'yu"] },
    MisreadEntry { word: "哺乳", display_text: "哺(bǔ)乳", misread_pinyins: &["pu'ru"] },
    MisreadEntry { word: "反哺", display_text: "反哺(bǔ)", misread_pinyins: &["fan'pu"] },
    MisreadEntry { word: "濒临", display_text: "濒(bīn)临", misread_pinyins: &["pin'lin"] },
    MisreadEntry { word: "濒危", display_text: "濒(bīn)危", misread_pinyins: &["pin'wei"] },
    MisreadEntry { word: "精湛", display_text: "精湛(zhàn)", misread_pinyins: &["jing'shen"] },
    MisreadEntry { word: "剽窃", display_text: "剽(piāo)窃", misread_pinyins: &["biao'qie"] },
    MisreadEntry { word: "谄媚", display_text: "谄(chǎn)媚", misread_pinyins: &["xian'mei"] },
    MisreadEntry { word: "恪守", display_text: "恪(kè)守", misread_pinyins: &["ge'shou", "luo'shou"] },
    MisreadEntry { word: "狡黠", display_text: "狡黠(xiá)", misread_pinyins: &["jiao'jie"] },
    MisreadEntry { word: "旖旎", display_text: "旖(yǐ)旎", misread_pinyins: &["qi'ni"] },
    MisreadEntry { word: "绮丽", display_text: "绮(qǐ)丽", misread_pinyins: &["yi'li"] },
    MisreadEntry { word: "剖析", display_text: "剖(pōu)析", misread_pinyins: &["pao'xi"] },
    MisreadEntry { word: "解剖", display_text: "解剖(pōu)", misread_pinyins: &["jie'pao"] },
    MisreadEntry { word: "剖腹", display_text: "剖(pōu)腹", misread_pinyins: &["pao'fu"] },
    MisreadEntry { word: "剖面", display_text: "剖(pōu)面", misread_pinyins: &["pao'mian"] },
    MisreadEntry { word: "憧憬", display_text: "憧(chōng)憬", misread_pinyins: &["zhuang'jing", "tong'jing"] },
    MisreadEntry { word: "惬意", display_text: "惬(qiè)意", misread_pinyins: &["qia'yi", "xia'yi"] },
    MisreadEntry { word: "桎梏", display_text: "桎梏(gù)", misread_pinyins: &["zhi'gao"] },
    MisreadEntry { word: "包庇", display_text: "包庇(bì)", misread_pinyins: &["bao'pi"] },
    MisreadEntry { word: "庇护", display_text: "庇(bì)护", misread_pinyins: &["pi'hu"] },
    MisreadEntry { word: "机械", display_text: "机械(xiè)", misread_pinyins: &["ji'jie"] },
    MisreadEntry { word: "器械", display_text: "器械(xiè)", misread_pinyins: &["qi'jie"] },
    MisreadEntry { word: "缴械", display_text: "缴械(xiè)", misread_pinyins: &["jiao'jie"] },
    MisreadEntry { word: "血泊", display_text: "血(xuè)泊(pō)", misread_pinyins: &["xue'bo", "xie'po", "xie'bo"] },
    MisreadEntry { word: "湖泊", display_text: "湖泊(pō)", misread_pinyins: &["hu'bo"] },
    MisreadEntry { word: "停泊", display_text: "停泊(bó)", misread_pinyins: &["ting'po"] },
    MisreadEntry { word: "着陆", display_text: "着(zhuó)陆", misread_pinyins: &["zhao'lu"] },
    MisreadEntry { word: "穿着", display_text: "穿着(zhuó)", misread_pinyins: &["chuan'zhao"] },
    MisreadEntry { word: "执着", display_text: "执着(zhuó)", misread_pinyins: &["zhi'zhao"] },
    MisreadEntry { word: "按捺", display_text: "按捺(nà)", misread_pinyins: &["an'nai"] },
    MisreadEntry { word: "剥削", display_text: "剥(bō)削(xuē)", misread_pinyins: &["bo'xiao", "bao'xiao"] },
    MisreadEntry { word: "削弱", display_text: "削(xuē)弱", misread_pinyins: &["xiao'ruo"] },
    MisreadEntry { word: "削减", display_text: "削(xuē)减", misread_pinyins: &["xiao'jian"] },
    MisreadEntry { word: "校对", display_text: "校(jiào)对", misread_pinyins: &["xiao'dui"] },
    MisreadEntry { word: "校正", display_text: "校(jiào)正", misread_pinyins: &["xiao'zheng"] },
    MisreadEntry { word: "校验", display_text: "校(jiào)验", misread_pinyins: &["xiao'yan"] },
    MisreadEntry { word: "校准", display_text: "校(jiào)准", misread_pinyins: &["xiao'zhun"] },
    MisreadEntry { word: "模样", display_text: "模(mú)样", misread_pinyins: &["mo'yang"] },
    MisreadEntry { word: "模具", display_text: "模(mú)具", misread_pinyins: &["mo'ju"] },
    MisreadEntry { word: "模板", display_text: "模(mú)板", misread_pinyins: &["mo'ban"] },
    MisreadEntry { word: "露骨", display_text: "露(lù)骨", misread_pinyins: &["lou'gu"] },
    MisreadEntry { word: "暴露", display_text: "暴露(lù)", misread_pinyins: &["bao'lou"] },
    MisreadEntry { word: "露面", display_text: "露(lòu)面", misread_pinyins: &["lu'mian"] },
    MisreadEntry { word: "露馅", display_text: "露(lòu)馅", misread_pinyins: &["lu'xian"] },
    MisreadEntry { word: "曝光", display_text: "曝(bào)光", misread_pinyins: &["pu'guang"] },
    MisreadEntry { word: "强劲", display_text: "强劲(jìng)", misread_pinyins: &["qiang'jin"] },
    MisreadEntry { word: "劲敌", display_text: "劲(jìng)敌", misread_pinyins: &["jin'di"] },
    MisreadEntry { word: "标识", display_text: "标识(zhì)", misread_pinyins: &["biao'shi"] },
    MisreadEntry { word: "埋怨", display_text: "埋(mán)怨", misread_pinyins: &["mai'yuan"] },
    MisreadEntry { word: "炽热", display_text: "炽(chì)热", misread_pinyins: &["zhi're"] },
    MisreadEntry { word: "慰藉", display_text: "慰藉(jiè)", misread_pinyins: &["wei'ji"] },
    MisreadEntry { word: "狼藉", display_text: "狼藉(jí)", misread_pinyins: &["lang'jie"] },
    MisreadEntry { word: "烘焙", display_text: "烘焙(bèi)", misread_pinyins: &["hong'pei"] },
    MisreadEntry { word: "粘贴", display_text: "粘(zhān)贴", misread_pinyins: &["nian'tie"] },
    MisreadEntry { word: "钥匙", display_text: "钥(yào)匙", misread_pinyins: &["yue'shi"] },
    MisreadEntry { word: "塑料", display_text: "塑(sù)料", misread_pinyins: &["suo'liao"] },
    MisreadEntry { word: "狙击", display_text: "狙(jū)击", misread_pinyins: &["zu'ji"] },
    MisreadEntry { word: "狙击手", display_text: "狙(jū)击手", misread_pinyins: &["zu'ji'shou"] },
    MisreadEntry { word: "酗酒", display_text: "酗(xù)酒", misread_pinyins: &["xiong'jiu"] },
    MisreadEntry { word: "追溯", display_text: "追溯(sù)", misread_pinyins: &["zhui'shuo"] },
    MisreadEntry { word: "回溯", display_text: "回溯(sù)", misread_pinyins: &["hui'shuo"] },
    MisreadEntry { word: "溯源", display_text: "溯(sù)源", misread_pinyins: &["shuo'yuan"] },
    MisreadEntry { word: "混淆", display_text: "混淆(yáo)", misread_pinyins: &["hun'xiao"] },
    MisreadEntry { word: "咀嚼", display_text: "咀嚼(jué)", misread_pinyins: &["ju'jiao"] },
    MisreadEntry { word: "反刍", display_text: "反刍(chú)", misread_pinyins: &["fan'zhou"] },
    MisreadEntry { word: "尴尬", display_text: "尴(gān)尬(gà)", misread_pinyins: &["jian'jie"] },
    MisreadEntry { word: "揣测", display_text: "揣(chuǎi)测", misread_pinyins: &["chui'ce"] },
    MisreadEntry { word: "揣摩", display_text: "揣(chuǎi)摩", misread_pinyins: &["chui'mo"] },
    MisreadEntry { word: "拙劣", display_text: "拙(zhuō)劣", misread_pinyins: &["chu'lie"] },
    MisreadEntry { word: "笨拙", display_text: "笨拙(zhuō)", misread_pinyins: &["ben'chu"] },
    MisreadEntry { word: "辍学", display_text: "辍(chuò)学", misread_pinyins: &["zhui'xue"] },
    MisreadEntry { word: "点缀", display_text: "点缀(zhuì)", misread_pinyins: &["dian'chuo"] },
    MisreadEntry { word: "缀满", display_text: "缀(zhuì)满", misread_pinyins: &["chuo'man"] },
    MisreadEntry { word: "酝酿", display_text: "酝酿(niàng)", misread_pinyins: &["yun'rang"] },
    MisreadEntry { word: "酿造", display_text: "酿(niàng)造", misread_pinyins: &["rang'zao"] },
    MisreadEntry { word: "酿酒", display_text: "酿(niàng)酒", misread_pinyins: &["rang'jiu"] },
    MisreadEntry { word: "佳酿", display_text: "佳酿(niàng)", misread_pinyins: &["jia'rang"] },
    MisreadEntry { word: "赝品", display_text: "赝(yàn)品", misread_pinyins: &["ying'pin"] },
    MisreadEntry { word: "斡旋", display_text: "斡(wò)旋", misread_pinyins: &["gan'xuan"] },
    MisreadEntry { word: "箴言", display_text: "箴(zhēn)言", misread_pinyins: &["jian'yan"] },
    MisreadEntry { word: "枢纽", display_text: "枢(shū)纽", misread_pinyins: &["qu'niu"] },
    MisreadEntry { word: "掣肘", display_text: "掣(chè)肘", misread_pinyins: &["zhi'zhou"] },
    MisreadEntry { word: "觊觎", display_text: "觊(jì)觎(yú)", misread_pinyins: &["kai'yu"] },
    MisreadEntry { word: "鞭笞", display_text: "鞭笞(chī)", misread_pinyins: &["bian'tai"] },
    MisreadEntry { word: "亵渎", display_text: "亵(xiè)渎", misread_pinyins: &["zhi'du"] },
    MisreadEntry { word: "荟萃", display_text: "荟萃(cuì)", misread_pinyins: &["hui'zui"] },
    MisreadEntry { word: "蹉跎", display_text: "蹉(cuō)跎", misread_pinyins: &["cha'tuo"] },
    MisreadEntry { word: "蹒跚", display_text: "蹒(pán)跚", misread_pinyins: &["man'shan"] },
    MisreadEntry { word: "踉跄", display_text: "踉跄(qiàng)", misread_pinyins: &["liang'cang"] },
    MisreadEntry { word: "趔趄", display_text: "趔趄(qiè)", misread_pinyins: &["lie'ju"] },
    MisreadEntry { word: "哂笑", display_text: "哂(shěn)笑", misread_pinyins: &["xi'xiao"] },
    MisreadEntry { word: "喟叹", display_text: "喟(kuì)叹", misread_pinyins: &["wei'tan"] },
    MisreadEntry { word: "哽咽", display_text: "哽咽(yè)", misread_pinyins: &["geng'yan"] },
    MisreadEntry { word: "呜咽", display_text: "呜咽(yè)", misread_pinyins: &["wu'yan"] },
    MisreadEntry { word: "啜泣", display_text: "啜(chuò)泣", misread_pinyins: &["zhui'qi"] },
    MisreadEntry { word: "囹圄", display_text: "囹圄(yǔ)", misread_pinyins: &["ling'wu"] },
    MisreadEntry { word: "蹊跷", display_text: "蹊(qī)跷", misread_pinyins: &["xi'qiao"] },
    MisreadEntry { word: "关卡", display_text: "关卡(qiǎ)", misread_pinyins: &["guan'ka"] },
    MisreadEntry { word: "哨卡", display_text: "哨卡(qiǎ)", misread_pinyins: &["shao'ka"] },
    MisreadEntry { word: "卡壳", display_text: "卡(qiǎ)壳(ké)", misread_pinyins: &["ka'ke"] },
    MisreadEntry { word: "禅让", display_text: "禅(shàn)让", misread_pinyins: &["chan'rang"] },
    MisreadEntry { word: "封禅", display_text: "封禅(shàn)", misread_pinyins: &["feng'chan"] },
    MisreadEntry { word: "拓片", display_text: "拓(tà)片", misread_pinyins: &["tuo'pian"] },
    MisreadEntry { word: "拓印", display_text: "拓(tà)印", misread_pinyins: &["tuo'yin"] },
    MisreadEntry { word: "拓本", display_text: "拓(tà)本", misread_pinyins: &["tuo'ben"] },
    MisreadEntry { word: "碑拓", display_text: "碑拓(tà)", misread_pinyins: &["bei'tuo"] },
    MisreadEntry { word: "薄荷", display_text: "薄(bò)荷", misread_pinyins: &["bao'he"] },
    MisreadEntry { word: "女红", display_text: "女红(gōng)", misread_pinyins: &["nv'hong"] },
    MisreadEntry { word: "奇数", display_text: "奇(jī)数", misread_pinyins: &["qi'shu"] },
    MisreadEntry { word: "奇偶", display_text: "奇(jī)偶", misread_pinyins: &["qi'ou"] },
    MisreadEntry { word: "逮捕", display_text: "逮捕(bǔ)", misread_pinyins: &["dai'pu"] },
    MisreadEntry { word: "追捕", display_text: "追捕(bǔ)", misread_pinyins: &["zhui'pu"] },
    MisreadEntry { word: "抓捕", display_text: "抓捕(bǔ)", misread_pinyins: &["zhua'pu"] },
    MisreadEntry { word: "捕捉", display_text: "捕(bǔ)捉", misread_pinyins: &["pu'zhuo"] },
    MisreadEntry { word: "纤维", display_text: "纤(xiān)维", misread_pinyins: &["qian'wei"] },
    MisreadEntry { word: "光纤", display_text: "光纤(xiān)", misread_pinyins: &["guang'qian"] },
    MisreadEntry { word: "化纤", display_text: "化纤(xiān)", misread_pinyins: &["hua'qian"] },
    MisreadEntry { word: "参差", display_text: "参(cēn)差(cī)", misread_pinyins: &["can'cha", "can'ci"] },
    MisreadEntry { word: "龟裂", display_text: "龟(jūn)裂", misread_pinyins: &["gui'lie"] },
    MisreadEntry { word: "吐蕃", display_text: "吐蕃(bō)", misread_pinyins: &["tu'fan"] },
    MisreadEntry { word: "单于", display_text: "单(chán)于", misread_pinyins: &["dan'yu"] },
    MisreadEntry { word: "大宛", display_text: "大宛(yuān)", misread_pinyins: &["da'wan"] },
    MisreadEntry { word: "龟兹", display_text: "龟(qiū)兹(cí)", misread_pinyins: &["gui'zi"] },
    MisreadEntry { word: "阿房宫", display_text: "阿(ē)房(páng)宫", misread_pinyins: &["a'fang'gong", "e'fang'gong"] },

    // ---- 医学、身体与健康高频误读 ----
    MisreadEntry { word: "荨麻疹", display_text: "荨(qián)麻疹", misread_pinyins: &["xun'ma'zhen"] },
    MisreadEntry { word: "脖颈", display_text: "脖颈(gěng)", misread_pinyins: &["bo'jing"] },
    MisreadEntry { word: "臀部", display_text: "臀(tún)部", misread_pinyins: &["dian'bu"] },
    MisreadEntry { word: "胴体", display_text: "胴(dòng)体", misread_pinyins: &["tong'ti"] },
    MisreadEntry { word: "分泌", display_text: "分泌(mì)", misread_pinyins: &["fen'bi"] },
    MisreadEntry { word: "龋齿", display_text: "龋(qǔ)齿", misread_pinyins: &["yu'chi"] },
    MisreadEntry { word: "癫痫", display_text: "癫痫(xián)", misread_pinyins: &["dian'jian"] },
    MisreadEntry { word: "咳嗽", display_text: "咳嗽(sòu)", misread_pinyins: &["ke'su"] },
    MisreadEntry { word: "抽搐", display_text: "抽搐(chù)", misread_pinyins: &["chou'xu"] },
    MisreadEntry { word: "痉挛", display_text: "痉挛(luán)", misread_pinyins: &["jing'lian"] },
    MisreadEntry { word: "瘙痒", display_text: "瘙(sào)痒", misread_pinyins: &["zao'yang"] },
    MisreadEntry { word: "痤疮", display_text: "痤(cuó)疮", misread_pinyins: &["zuo'chuang"] },
    MisreadEntry { word: "疱疹", display_text: "疱(pào)疹", misread_pinyins: &["bao'zhen"] },
    MisreadEntry { word: "猝死", display_text: "猝(cù)死", misread_pinyins: &["cui'si"] },

    // ---- 高频易误读成语 ----
    MisreadEntry { word: "参差不齐", display_text: "参(cēn)差(cī)不齐", misread_pinyins: &["can'cha'bu'qi", "can'ci'bu'qi"] },
    MisreadEntry { word: "莘莘学子", display_text: "莘(shēn)莘学子", misread_pinyins: &["xin'xin'xue'zi"] },
    MisreadEntry { word: "戛然而止", display_text: "戛(jiá)然而止", misread_pinyins: &["ga'ran'er'zhi"] },
    MisreadEntry { word: "脍炙人口", display_text: "脍(kuài)炙人口", misread_pinyins: &["hui'zhi'ren'kou"] },
    MisreadEntry { word: "良莠不齐", display_text: "良莠(yǒu)不齐", misread_pinyins: &["liang'xiu'bu'qi"] },
    MisreadEntry { word: "相形见绌", display_text: "相形见绌(chù)", misread_pinyins: &["xiang'xing'jian'zhuo"] },
    MisreadEntry { word: "越俎代庖", display_text: "越俎代庖(páo)", misread_pinyins: &["yue'zu'dai'bao"] },
    MisreadEntry { word: "如火如荼", display_text: "如火如荼(tú)", misread_pinyins: &["ru'huo'ru'cha"] },
    MisreadEntry { word: "未雨绸缪", display_text: "未雨绸缪(móu)", misread_pinyins: &["wei'yu'chou'miu"] },
    MisreadEntry { word: "大腹便便", display_text: "大腹便(pián)便", misread_pinyins: &["da'fu'bian'bian"] },
    MisreadEntry { word: "一蹴而就", display_text: "一蹴(cù)而就", misread_pinyins: &["yi'jiu'er'jiu"] },
    MisreadEntry { word: "恪尽职守", display_text: "恪(kè)尽职守", misread_pinyins: &["ge'jin'zhi'shou", "luo'jin'zhi'shou"] },
    MisreadEntry { word: "按捺不住", display_text: "按捺(nà)不住", misread_pinyins: &["an'nai'bu'zhu"] },
    MisreadEntry { word: "草菅人命", display_text: "草菅(jiān)人命", misread_pinyins: &["cao'guan'ren'ming"] },
    MisreadEntry { word: "鬼鬼祟祟", display_text: "鬼鬼祟(suì)祟", misread_pinyins: &["gui'gui'chong'chong"] },
    MisreadEntry { word: "瞠目结舌", display_text: "瞠(chēng)目结舌", misread_pinyins: &["tang'mu'jie'she"] },
    MisreadEntry { word: "刚愎自用", display_text: "刚愎(bì)自用", misread_pinyins: &["gang'fu'zi'yong"] },
    MisreadEntry { word: "同仇敌忾", display_text: "同仇敌忾(kài)", misread_pinyins: &["tong'chou'di'qi", "tong'chou'di'gai"] },
    MisreadEntry { word: "居心叵测", display_text: "居心叵(pǒ)测", misread_pinyins: &["ju'xin'ju'ce"] },
    MisreadEntry { word: "徇私舞弊", display_text: "徇(xùn)私舞弊", misread_pinyins: &["xuan'si'wu'bi"] },
    MisreadEntry { word: "自怨自艾", display_text: "自怨自艾(yì)", misread_pinyins: &["zi'yuan'zi'ai"] },
    MisreadEntry { word: "心宽体胖", display_text: "心宽体胖(pán)", misread_pinyins: &["xin'kuan'ti'pang"] },
    MisreadEntry { word: "呱呱坠地", display_text: "呱(gū)呱坠地", misread_pinyins: &["gua'gua'zhui'di"] },
    MisreadEntry { word: "模棱两可", display_text: "模棱(léng)两可", misread_pinyins: &["mo'ling'liang'ke"] },
    MisreadEntry { word: "令人咋舌", display_text: "令人咋(zé)舌", misread_pinyins: &["ling'ren'zha'she", "ling'ren'za'she"] },
    MisreadEntry { word: "垂涎三尺", display_text: "垂涎(xián)三尺", misread_pinyins: &["chui'yan'san'chi"] },
    MisreadEntry { word: "垂涎欲滴", display_text: "垂涎(xián)欲滴", misread_pinyins: &["chui'yan'yu'di"] },
    MisreadEntry { word: "病入膏肓", display_text: "病入膏肓(huāng)", misread_pinyins: &["bing'ru'gao'mang"] },
    MisreadEntry { word: "一丘之貉", display_text: "一丘之貉(hé)", misread_pinyins: &["yi'qiu'zhi'luo"] },
    MisreadEntry { word: "鳞次栉比", display_text: "鳞次栉(zhì)比", misread_pinyins: &["lin'ci'jie'bi"] },
    MisreadEntry { word: "怙恶不悛", display_text: "怙(hù)恶不悛(quān)", misread_pinyins: &["gu'e'bu'jun", "gu'e'bu'quan", "hu'e'bu'jun"] },
    MisreadEntry { word: "暴殄天物", display_text: "暴殄(tiǎn)天物", misread_pinyins: &["bao'zhen'tian'wu"] },
    MisreadEntry { word: "饮鸩止渴", display_text: "饮鸩(zhèn)止渴", misread_pinyins: &["yin'jiu'zhi'ke"] },
    MisreadEntry { word: "稗官野史", display_text: "稗(bài)官野史", misread_pinyins: &["bi'guan'ye'shi", "bei'guan'ye'shi"] },
    MisreadEntry { word: "削足适履", display_text: "削(xuē)足适履", misread_pinyins: &["xiao'zu'shi'lv"] },
    MisreadEntry { word: "博闻强识", display_text: "博闻强识(zhì)", misread_pinyins: &["bo'wen'qiang'shi"] },
    MisreadEntry { word: "自给自足", display_text: "自给(jǐ)自足", misread_pinyins: &["zi'gei'zi'zu"] },
    MisreadEntry { word: "猝不及防", display_text: "猝(cù)不及防", misread_pinyins: &["cui'bu'ji'fang"] },
    MisreadEntry { word: "前仆后继", display_text: "前仆(pū)后继", misread_pinyins: &["qian'fu'hou'ji"] },
    MisreadEntry { word: "惩前毖后", display_text: "惩前毖(bì)后", misread_pinyins: &["cheng'qian'pi'hou"] },
    MisreadEntry { word: "舐犊情深", display_text: "舐(shì)犊情深", misread_pinyins: &["tian'du'qing'shen"] },
    MisreadEntry { word: "觥筹交错", display_text: "觥(gōng)筹交错", misread_pinyins: &["guang'chou'jiao'cuo"] },
    MisreadEntry { word: "针砭时弊", display_text: "针砭(biān)时弊", misread_pinyins: &["zhen'fa'shi'bi"] },

    // ---- 高频易误读地名 ----
    MisreadEntry { word: "秘鲁", display_text: "秘(bì)鲁", misread_pinyins: &["mi'lu"] },
    MisreadEntry { word: "六安", display_text: "六(lù)安", misread_pinyins: &["liu'an"] },
    MisreadEntry { word: "亳州", display_text: "亳(bó)州", misread_pinyins: &["hao'zhou"] },
    MisreadEntry { word: "蚌埠", display_text: "蚌(bèng)埠(bù)", misread_pinyins: &["bang'bu", "bang'fu", "beng'fu"] },
    MisreadEntry { word: "歙县", display_text: "歙(shè)县", misread_pinyins: &["xi'xian"] },
    MisreadEntry { word: "蔚县", display_text: "蔚(yù)县", misread_pinyins: &["wei'xian"] },
    MisreadEntry { word: "铅山", display_text: "铅(yán)山", misread_pinyins: &["qian'shan"] },
    MisreadEntry { word: "洪洞", display_text: "洪洞(tóng)", misread_pinyins: &["hong'dong"] },
    MisreadEntry { word: "大埔", display_text: "大埔(bù)", misread_pinyins: &["da'pu"] },
    MisreadEntry { word: "番禺", display_text: "番(pān)禺(yú)", misread_pinyins: &["fan'yu"] },
    MisreadEntry { word: "东莞", display_text: "东莞(guǎn)", misread_pinyins: &["dong'wan"] },
    MisreadEntry { word: "莘庄", display_text: "莘(xīn)庄", misread_pinyins: &["shen'zhuang"] },
    MisreadEntry { word: "浒墅关", display_text: "浒(xǔ)墅关", misread_pinyins: &["hu'shu'guan"] },
    MisreadEntry { word: "涪陵", display_text: "涪(fú)陵", misread_pinyins: &["pei'ling"] },
    MisreadEntry { word: "綦江", display_text: "綦(qí)江", misread_pinyins: &["ji'jiang"] },
    MisreadEntry { word: "犍为", display_text: "犍(qián)为", misread_pinyins: &["jian'wei"] },
    MisreadEntry { word: "筠连", display_text: "筠(jūn)连", misread_pinyins: &["yun'lian"] },
    MisreadEntry { word: "郫都", display_text: "郫(pí)都", misread_pinyins: &["bei'du"] },
    MisreadEntry { word: "柘荣", display_text: "柘(zhè)荣", misread_pinyins: &["tuo'rong"] },
    MisreadEntry { word: "珲春", display_text: "珲(hún)春", misread_pinyins: &["hui'chun"] },
    MisreadEntry { word: "讷河", display_text: "讷(nè)河", misread_pinyins: &["na'he"] },
    MisreadEntry { word: "浚县", display_text: "浚(xùn)县", misread_pinyins: &["jun'xian"] },
    MisreadEntry { word: "渑池", display_text: "渑(miǎn)池", misread_pinyins: &["sheng'chi"] },
    MisreadEntry { word: "泌阳", display_text: "泌(bì)阳", misread_pinyins: &["mi'yang"] },
    MisreadEntry { word: "柘城", display_text: "柘(zhè)城", misread_pinyins: &["tuo'cheng"] },
    MisreadEntry { word: "郯城", display_text: "郯(tán)城", misread_pinyins: &["yan'cheng"] },
    MisreadEntry { word: "莒县", display_text: "莒(jǔ)县", misread_pinyins: &["lv'xian"] },
    MisreadEntry { word: "鄄城", display_text: "鄄(juàn)城", misread_pinyins: &["zhen'cheng"] },
    MisreadEntry { word: "莘县", display_text: "莘(shēn)县", misread_pinyins: &["xin'xian"] },
    MisreadEntry { word: "茌平", display_text: "茌(chí)平", misread_pinyins: &["cha'ping"] },
    MisreadEntry { word: "无棣", display_text: "无棣(dì)", misread_pinyins: &["wu'li"] },
    MisreadEntry { word: "盱眙", display_text: "盱(xū)眙(yí)", misread_pinyins: &["yu'tai", "xu'tai"] },
    MisreadEntry { word: "邳州", display_text: "邳(pī)州", misread_pinyins: &["pei'zhou"] },
    MisreadEntry { word: "睢宁", display_text: "睢(suī)宁", misread_pinyins: &["ju'ning"] },
    MisreadEntry { word: "沭阳", display_text: "沭(shù)阳", misread_pinyins: &["mu'yang"] },
    MisreadEntry { word: "甪直", display_text: "甪(lù)直", misread_pinyins: &["jiao'zhi"] },
    MisreadEntry { word: "嵊州", display_text: "嵊(shèng)州", misread_pinyins: &["cheng'zhou"] },
    MisreadEntry { word: "黟县", display_text: "黟(yī)县", misread_pinyins: &["hei'xian"] },
    MisreadEntry { word: "枞阳", display_text: "枞(zōng)阳", misread_pinyins: &["cong'yang"] },
    MisreadEntry { word: "砀山", display_text: "砀(dàng)山", misread_pinyins: &["tang'shan"] },
    MisreadEntry { word: "涡阳", display_text: "涡(guō)阳", misread_pinyins: &["wo'yang"] },
    MisreadEntry { word: "濉溪", display_text: "濉(suī)溪", misread_pinyins: &["zhui'xi"] },
    MisreadEntry { word: "鄱阳", display_text: "鄱(pó)阳", misread_pinyins: &["pan'yang"] },
];

pub struct MisreadLexiconStore {
    index: HashMap<String, Vec<usize>>,
}

impl MisreadLexiconStore {
    pub fn build(scheme: &str, profile: &str) -> Self {
        let mut index: HashMap<String, Vec<usize>> = HashMap::with_capacity(ENTRIES.len());
        let is_shuangpin = scheme != "quanpin";
        for (i, entry) in ENTRIES.iter().enumerate() {
            for &py in entry.misread_pinyins {
                let code = if is_shuangpin {
                    let Some(sp) = encode_shuangpin(py, profile) else {
                        continue;
                    };
                    sp.replace('\'', "")
                } else {
                    py.replace('\'', "")
                };
                if code.is_empty() {
                    continue;
                }
                let bucket = index.entry(code).or_default();
                if !bucket.contains(&i) {
                    bucket.push(i);
                }
            }
        }
        Self { index }
    }

    pub fn lookup(&self, raw_lower: &str) -> Vec<MisreadMatch> {
        let Some(indices) = self.index.get(raw_lower) else {
            return Vec::new();
        };
        indices
            .iter()
            .map(|&idx| MisreadMatch {
                virtual_index: MISREAD_INDEX_BASE + idx,
                word: ENTRIES[idx].word,
                display_text: ENTRIES[idx].display_text,
            })
            .collect()
    }

    pub fn word_for_index(&self, virtual_index: usize) -> Option<&'static str> {
        let idx = virtual_index.checked_sub(MISREAD_INDEX_BASE)?;
        ENTRIES.get(idx).map(|e| e.word)
    }
}

/// 仅对 `display_text` 中括号外的汉字执行简繁转换，保留括号内的带调正音标注（如 `(wàn)`）。
pub fn convert_display_text_s2t<F: Fn(&str) -> String>(display_text: &str, convert_fn: F) -> String {
    let mut out = String::with_capacity(display_text.len());
    let mut rest = display_text;
    while let Some(open) = rest.find('(') {
        if open > 0 {
            out.push_str(&convert_fn(&rest[..open]));
        }
        let after_open = &rest[open..];
        if let Some(close) = after_open.find(')') {
            out.push_str(&after_open[..=close]);
            rest = &after_open[close + 1..];
        } else {
            out.push_str(after_open);
            rest = "";
            break;
        }
    }
    if !rest.is_empty() {
        out.push_str(&convert_fn(rest));
    }
    out
}

#[cfg(test)]
mod tests {
    use std::collections::HashSet;

    use super::*;

    #[test]
    fn every_entry_encodes_cleanly_in_quanpin_xiaohe_and_ziranma() {
        let mut seen_words = HashSet::new();
        for entry in ENTRIES {
            assert!(
                seen_words.insert(entry.word),
                "duplicate misread lexicon word: {}",
                entry.word
            );
            assert!(
                entry.display_text.contains('(') && entry.display_text.contains(')'),
                "display_text missing tone annotation: {}",
                entry.display_text
            );
            // 去掉括号标注后的汉字应等于纯净词本身
            let stripped = strip_parens(entry.display_text);
            assert_eq!(
                stripped, entry.word,
                "display_text {} stripped to {}, expected {}",
                entry.display_text, stripped, entry.word
            );
            for &py in entry.misread_pinyins {
                assert!(
                    encode_shuangpin(py, "xiaohe").is_some(),
                    "failed xiaohe encode for {} ({py})",
                    entry.word
                );
                assert!(
                    encode_shuangpin(py, "ziranma").is_some(),
                    "failed ziranma encode for {} ({py})",
                    entry.word
                );
            }
        }
    }

    fn strip_parens(s: &str) -> String {
        let mut out = String::new();
        let mut in_paren = false;
        for ch in s.chars() {
            match ch {
                '(' => in_paren = true,
                ')' => in_paren = false,
                _ if !in_paren => out.push(ch),
                _ => {}
            }
        }
        out
    }

    #[test]
    fn lookup_matches_common_misreadings_in_quanpin_and_shuangpin() {
        let qp = MisreadLexiconStore::build("quanpin", "xiaohe");
        let tm = qp.lookup("tengman");
        assert_eq!(tm.len(), 1);
        assert_eq!(tm[0].word, "藤蔓");
        assert_eq!(tm[0].display_text, "藤蔓(wàn)");

        let fx = qp.lookup("faxiao");
        assert_eq!(fx[0].word, "发酵");
        assert_eq!(fx[0].display_text, "发酵(jiào)");

        let gy = qp.lookup("geiyu");
        assert_eq!(gy[0].word, "给予");
        assert_eq!(gy[0].display_text, "给(jǐ)予");

        let xh = MisreadLexiconStore::build("shuangpin", "xiaohe");
        assert_eq!(xh.lookup("tgmj")[0].word, "藤蔓");
        assert_eq!(xh.lookup("faxn")[0].word, "发酵");
        assert_eq!(xh.lookup("gwyu")[0].word, "给予");
        assert_eq!(xh.lookup("jnse")[0].word, "角色");

        let zrm = MisreadLexiconStore::build("shuangpin", "ziranma");
        assert_eq!(zrm.lookup("tgmj")[0].word, "藤蔓");
        assert_eq!(zrm.lookup("faxc")[0].word, "发酵");
    }

    #[test]
    fn s2t_preserves_tone_annotations() {
        let converted = convert_display_text_s2t("给(jǐ)予", |s| s.replace('给', "給"));
        assert_eq!(converted, "給(jǐ)予");
        let converted2 = convert_display_text_s2t("藤蔓(wàn)", |s| s.to_owned());
        assert_eq!(converted2, "藤蔓(wàn)");
    }
}
