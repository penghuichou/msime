package io.github.penghuichou.msime.lite.prefs

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class LitePrefs(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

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

    var mixedEnglish: Boolean
        get() = prefs.getBoolean(KEY_MIXED_ENGLISH, true)
        set(value) {
            prefs.edit().putBoolean(KEY_MIXED_ENGLISH, value).apply()
            bumpConfigVersion()
        }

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

    /** 盘古之白：中文与英文/数字之间自动插入空格 */
    var autoSpaceCjkAscii: Boolean
        get() = prefs.getBoolean(KEY_AUTO_SPACE_CJK_ASCII, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTO_SPACE_CJK_ASCII, value).apply()

    var doubleSpacePeriod: Boolean
        get() = prefs.getBoolean(KEY_DOUBLE_SPACE_PERIOD, false)
        set(value) = prefs.edit().putBoolean(KEY_DOUBLE_SPACE_PERIOD, value).apply()

    var enSpaceAfterPunct: Boolean
        get() = prefs.getBoolean(KEY_EN_SPACE_AFTER_PUNCT, true)
        set(value) = prefs.edit().putBoolean(KEY_EN_SPACE_AFTER_PUNCT, value).apply()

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
        get() = prefs.getBoolean(KEY_SWIPE_DOWN_SYMBOL, true)
        set(value) = prefs.edit().putBoolean(KEY_SWIPE_DOWN_SYMBOL, value).apply()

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

    fun getClipboardHistory(): List<String> {
        val raw = prefs.getString(KEY_CLIPBOARD_HISTORY, "[]") ?: "[]"
        return runCatching {
            val arr = JSONArray(raw)
            List(arr.length()) { arr.optString(it, "") }.filter { it.isNotEmpty() }
        }.getOrDefault(emptyList())
    }

    fun recordClipboardItem(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || trimmed.length > 2000) return
        val list = getClipboardHistory().toMutableList()
        list.remove(trimmed)
        list.add(0, trimmed)
        val arr = JSONArray()
        list.take(24).forEach { arr.put(it) }
        prefs.edit().putString(KEY_CLIPBOARD_HISTORY, arr.toString()).apply()
    }

    fun clearClipboardHistory() {
        prefs.edit().putString(KEY_CLIPBOARD_HISTORY, "[]").apply()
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
        put("mixedEnglish", mixedEnglish)
        put("englishMinLen", englishMinLen)
        put("frequencyMode", frequencyMode)
        put("frequencyTriggerCount", frequencyTriggerCount)
        put("frequencyLinearStep", frequencyLinearStep)
        put("nextWordPrediction", nextWordPrediction)
        put("touchCorrection", touchCorrection)
        put("autocorrectTransposition", autocorrectTransposition)
        put("autocorrectNeighbor", autocorrectNeighbor)
        put("autocorrectMissingExtra", autocorrectMissingExtra)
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
        private const val KEY_MIXED_ENGLISH = "mixed_english"
        private const val KEY_ENGLISH_MIN_LEN = "english_min_len"
        private const val KEY_FREQUENCY_MODE = "frequency_mode"
        private const val KEY_FREQUENCY_TRIGGER_COUNT = "frequency_trigger_count"
        private const val KEY_FREQUENCY_LINEAR_STEP = "frequency_linear_step"
        private const val KEY_NEXT_WORD_PREDICTION = "next_word_prediction"
        private const val KEY_TOUCH_CORRECTION = "touch_correction"
        private const val KEY_AUTOCORRECT_TRANSPOSITION = "autocorrect_transposition"
        private const val KEY_AUTOCORRECT_NEIGHBOR = "autocorrect_neighbor"
        private const val KEY_AUTOCORRECT_MISSING_EXTRA = "autocorrect_missing_extra"
        private const val KEY_SHIFT_TEMP_ENGLISH = "shift_temp_english"
        private const val KEY_EN_AUTO_CAP = "en_auto_cap"
        private const val KEY_PAIRED_PUNCT_ZH = "paired_punct_zh"
        private const val KEY_PAIRED_PUNCT_EN = "paired_punct_en"
        private const val KEY_AUTO_SPACE_CJK_ASCII = "auto_space_cjk_ascii"
        private const val KEY_DOUBLE_SPACE_PERIOD = "double_space_period"
        private const val KEY_EN_SPACE_AFTER_PUNCT = "en_space_after_punct"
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
        private const val KEY_KEYBOARD_HEIGHT_PERCENT = "keyboard_height_percent"
        private const val KEY_BOTTOM_PADDING_EXTRA_DP = "bottom_padding_extra_dp"
        private const val KEY_CANDIDATE_FONT_SIZE_SP = "candidate_font_size_sp"
        private const val KEY_TOOLBAR_TOOLS = "toolbar_tools"
        private const val KEY_TOOLBAR_MIGRATED_EMOJI_V1 = "toolbar_migrated_emoji_v1"
        private const val KEY_RECENT_EMOJIS = "recent_emojis"
        private const val KEY_CLIPBOARD_HISTORY = "clipboard_history"
        private const val KEY_CONFIG_VERSION = "config_version"
    }
}
