package io.github.penghuichou.msime.lite.ui

import androidx.annotation.DrawableRes
import io.github.penghuichou.msime.lite.R

/**
 * All customizable MSIME Lite toolbar & feature-drawer tools.
 * Exactly 5 tools are pinned across the middle of the top toolbar;
 * the remaining tools live in the Gboard-style ⊞ Feature Drawer and can be
 * dragged into/reordered on the toolbar at any time.
 */
enum class ToolbarTool(
    val id: String,
    val label: String,
    @DrawableRes val iconRes: Int,
    val hasChevron: Boolean = true,
) {
    SETTINGS("settings", "设置", R.drawable.ic_toolbar_settings, true),
    CLIPBOARD("clipboard", "剪贴板", R.drawable.ic_toolbar_clipboard, true),
    TEXT_EDIT("text_edit", "文本编辑", R.drawable.ic_toolbar_text_edit, true),
    UNDO("undo", "撤销", R.drawable.ic_toolbar_undo, false),
    REDO("redo", "重做", R.drawable.ic_toolbar_redo, false),
    EMOJI("emoji", "表情", R.drawable.ic_key_emoji, true),
    RESIZE("resize", "调整大小", R.drawable.ic_toolbar_resize, true),
    ONE_HANDED("one_handed", "单手模式", R.drawable.ic_toolbar_one_handed, false),
    INPUT_SCHEME("scheme", "输入方案", R.drawable.ic_toolbar_scheme, true),
    LANG_TOGGLE("lang", "中/英切换", R.drawable.ic_toolbar_lang, false),
    TRADITIONAL("traditional", "简繁切换", R.drawable.ic_toolbar_traditional, false),
    NUM_CONVERT("num_convert", "数字转换", R.drawable.ic_toolbar_num_convert, false),
    CHAIZI("chaizi", "拆字反查", R.drawable.ic_toolbar_chaizi, false),
    DIRECT_HELPCODE("direct_helpcode", "直接辅助", R.drawable.ic_settings_helpcode, false),
    COMMA_NARROW("comma_narrow", "逗号收缩", R.drawable.ic_settings_tune, false),
    ;

    companion object {
        const val TOOLBAR_SLOT_COUNT = 5

        val DEFAULT_PINNED: List<ToolbarTool> = listOf(
            EMOJI,
            CLIPBOARD,
            TEXT_EDIT,
            UNDO,
            REDO,
        )

        fun fromId(id: String): ToolbarTool? = entries.firstOrNull { it.id == id }

        fun sanitizePinned(ids: List<String>): List<ToolbarTool> {
            val result = ArrayList<ToolbarTool>(TOOLBAR_SLOT_COUNT)
            for (raw in ids) {
                val tool = fromId(raw) ?: continue
                if (tool !in result) {
                    result.add(tool)
                    if (result.size == TOOLBAR_SLOT_COUNT) break
                }
            }
            for (fallback in DEFAULT_PINNED + entries) {
                if (result.size == TOOLBAR_SLOT_COUNT) break
                if (fallback !in result) result.add(fallback)
            }
            return result
        }

        /** 按用户自定义顺序生成抽屉内未固定工具列表，自动补齐新增工具并剔除已固定到工具栏的项 */
        fun sanitizeDrawerOrder(ids: List<String>, pinned: List<ToolbarTool>): List<ToolbarTool> {
            val pinnedSet = pinned.toSet()
            val result = ArrayList<ToolbarTool>(entries.size)
            for (raw in ids) {
                val tool = fromId(raw) ?: continue
                if (tool !in pinnedSet && tool !in result) {
                    result.add(tool)
                }
            }
            for (fallback in entries) {
                if (fallback !in pinnedSet && fallback !in result) {
                    result.add(fallback)
                }
            }
            return result
        }
    }
}
