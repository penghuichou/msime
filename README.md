# MSIME Lite

> 极简 Android 中文输入法：原生 Material You 莫奈取色 · Gboard 布局与触觉手感 · 全拼 / 小鹤双拼 / 自然码双拼 + 直接辅助码 · 零遥测离线运行。

[![Build MSIME Lite Android APK](https://github.com/penghuichou/msime/actions/workflows/build-android-lite.yml/badge.svg?branch=feat/gboard-monet)](https://github.com/penghuichou/msime/actions/workflows/build-android-lite.yml)
[![License: GPL-3.0-only](https://img.shields.io/badge/license-GPL--3.0--only-blue.svg)](LICENSE)
[![Android 9+](https://img.shields.io/badge/Android-9%2B%20(arm64--v8a)-34A853?logo=android&logoColor=white)](https://github.com/penghuichou/msime/releases)

---

## 为什么做 MSIME Lite

我长期在 Google Pixel 系列手机上使用 Gboard，非常喜欢它的简单、美观——尤其是 Android 原生 **Material You 莫奈动态取色**、合理的 26 键排布，以及清脆跟手的线性马达震动与按键音反馈。

但 Gboard 有两个始终绕不开的痛点：
1. **词库跟不上**：联想功能和词库更新的及时性很差；
2. **容易忘记词库**：长期打出来的词频和常用词会莫名丢失；
3. **双拼没有辅助码**：日常使用小鹤双拼时，遇到生僻字或重码只能反复翻页。

为此我也陆续尝试过同文（Trime / Rime）、小企鹅（Fcitx5）、青简、水杉、微信输入法、豆包输入法等众多手机端输入法，却总有几处难以妥协的地方：
* **外观与配色**：大多数不支持原生莫奈取色，界面和图标风格与原生 Android / Pixel 系统割裂，震动与按键音手感也和 Gboard 差距明显；
* **过于沉重**：要么需要折腾插件、脚本与庞大配置导致切换输入法都发卡，要么塞进了背单词、AI 候选、离线语音模型、云账号同步等用不上的功能，拖慢了本该轻快纯粹的输入体验。

既然开源世界里已经有了 [水杉输入法（MSIME）](https://github.com/metasequoiaime/msime) 这样优秀的纯 Rust 输入引擎（原生支持词格整句、全拼/双拼、直接辅助码与本地 SQLite 学词），我决定在它的 Fork 之上做一次彻底的**减法与换壳**：
* **只复用最核心的纯 Rust 引擎（`crates/engine`）**，剥离遥测、账号、背单词、手写、AI 候选、离线语音大模型及小众语言方案；
* **从零编写极简的 Kotlin 原生 Android 宿主（`platforms/android-lite`）**，以 Gboard 为视觉与交互标杆，还原莫奈动态取色、清脆震动音效和顺手的触屏手势。

**提醒：本项目主要是为了自用，仅在 Pixel 系列手机上安装使用过，因为是纯AI开发的，我并不懂代码，所以如果有任何意见或者想法，很抱歉大概率我无法实现。**

---

## 核心特性

* **原生 Material You 莫奈取色与自定义主题（Android 12+）**
  * 默认跟随系统壁纸与深浅模式实时取色，同时支持在 **设置 → 主题** 中切换 **跟随系统 / 始终浅色 / 始终深色**。
  * 内置 **动态颜色、经典默认（Google 蓝）及 8 套精选纯色预设**，并支持**从相册自定义键盘背景图**（可调背景遮罩暗度与按键透明度）。
  * 桌面图标自带 Android 13+ `<monochrome>` 单色层，自动适配 Pixel 主题图标（Themed Icons）。
* **1:1 复刻 Gboard 视觉、触觉与交互细节**
  * 4 行 26 键比例、统一 Material Rounded 矢量图标风格与高清晰度字体排版。
  * `ACTION_DOWN` 瞬间触发 Android 线性马达 `PRIMITIVE_CLICK` + `VibrationAttributes.USAGE_TOUCH` 分区震动，搭配低延迟 `SoundPool` 分区按键音（字母 / 空格 / 退格 / 回车）。
  * **零跳动悬浮预编辑标签**：工具栏与候选栏锁定恒定 `48dp` 高度，预编辑串紧贴左上角悬浮显示，不推挤应用界面。
  * **Gboard 同款可拖拽 5 槽工具栏 & 左右翻页功能抽屉**：左右固定功能键（Logo）与语音键（`🎙`），中间 5 槽支持长按或点 `✎` 自由拖拽排序与替换；功能抽屉按每页 6 项左右整页滑动翻页（涵盖 **设置、剪贴板、文本编辑、撤销、重做、表情、调整大小、单手模式、输入方案、中/英切换、简繁切换、数字转换、拆字反查、直接辅助、逗号收缩**）。
  * **智能场景九宫格数字盘 & 中英自适应符号页**：进入纯数字、数字密码、验证码、金额、电话或日期框自动切换 Gboard 经典 4 列大键九宫格（数字密码框自动关闭按键放大气泡保护隐私）；`?123` 符号页支持中英自适应标点，底部保留半角 `,` / `.` 与 `1234` 手动切九宫格入口。
  * **三栏展开候选栏 + 防豆腐块过滤**：左栏支持一键切换 **全部 / 单字**，右栏配翻页 / 退格 / 回车，并基于系统 `Paint.hasGlyph()` 自动过滤手机字体缺失的生僻方框叉字形；候选栏字号支持 `15–26sp` 自由调节。
  * **多指高速打字防误触**：支持双指交替 rollover，长按延迟（`200–550ms`）与下滑符号灵敏度（低 / 正常 / 高）均可调。
  * **单手键盘 & 实时调整大小**：支持左/右手单手模式（带侧边换手与还原全宽键），以及 Gboard 同款上下拖边线实时调节键盘高度与全面屏底部留白。
* **专注高效的中文与中英混输引擎**
  * 支持 **小鹤双拼**、**自然码双拼**、**全拼** 与 **English**（支持单击单次大写、双击大写锁定 Caps Lock 与英文句首自动大写），并支持基于 OpenCC 词表的离线 **简体 / 繁体中文** 一键切换。
  * 支持 **小鹤形码**、**自然码辅助码** 及 **设置页导入自定义辅助码表（`.txt`）**；原生开启 **万象式直接辅助码** 与 **逗号（`,`）四码收缩**。
  * **26 键真实触摸坐标容错纠错**：实时向水杉 Rust 引擎上报键位几何与每次敲击的真实落点坐标，并支持细分控制相邻误触、字母颠倒与漏/多打纠错。
  * **候选词 Emoji 联想、中文下混输英文 & 中英混合词**：输入中文词自动推荐对应 Emoji（如 `微笑 → 😊`）；双拼/全拼下支持全小写直出 `C盘`、`UP主`、`B站`、`docker容器` 等中英混合词与整句混输（默认严守不抢中文第 1 位，选满词频后自动前移），并内置双拼 2 字母撞车护栏。
  * **中英/数字自动空格 & 成对符号补全**：支持盘古之白自动空格、中英文独立成对符号自动补全（光标居中，空括号退格一键双删）以及双击空格句号、英文标点自动空格、撇号自动切回等快捷键。
  * **动态词频调整 & 长按管理候选词**：内置 **线性前移（默认 2 次前移 1 位）/ 折半前移 / 平滑提权 / 快速置顶 / 关闭** 5 种调频策略，触发次数与步长均可自定义；长按任意候选词可就地选择 **置顶 / 删除 / 首字**。
* **轻量实用工具，零冗余包袱**
  * **轻量数字转换（V 模式）与拆字反查（C 模式）**：统一集成在功能抽屉中（全拼/双拼一致、不冲突 Shift 临时英文），支持中文数字与大写金额、公历日期与农历、常用单位换算，以及部件拼音反查生僻字与带调读音。
  * **Gboard 同款文本编辑面板**：支持方向键连发、选择模式框选、行首/行尾跳转、全选 / 复制 / 粘贴 / 退格。
  * **系统 Google 语音**：工具栏麦克风一键无缝拉起系统自带的 Google 语音输入，APK 不打包任何语音 SDK。
  * **本地剪贴板历史 & 工具栏快捷粘贴胶囊**：支持文本与图片自动缓存（可自定义保留条数与有效期，过期自动清理），近期复制内容自动在顶部工具栏弹出 Gboard 同款一键粘贴胶囊（支持图片缩略图与敏感内容脱敏），纯本地离线存储。
  * **个人词库防丢 & 词库自动跟进**：本地 SQLite 持久化记录用户词频与自造词，支持一键导出备份与恢复导入；CI 每周自动检查并经 Rust 引擎兼容性验证后同步水杉上游词库。
  * **零遥测、零广告、零联网依赖**：移除上游匿名统计与云端服务，彻底本地离线运行。

---

## 快捷手势一览

| 手势 / 按键 | 功能 |
| :--- | :--- |
| **长按空格键** | 呼出 Pixel Material 3 居中「键盘」选择器（置顶 MSIME Lite 简体中文 / English，下方精简展示其他真实键盘一键切换） |
| **工具栏 `⊞ → 输入方案`** | 在键盘内快速切换内置方案（小鹤双拼 / 自然码双拼 / 全拼 / English），也可拖拽固定到顶部工具栏 |
| **空格键左右滑动** | 逐字平滑移动输入框光标（带微震反馈） |
| **双击空格键（可选）** | 非组字态快速连按两次空格插入句号（中文 `。` / 英文 `. `） |
| **单击 / 双击 Shift** | 中文下默认按 Shift 进入 Gboard 风格临时英文单词候选（上屏自动回中文，设置可开关）；双击进入大写锁定（Caps Lock） |
| **字母键向下滑动 / 长按** | 快速输入右上角标的数字与常用符号（中文 `Z` 键为顿号 `、`，`X`/`C` 为双/单引号并支持成对补全） |
| **编码中短按 `,`** | 触发四码收缩（按双拼 + 形码精准过滤单字） |
| **编码中长按 / 下滑 `,`** | 首选上屏并紧跟中文逗号 `，` |
| **退格键短按 / 左滑 / 长按** | 有联想词时先清空联想栏不删正文；空括号中间一键双删；左滑清空组字或删词；长按连发删除 |
| **长按候选词** | 弹出悬浮菜单：**置顶 / 删除 / 首字（以词定字）** |
| **工具栏 `⊞ → ✎` 或长按工具栏图标** | 进入自定义编辑态，拖拽排序或替换顶部 5 个常用工具 |
| **工具栏 `⊞ → 文本编辑 / 调整大小 / 单手模式`** | 打开 Gboard 风格文本编辑面板、实时拖边线调高度留白或一键切换单手键盘 |

---

## 安装与更新

### 方式 1：使用 Obtainium 自动追踪更新（推荐）
1. 在手机打开 **Obtainium** → 添加应用；
2. 填入本仓库地址：`https://github.com/penghuichou/msime`；
3. 自动抓取最新 GitHub Release 中的 `msime-lite-*-arm64-v8a.apk` 一键安装与后续更新（采用固定 Release 签名密钥，后续可无缝覆盖升级）。

### 方式 2：手动下载 APK
前往 [Releases](https://github.com/penghuichou/msime/releases) 页面下载最新的 `msime-lite-*-arm64-v8a.apk` 安装（要求 Android 9 及以上、`arm64-v8a` 设备；Android 12+ 支持莫奈动态取色）。

> 首次安装后打开 **MSIME Lite** 应用，点击「启用输入法」→「切换为当前键盘」即可使用；应用包名为 `io.github.penghuichou.msime.lite`，可与 Gboard 和官方水杉输入法共存。

---

## 仓库结构说明

本 Fork 保留了上游 `main` 分支以便按需同步核心引擎更新，**MSIME Lite** 的全部改动独立维护在 `feat/gboard-monet` 分支的以下路径中：

* [`platforms/android-lite/rust-jni/`](platforms/android-lite/rust-jni/) — 极简纯 Rust JNI 桥接层（直连 `crates/engine`，无 C++ / vcpkg / ONNX 依赖）
* [`platforms/android-lite/app/`](platforms/android-lite/app/) — 原生 Kotlin Android 输入法宿主（莫奈/自定义主题、Gboard 布局与可编辑工具栏、触点容错、震动音效、文本编辑/表情/剪贴板/单手/展开候选面板与设置页）
* [`.github/workflows/build-android-lite.yml`](.github/workflows/build-android-lite.yml) — GitHub Actions 自动测试、编译与 Release 发布工作流
* [`.github/workflows/sync-upstream-dict.yml`](.github/workflows/sync-upstream-dict.yml) — 每周自动检测水杉上游词库更新、运行 Rust 引擎兼容性验证并自动发版的工作流

---

## 上游致谢与开源许可

* **上游项目**：本项目 Fork 自并深度致谢 [metasequoiaime/msime（水杉输入法）](https://github.com/metasequoiaime/msime)。
* **代码许可**：本仓库与 MSIME Lite Android 宿主遵循 **[GPL-3.0-only](LICENSE)** 开源协议；核心输入引擎 `crates/engine` 与 `crates/path-trust` 遵循其原有的 **MPL-2.0** 协议（详见 [`crates/engine/README.md`](crates/engine/README.md)）。
* **词库数据许可**：打包使用的基础全拼/双拼/英文词库来自上游锁定的 `msime-dictionary` 发布包（保留各自许可声明：中文主词库含 `rime-ice` GPL-3.0 数据、n-gram 表为 CC-BY-SA-4.0、英文词表为 SCOWL 许可）。
* **辅助码表说明**：小鹤形码与自然码辅助码方案权利归各方案原作者所有，详见 [`resources/helpcodes/ENGINE-NOTICE.md`](resources/helpcodes/ENGINE-NOTICE.md)。CI 工作流提供 `include_helpcodes` 选项，公开分发时可选择不内置码表，由用户在「设置 → 辅助码与四码收缩 → 导入自定义辅助码表」自行导入。
