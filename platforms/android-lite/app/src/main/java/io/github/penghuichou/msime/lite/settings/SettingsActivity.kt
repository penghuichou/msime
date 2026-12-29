package io.github.penghuichou.msime.lite.settings

import android.Manifest
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import io.github.penghuichou.msime.lite.R
import io.github.penghuichou.msime.lite.contacts.ContactsNameReader
import io.github.penghuichou.msime.lite.engine.AssetExtractor
import io.github.penghuichou.msime.lite.engine.NativeEngine
import io.github.penghuichou.msime.lite.feedback.FeedbackManager
import io.github.penghuichou.msime.lite.prefs.LitePrefs
import io.github.penghuichou.msime.lite.theme.MonetPalette
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * Pixel Gboard-style Material 3 Expressive Settings:
 * - Scheme, Helpcode, Correction & Suggestions, Theme Gallery (Monet / Dark-Light / Solid / Custom Photo),
 *   Preferences & Shortcuts (One-Handed, Double-Space Period, Long-Press, Swipe-Down),
 *   Haptics & Sound, Personal Dictionary & Frequency Tuning, About
 */
class SettingsActivity : AppCompatActivity() {

    private enum class Page(val title: String) {
        HOME("MSIME Lite 设置"),
        SCHEME("输入方案"),
        HELPCODE("辅助码与四码收缩"),
        CORRECTION("更正与建议"),
        THEME("主题"),
        PREFERENCES("偏好设置与快捷键"),
        FEEDBACK("震动与按键音"),
        DICTIONARY("个人词库与词频"),
        ABOUT("关于与开源许可"),
    }

    private lateinit var prefs: LitePrefs
    private lateinit var feedback: FeedbackManager
    private lateinit var palette: MonetPalette

    private lateinit var rootScroll: ScrollView
    private lateinit var contentColumn: LinearLayout
    private var currentPage = Page.HOME
    private var topInsetPx = 0
    private var bottomInsetPx = 0

    private val exportDictLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri: Uri? ->
        if (uri != null) exportUserDictionary(uri)
    }

    private val importDictLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) importUserDictionary(uri)
    }

    private val importHelpcodeLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) importCustomHelpcode(uri)
    }

    private val pickThemeBgLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) saveCustomThemeBackground(uri)
    }

    private val requestContactsPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted: Boolean ->
        if (granted) {
            syncContactsNow(showToast = true)
        } else {
            clearContactsNow(showToast = false)
            Toast.makeText(this, "未授予通讯录权限，已保持关闭", Toast.LENGTH_SHORT).show()
            renderCurrentPage()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = LitePrefs(this)
        feedback = FeedbackManager(this, prefs)
        palette = MonetPalette.resolve(this)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        @Suppress("DEPRECATION")
        window.statusBarColor = Color.TRANSPARENT
        @Suppress("DEPRECATION")
        window.navigationBarColor = Color.TRANSPARENT

        contentColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        rootScroll = ScrollView(this).apply {
            setBackgroundColor(palette.settingsBg)
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(
                contentColumn,
                ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            )
        }
        setContentView(rootScroll)

        ViewCompat.setOnApplyWindowInsetsListener(rootScroll) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            topInsetPx = bars.top
            bottomInsetPx = bars.bottom
            applyRootPadding()
            insets
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (currentPage != Page.HOME) {
                    navigateTo(Page.HOME)
                } else {
                    finish()
                }
            }
        })

        renderCurrentPage()
    }

    override fun onDestroy() {
        super.onDestroy()
        feedback.release()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun applyRootPadding() {
        contentColumn.setPadding(
            dp(16),
            topInsetPx + dp(14),
            dp(16),
            bottomInsetPx + dp(28)
        )
    }

    private fun navigateTo(page: Page) {
        currentPage = page
        renderCurrentPage()
        rootScroll.scrollTo(0, 0)
    }

    private fun renderCurrentPage() {
        palette = MonetPalette.resolve(this)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !palette.isDark
            isAppearanceLightNavigationBars = !palette.isDark
        }
        rootScroll.setBackgroundColor(palette.settingsBg)
        contentColumn.removeAllViews()
        applyRootPadding()

        val backCircle = ImageView(this).apply {
            setImageResource(R.drawable.ic_arrow_back)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(9), dp(9), dp(9), dp(9))
            setColorFilter(palette.settingsTitle)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(palette.settingsCardBg)
            }
            setOnClickListener {
                if (currentPage != Page.HOME) navigateTo(Page.HOME) else finish()
            }
        }
        contentColumn.addView(
            backCircle,
            LinearLayout.LayoutParams(dp(40), dp(40)).apply {
                bottomMargin = dp(24)
            }
        )

        contentColumn.addView(TextView(this).apply {
            text = currentPage.title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 30f)
            setTextColor(palette.settingsTitle)
            setPadding(dp(4), 0, dp(4), dp(22))
        })

        when (currentPage) {
            Page.HOME -> renderHome()
            Page.SCHEME -> renderSchemePage()
            Page.HELPCODE -> renderHelpcodePage()
            Page.CORRECTION -> renderCorrectionPage()
            Page.THEME -> renderThemePage()
            Page.PREFERENCES -> renderPreferencesPage()
            Page.FEEDBACK -> renderFeedbackPage()
            Page.DICTIONARY -> renderDictionaryPage()
            Page.ABOUT -> renderAboutPage()
        }
    }

    private fun renderHome() {
        val schemeSub = buildString {
            append(prefs.activeChineseSchemeLabel())
            if (prefs.traditionalChinese) append(" · 繁体")
            if (prefs.mixedEmoji) append(" · Emoji")
            if (prefs.mixedSymbol) append(" · 符号")
            if (prefs.mixedEnglish) append(" · 英混(${prefs.englishMinLen}字)")
        }
        val hcSub = if (!prefs.helpcodeEnabled) {
            "已关闭"
        } else {
            val name = when {
                prefs.helpcodeSchema == LitePrefs.HELPCODE_ZIRANMA -> "自然码辅助码"
                prefs.helpcodeSchema.startsWith("custom/") -> "自定义码表"
                else -> "小鹤形码"
            }
            val direct = if (prefs.directHelpcode) "直接辅助开" else "常规辅助"
            val comma = if (prefs.directHelpcode && prefs.commaNarrowing) " · 逗号收缩" else ""
            "$name · $direct$comma"
        }
        val corrSub = buildString {
            append(if (prefs.touchCorrection) "触点容错开" else "触点容错关")
            if (prefs.misreadCorrection) append(" · 误读纠错")
            if (prefs.autoSpaceCjkEn || prefs.autoSpaceDigit) append(" · 自动空格")
            if (prefs.pairedPunctZh || prefs.pairedPunctEn) append(" · 成对补全")
        }

        contentColumn.addView(
            buildGroupedCard(
                listOf(
                    buildMenuRow(R.drawable.ic_settings_language, "输入方案", schemeSub) {
                        navigateTo(Page.SCHEME)
                    },
                    buildMenuRow(R.drawable.ic_settings_helpcode, "辅助码与四码收缩", hcSub) {
                        navigateTo(Page.HELPCODE)
                    },
                    buildMenuRow(R.drawable.ic_toolbar_check, "更正与建议", corrSub) {
                        navigateTo(Page.CORRECTION)
                    },
                )
            )
        )

        val prefSub = "高度 ${prefs.keyboardHeightPercent}% · 字号 ${prefs.candidateFontSizeSp}sp · 快捷键"
        val fbSub = buildString {
            append(if (prefs.hapticsEnabled) "震动 ${prefs.hapticsStrength}%" else "震动关")
            append(" · ")
            append(if (prefs.soundEnabled) "按键音 ${prefs.soundVolume}%" else "按键音关")
        }

        contentColumn.addView(
            buildGroupedCard(
                listOf(
                    buildMenuRow(R.drawable.ic_toolbar_edit, "主题", prefs.themeSummaryLabel()) {
                        navigateTo(Page.THEME)
                    },
                    buildMenuRow(R.drawable.ic_settings_tune, "偏好设置与快捷键", prefSub) {
                        navigateTo(Page.PREFERENCES)
                    },
                    buildMenuRow(R.drawable.ic_settings_vibration, "震动与按键音", fbSub) {
                        navigateTo(Page.FEEDBACK)
                    },
                )
            )
        )

        val dictSub = "词频：${prefs.frequencyModeLabel()}"
        contentColumn.addView(
            buildGroupedCard(
                listOf(
                    buildMenuRow(R.drawable.ic_settings_dictionary, "个人词库与词频", dictSub) {
                        navigateTo(Page.DICTIONARY)
                    },
                    buildMenuRow(R.drawable.ic_settings_info, "关于与开源许可", "MSIME Lite · GPL-3.0 · 零遥测") {
                        navigateTo(Page.ABOUT)
                    },
                )
            )
        )

        contentColumn.addView(buildSectionCard { box ->
            val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            btnRow.addView(MaterialButton(this).apply {
                text = "启用输入法"
                setOnClickListener {
                    startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
                }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(10)
            })
            btnRow.addView(MaterialButton(this).apply {
                text = "切换为当前键盘"
                setOnClickListener {
                    val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
                    imm.showInputMethodPicker()
                }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            box.addView(btnRow)
        })
    }

    private fun renderSchemePage() {
        contentColumn.addView(buildSectionCard { box ->
            val group = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
            val rbXiaohe = createRadio("小鹤双拼")
            val rbZiranma = createRadio("自然码双拼")
            val rbQuanpin = createRadio("全拼")
            group.addView(rbXiaohe)
            group.addView(rbZiranma)
            group.addView(rbQuanpin)
            when {
                prefs.scheme == LitePrefs.SCHEME_QUANPIN -> group.check(rbQuanpin.id)
                prefs.shuangpinProfile == LitePrefs.PROFILE_ZIRANMA -> group.check(rbZiranma.id)
                else -> group.check(rbXiaohe.id)
            }
            group.setOnCheckedChangeListener { _, checkedId ->
                when (checkedId) {
                    rbQuanpin.id -> prefs.scheme = LitePrefs.SCHEME_QUANPIN
                    rbZiranma.id -> {
                        prefs.scheme = LitePrefs.SCHEME_SHUANGPIN
                        prefs.shuangpinProfile = LitePrefs.PROFILE_ZIRANMA
                    }
                    else -> {
                        prefs.scheme = LitePrefs.SCHEME_SHUANGPIN
                        prefs.shuangpinProfile = LitePrefs.PROFILE_XIAOHE
                    }
                }
            }
            box.addView(group)
        })

        contentColumn.addView(buildSectionCard { box ->
            box.addView(buildSwitchRow("输出繁体中文", "开启后候选与上屏自动转为繁体，可在功能抽屉一键切换", prefs.traditionalChinese) {
                prefs.traditionalChinese = it
            })
            box.addView(buildHairlineDivider())
            box.addView(buildSwitchRow("双拼预编辑显示原始按键", "显示 ni'hc 而非展开全拼", prefs.shuangpinPreeditRaw) {
                prefs.shuangpinPreeditRaw = it
            })
            box.addView(buildHairlineDivider())
            box.addView(buildSwitchRow("候选词 Emoji 联想", "输入中文词时紧随推荐对应 Emoji（如 微笑 → 😊）", prefs.mixedEmoji) {
                prefs.mixedEmoji = it
            })
            box.addView(buildHairlineDivider())
            box.addView(buildSwitchRow("候选词符号联想", "输入拼音时推荐数学、序号与单位符号（如 等于 → =、大于 → > ≥、一 → ①）", prefs.mixedSymbol) {
                prefs.mixedSymbol = it
            })
            box.addView(buildHairlineDivider())
            box.addView(buildSwitchRow("中文下混输英文单词", "双拼/全拼下第 1 位保持中文，第 2 位显示匹配的英文词", prefs.mixedEnglish) {
                prefs.mixedEnglish = it
            })
            box.addView(buildHairlineDivider())
            box.addView(buildSwitchRow("中文下按 Shift 临时输入英文", "按大写键直接进入英文单词候选，上屏后自动回到中文", prefs.shiftTempEnglish) {
                prefs.shiftTempEnglish = it
            })
            box.addView(buildHairlineDivider())
            box.addView(buildSwitchRow("中英混合词与整句混输", "全小写直出 C盘、UP主、B站、docker容器 等词（默认不抢首位，选满词频自动前移）", prefs.mixedCjkEnglish) {
                prefs.mixedCjkEnglish = it
            })
            box.addView(buildHairlineDivider())
            box.addView(buildSwitchRow("双拼三/四字词语与成语简拼", "输入声母简拼直出高频三/四字词与成语（兼容 zmhu 与 zmhs，不抢合法双拼首位）", prefs.shuangpinJianpin) {
                prefs.shuangpinJianpin = it
            })
            box.addView(buildHairlineDivider())
            box.addView(buildSliderRow("英文候选触发字母数", 2f, 6f, prefs.englishMinLen.toFloat(), 1f) { v ->
                prefs.englishMinLen = v.toInt()
            })
        })
    }

    private fun renderHelpcodePage() {
        contentColumn.addView(buildSectionCard { box ->
            box.addView(buildSwitchRow("启用辅助码", "总开关，关闭后恢复纯拼音/纯双拼", prefs.helpcodeEnabled) {
                prefs.helpcodeEnabled = it
            })
            box.addView(buildHairlineDivider())
            box.addView(buildSwitchRow("直接辅助码", "无需引导键，双拼后直接跟打形码", prefs.directHelpcode) {
                prefs.directHelpcode = it
            })
            box.addView(buildHairlineDivider())
            box.addView(buildSwitchRow("逗号（,）四码收缩", "编码中短按逗号触发四码收缩，长按或下滑输出逗号", prefs.commaNarrowing) {
                prefs.commaNarrowing = it
            })
            box.addView(buildHairlineDivider())
            box.addView(buildSwitchRow("候选词旁显示辅助码提示", "帮助记忆生僻字形码", prefs.showHelpcodeHint) {
                prefs.showHelpcodeHint = it
            })
        })

        contentColumn.addView(buildSectionCard { box ->
            val group = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
            val rbXiaohe = createRadio("小鹤形码")
            val rbZrm = createRadio("自然码辅助码")
            val rbCustom = createRadio(
                if (prefs.customHelpcodeLabel.isNotEmpty()) "自定义：${prefs.customHelpcodeLabel}" else "自定义辅助码表（未导入）"
            ).apply {
                isEnabled = prefs.customHelpcodeLabel.isNotEmpty()
            }
            group.addView(rbXiaohe)
            group.addView(rbZrm)
            group.addView(rbCustom)
            when {
                prefs.helpcodeSchema == LitePrefs.HELPCODE_ZIRANMA -> group.check(rbZrm.id)
                prefs.helpcodeSchema.startsWith("custom/") && rbCustom.isEnabled -> group.check(rbCustom.id)
                else -> group.check(rbXiaohe.id)
            }
            group.setOnCheckedChangeListener { _, checkedId ->
                prefs.helpcodeSchema = when (checkedId) {
                    rbZrm.id -> LitePrefs.HELPCODE_ZIRANMA
                    rbCustom.id -> "custom/user_helpcode"
                    else -> LitePrefs.HELPCODE_XIAOHE
                }
            }
            box.addView(group)

            box.addView(MaterialButton(this).apply {
                text = "导入自定义辅助码表 (.txt)"
                setOnClickListener {
                    importHelpcodeLauncher.launch(arrayOf("text/plain", "*/*"))
                }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8)
            })
        })
    }

    private fun renderCorrectionPage() {
        addSectionHeader("自动纠错与触点容错")
        contentColumn.addView(buildSectionCard { box ->
            box.addView(buildSwitchRow("26 键触摸位置容错", "将真实手指落点坐标交给水杉引擎，大幅提升双拼偏键纠错准确率", prefs.touchCorrection) {
                prefs.touchCorrection = it
            })
            box.addView(buildHairlineDivider())
            box.addView(buildSwitchRow("拼写纠错总开关", "自动纠正打字时的按键失误", prefs.autocorrect) {
                prefs.autocorrect = it
            })
            box.addView(buildHairlineDivider())
            box.addView(buildSwitchRow("相邻按键误触纠正", "自动识别按偏到相邻字母的输入", prefs.autocorrectNeighbor) {
                prefs.autocorrectNeighbor = it
            })
            box.addView(buildHairlineDivider())
            box.addView(buildSwitchRow("字母顺序颠倒纠正", "纠正快速双指打字导致的先后颠倒", prefs.autocorrectTransposition) {
                prefs.autocorrectTransposition = it
            })
            box.addView(buildHairlineDivider())
            box.addView(buildSwitchRow("漏打 / 多打字母纠正", "整句输入时容忍个别漏敲或多敲", prefs.autocorrectMissingExtra) {
                prefs.autocorrectMissingExtra = it
            })
            box.addView(buildHairlineDivider())
            box.addView(buildSwitchRow("常见误读拼音纠错", "按常见误读打字也能出词并在错字旁标正音（如 tengman → 藤蔓(wàn)），上屏仅保留词本身", prefs.misreadCorrection) {
                prefs.misreadCorrection = it
            })
        })

        addSectionHeader("排版、符号与建议")
        contentColumn.addView(buildSectionCard { box ->
            box.addView(buildSwitchRow("英文单词与中文间自动加空格", "中文与英文单词混排时自动插入空格", prefs.autoSpaceCjkEn) {
                prefs.autoSpaceCjkEn = it
            })
            box.addView(buildHairlineDivider())
            box.addView(buildSwitchRow("数字与中英文间自动加空格", "数字与中文或英文混排时自动插入空格（小数点与密码框除外）", prefs.autoSpaceDigit) {
                prefs.autoSpaceDigit = it
            })
            box.addView(buildHairlineDivider())
            box.addView(buildSwitchRow("中文成对符号自动补全", "输入 “ ‘ （ 《 【 「 时自动补全右半并居中光标，空括号退格双删", prefs.pairedPunctZh) {
                prefs.pairedPunctZh = it
            })
            box.addView(buildHairlineDivider())
            box.addView(buildSwitchRow("英文成对符号自动补全", "输入 \" ' ( [ { < 时自动补全右半并居中光标", prefs.pairedPunctEn) {
                prefs.pairedPunctEn = it
            })
            box.addView(buildHairlineDivider())
            box.addView(buildSwitchRow("英文句首自动大写", "英文模式下每句话首字母自动切换为大写", prefs.englishAutoCapitalize) {
                prefs.englishAutoCapitalize = it
            })
            box.addView(buildHairlineDivider())
            box.addView(buildSwitchRow("后续字词联想", "上屏后在候选栏预测下一个可能输入的词", prefs.nextWordPrediction) {
                prefs.nextWordPrediction = it
            })
            box.addView(buildHairlineDivider())
            box.addView(buildSwitchRow("有联想词时退格直接删字", "开启后点一次删除同时删掉已上屏文字和联想；关闭则首次删联想、二次删文字", prefs.backspaceDeleteWithPrediction) {
                prefs.backspaceDeleteWithPrediction = it
            })
        })
    }

    private fun renderThemePage() {
        addSectionHeader("深浅外观模式")
        contentColumn.addView(buildSectionCard { box ->
            val group = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
            val rbSys = createRadio("跟随系统")
            val rbLight = createRadio("始终浅色")
            val rbDark = createRadio("始终深色")
            group.addView(rbSys, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            group.addView(rbLight, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            group.addView(rbDark, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            when (prefs.themeDarkMode) {
                LitePrefs.DARK_MODE_LIGHT -> group.check(rbLight.id)
                LitePrefs.DARK_MODE_DARK -> group.check(rbDark.id)
                else -> group.check(rbSys.id)
            }
            group.setOnCheckedChangeListener { _, checkedId ->
                prefs.themeDarkMode = when (checkedId) {
                    rbLight.id -> LitePrefs.DARK_MODE_LIGHT
                    rbDark.id -> LitePrefs.DARK_MODE_DARK
                    else -> LitePrefs.DARK_MODE_SYSTEM
                }
                renderCurrentPage()
            }
            box.addView(group)
        })

        addSectionHeader("默认与颜色主题")
        val monetSwatchColors = if (prefs.themePreset == LitePrefs.THEME_MONET) {
            palette.keyboardBg to palette.keyEnterBg
        } else {
            (if (palette.isDark) Color.parseColor("#202124") else Color.parseColor("#EAEFF6")) to
                (if (palette.isDark) Color.parseColor("#3C4759") else Color.parseColor("#C2E7FF"))
        }
        val presets = listOf(
            Triple(LitePrefs.THEME_MONET, "动态颜色", monetSwatchColors),
            Triple(LitePrefs.THEME_DEFAULT_BLUE, "经典默认", Color.parseColor("#ECEFF4") to Color.parseColor("#1A73E8")),
            Triple(LitePrefs.THEME_PURE_LIGHT, "纯净浅白", Color.parseColor("#F5F6F8") to Color.parseColor("#1A73E8")),
            Triple(LitePrefs.THEME_AMOLED_DARK, "极夜纯黑", Color.parseColor("#08080A") to Color.parseColor("#3B5BDB")),
            Triple(LitePrefs.THEME_SLATE_DARK, "岩灰深色", Color.parseColor("#263238") to Color.parseColor("#4DB6AC")),
            Triple(LitePrefs.THEME_OCEAN_BLUE, "海湾蓝", Color.parseColor("#134E8E") to Color.parseColor("#64B5F6")),
            Triple(LitePrefs.THEME_FOREST_GREEN, "森林绿", Color.parseColor("#2E6930") to Color.parseColor("#A5D6A7")),
            Triple(LitePrefs.THEME_TEAL, "青碧", Color.parseColor("#005B52") to Color.parseColor("#80CBC4")),
            Triple(LitePrefs.THEME_CRIMSON, "绯红", Color.parseColor("#9A1C1C") to Color.parseColor("#FFCDD2")),
            Triple(LitePrefs.THEME_WARM_SAND, "暖沙", Color.parseColor("#EFE9E0") to Color.parseColor("#8C6D46")),
        )

        val grid = GridLayout(this).apply {
            columnCount = 3
        }
        for ((id, name, colors) in presets) {
            val selected = prefs.themePreset == id
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(4), dp(4), dp(4), dp(8))
                setOnClickListener {
                    prefs.themePreset = id
                    renderCurrentPage()
                }
            }
            val swatch = FrameLayout(this).apply {
                background = GradientDrawable().apply {
                    cornerRadius = 14f * resources.displayMetrics.density
                    setColor(if (colors.first == Color.TRANSPARENT) Color.parseColor("#202124") else colors.first)
                    if (selected) {
                        setStroke(dp(2), palette.candidateFirstText)
                    } else {
                        setStroke(dp(1), palette.divider)
                    }
                }
            }
            // Tiny Gboard-style spacebar + enter accent preview inside swatch
            val miniSpace = View(this).apply {
                background = GradientDrawable().apply {
                    cornerRadius = 4f * resources.displayMetrics.density
                    setColor(0x66FFFFFF)
                }
            }
            val miniEnter = View(this).apply {
                background = GradientDrawable().apply {
                    cornerRadius = 6f * resources.displayMetrics.density
                    setColor(colors.second)
                }
            }
            swatch.addView(
                miniSpace,
                FrameLayout.LayoutParams(dp(42), dp(8), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                    bottomMargin = dp(8)
                    marginEnd = dp(10)
                }
            )
            swatch.addView(
                miniEnter,
                FrameLayout.LayoutParams(dp(14), dp(8), Gravity.BOTTOM or Gravity.END).apply {
                    bottomMargin = dp(8)
                    marginEnd = dp(8)
                }
            )
            if (selected) {
                val check = ImageView(this).apply {
                    setImageResource(R.drawable.ic_toolbar_check)
                    setColorFilter(Color.WHITE)
                    setPadding(dp(5), dp(5), dp(5), dp(5))
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(0xAA1F1F1F.toInt())
                    }
                }
                swatch.addView(check, FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER))
            }

            cell.addView(swatch, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(64)))
            cell.addView(TextView(this).apply {
                text = name
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTextColor(if (selected) palette.candidateFirstText else palette.settingsSubtitle)
                setPadding(0, dp(5), 0, 0)
            })
            val lp = GridLayout.LayoutParams().apply {
                width = 0
                height = ViewGroup.LayoutParams.WRAP_CONTENT
                columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
            }
            grid.addView(cell, lp)
        }
        contentColumn.addView(
            grid,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(14)
            }
        )

        addSectionHeader("自定义键盘背景图")
        contentColumn.addView(buildSectionCard { box ->
            val bgFile = LitePrefs.customBackgroundFile(this)
            val hasCustom = bgFile.isFile
            if (hasCustom) {
                val bmp = runCatching { BitmapFactory.decodeFile(bgFile.absolutePath) }.getOrNull()
                if (bmp != null) {
                    val preview = ImageView(this).apply {
                        setImageBitmap(bmp)
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        background = GradientDrawable().apply {
                            cornerRadius = 14f * resources.displayMetrics.density
                        }
                        clipToOutline = true
                    }
                    box.addView(
                        preview,
                        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(110)).apply {
                            bottomMargin = dp(10)
                        }
                    )
                }
            }
            val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            btnRow.addView(MaterialButton(this).apply {
                text = if (hasCustom) "更换背景图片" else "从相册选择图片"
                setOnClickListener {
                    pickThemeBgLauncher.launch(arrayOf("image/*"))
                }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(8)
            })
            if (hasCustom) {
                btnRow.addView(MaterialButton(this).apply {
                    text = "恢复动态色"
                    setOnClickListener {
                        bgFile.delete()
                        prefs.themePreset = LitePrefs.THEME_MONET
                        renderCurrentPage()
                    }
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
            box.addView(btnRow)

            if (hasCustom) {
                box.addView(buildHairlineDivider())
                box.addView(buildSliderRow("背景遮罩暗度 (%)", 10f, 85f, prefs.customBgDimPercent.toFloat(), 5f) { v ->
                    prefs.customBgDimPercent = v.toInt()
                })
                box.addView(buildHairlineDivider())
                box.addView(buildSliderRow("按键透明度 (%)", 25f, 95f, prefs.customBgKeyAlphaPercent.toFloat(), 5f) { v ->
                    prefs.customBgKeyAlphaPercent = v.toInt()
                })
            }
        })
    }

    private fun renderPreferencesPage() {
        addSectionHeader("单手键盘")
        contentColumn.addView(buildSectionCard { box ->
            val group = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
            val rbOff = createRadio("关闭")
            val rbLeft = createRadio("左手模式")
            val rbRight = createRadio("右手模式")
            group.addView(rbOff, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            group.addView(rbLeft, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            group.addView(rbRight, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            when (prefs.oneHandedMode) {
                LitePrefs.ONE_HANDED_LEFT -> group.check(rbLeft.id)
                LitePrefs.ONE_HANDED_RIGHT -> group.check(rbRight.id)
                else -> group.check(rbOff.id)
            }
            group.setOnCheckedChangeListener { _, checkedId ->
                prefs.oneHandedMode = when (checkedId) {
                    rbLeft.id -> LitePrefs.ONE_HANDED_LEFT
                    rbRight.id -> LitePrefs.ONE_HANDED_RIGHT
                    else -> LitePrefs.ONE_HANDED_OFF
                }
            }
            box.addView(group)
        })

        addSectionHeader("剪贴板")
        contentColumn.addView(buildSectionCard { box ->
            box.addView(buildSwitchRow("工具栏显示近期复制内容", "复制文本或图片后，在顶部工具栏显示一键粘贴胶囊（长按胶囊可关闭）", prefs.clipboardSuggestionEnabled) {
                prefs.clipboardSuggestionEnabled = it
            })
            box.addView(buildHairlineDivider())
            box.addView(buildSwitchRow("剪贴板保存与粘贴图片", "自动缓存最近复制的图片并在工具栏胶囊与剪贴板面板支持一键发图", prefs.clipboardImageEnabled) {
                prefs.clipboardImageEnabled = it
            })
            box.addView(buildHairlineDivider())
            val maxOptions = intArrayOf(10, 24, 50, 100)
            val maxLabels = arrayOf("10", "24", "50", "100")
            val maxIdx = maxOptions.indexOf(prefs.clipboardMaxItems).let { if (it >= 0) it else 1 }
            box.addView(buildChoiceRow("剪贴板最多保留条数（条）", maxLabels, maxIdx) { idx ->
                prefs.clipboardMaxItems = maxOptions[idx]
            })
            box.addView(buildHairlineDivider())
            val ttlOptions = intArrayOf(60, 1440, 10080, 0)
            val ttlLabels = arrayOf("1小时", "1天", "7天", "永久")
            val ttlIdx = ttlOptions.indexOf(prefs.clipboardRetentionMinutes).let { if (it >= 0) it else 1 }
            box.addView(buildChoiceRow("剪贴板记录有效期（过期自动清理）", ttlLabels, ttlIdx) { idx ->
                prefs.clipboardRetentionMinutes = ttlOptions[idx]
            })
        })

        addSectionHeader("快捷键")
        contentColumn.addView(buildSectionCard { box ->
            box.addView(buildSwitchRow("双击空格键插入句号", "非组字态连按两次空格自动插入句号", prefs.doubleSpacePeriod) {
                prefs.doubleSpacePeriod = it
            })
            box.addView(buildHairlineDivider())
            box.addView(buildSwitchRow("英文标点后自动插入空格", "英文模式下输入 , . ! ? ; : 后自动补空格", prefs.enSpaceAfterPunct) {
                prefs.enSpaceAfterPunct = it
            })
            box.addView(buildHairlineDivider())
            box.addView(buildSwitchRow("英文单词后自动插入空格", "英文词上屏后自动补空格，紧跟标点时自动回删多余空格", prefs.enAutoSpaceAfterWord) {
                prefs.enAutoSpaceAfterWord = it
            })
            box.addView(buildHairlineDivider())
            box.addView(buildSwitchRow("输入撇号后自动切换", "在符号键盘输入 ' 或 ’ 后自动切回字母键盘", prefs.autoSwitchAfterApostrophe) {
                prefs.autoSwitchAfterApostrophe = it
            })
            box.addView(buildHairlineDivider())
            box.addView(buildSwitchRow("轻触并按住按键输入数字与符号", "长按字母键输出右上角数字或符号", prefs.longPressSymbolEnabled) {
                prefs.longPressSymbolEnabled = it
            })
            box.addView(buildSliderRow("长按触发延迟 (ms)", 200f, 550f, prefs.longPressDelayMs.toFloat(), 25f) { v ->
                prefs.longPressDelayMs = v.toInt()
            })
            box.addView(buildHairlineDivider())
            val swipeModeValues = arrayOf(LitePrefs.KEY_SWIPE_OFF, LitePrefs.KEY_SWIPE_DOWN, LitePrefs.KEY_SWIPE_UP)
            val swipeModeLabels = arrayOf("关闭", "下滑输入", "上滑输入")
            val swipeModeIdx = swipeModeValues.indexOf(prefs.keySwipeSymbolMode).let { if (it >= 0) it else 1 }
            box.addView(buildChoiceRow("滑动按键输入角标数字与符号", swipeModeLabels, swipeModeIdx) { idx ->
                prefs.keySwipeSymbolMode = swipeModeValues[idx]
            })
            val sensLabels = arrayOf("低", "正常", "高")
            box.addView(buildChoiceRow("滑动输入灵敏度（低更防误触，高更灵敏）", sensLabels, prefs.swipeDownSensitivity) { idx ->
                prefs.swipeDownSensitivity = idx
            })
        })

        addSectionHeader("尺寸与显示")
        contentColumn.addView(buildSectionCard { box ->
            box.addView(buildSwitchRow("按键弹出预览气泡", "按下字母键时显示悬浮放大气泡", prefs.keyPopupEnabled) {
                prefs.keyPopupEnabled = it
            })
            box.addView(buildHairlineDivider())
            box.addView(buildSliderRow("键盘高度比例 (%)", 80f, 130f, prefs.keyboardHeightPercent.toFloat(), 1f) { v ->
                prefs.keyboardHeightPercent = v.toInt()
            })
            box.addView(buildHairlineDivider())
            box.addView(buildSliderRow("底部全面屏留白 (dp)", 0f, 64f, prefs.bottomPaddingExtraDp.toFloat(), 1f) { v ->
                prefs.bottomPaddingExtraDp = v.toInt()
            })
            box.addView(buildHairlineDivider())
            box.addView(buildSliderRow("候选栏字体大小 (sp)", 15f, 26f, prefs.candidateFontSizeSp.toFloat(), 1f) { v ->
                prefs.candidateFontSizeSp = v.toInt()
            })
        })
    }

    private fun renderFeedbackPage() {
        contentColumn.addView(buildSectionCard { box ->
            box.addView(buildSwitchRow("按键触觉震动", "使用 Android 线性马达 PRIMITIVE_CLICK + USAGE_TOUCH", prefs.hapticsEnabled) {
                prefs.hapticsEnabled = it
            })
            box.addView(buildSliderRow("震动强度", 10f, 100f, prefs.hapticsStrength.toFloat()) { v ->
                prefs.hapticsStrength = v.toInt()
                feedback.performFeedback(FeedbackManager.KeyZone.LETTER)
            })
            box.addView(buildHairlineDivider())
            box.addView(buildSwitchRow("低延迟按键音", "SoundPool 分区点击音色（字母/空格/退格/回车）", prefs.soundEnabled) {
                prefs.soundEnabled = it
            })
            box.addView(buildSliderRow("按键音量", 5f, 100f, prefs.soundVolume.toFloat()) { v ->
                prefs.soundVolume = v.toInt()
                feedback.performFeedback(FeedbackManager.KeyZone.LETTER)
            })
            box.addView(MaterialButton(this).apply {
                text = "点此测试震动与音效手感"
                setOnClickListener {
                    feedback.performFeedback(FeedbackManager.KeyZone.ENTER)
                }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(10)
            })
        })
    }

    private fun renderDictionaryPage() {
        addSectionHeader("动态词频调整")
        contentColumn.addView(buildSectionCard { box ->
            val group = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
            val rbLinear = createRadio("线性前移（选满 N 次往前移动 M 位，推荐）")
            val rbHalve = createRadio("折半前移（选满 N 次前移一半位置）")
            val rbPromote = createRadio("平滑提权（按上屏次数逐步提升权重）")
            val rbPin = createRadio("快速置顶（选满 N 次直接升至第 1 位）")
            val rbDisabled = createRadio("关闭词频调整（保持词典固定排序）")
            listOf(rbLinear, rbHalve, rbPromote, rbPin, rbDisabled).forEach { group.addView(it) }
            when (prefs.frequencyMode) {
                LitePrefs.FREQ_HALVE -> group.check(rbHalve.id)
                LitePrefs.FREQ_PROMOTE -> group.check(rbPromote.id)
                LitePrefs.FREQ_PIN -> group.check(rbPin.id)
                LitePrefs.FREQ_DISABLED -> group.check(rbDisabled.id)
                else -> group.check(rbLinear.id)
            }
            group.setOnCheckedChangeListener { _, checkedId ->
                prefs.frequencyMode = when (checkedId) {
                    rbHalve.id -> LitePrefs.FREQ_HALVE
                    rbPromote.id -> LitePrefs.FREQ_PROMOTE
                    rbPin.id -> LitePrefs.FREQ_PIN
                    rbDisabled.id -> LitePrefs.FREQ_DISABLED
                    else -> LitePrefs.FREQ_LINEAR
                }
            }
            box.addView(group)
            box.addView(buildHairlineDivider())
            box.addView(buildSliderRow("触发前移所需上屏次数 (N)", 1f, 10f, prefs.frequencyTriggerCount.toFloat(), 1f) { v ->
                prefs.frequencyTriggerCount = v.toInt()
            })
            box.addView(buildHairlineDivider())
            box.addView(buildSliderRow("线性模式每次前移位数 (M)", 1f, 10f, prefs.frequencyLinearStep.toFloat(), 1f) { v ->
                prefs.frequencyLinearStep = v.toInt()
            })
        })

        addSectionHeader("自造词学习与备份")
        contentColumn.addView(buildSectionCard { box ->
            box.addView(buildSwitchRow("本地词频与自造词学习", "持久化保存在本机 SQLite，绝不丢失；长按候选词可置顶或删除", prefs.learning) {
                prefs.learning = it
            })
            box.addView(buildHairlineDivider())
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(12), 0, dp(4))
            }
            row.addView(MaterialButton(this).apply {
                text = "导出词库备份"
                setOnClickListener {
                    exportDictLauncher.launch("msime_lite_user_dict.db")
                }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(10)
            })
            row.addView(MaterialButton(this).apply {
                text = "恢复词库备份"
                setOnClickListener {
                    importDictLauncher.launch(arrayOf("application/octet-stream", "*/*"))
                }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            box.addView(row)
        })

        addSectionHeader("通讯录姓名词库（隐私最小化）")
        contentColumn.addView(buildSectionCard { box ->
            val contactsSub = if (prefs.contactsNameEnabled && ContactsNameReader.hasPermission(this)) {
                "仅读取联系人姓名（不读电话与邮箱），本地离线已载入 ${prefs.contactsSyncedCount} 个姓名"
            } else {
                "开启后仅读取通讯录中文姓名用于打字候选，绝不读取联系方式；关闭后立即清空缓存"
            }
            box.addView(buildSwitchRow("读取通讯录姓名", contactsSub, prefs.contactsNameEnabled && ContactsNameReader.hasPermission(this)) { enabled ->
                if (enabled) {
                    if (ContactsNameReader.hasPermission(this)) {
                        syncContactsNow(showToast = true)
                    } else {
                        requestContactsPermLauncher.launch(Manifest.permission.READ_CONTACTS)
                    }
                } else {
                    clearContactsNow(showToast = true)
                    renderCurrentPage()
                }
            })
            if (prefs.contactsNameEnabled && ContactsNameReader.hasPermission(this)) {
                box.addView(buildHairlineDivider())
                box.addView(MaterialButton(this).apply {
                    text = "立即刷新通讯录姓名"
                    setOnClickListener {
                        syncContactsNow(showToast = true)
                    }
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(10)
                })
            }
        })
    }

    private fun renderAboutPage() {
        contentColumn.addView(buildSectionCard { box ->
            box.addView(TextView(this).apply {
                text = "MSIME Lite\n\n" +
                    "· 基于水杉输入法（MSIME）纯 Rust 核心引擎构建\n" +
                    "· 采用 GPL-3.0-only 开源协议，引擎库遵循 MPL-2.0\n" +
                    "· 零遥测、零云端上传、零广告、零冗余模块\n" +
                    "· 语音输入直接调用系统 Google 语音输入\n" +
                    "· 词库数据保留上游 rime-ice (GPL-3.0) / CC-BY-SA-4.0 / SCOWL 许可声明"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTextColor(palette.settingsTitle)
                setLineSpacing(dp(4).toFloat(), 1.0f)
            })
        })
    }

    // ---- Reusable Material 3 Expressive Components ----

    private fun addSectionHeader(text: String) {
        contentColumn.addView(TextView(this).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(palette.candidateFirstText)
            setPadding(dp(8), dp(2), dp(8), dp(8))
        })
    }

    private fun createRadio(label: String): RadioButton = RadioButton(this).apply {
        text = label
        setTextColor(palette.settingsTitle)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
        setPadding(dp(6), dp(9), dp(6), dp(9))
        id = View.generateViewId()
    }

    private fun buildChoiceRow(
        label: String,
        options: Array<String>,
        selectedIdx: Int,
        onSelected: (Int) -> Unit,
    ): LinearLayout {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(4))
        }
        box.addView(TextView(this).apply {
            text = label
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setTextColor(palette.settingsSubtitle)
            setPadding(0, 0, 0, dp(6))
        })
        val group = RadioGroup(this).apply {
            orientation = RadioGroup.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val rbs = options.map {
            createRadio(it).apply {
                maxLines = 1
                if (options.size >= 4) {
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    setPadding(dp(2), dp(9), dp(2), dp(9))
                }
            }
        }
        rbs.forEach { rb ->
            group.addView(rb, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        group.check(rbs[selectedIdx.coerceIn(0, rbs.lastIndex)].id)
        group.setOnCheckedChangeListener { _, checkedId ->
            val idx = rbs.indexOfFirst { it.id == checkedId }
            if (idx >= 0) onSelected(idx)
        }
        box.addView(group)
        return box
    }

    private fun buildGroupedCard(rows: List<View>): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = 24f * resources.displayMetrics.density
                setColor(palette.settingsCardBg)
            }
            clipToOutline = true
        }
        rows.forEachIndexed { idx, row ->
            if (idx > 0) card.addView(buildHairlineDivider())
            card.addView(row)
        }
        card.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            bottomMargin = dp(16)
        }
        return card
    }

    private fun buildSectionCard(populate: (LinearLayout) -> Unit): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(14))
            background = GradientDrawable().apply {
                cornerRadius = 24f * resources.displayMetrics.density
                setColor(palette.settingsCardBg)
            }
        }
        populate(card)
        card.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply {
            bottomMargin = dp(16)
        }
        return card
    }

    private fun buildMenuRow(
        @DrawableRes iconRes: Int,
        title: String,
        subtitle: String,
        onClick: () -> Unit,
    ): LinearLayout {
        val outValue = TypedValue()
        theme.resolveAttribute(android.R.attr.selectableItemBackground, outValue, true)

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(16))
            setBackgroundResource(outValue.resourceId)
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }

        val icon = ImageView(this).apply {
            setImageResource(iconRes)
            setColorFilter(palette.settingsIcon)
        }
        row.addView(icon, LinearLayout.LayoutParams(dp(24), dp(24)).apply {
            marginEnd = dp(18)
        })

        val textCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        textCol.addView(TextView(this).apply {
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f)
            setTextColor(palette.settingsTitle)
        })
        if (subtitle.isNotEmpty()) {
            textCol.addView(TextView(this).apply {
                text = subtitle
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTextColor(palette.settingsSubtitle)
                setPadding(0, dp(2), 0, 0)
            })
        }
        row.addView(textCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        return row
    }

    private fun buildSwitchRow(
        title: String,
        subtitle: String,
        initial: Boolean,
        onChanged: (Boolean) -> Unit,
    ): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, dp(10))
        }
        val textCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        textCol.addView(TextView(this).apply {
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
            setTextColor(palette.settingsTitle)
        })
        if (subtitle.isNotEmpty()) {
            textCol.addView(TextView(this).apply {
                text = subtitle
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                setTextColor(palette.settingsSubtitle)
                setPadding(0, dp(2), 0, 0)
            })
        }
        val sw = MaterialSwitch(this).apply {
            isChecked = initial
            setOnCheckedChangeListener { _, checked -> onChanged(checked) }
        }
        row.addView(textCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = dp(12)
        })
        row.addView(sw)
        return row
    }

    private fun buildSliderRow(
        label: String,
        from: Float,
        to: Float,
        value: Float,
        step: Float = 5f,
        onChanged: (Float) -> Unit,
    ): LinearLayout {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(4))
        }
        val clamped = value.coerceIn(from, to)
        val initialValue = if (step > 0f) {
            val stepCount = kotlin.math.round((clamped - from) / step)
            (from + stepCount * step).coerceIn(from, to)
        } else {
            clamped
        }
        val title = TextView(this).apply {
            text = "$label: ${initialValue.toInt()}"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setTextColor(palette.settingsSubtitle)
        }
        val slider = Slider(this).apply {
            valueFrom = from
            valueTo = to
            stepSize = step
            this.value = initialValue
            addOnChangeListener { _, v, fromUser ->
                title.text = "$label: ${v.toInt()}"
                if (fromUser) onChanged(v)
            }
        }
        container.addView(title)
        container.addView(slider)
        return container
    }

    private fun buildHairlineDivider(): View = View(this).apply {
        setBackgroundColor(palette.divider)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
    }

    // ---- File Import / Export Helpers ----

    private fun saveCustomThemeBackground(uri: Uri) {
        runCatching {
            val rawBytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: error("无法读取图片")
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
            var sample = 1
            while (bounds.outWidth / sample > 1440 || bounds.outHeight / sample > 1440) {
                sample *= 2
            }
            val bmp = BitmapFactory.decodeByteArray(
                rawBytes,
                0,
                rawBytes.size,
                BitmapFactory.Options().apply { inSampleSize = sample }
            ) ?: error("图片解码失败")
            val dest = LitePrefs.customBackgroundFile(this)
            FileOutputStream(dest).use { out ->
                bmp.compress(Bitmap.CompressFormat.JPEG, 88, out)
            }
            bmp.recycle()
            prefs.themePreset = LitePrefs.THEME_CUSTOM_IMAGE
        }.onSuccess {
            Toast.makeText(this, "自定义键盘背景已应用", Toast.LENGTH_SHORT).show()
            renderCurrentPage()
        }.onFailure { e ->
            Toast.makeText(this, "设置背景失败: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun exportUserDictionary(uri: Uri) {
        runCatching {
            val tmp = File(cacheDir, "export_user_dict.db")
            val dirs = AssetExtractor.ensureExtracted(this)
            val journal = File(dirs.userDataDir, "msime_user.db")
            val resp = runCatching { NativeEngine.exportUserDictionary(tmp.absolutePath) }.getOrNull()
            val source = if (resp?.ok == true && tmp.isFile) tmp else journal
            require(source.isFile) { "尚未产生个人词库记录，请先使用输入法打字后再导出" }
            contentResolver.openOutputStream(uri)?.use { out ->
                FileInputStream(source).use { inp -> inp.copyTo(out) }
            } ?: error("无法写入目标文件")
            tmp.delete()
        }.onSuccess {
            Toast.makeText(this, "个人词库备份导出成功", Toast.LENGTH_SHORT).show()
        }.onFailure { e ->
            Toast.makeText(this, "导出失败: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun importUserDictionary(uri: Uri) {
        runCatching {
            val tmp = File(cacheDir, "import_user_dict.db")
            contentResolver.openInputStream(uri)?.use { inp ->
                FileOutputStream(tmp).use { out -> inp.copyTo(out) }
            } ?: error("无法读取备份文件")

            val resp = runCatching { NativeEngine.importUserDictionary(tmp.absolutePath) }.getOrNull()
            if (resp?.ok != true) {
                val dirs = AssetExtractor.ensureExtracted(this)
                tmp.copyTo(File(dirs.userDataDir, "msime_user.db"), overwrite = true)
                File(dirs.userDataDir, "dictionaries/${dirs.contentId}").deleteRecursively()
            }
            tmp.delete()
        }.onSuccess {
            Toast.makeText(this, "个人词库已恢复，下次调出键盘立即生效", Toast.LENGTH_LONG).show()
        }.onFailure { e ->
            Toast.makeText(this, "恢复失败: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun importCustomHelpcode(uri: Uri) {
        runCatching {
            val dirs = AssetExtractor.ensureExtracted(this)
            val destDir = File(dirs.userDataDir, "helpcodes/custom").apply { mkdirs() }
            val destFile = File(destDir, "user_helpcode.txt")
            contentResolver.openInputStream(uri)?.use { inp ->
                FileOutputStream(destFile).use { out -> inp.copyTo(out) }
            } ?: error("无法读取辅助码文件")
            prefs.customHelpcodeLabel = "user_helpcode.txt"
            prefs.helpcodeSchema = "custom/user_helpcode"
            prefs.helpcodeEnabled = true
        }.onSuccess {
            Toast.makeText(this, "自定义辅助码表导入成功，已自动启用", Toast.LENGTH_LONG).show()
            renderCurrentPage()
        }.onFailure { e ->
            Toast.makeText(this, "导入失败: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun syncContactsNow(showToast: Boolean) {
        runCatching {
            val (count, namesJson) = ContactsNameReader.readChineseNamesJson(this)
            val dirs = AssetExtractor.ensureExtracted(this)
            File(dirs.userDataDir, "contacts_names.json").writeText(namesJson)
            prefs.contactsSyncedCount = count
            prefs.contactsNameEnabled = true
            runCatching { NativeEngine.syncContacts(namesJson) }
            count
        }.onSuccess { count ->
            if (showToast) {
                Toast.makeText(this, "已本地同步 $count 个通讯录姓名（不含联系方式）", Toast.LENGTH_SHORT).show()
            }
            renderCurrentPage()
        }.onFailure { e ->
            Toast.makeText(this, "同步通讯录姓名失败: ${e.message}", Toast.LENGTH_LONG).show()
            renderCurrentPage()
        }
    }

    private fun clearContactsNow(showToast: Boolean) {
        prefs.contactsNameEnabled = false
        prefs.contactsSyncedCount = 0
        runCatching { NativeEngine.clearContacts() }
        runCatching {
            val baseUser = File(File(filesDir, "msime-lite"), "user")
            File(baseUser, "contacts_names.json").delete()
            File(baseUser, "contacts_freq.json").delete()
        }
        if (showToast) {
            Toast.makeText(this, "已关闭并清空本地通讯录姓名缓存", Toast.LENGTH_SHORT).show()
        }
    }
}
