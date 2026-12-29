package io.github.penghuichou.msime.lite.prefs

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class ClipboardEntry(
    val id: String,
    val type: String,
    val text: String = "",
    val imageFileName: String = "",
    val mimeType: String = "",
    val timestampMs: Long = 0L,
    val sensitive: Boolean = false,
) {
    val isImage: Boolean get() = type == TYPE_IMAGE && imageFileName.isNotEmpty()

    /** 用于去重和记录是否已被快捷胶囊消费的唯一键 */
    fun suggestionKey(): String = if (isImage) {
        "img:$timestampMs:$id"
    } else {
        "txt:$timestampMs:${text.hashCode()}"
    }

    companion object {
        const val TYPE_TEXT = "text"
        const val TYPE_IMAGE = "image"
    }
}

class LitePrefs(context: Context) {
    private val appContext: Context = context.applicationContext
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** "shuangpin" or "quanpin" */
    var scheme: String
        get() = prefs.getString(KEY_SCHEME, SCHEME_SHUANGPIN) ?: SCHEME_SHUANGPIN
        set(value) {
            prefs.edit().putString(KEY_SCHEME, value).apply()
            bumpConfigVersion()
        }

    /** "xiaohe" or "ziranma" */
    var shuangpinProfile: String
        get() = prefs.getString(KEY_SHUANGPIN_PROFILE, PROFILE_XIAOHE) ?: PROFILE_XIAOHE
        set(value) {
            prefs.edit().putString(KEY_SHUANGPIN_PROFILE, value).apply()
            bumpConfigVersion()
        }

    fun activeChineseSchemeLabel(): String {
        return if (scheme == SCHEME_QUANPIN) {
            "全拼"
        } else if (shuangpinProfile == PROFILE_ZIRANMA) {
            "自然码双拼"
        } else {
            "小鹤双拼"
        }
    }

    var helpcodeEnabled: Boolean
        get() = prefs.getBoolean(KEY_HELPCODE_ENABLED, true)
        set(value) {
            prefs.edit().putBoolean(KEY_HELPCODE_ENABLED, value).apply()
            bumpConfigVersion()
        }

    /** "xiaohe", "ziranma", or "custom/<stem>" */
    var helpcodeSchema: String
        get() = prefs.getString(KEY_HELPCODE_SCHEMA, HELPCODE_XIAOHE) ?: HELPCODE_XIAOHE
        set(value) {
            prefs.edit().putString(KEY_HELPCODE_SCHEMA, value).apply()
            bumpConfigVersion()
        }

    var customHelpcodeLabel: String
        get() = prefs.getString(KEY_CUSTOM_HELPCODE_LABEL, "") ?: ""
        set(value) {
            prefs.edit().putString(KEY_CUSTOM_HELPCODE_LABEL, value).apply()
        }

    /** 万象式直接辅助码总开关 */
    var directHelpcode: Boolean
        get() = prefs.getBoolean(KEY_DIRECT_HELPCODE, true)
        set(value) {
            prefs.edit().putBoolean(KEY_DIRECT_HELPCODE, value).apply()
            bumpConfigVersion()
        }

    /** 编码态短按逗号触发四码收缩（映射到引擎 '/'） */
    var commaNarrowing: Boolean
        get() = prefs.getBoolean(KEY_COMMA_NARROWING, true)
        set(value) {
            prefs.edit().putBoolean(KEY_COMMA_NARROWING, value).apply()
            bumpConfigVersion()
        }

    var showHelpcodeHint: Boolean
        get() = prefs.getBoolean(KEY_SHOW_HELPCODE_HINT, true)
        set(value) {
            prefs.edit().putBoolean(KEY_SHOW_HELPCODE_HINT, value).apply()
            bumpConfigVersion()
        }

    var shuangpinPreeditRaw: Boolean
        get() = prefs.getBoolean(KEY_SHUANGPIN_PREEDIT_RAW, true)
        set(value) {
            prefs.edit().putBoolean(KEY_SHUANGPIN_PREEDIT_RAW, value).apply()
            bumpConfigVersion()
        }

    var autocorrect: Boolean
        get() = prefs.getBoolean(KEY_AUTOCORRECT, true)
        set(value) {
            prefs.edit().putBoolean(KEY_AUTOCORRECT, value).apply()
            bumpConfigVersion()
        }

    var learning: Boolean
        get() = prefs.getBoolean(KEY_LEARNING, true)
        set(value) {
            prefs.edit().putBoolean(KEY_LEARNING, value).apply()
            bumpConfigVersion()
        }

    var mixedEmoji: Boolean
        get() = prefs.getBoolean(KEY_MIXED_EMOJI, true)
        set(value) {
            prefs.edit().putBoolean(KEY_MIXED_EMOJI, value).apply()
            bumpConfigVersion()
        }

    /** 候选词符号联想开关（如 等于 -> =、大于 -> > ≥、一 -> ①，与 Emoji 开关独立，默认开） */
    var mixedSymbol: Boolean
        get() = prefs.getBoolean(KEY_MIXED_SYMBOL, true)
        set(value) {
            prefs.edit().putBoolean(KEY_MIXED_SYMBOL, value).apply()
            bumpConfigVersion()
        }

    var mixedEnglish: Boolean
        get() = prefs.getBoolean(KEY_MIXED_ENGLISH, true)
        set(value) {
            prefs.edit().putBoolean(KEY_MIXED_ENGLISH, value).apply()
            bumpConfigVersion()
        }

    /** 中英混合词与护栏版中英整句混输（如 C盘 / UP主 / B站 / docker容器，默认开） */
    var mixedCjkEnglish: Boolean
        get() = prefs.getBoolean(KEY_MIXED_CJK_ENGLISH, true)
        set(value) {
            prefs.edit().putBoolean(KEY_MIXED_CJK_ENGLISH, value).apply()
            bumpConfigVersion()
        }

    /** 输出繁体中文开关（默认关闭，输出简体） */
    var traditionalChinese: Boolean
        get() = prefs.getBoolean(KEY_TRADITIONAL_CHINESE, false)
        set(value) {
            prefs.edit().putBoolean(KEY_TRADITIONAL_CHINESE, value).apply()
            bumpConfigVersion()
        }

    /** 双拼三/四字词语与成语常态简拼开关（同时支持双拼声母 zmhu 与全拼首字母 zmhs，默认开） */
    var shuangpinJianpin: Boolean
        get() = prefs.getBoolean(KEY_SHUANGPIN_JIANPIN, true)
        set(value) {
            prefs.edit().putBoolean(KEY_SHUANGPIN_JIANPIN, value).apply()
            bumpConfigVersion()
        }

    /** 读取通讯录姓名词库开关（仅读取姓名，不读取联系方式，默认关闭） */
    var contactsNameEnabled: Boolean
        get() = prefs.getBoolean(KEY_CONTACTS_NAME_ENABLED, false)
        set(value) {
            prefs.edit().putBoolean(KEY_CONTACTS_NAME_ENABLED, value).apply()
            bumpConfigVersion()
        }

    /** 已同步到本地词库的通讯录姓名数量（仅用于设置页展示） */
    var contactsSyncedCount: Int
        get() = prefs.getInt(KEY_CONTACTS_SYNCED_COUNT, 0).coerceAtLeast(0)
        set(value) = prefs.edit().putInt(KEY_CONTACTS_SYNCED_COUNT, value.coerceAtLeast(0)).apply()

    /** Minimum letters before mixed English candidates appear in Chinese mode (2..6, default 3) */
    var englishMinLen: Int
        get() = prefs.getInt(KEY_ENGLISH_MIN_LEN, 3).coerceIn(2, 6)
        set(value) {
            prefs.edit().putInt(KEY_ENGLISH_MIN_LEN, value.coerceIn(2, 6)).apply()
            bumpConfigVersion()
        }

    /** "linear" | "halve" | "promote" | "pin" | "disabled" */
    var frequencyMode: String
        get() = prefs.getString(KEY_FREQUENCY_MODE, FREQ_LINEAR) ?: FREQ_LINEAR
        set(value) {
            prefs.edit().putString(KEY_FREQUENCY_MODE, value).apply()
            bumpConfigVersion()
        }

    /** 1..10 commits before frequency shift triggers (default 2) */
    var frequencyTriggerCount: Int
        get() = prefs.getInt(KEY_FREQUENCY_TRIGGER_COUNT, 2).coerceIn(1, 10)
        set(value) {
            prefs.edit().putInt(KEY_FREQUENCY_TRIGGER_COUNT, value.coerceIn(1, 10)).apply()
            bumpConfigVersion()
        }

    /** 1..10 slots moved forward per trigger in Linear mode (default 1) */
    var frequencyLinearStep: Int
        get() = prefs.getInt(KEY_FREQUENCY_LINEAR_STEP, 1).coerceIn(1, 10)
        set(value) {
            prefs.edit().putInt(KEY_FREQUENCY_LINEAR_STEP, value.coerceIn(1, 10)).apply()
            bumpConfigVersion()
        }

    var nextWordPrediction: Boolean
        get() = prefs.getBoolean(KEY_NEXT_WORD_PREDICTION, true)
        set(value) {
            prefs.edit().putBoolean(KEY_NEXT_WORD_PREDICTION, value).apply()
            bumpConfigVersion()
        }

    /** 非组字态存在联想词时，按退格是否一次同时删掉上屏文字和联想词（关闭则首次清联想、二次删文字） */
    var backspaceDeleteWithPrediction: Boolean
        get() = prefs.getBoolean(KEY_BACKSPACE_DELETE_WITH_PREDICTION, true)
        set(value) = prefs.edit().putBoolean(KEY_BACKSPACE_DELETE_WITH_PREDICTION, value).apply()

    var touchCorrection: Boolean
        get() = prefs.getBoolean(KEY_TOUCH_CORRECTION, true)
        set(value) {
            prefs.edit().putBoolean(KEY_TOUCH_CORRECTION, value).apply()
            bumpConfigVersion()
        }

    var autocorrectTransposition: Boolean
        get() = prefs.getBoolean(KEY_AUTOCORRECT_TRANSPOSITION, true)
        set(value) {
            prefs.edit().putBoolean(KEY_AUTOCORRECT_TRANSPOSITION, value).apply()
            bumpConfigVersion()
        }

    var autocorrectNeighbor: Boolean
        get() = prefs.getBoolean(KEY_AUTOCORRECT_NEIGHBOR, true)
        set(value) {
            prefs.edit().putBoolean(KEY_AUTOCORRECT_NEIGHBOR, value).apply()
            bumpConfigVersion()
        }

    var autocorrectMissingExtra: Boolean
        get() = prefs.getBoolean(KEY_AUTOCORRECT_MISSING_EXTRA, true)
        set(value) {
            prefs.edit().putBoolean(KEY_AUTOCORRECT_MISSING_EXTRA, value).apply()
            bumpConfigVersion()
        }

    /** 中文状态下按 Shift 临时进入英文单词候选模式（默认开，对齐 Gboard） */
    var shiftTempEnglish: Boolean
        get() = prefs.getBoolean(KEY_SHIFT_TEMP_ENGLISH, true)
        set(value) = prefs.edit().putBoolean(KEY_SHIFT_TEMP_ENGLISH, value).apply()

    var englishAutoCapitalize: Boolean
        get() = prefs.getBoolean(KEY_EN_AUTO_CAP, true)
        set(value) = prefs.edit().putBoolean(KEY_EN_AUTO_CAP, value).apply()

    var pairedPunctZh: Boolean
        get() = prefs.getBoolean(KEY_PAIRED_PUNCT_ZH, true)
        set(value) = prefs.edit().putBoolean(KEY_PAIRED_PUNCT_ZH, value).apply()

    var pairedPunctEn: Boolean
        get() = prefs.getBoolean(KEY_PAIRED_PUNCT_EN, true)
        set(value) = prefs.edit().putBoolean(KEY_PAIRED_PUNCT_EN, value).apply()

    /** 常见误读拼音纠错开关（如 tengman -> 藤蔓(wàn)，上屏仅保留词本身，默认开） */
    var misreadCorrection: Boolean
        get() = prefs.getBoolean(KEY_MISREAD_CORRECTION, true)
        set(value) {
            prefs.edit().putBoolean(KEY_MISREAD_CORRECTION, value).apply()
            bumpConfigVersion()
        }

    /** 英文单词与中文间自动加空格（升级时自动继承旧 auto_space_cjk_ascii 开关值） */
    var autoSpaceCjkEn: Boolean
        get() = if (prefs.contains(KEY_AUTO_SPACE_CJK_EN)) {
            prefs.getBoolean(KEY_AUTO_SPACE_CJK_EN, true)
        } else {
            prefs.getBoolean(KEY_AUTO_SPACE_CJK_ASCII, true)
        }
        set(value) = prefs.edit().putBoolean(KEY_AUTO_SPACE_CJK_EN, value).apply()

    /** 数字与中英文间自动加空格（升级时自动继承旧 auto_space_cjk_ascii 开关值） */
    var autoSpaceDigit: Boolean
        get() = if (prefs.contains(KEY_AUTO_SPACE_DIGIT)) {
            prefs.getBoolean(KEY_AUTO_SPACE_DIGIT, true)
        } else {
            prefs.getBoolean(KEY_AUTO_SPACE_CJK_ASCII, true)
        }
        set(value) = prefs.edit().putBoolean(KEY_AUTO_SPACE_DIGIT, value).apply()

    var doubleSpacePeriod: Boolean
        get() = prefs.getBoolean(KEY_DOUBLE_SPACE_PERIOD, false)
        set(value) = prefs.edit().putBoolean(KEY_DOUBLE_SPACE_PERIOD, value).apply()

    var enSpaceAfterPunct: Boolean
        get() = prefs.getBoolean(KEY_EN_SPACE_AFTER_PUNCT, true)
        set(value) = prefs.edit().putBoolean(KEY_EN_SPACE_AFTER_PUNCT, value).apply()

    /** 英文单词上屏后自动插入空格（紧跟标点时自动回删多余空格，默认开） */
    var enAutoSpaceAfterWord: Boolean
        get() = prefs.getBoolean(KEY_EN_AUTO_SPACE_WORD, true)
        set(value) = prefs.edit().putBoolean(KEY_EN_AUTO_SPACE_WORD, value).apply()

    var autoSwitchAfterApostrophe: Boolean
        get() = prefs.getBoolean(KEY_AUTO_SWITCH_AFTER_APOSTROPHE, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_SWITCH_AFTER_APOSTROPHE, value).apply()

    var longPressSymbolEnabled: Boolean
        get() = prefs.getBoolean(KEY_LONG_PRESS_SYMBOL, true)
        set(value) = prefs.edit().putBoolean(KEY_LONG_PRESS_SYMBOL, value).apply()

    /** 200..550 ms (default 360ms) */
    var longPressDelayMs: Int
        get() = prefs.getInt(KEY_LONG_PRESS_DELAY_MS, 360).coerceIn(200, 550)
        set(value) = prefs.edit().putInt(KEY_LONG_PRESS_DELAY_MS, value.coerceIn(200, 550)).apply()

    /** 0 = 低 (防误触), 1 = 正常, 2 = 高 (灵敏) */
    var swipeDownSensitivity: Int
        get() = prefs.getInt(KEY_SWIPE_DOWN_SENSITIVITY, 1).coerceIn(0, 2)
        set(value) = prefs.edit().putInt(KEY_SWIPE_DOWN_SENSITIVITY, value.coerceIn(0, 2)).apply()

    /** "off" | "left" | "right" */
    var oneHandedMode: String
        get() = prefs.getString(KEY_ONE_HANDED_MODE, ONE_HANDED_OFF) ?: ONE_HANDED_OFF
        set(value) = prefs.edit().putString(KEY_ONE_HANDED_MODE, value).apply()

    /** "monet" | "default_blue" | "pure_light" | "amoled_dark" | "slate_dark" | "ocean_blue" | "forest_green" | "teal" | "crimson" | "warm_sand" | "custom_image" */
    var themePreset: String
        get() = prefs.getString(KEY_THEME_PRESET, THEME_MONET) ?: THEME_MONET
        set(value) = prefs.edit().putString(KEY_THEME_PRESET, value).apply()

    /** "system" | "light" | "dark" */
    var themeDarkMode: String
        get() = prefs.getString(KEY_THEME_DARK_MODE, DARK_MODE_SYSTEM) ?: DARK_MODE_SYSTEM
        set(value) = prefs.edit().putString(KEY_THEME_DARK_MODE, value).apply()

    /** Scrim darkness over custom background image (10..85%, default 45%) */
    var customBgDimPercent: Int
        get() = prefs.getInt(KEY_CUSTOM_BG_DIM, 45).coerceIn(10, 85)
        set(value) = prefs.edit().putInt(KEY_CUSTOM_BG_DIM, value.coerceIn(10, 85)).apply()

    /** Keycap opacity over custom background image (25..95%, default 68%) */
    var customBgKeyAlphaPercent: Int
        get() = prefs.getInt(KEY_CUSTOM_BG_KEY_ALPHA, 68).coerceIn(25, 95)
        set(value) = prefs.edit().putInt(KEY_CUSTOM_BG_KEY_ALPHA, value.coerceIn(25, 95)).apply()

    fun frequencyModeLabel(): String = when (frequencyMode) {
        FREQ_LINEAR -> "线性前移(${frequencyTriggerCount}次移${frequencyLinearStep}位)"
        FREQ_HALVE -> "折半前移(${frequencyTriggerCount}次)"
        FREQ_PROMOTE -> "平滑提权(${frequencyTriggerCount}次)"
        FREQ_PIN -> "选满置顶(${frequencyTriggerCount}次)"
        else -> "已关闭"
    }

    fun themeSummaryLabel(): String {
        val presetName = when (themePreset) {
            THEME_MONET -> "动态颜色"
            THEME_DEFAULT_BLUE -> "经典默认"
            THEME_PURE_LIGHT -> "纯净浅白"
            THEME_AMOLED_DARK -> "极夜纯黑"
            THEME_SLATE_DARK -> "岩灰深色"
            THEME_OCEAN_BLUE -> "海湾蓝"
            THEME_FOREST_GREEN -> "森林绿"
            THEME_TEAL -> "青碧"
            THEME_CRIMSON -> "绯红"
            THEME_WARM_SAND -> "暖沙"
            THEME_CUSTOM_IMAGE -> "自定义图片"
            else -> "动态颜色"
        }
        val modeName = when (themeDarkMode) {
            DARK_MODE_LIGHT -> "浅色"
            DARK_MODE_DARK -> "深色"
            else -> "跟随系统"
        }
        return "$presetName · $modeName"
    }

    var hapticsEnabled: Boolean
        get() = prefs.getBoolean(KEY_HAPTICS_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_HAPTICS_ENABLED, value).apply()

    /** 10..100 */
    var hapticsStrength: Int
        get() = prefs.getInt(KEY_HAPTICS_STRENGTH, 70).coerceIn(10, 100)
        set(value) = prefs.edit().putInt(KEY_HAPTICS_STRENGTH, value.coerceIn(10, 100)).apply()

    var soundEnabled: Boolean
        get() = prefs.getBoolean(KEY_SOUND_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_SOUND_ENABLED, value).apply()

    /** 5..100 */
    var soundVolume: Int
        get() = prefs.getInt(KEY_SOUND_VOLUME, 55).coerceIn(5, 100)
        set(value) = prefs.edit().putInt(KEY_SOUND_VOLUME, value.coerceIn(5, 100)).apply()

    var keyPopupEnabled: Boolean
        get() = prefs.getBoolean(KEY_POPUP_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_POPUP_ENABLED, value).apply()

    var swipeDownSymbolEnabled: Boolean
        get() = keySwipeSymbolMode != KEY_SWIPE_OFF
        set(value) {
            keySwipeSymbolMode = if (value) KEY_SWIPE_DOWN else KEY_SWIPE_OFF
        }

    /** 滑动按键输入角标数字与符号方向："off" | "down" | "up"（兼容旧布尔配置自动迁移） */
    var keySwipeSymbolMode: String
        get() {
            val stored = prefs.getString(KEY_SWIPE_SYMBOL_MODE, null)
            if (stored == KEY_SWIPE_OFF || stored == KEY_SWIPE_DOWN || stored == KEY_SWIPE_UP) {
                return stored
            }
            return if (prefs.getBoolean(KEY_SWIPE_DOWN_SYMBOL, true)) KEY_SWIPE_DOWN else KEY_SWIPE_OFF
        }
        set(value) {
            val normalized = when (value) {
                KEY_SWIPE_UP -> KEY_SWIPE_UP
                KEY_SWIPE_DOWN -> KEY_SWIPE_DOWN
                else -> KEY_SWIPE_OFF
            }
            prefs.edit()
                .putString(KEY_SWIPE_SYMBOL_MODE, normalized)
                .putBoolean(KEY_SWIPE_DOWN_SYMBOL, normalized != KEY_SWIPE_OFF)
                .apply()
        }

    /** Percentage of default Gboard height (234dp): 80..130 */
    var keyboardHeightPercent: Int
        get() = prefs.getInt(KEY_KEYBOARD_HEIGHT_PERCENT, 100).coerceIn(80, 130)
        set(value) = prefs.edit().putInt(KEY_KEYBOARD_HEIGHT_PERCENT, value.coerceIn(80, 130)).apply()

    /** Extra bottom lift in dp above system gesture bar (0..64dp, default 32dp to match Pixel Gboard) */
    var bottomPaddingExtraDp: Int
        get() = prefs.getInt(KEY_BOTTOM_PADDING_EXTRA_DP, 32).coerceIn(0, 64)
        set(value) = prefs.edit().putInt(KEY_BOTTOM_PADDING_EXTRA_DP, value.coerceIn(0, 64)).apply()

    /** Candidate bar font size in sp (15..26sp, default 20sp matching Gboard) */
    var candidateFontSizeSp: Int
        get() = prefs.getInt(KEY_CANDIDATE_FONT_SIZE_SP, 20).coerceIn(15, 26)
        set(value) = prefs.edit().putInt(KEY_CANDIDATE_FONT_SIZE_SP, value.coerceIn(15, 26)).apply()

    /** 顶部 5 槽工具栏顺序（首次升级自动将旧默认「设置」替换为「表情」，把「设置」放进功能抽屉） */
    var toolbarToolIds: List<String>
        get() {
            val raw = prefs.getString(KEY_TOOLBAR_TOOLS, "") ?: ""
            val list = raw.split(",").filter { it.isNotBlank() }.toMutableList()
            if (!prefs.getBoolean(KEY_TOOLBAR_MIGRATED_EMOJI_V1, false)) {
                prefs.edit().putBoolean(KEY_TOOLBAR_MIGRATED_EMOJI_V1, true).apply()
                val settingsIdx = list.indexOf("settings")
                if (settingsIdx >= 0 && "emoji" !in list) {
                    list[settingsIdx] = "emoji"
                    prefs.edit().putString(KEY_TOOLBAR_TOOLS, list.joinToString(",")).apply()
                }
            }
            return list
        }
        set(value) {
            prefs.edit()
                .putString(KEY_TOOLBAR_TOOLS, value.joinToString(","))
                .putBoolean(KEY_TOOLBAR_MIGRATED_EMOJI_V1, true)
                .apply()
        }

    /** 功能抽屉内工具的自定义排序（与顶部 5 槽配合支持抽屉内拖拽换位与双向互换） */
    var drawerToolOrderIds: List<String>
        get() {
            val raw = prefs.getString(KEY_DRAWER_TOOL_ORDER, "") ?: ""
            return raw.split(",").filter { it.isNotBlank() }
        }
        set(value) {
            prefs.edit().putString(KEY_DRAWER_TOOL_ORDER, value.joinToString(",")).apply()
        }

    fun getRecentEmojis(): List<String> {
        val raw = prefs.getString(KEY_RECENT_EMOJIS, DEFAULT_RECENT_EMOJIS) ?: DEFAULT_RECENT_EMOJIS
        return raw.split("|").filter { it.isNotEmpty() }
    }

    fun recordRecentEmoji(emoji: String) {
        val current = getRecentEmojis().toMutableList()
        current.remove(emoji)
        current.add(0, emoji)
        prefs.edit().putString(KEY_RECENT_EMOJIS, current.take(32).joinToString("|")).apply()
    }

    /** 工具栏是否显示近期复制内容快捷粘贴胶囊（对齐 Gboard，默认开） */
    var clipboardSuggestionEnabled: Boolean
        get() = prefs.getBoolean(KEY_CLIPBOARD_SUGGESTION, true)
        set(value) = prefs.edit().putBoolean(KEY_CLIPBOARD_SUGGESTION, value).apply()

    /** 剪贴板是否支持保存和粘贴图片（默认开） */
    var clipboardImageEnabled: Boolean
        get() = prefs.getBoolean(KEY_CLIPBOARD_IMAGE, true)
        set(value) = prefs.edit().putBoolean(KEY_CLIPBOARD_IMAGE, value).apply()

    /** 剪贴板最多保留条数（10 / 24 / 50 / 100，默认 24） */
    var clipboardMaxItems: Int
        get() = prefs.getInt(KEY_CLIPBOARD_MAX_ITEMS, 24).coerceIn(5, 200)
        set(value) {
            prefs.edit().putInt(KEY_CLIPBOARD_MAX_ITEMS, value.coerceIn(5, 200)).apply()
            pruneClipboardEntries()
        }

    /** 剪贴板记录有效期（分钟，0 表示永久；默认 1440 = 24 小时） */
    var clipboardRetentionMinutes: Int
        get() = prefs.getInt(KEY_CLIPBOARD_RETENTION_MIN, 1440).coerceAtLeast(0)
        set(value) {
            prefs.edit().putInt(KEY_CLIPBOARD_RETENTION_MIN, value.coerceAtLeast(0)).apply()
            pruneClipboardEntries()
        }

    /** 最近一次已在工具栏胶囊中粘贴或关闭的剪贴板键，避免反复弹出同一条 */
    var lastConsumedClipKey: String
        get() = prefs.getString(KEY_LAST_CONSUMED_CLIP, "") ?: ""
        set(value) = prefs.edit().putString(KEY_LAST_CONSUMED_CLIP, value).apply()

    fun getClipboardEntries(): List<ClipboardEntry> {
        val raw = prefs.getString(KEY_CLIPBOARD_HISTORY, "[]") ?: "[]"
        val now = System.currentTimeMillis()
        val ttlMs = clipboardRetentionMinutes.toLong() * 60_000L
        val imgDir = clipboardImagesDir(appContext)
        val parsed = ArrayList<ClipboardEntry>()
        var dirty = false

        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val elem = arr.opt(i) ?: continue
                val entry = when (elem) {
                    is JSONObject -> {
                        val type = elem.optString("type", ClipboardEntry.TYPE_TEXT)
                        val text = elem.optString("text", "")
                        val imageFileName = elem.optString("imageFileName", "")
                        val mimeType = elem.optString("mimeType", "")
                        val ts = elem.optLong("timestampMs", 0L).let { if (it > 0L) it else now }
                        val id = elem.optString("id", "").ifEmpty {
                            if (type == ClipboardEntry.TYPE_IMAGE) imageFileName else "t_${text.hashCode()}"
                        }
                        val sensitive = elem.optBoolean("sensitive", false)
                        ClipboardEntry(
                            id = id,
                            type = type,
                            text = text,
                            imageFileName = imageFileName,
                            mimeType = mimeType,
                            timestampMs = ts,
                            sensitive = sensitive,
                        )
                    }
                    is String -> {
                        dirty = true
                        if (elem.isBlank()) continue
                        ClipboardEntry(
                            id = "t_${elem.hashCode()}",
                            type = ClipboardEntry.TYPE_TEXT,
                            text = elem,
                            timestampMs = now,
                        )
                    }
                    else -> continue
                }
                if (ttlMs > 0L && entry.timestampMs > 0L && (now - entry.timestampMs) > ttlMs) {
                    dirty = true
                    continue
                }
                if (entry.isImage) {
                    if (!File(imgDir, entry.imageFileName).isFile) {
                        dirty = true
                        continue
                    }
                } else if (entry.text.isEmpty()) {
                    dirty = true
                    continue
                }
                parsed.add(entry)
            }
        }

        val maxCount = clipboardMaxItems
        val trimmed = if (parsed.size > maxCount) {
            dirty = true
            parsed.take(maxCount)
        } else {
            parsed
        }

        if (dirty) {
            saveClipboardEntries(trimmed)
        }
        return trimmed
    }

    fun pruneClipboardEntries() {
        val kept = getClipboardEntries()
        saveClipboardEntries(kept)
    }

    fun recordClipboardText(
        text: String,
        timestampMs: Long = System.currentTimeMillis(),
        sensitive: Boolean = false,
    ): ClipboardEntry? {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || trimmed.length > 2000) return null
        val list = getClipboardEntries().toMutableList()
        val existingIdx = list.indexOfFirst { !it.isImage && it.text == trimmed }
        if (existingIdx == 0 && list[0].timestampMs == timestampMs) {
            return list[0]
        }
        if (existingIdx >= 0) {
            list.removeAt(existingIdx)
        }
        val entry = ClipboardEntry(
            id = "t_${trimmed.hashCode()}",
            type = ClipboardEntry.TYPE_TEXT,
            text = trimmed,
            timestampMs = if (timestampMs > 0L) timestampMs else System.currentTimeMillis(),
            sensitive = sensitive,
        )
        list.add(0, entry)
        saveClipboardEntries(list.take(clipboardMaxItems))
        return entry
    }

    fun recordClipboardImage(
        contentHash: String,
        imageFileName: String,
        mimeType: String,
        timestampMs: Long = System.currentTimeMillis(),
        sensitive: Boolean = false,
    ): ClipboardEntry {
        val list = getClipboardEntries().toMutableList()
        val existingIdx = list.indexOfFirst { it.isImage && (it.id == contentHash || it.imageFileName == imageFileName) }
        if (existingIdx == 0 && list[0].timestampMs == timestampMs) {
            return list[0]
        }
        if (existingIdx >= 0) {
            list.removeAt(existingIdx)
        }
        val entry = ClipboardEntry(
            id = contentHash,
            type = ClipboardEntry.TYPE_IMAGE,
            imageFileName = imageFileName,
            mimeType = mimeType,
            timestampMs = if (timestampMs > 0L) timestampMs else System.currentTimeMillis(),
            sensitive = sensitive,
        )
        list.add(0, entry)
        saveClipboardEntries(list.take(clipboardMaxItems))
        return entry
    }

    private fun saveClipboardEntries(entries: List<ClipboardEntry>) {
        val arr = JSONArray()
        val activeFiles = HashSet<String>()
        for (e in entries) {
            if (e.isImage) activeFiles.add(e.imageFileName)
            arr.put(JSONObject().apply {
                put("id", e.id)
                put("type", e.type)
                put("text", e.text)
                put("imageFileName", e.imageFileName)
                put("mimeType", e.mimeType)
                put("timestampMs", e.timestampMs)
                put("sensitive", e.sensitive)
            })
        }
        prefs.edit().putString(KEY_CLIPBOARD_HISTORY, arr.toString()).apply()

        // 清理已过期或被挤出条数上限的孤儿图片文件
        val imgDir = clipboardImagesDir(appContext)
        imgDir.listFiles()?.forEach { file ->
            if (file.isFile && file.name !in activeFiles) {
                runCatching { file.delete() }
            }
        }
    }

    fun clearClipboardHistory() {
        prefs.edit().putString(KEY_CLIPBOARD_HISTORY, "[]").apply()
        clipboardImagesDir(appContext).listFiles()?.forEach { file ->
            runCatching { file.delete() }
        }
    }

    val configVersion: Long
        get() = prefs.getLong(KEY_CONFIG_VERSION, 0L)

    private fun bumpConfigVersion() {
        prefs.edit().putLong(KEY_CONFIG_VERSION, configVersion + 1L).apply()
    }

    fun toEngineConfigJson(): String = JSONObject().apply {
        put("scheme", scheme)
        put("shuangpinProfile", shuangpinProfile)
        put("helpcodeEnabled", helpcodeEnabled)
        put("helpcodeSchema", helpcodeSchema)
        put("directHelpcode", directHelpcode)
        put("directHelpcodeSlash", commaNarrowing)
        put("showHelpcodeHint", showHelpcodeHint)
        put("chinesePunctuation", true)
        put("fuzzyRules", 0)
        put("autocorrect", autocorrect)
        put("learning", learning)
        put("shuangpinPreeditRaw", shuangpinPreeditRaw)
        put("mixedEmoji", mixedEmoji)
        put("mixedSymbol", mixedSymbol)
        put("mixedEnglish", mixedEnglish)
        put("mixedCjkEnglish", mixedCjkEnglish)
        put("englishMinLen", englishMinLen)
        put("frequencyMode", frequencyMode)
        put("frequencyTriggerCount", frequencyTriggerCount)
        put("frequencyLinearStep", frequencyLinearStep)
        put("nextWordPrediction", nextWordPrediction)
        put("touchCorrection", touchCorrection)
        put("autocorrectTransposition", autocorrectTransposition)
        put("autocorrectNeighbor", autocorrectNeighbor)
        put("autocorrectMissingExtra", autocorrectMissingExtra)
        put("traditionalChinese", traditionalChinese)
        put("shuangpinJianpin", shuangpinJianpin)
        put("contactsEnabled", contactsNameEnabled)
        put("misreadCorrection", misreadCorrection)
    }.toString()

    companion object {
        private const val PREFS_NAME = "msime_lite_prefs"
        const val SCHEME_SHUANGPIN = "shuangpin"
        const val SCHEME_QUANPIN = "quanpin"
        const val PROFILE_XIAOHE = "xiaohe"
        const val PROFILE_ZIRANMA = "ziranma"
        const val HELPCODE_XIAOHE = "xiaohe"
        const val HELPCODE_ZIRANMA = "ziranma"

        const val FREQ_LINEAR = "linear"
        const val FREQ_HALVE = "halve"
        const val FREQ_PROMOTE = "promote"
        const val FREQ_PIN = "pin"
        const val FREQ_DISABLED = "disabled"

        const val ONE_HANDED_OFF = "off"
        const val ONE_HANDED_LEFT = "left"
        const val ONE_HANDED_RIGHT = "right"

        const val KEY_SWIPE_OFF = "off"
        const val KEY_SWIPE_DOWN = "down"
        const val KEY_SWIPE_UP = "up"

        const val DARK_MODE_SYSTEM = "system"
        const val DARK_MODE_LIGHT = "light"
        const val DARK_MODE_DARK = "dark"

        const val THEME_MONET = "monet"
        const val THEME_DEFAULT_BLUE = "default_blue"
        const val THEME_PURE_LIGHT = "pure_light"
        const val THEME_AMOLED_DARK = "amoled_dark"
        const val THEME_SLATE_DARK = "slate_dark"
        const val THEME_OCEAN_BLUE = "ocean_blue"
        const val THEME_FOREST_GREEN = "forest_green"
        const val THEME_TEAL = "teal"
        const val THEME_CRIMSON = "crimson"
        const val THEME_WARM_SAND = "warm_sand"
        const val THEME_CUSTOM_IMAGE = "custom_image"

        fun customBackgroundFile(context: Context): File =
            File(File(context.filesDir, "msime-lite").apply { mkdirs() }, "theme_bg.jpg")

        fun clipboardImagesDir(context: Context): File =
            File(File(context.filesDir, "msime-lite"), "clipboard-images").apply { mkdirs() }

        private const val DEFAULT_RECENT_EMOJIS = "😂|😊|❤️|👍|😭|🙏|🔥|🎉|😍|🤣|😅|🤔|👌|✨|🥰|😎|😁|🙌|💯|👏|🤗|😴|🥳|🤩"

        private const val KEY_SCHEME = "scheme"
        private const val KEY_SHUANGPIN_PROFILE = "shuangpin_profile"
        private const val KEY_HELPCODE_ENABLED = "helpcode_enabled"
        private const val KEY_HELPCODE_SCHEMA = "helpcode_schema"
        private const val KEY_CUSTOM_HELPCODE_LABEL = "custom_helpcode_label"
        private const val KEY_DIRECT_HELPCODE = "direct_helpcode"
        private const val KEY_COMMA_NARROWING = "comma_narrowing"
        private const val KEY_SHOW_HELPCODE_HINT = "show_helpcode_hint"
        private const val KEY_SHUANGPIN_PREEDIT_RAW = "shuangpin_preedit_raw"
        private const val KEY_AUTOCORRECT = "autocorrect"
        private const val KEY_LEARNING = "learning"
        private const val KEY_MIXED_EMOJI = "mixed_emoji"
        private const val KEY_MIXED_SYMBOL = "mixed_symbol"
        private const val KEY_MIXED_ENGLISH = "mixed_english"
        private const val KEY_MIXED_CJK_ENGLISH = "mixed_cjk_english"
        private const val KEY_TRADITIONAL_CHINESE = "traditional_chinese"
        private const val KEY_SHUANGPIN_JIANPIN = "shuangpin_jianpin"
        private const val KEY_CONTACTS_NAME_ENABLED = "contacts_name_enabled"
        private const val KEY_CONTACTS_SYNCED_COUNT = "contacts_synced_count"
        private const val KEY_ENGLISH_MIN_LEN = "english_min_len"
        private const val KEY_FREQUENCY_MODE = "frequency_mode"
        private const val KEY_FREQUENCY_TRIGGER_COUNT = "frequency_trigger_count"
        private const val KEY_FREQUENCY_LINEAR_STEP = "frequency_linear_step"
        private const val KEY_NEXT_WORD_PREDICTION = "next_word_prediction"
        private const val KEY_BACKSPACE_DELETE_WITH_PREDICTION = "backspace_delete_with_prediction"
        private const val KEY_TOUCH_CORRECTION = "touch_correction"
        private const val KEY_AUTOCORRECT_TRANSPOSITION = "autocorrect_transposition"
        private const val KEY_AUTOCORRECT_NEIGHBOR = "autocorrect_neighbor"
        private const val KEY_AUTOCORRECT_MISSING_EXTRA = "autocorrect_missing_extra"
        private const val KEY_SHIFT_TEMP_ENGLISH = "shift_temp_english"
        private const val KEY_EN_AUTO_CAP = "en_auto_cap"
        private const val KEY_PAIRED_PUNCT_ZH = "paired_punct_zh"
        private const val KEY_PAIRED_PUNCT_EN = "paired_punct_en"
        private const val KEY_AUTO_SPACE_CJK_ASCII = "auto_space_cjk_ascii"
        private const val KEY_AUTO_SPACE_CJK_EN = "auto_space_cjk_en"
        private const val KEY_AUTO_SPACE_DIGIT = "auto_space_digit"
        private const val KEY_MISREAD_CORRECTION = "misread_correction"
        private const val KEY_DOUBLE_SPACE_PERIOD = "double_space_period"
        private const val KEY_EN_SPACE_AFTER_PUNCT = "en_space_after_punct"
        private const val KEY_EN_AUTO_SPACE_WORD = "en_auto_space_word"
        private const val KEY_AUTO_SWITCH_AFTER_APOSTROPHE = "auto_switch_after_apostrophe"
        private const val KEY_LONG_PRESS_SYMBOL = "long_press_symbol"
        private const val KEY_LONG_PRESS_DELAY_MS = "long_press_delay_ms"
        private const val KEY_SWIPE_DOWN_SENSITIVITY = "swipe_down_sensitivity"
        private const val KEY_ONE_HANDED_MODE = "one_handed_mode"
        private const val KEY_THEME_PRESET = "theme_preset"
        private const val KEY_THEME_DARK_MODE = "theme_dark_mode"
        private const val KEY_CUSTOM_BG_DIM = "custom_bg_dim"
        private const val KEY_CUSTOM_BG_KEY_ALPHA = "custom_bg_key_alpha"
        private const val KEY_HAPTICS_ENABLED = "haptics_enabled"
        private const val KEY_HAPTICS_STRENGTH = "haptics_strength"
        private const val KEY_SOUND_ENABLED = "sound_enabled"
        private const val KEY_SOUND_VOLUME = "sound_volume"
        private const val KEY_POPUP_ENABLED = "popup_enabled"
        private const val KEY_SWIPE_DOWN_SYMBOL = "swipe_down_symbol"
        private const val KEY_SWIPE_SYMBOL_MODE = "key_swipe_symbol_mode"
        private const val KEY_KEYBOARD_HEIGHT_PERCENT = "keyboard_height_percent"
        private const val KEY_BOTTOM_PADDING_EXTRA_DP = "bottom_padding_extra_dp"
        private const val KEY_CANDIDATE_FONT_SIZE_SP = "candidate_font_size_sp"
        private const val KEY_TOOLBAR_TOOLS = "toolbar_tools"
        private const val KEY_DRAWER_TOOL_ORDER = "drawer_tool_order"
        private const val KEY_TOOLBAR_MIGRATED_EMOJI_V1 = "toolbar_migrated_emoji_v1"
        private const val KEY_RECENT_EMOJIS = "recent_emojis"
        private const val KEY_CLIPBOARD_HISTORY = "clipboard_history"
        private const val KEY_CLIPBOARD_SUGGESTION = "clipboard_suggestion_enabled"
        private const val KEY_CLIPBOARD_IMAGE = "clipboard_image_enabled"
        private const val KEY_CLIPBOARD_MAX_ITEMS = "clipboard_max_items"
        private const val KEY_CLIPBOARD_RETENTION_MIN = "clipboard_retention_minutes"
        private const val KEY_LAST_CONSUMED_CLIP = "last_consumed_clip_key"
        private const val KEY_CONFIG_VERSION = "config_version"
    }
}
