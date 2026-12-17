# MSIME Lite

> 极简 Android 中文输入法：原生 Material You 莫奈取色 · Gboard 布局与触觉手感 · 全拼 / 小鹤双拼 / 自然码双拼 + 直接辅助码 · 零遥测离线运行。

[![Build MSIME Lite Android APK](https://github.com/penghuichou/msime/actions/workflows/build-android-lite.yml/badge.svg?branch=feat/gboard-monet)](https://github.com/penghuichou/msime/actions/workflows/build-android-lite.yml)
[![License: GPL-3.0-only](https://img.shields.io/badge/license-GPL--3.0--only-blue.svg)](LICENSE)
[![Android 9+](https://img.shields.io/badge/Android-9%2B%20(arm64--v8a)-34A853?logo=android&logoColor=white)](https://github.com/penghuichou/msime/releases)

---

## 为什么做 MSIME Lite

我长期在手机上使用 Gboard，非常喜欢它的简单、美观——尤其是 Android 原生 **Material You 莫奈动态取色**、合理的 26 键排布，以及清脆跟手的线性马达震动与按键音反馈。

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

**提醒：本项目主要是为了自用，因为是纯AI开发的，我并不懂代码，所以如果有任何意见或者想法，很抱歉大概率我无法实现。**

---

## 核心特性

* **原生 Material You 莫奈取色（Android 12+）**
  * 键盘底色、键帽、功能键、胶囊回车键、气泡预览及设置页面全部跟随系统壁纸与深浅模式实时变化，无需皮肤包。
  * 桌面图标自带 Android 13+ `<monochrome>` 单色层，自动适配 Pixel 主题图标（Themed Icons）。
* **Gboard 级布局、视觉与交互手感**
  * 1:1 对齐 Gboard 4 行 26 键比例与统一 Material Rounded 矢量图标风格。
  * `ACTION_DOWN` 瞬间触发 Android 线性马达 `PRIMITIVE_CLICK` + `VibrationAttributes.USAGE_TOUCH` 分区震动，搭配低延迟 `SoundPool` 分区按键音（字母 / 空格 / 退格 / 回车）。
  * 内置 Gboard 同款 **实时上下拖动调整键盘高度与底部全面屏留白**（`⊞ → 调整大小`）。
  * Gboard 风格分组设置页（Material 3 Expressive）。
* **精简实用的中文输入体验**
  * 支持 **小鹤双拼**、**自然码双拼**、**全拼** 与基础 **English**。
  * 支持 **小鹤形码**、**自然码辅助码** 及 **设置页导入自定义辅助码表（`.txt`）**。
  * 原生开启 **万象式直接辅助码**（双拼后直接跟打形码，无需引导键）与 **逗号（`,`）四码收缩**（编码中短按 `,` 映射为 `/` 精准收缩单字，长按或下滑 `,` 直接上屏中文逗号 `，`），且在快捷面板和设置中随时可一键开关。
* **轻量实用工具，零冗余包袱**
  * **系统 Google 语音**：工具栏麦克风一键无缝拉起系统自带的 Google 语音输入，APK 不打包任何语音 SDK。
  * **本地剪贴板历史**：纯本地记录近期复制内容，点按即贴，绝不上传云端。
  * **固定高度表情面板**：8 列分类滚动，自动记录常用表情。
  * **个人词库防丢**：本地 SQLite 持久化记录用户词频与自造词，支持一键导出备份与恢复导入。
  * **零遥测、零广告、零联网依赖**：移除上游匿名统计与云端服务，彻底本地离线运行。

---

## 快捷手势一览

| 手势 / 按键 | 功能 |
| :--- | :--- |
| **长按空格键** | 呼出方案与辅助码快捷切换面板（小鹤双拼 / 自然码双拼 / 全拼 / English） |
| **空格键左右滑动** | 逐字平滑移动输入框光标（带微震反馈） |
| **字母键向下滑动 / 长按** | 快速输入右上角标的数字与常用符号 |
| **编码中短按 `,`** | 触发四码收缩（按双拼 + 形码精准过滤单字） |
| **编码中长按 / 下滑 `,`** | 首选上屏并紧跟中文逗号 `，` |
| **退格键左滑 / 长按** | 清空当前组字或快速删除词语 / 连续删除 |
| **长按候选词** | 以词定字（取该词首字上屏） |
| **工具栏 `⊞ → 调整大小`** | 上下拖动边线实时调节键盘高度与全面屏底部留白 |

---

## 安装与更新

### 方式 1：使用 Obtainium 自动追踪更新（推荐）
1. 在手机打开 **Obtainium** → 添加应用；
2. 填入本仓库地址：`https://github.com/penghuichou/msime`；
3. 自动抓取最新 GitHub Release 中的 `msime-lite-*-arm64-v8a.apk` 一键安装与后续更新。

### 方式 2：手动下载 APK
前往 [Releases](https://github.com/penghuichou/msime/releases) 页面下载最新的 `msime-lite-*-arm64-v8a.apk` 安装（要求 Android 9 及以上、`arm64-v8a` 设备；Android 12+ 支持莫奈动态取色）。

> 首次安装后打开 **MSIME Lite** 应用，点击「启用输入法」→「切换为当前键盘」即可使用；应用包名为 `io.github.penghuichou.msime.lite`，可与 Gboard 和官方水杉输入法共存。

---

## 仓库结构说明

本 Fork 保留了上游 `main` 分支以便追踪核心引擎更新，**MSIME Lite** 的全部改动独立维护在 `feat/gboard-monet` 分支的以下路径中：

* [`platforms/android-lite/rust-jni/`](platforms/android-lite/rust-jni/) — 极简纯 Rust JNI 桥接层（直连 `crates/engine`，无 C++ / vcpkg / ONNX 依赖）
* [`platforms/android-lite/app/`](platforms/android-lite/app/) — 原生 Kotlin Android 输入法宿主（莫奈取色、Gboard 布局、震动音效、表情/剪贴板/调整大小面板与设置页）
* [`.github/workflows/build-android-lite.yml`](.github/workflows/build-android-lite.yml) — GitHub Actions 自动编译与 Release 发布工作流

---

## 上游致谢与开源许可

* **上游项目**：本项目 Fork 自并深度致谢 [metasequoiaime/msime（水杉输入法）](https://github.com/metasequoiaime/msime)。
* **代码许可**：本仓库与 MSIME Lite Android 宿主遵循 **[GPL-3.0-only](LICENSE)** 开源协议；核心输入引擎 `crates/engine` 与 `crates/path-trust` 遵循其原有的 **MPL-2.0** 协议（详见 [`crates/engine/README.md`](crates/engine/README.md)）。
* **词库数据许可**：打包使用的基础全拼/双拼/英文词库来自上游锁定的 `msime-dictionary` 发布包（保留各自许可声明：中文主词库含 `rime-ice` GPL-3.0 数据、n-gram 表为 CC-BY-SA-4.0、英文词表为 SCOWL 许可）。
* **辅助码表说明**：小鹤形码与自然码辅助码方案权利归各方案原作者所有，详见 [`resources/helpcodes/ENGINE-NOTICE.md`](resources/helpcodes/ENGINE-NOTICE.md)。CI 工作流提供 `include_helpcodes` 选项，公开分发时可选择不内置码表，由用户在「设置 → 辅助码与四码收缩 → 导入自定义辅助码表」自行导入。
