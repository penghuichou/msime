package io.github.penghuichou.msime.lite.ui

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.github.penghuichou.msime.lite.feedback.FeedbackManager
import io.github.penghuichou.msime.lite.prefs.LitePrefs
import io.github.penghuichou.msime.lite.theme.MonetPalette

/**
 * Fixed-height Quick Switcher Panel (opened by toolbar ⊞ icon OR long-pressing Spacebar):
 * - Switch input scheme: 小鹤双拼 / 自然码双拼 / 全拼 / English
 * - Switch helpcode schema: 小鹤形码 / 自然码辅助码
 * - Quick toggle: 直接辅助码 / 逗号四码收缩
 */
class QuickMenuPanelView(
    context: Context,
    private val prefs: LitePrefs,
    private val feedback: FeedbackManager,
) : LinearLayout(context) {

    interface Listener {
        fun onSelectScheme(scheme: String, shuangpinProfile: String, englishMode: Boolean)
        fun onSelectHelpcodeSchema(schema: String)
        fun onToggleDirectHelpcode()
        fun onToggleCommaNarrowing()
        fun onStartResize()
        fun onCloseQuickMenu()
    }

    var listener: Listener? = null

    private val density = context.resources.displayMetrics.density
    private var palette = MonetPalette.resolve(context)
    private var englishActive = false

    private val container = LinearLayout(context).apply {
        orientation = VERTICAL
        setPadding(dp(12), dp(8), dp(12), dp(10))
    }

    private val scrollView = ScrollView(context).apply {
        overScrollMode = OVER_SCROLL_NEVER
        addView(container, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    init {
        orientation = VERTICAL
        addView(scrollView, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        applyPalette(palette)
    }

    private fun dp(v: Int): Int = (v * density).toInt()

    fun applyPalette(newPalette: MonetPalette) {
        palette = newPalette
        setBackgroundColor(newPalette.keyboardBg)
        refresh(englishActive)
    }

    fun refresh(isEnglishMode: Boolean) {
        englishActive = isEnglishMode
        container.removeAllViews()

        // Header row
        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(context).apply {
            text = "输入方案与辅助码"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(palette.keyText)
        }
        val resizeBtn = createPill("调整大小", false) {
            listener?.onStartResize()
        }
        val closeBtn = createPill("返回", true) {
            listener?.onCloseQuickMenu()
        }
        header.addView(title, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        header.addView(resizeBtn, LayoutParams(LayoutParams.WRAP_CONTENT, dp(32)).apply { marginEnd = dp(8) })
        header.addView(closeBtn, LayoutParams(LayoutParams.WRAP_CONTENT, dp(32)))
        container.addView(header, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(10)
        })

        // Section 1: Input schemes (2x2 clean grid)
        container.addView(sectionLabel("输入方案（也可长按空格键呼出）"))
        val row1 = LinearLayout(context).apply { orientation = HORIZONTAL }
        row1.addView(
            createOptionCard(
                "小鹤双拼",
                !englishActive && prefs.scheme == LitePrefs.SCHEME_SHUANGPIN && prefs.shuangpinProfile == LitePrefs.PROFILE_XIAOHE
            ) {
                listener?.onSelectScheme(LitePrefs.SCHEME_SHUANGPIN, LitePrefs.PROFILE_XIAOHE, false)
            },
            LayoutParams(0, dp(42), 1f).apply { marginEnd = dp(8) }
        )
        row1.addView(
            createOptionCard(
                "自然码双拼",
                !englishActive && prefs.scheme == LitePrefs.SCHEME_SHUANGPIN && prefs.shuangpinProfile == LitePrefs.PROFILE_ZIRANMA
            ) {
                listener?.onSelectScheme(LitePrefs.SCHEME_SHUANGPIN, LitePrefs.PROFILE_ZIRANMA, false)
            },
            LayoutParams(0, dp(42), 1f)
        )
        container.addView(row1, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(8)
        })

        val row2 = LinearLayout(context).apply { orientation = HORIZONTAL }
        row2.addView(
            createOptionCard(
                "全拼",
                !englishActive && prefs.scheme == LitePrefs.SCHEME_QUANPIN
            ) {
                listener?.onSelectScheme(LitePrefs.SCHEME_QUANPIN, prefs.shuangpinProfile, false)
            },
            LayoutParams(0, dp(42), 1f).apply { marginEnd = dp(8) }
        )
        row2.addView(
            createOptionCard("English", englishActive) {
                listener?.onSelectScheme(prefs.scheme, prefs.shuangpinProfile, true)
            },
            LayoutParams(0, dp(42), 1f)
        )
        container.addView(row2, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(12)
        })

        // Section 2: Helpcode controls
        container.addView(sectionLabel("辅助码与四码收缩"))
        val row3 = LinearLayout(context).apply { orientation = HORIZONTAL }
        row3.addView(
            createOptionCard("小鹤形码", prefs.helpcodeEnabled && prefs.helpcodeSchema == LitePrefs.HELPCODE_XIAOHE) {
                listener?.onSelectHelpcodeSchema(LitePrefs.HELPCODE_XIAOHE)
                refresh(englishActive)
            },
            LayoutParams(0, dp(40), 1f).apply { marginEnd = dp(8) }
        )
        row3.addView(
            createOptionCard("自然码辅码", prefs.helpcodeEnabled && prefs.helpcodeSchema == LitePrefs.HELPCODE_ZIRANMA) {
                listener?.onSelectHelpcodeSchema(LitePrefs.HELPCODE_ZIRANMA)
                refresh(englishActive)
            },
            LayoutParams(0, dp(40), 1f)
        )
        container.addView(row3, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(8)
        })

        val row4 = LinearLayout(context).apply { orientation = HORIZONTAL }
        val directOn = prefs.helpcodeEnabled && prefs.directHelpcode
        val commaOn = directOn && prefs.commaNarrowing
        row4.addView(
            createOptionCard(if (directOn) "直接辅助：开" else "直接辅助：关", directOn) {
                listener?.onToggleDirectHelpcode()
                refresh(englishActive)
            },
            LayoutParams(0, dp(40), 1f).apply { marginEnd = dp(8) }
        )
        row4.addView(
            createOptionCard(if (commaOn) "逗号收缩：开" else "逗号收缩：关", commaOn) {
                listener?.onToggleCommaNarrowing()
                refresh(englishActive)
            },
            LayoutParams(0, dp(40), 1f)
        )
        container.addView(row4, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    private fun sectionLabel(text: String): TextView = TextView(context).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        setTextColor(palette.toolbarIcon)
        setPadding(dp(2), 0, 0, dp(6))
    }

    private fun createOptionCard(label: String, selected: Boolean, onClick: () -> Unit): TextView = TextView(context).apply {
        text = label
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        background = GradientDrawable().apply {
            cornerRadius = 12f * density
            setColor(if (selected) palette.chipActiveBg else palette.keyNormalBg)
        }
        setTextColor(if (selected) palette.chipActiveFg else palette.keyText)
        setOnClickListener {
            feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
            onClick()
        }
    }

    private fun createPill(label: String, primary: Boolean, onClick: () -> Unit): TextView = TextView(context).apply {
        text = label
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setPadding(dp(14), 0, dp(14), 0)
        background = GradientDrawable().apply {
            cornerRadius = 16f * density
            setColor(if (primary) palette.keyPillBg else palette.chipInactiveBg)
        }
        setTextColor(if (primary) palette.keyPillFg else palette.chipInactiveFg)
        setOnClickListener {
            feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
            onClick()
        }
    }
}
