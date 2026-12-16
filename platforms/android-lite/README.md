# MSIME Lite (Android)

基于水杉输入法纯 Rust 核心引擎（`crates/engine`）打造的极简 Android 输入法，采用 **GPL-3.0-only** 开源协议。

## 核心特点
- **Android 12+ 原生莫奈取色（Material You Dynamic Color）**：键盘底色、普通键帽、功能键、高亮回车键自动跟随壁纸与深浅色切换，无须皮肤包。
- **Gboard 1:1 26 键布局与交互手感**：
  - `ACTION_DOWN` 瞬间触发线性马达 `PRIMITIVE_TICK` / `PRIMITIVE_LOW_TICK` 分区震动 + `SoundPool` 低延迟分区按键音。
  - 支持空格左右滑动移光标、退格长按连删与左滑快删、按键预览气泡与长按数字/标点。
- **精简高效的输入方案**：
  - 仅保留 **全拼**、**小鹤双拼** 与基础英文，零遥测、零账号、零离线语音/AI/背单词包袱。
  - 内置 **小鹤形码 / 自然码辅助码** 支持与 **自定义辅码表导入**。
  - 原生接入水杉引擎的**万象式直接辅助码**与 **`/` 四码收缩**（手机端编码中短按 `,` 触发四码收缩，长按 `,` 上屏首选 + `，`，设置页与工具栏均提供一键开关）。
- **系统 Google 语音调用**：工具栏麦克风一键拉起系统 Google 语音输入，不打包任何语音模型。
- **个人词库持久化与备份**：设置页一键导出/恢复本地 SQLite 用户词库（`msime_user.db`），告别丢词库。

## 云端自动构建 APK
推送至 `feat/gboard-monet` 分支或在 GitHub 仓库 **Actions → Build MSIME Lite Android APK → Run workflow** 手动触发，约 5 分钟即可在构建产物的 **Artifacts** 中下载 `msime-lite-*-arm64-v8a.apk` 安装到手机。
