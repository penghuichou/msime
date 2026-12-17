package io.github.penghuichou.msime.lite.prefs

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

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

    /** Ordered list of 5 pinned toolbar tool IDs */
    var toolbarToolIds: List<String>
        get() {
            val raw = prefs.getString(KEY_TOOLBAR_TOOLS, "") ?: ""
            return raw.split(",").filter { it.isNotBlank() }
        }
        set(value) {
            prefs.edit().putString(KEY_TOOLBAR_TOOLS, value.joinToString(",")).apply()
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
    }.toString()

    companion object {
        private const val PREFS_NAME = "msime_lite_prefs"
        const val SCHEME_SHUANGPIN = "shuangpin"
        const val SCHEME_QUANPIN = "quanpin"
        const val PROFILE_XIAOHE = "xiaohe"
        const val PROFILE_ZIRANMA = "ziranma"
        const val HELPCODE_XIAOHE = "xiaohe"
        const val HELPCODE_ZIRANMA = "ziranma"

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
        private const val KEY_RECENT_EMOJIS = "recent_emojis"
        private const val KEY_CLIPBOARD_HISTORY = "clipboard_history"
        private const val KEY_CONFIG_VERSION = "config_version"
    }
}
