package io.github.penghuichou.msime.lite.settings

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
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
 * - Edge-to-edge Monet surface background
 * - Circular top-left back button + large 32sp headline
 * - Borderless 24dp filled surfaceContainer grouped cards with hairline dividers
 * - Clean drill-down sub-pages for Scheme, Helpcode, Preferences, Haptics & Sound, Dictionary, About
 */
class SettingsActivity : AppCompatActivity() {

    private enum class Page(val title: String) {
        HOME("MSIME Lite 设置"),
        SCHEME("输入方案"),
        HELPCODE("辅助码与四码收缩"),
        PREFERENCES("偏好设置与外观"),
        FEEDBACK("震动与按键音"),
        DICTIONARY("个人词库与备份"),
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
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !palette.isDark
            isAppearanceLightNavigationBars = !palette.isDark
        }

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
        rootScroll.setBackgroundColor(palette.settingsBg)
        contentColumn.removeAllViews()
        applyRootPadding()

        // Circular back button (Gboard style)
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

        // Large Material 3 Expressive headline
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
            Page.PREFERENCES -> renderPreferencesPage()
            Page.FEEDBACK -> renderFeedbackPage()
            Page.DICTIONARY -> renderDictionaryPage()
            Page.ABOUT -> renderAboutPage()
        }
    }

    private fun renderHome() {
        // Group 1: Core input (Scheme & Helpcode)
        val schemeSub = buildString {
            append(prefs.activeChineseSchemeLabel())
            if (prefs.mixedEmoji) append(" · Emoji")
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

        contentColumn.addView(
            buildGroupedCard(
                listOf(
                    buildMenuRow(R.drawable.ic_settings_language, "输入方案", schemeSub) {
                        navigateTo(Page.SCHEME)
                    },
                    buildMenuRow(R.drawable.ic_settings_helpcode, "辅助码与四码收缩", hcSub) {
                        navigateTo(Page.HELPCODE)
                    },
                )
            )
        )

        // Group 2: Preferences & Tactile feel
        val prefSub = "莫奈取色 · 高度 ${prefs.keyboardHeightPercent}% · 候选字号 ${prefs.candidateFontSizeSp}sp"
        val fbSub = buildString {
            append(if (prefs.hapticsEnabled) "震动 ${prefs.hapticsStrength}%" else "震动关")
            append(" · ")
            append(if (prefs.soundEnabled) "按键音 ${prefs.soundVolume}%" else "按键音关")
        }

        contentColumn.addView(
            buildGroupedCard(
                listOf(
                    buildMenuRow(R.drawable.ic_settings_tune, "偏好设置与外观", prefSub) {
                        navigateTo(Page.PREFERENCES)
                    },
                    buildMenuRow(R.drawable.ic_settings_vibration, "震动与按键音", fbSub) {
                        navigateTo(Page.FEEDBACK)
                    },
                )
            )
        )

        // Group 3: Dictionary & About
        val dictSub = "本地学词${if (prefs.learning) "开" else "关"} · 导出与恢复备份"
        contentColumn.addView(
            buildGroupedCard(
                listOf(
                    buildMenuRow(R.drawable.ic_settings_dictionary, "个人词库与备份", dictSub) {
                        navigateTo(Page.DICTIONARY)
                    },
                    buildMenuRow(R.drawable.ic_settings_info, "关于与开源许可", "MSIME Lite · GPL-3.0 · 零遥测") {
                        navigateTo(Page.ABOUT)
                    },
                )
            )
        )

        // Group 4: Quick enable / switch input method actions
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
            val rbXiaohe = RadioButton(this).apply {
                text = "小鹤双拼"
                setTextColor(palette.settingsTitle)
                setPadding(dp(8), dp(10), dp(8), dp(10))
                id = View.generateViewId()
            }
            val rbZiranma = RadioButton(this).apply {
                text = "自然码双拼"
                setTextColor(palette.settingsTitle)
                setPadding(dp(8), dp(10), dp(8), dp(10))
                id = View.generateViewId()
            }
            val rbQuanpin = RadioButton(this).apply {
                text = "全拼"
                setTextColor(palette.settingsTitle)
                setPadding(dp(8), dp(10), dp(8), dp(10))
                id = View.generateViewId()
            }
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
            box.addView(buildSwitchRow("双拼预编辑显示原始按键", "显示 ni'hc 而非展开全拼", prefs.shuangpinPreeditRaw) {
                prefs.shuangpinPreeditRaw = it
            })
            box.addView(buildHairlineDivider())
            box.addView(buildSwitchRow("拼写纠错", "自动纠正相邻误触与字母颠倒", prefs.autocorrect) {
                prefs.autocorrect = it
            })
        })

        contentColumn.addView(buildSectionCard { box ->
            box.addView(buildSwitchRow("候选词 Emoji 联想", "输入中文词时在候选栏紧随推荐对应 Emoji（如 微笑 → 😊）", prefs.mixedEmoji) {
                prefs.mixedEmoji = it
            })
            box.addView(buildHairlineDivider())
            box.addView(buildSwitchRow("中文下混输英文单词", "双拼/全拼下第 1 位保持中文，第 2 位显示匹配的英文词", prefs.mixedEnglish) {
                prefs.mixedEnglish = it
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
            val rbXiaohe = RadioButton(this).apply {
                text = "小鹤形码"
                setTextColor(palette.settingsTitle)
                setPadding(dp(8), dp(10), dp(8), dp(10))
                id = View.generateViewId()
            }
            val rbZrm = RadioButton(this).apply {
                text = "自然码辅助码"
                setTextColor(palette.settingsTitle)
                setPadding(dp(8), dp(10), dp(8), dp(10))
                id = View.generateViewId()
            }
            val rbCustom = RadioButton(this).apply {
                text = if (prefs.customHelpcodeLabel.isNotEmpty()) "自定义：${prefs.customHelpcodeLabel}" else "自定义辅助码表（未导入）"
                setTextColor(palette.settingsTitle)
                setPadding(dp(8), dp(10), dp(8), dp(10))
                id = View.generateViewId()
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

    private fun renderPreferencesPage() {
        contentColumn.addView(buildSectionCard { box ->
            box.addView(buildSwitchRow("字母键下滑输入符号与数字", "在字母键上向下滑动快速输入角标符号", prefs.swipeDownSymbolEnabled) {
                prefs.swipeDownSymbolEnabled = it
            })
            box.addView(buildHairlineDivider())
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
        contentColumn.addView(buildSectionCard { box ->
            box.addView(buildSwitchRow("本地词频与自造词学习", "持久化保存在本机 SQLite，绝不丢失", prefs.learning) {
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
}
