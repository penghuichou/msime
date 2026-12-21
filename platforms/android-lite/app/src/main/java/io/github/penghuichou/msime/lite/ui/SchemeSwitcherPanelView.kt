package io.github.penghuichou.msime.lite.ui

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import io.github.penghuichou.msime.lite.R
import io.github.penghuichou.msime.lite.feedback.FeedbackManager
import io.github.penghuichou.msime.lite.prefs.LitePrefs
import io.github.penghuichou.msime.lite.theme.MonetPalette

/**
 * Dedicated Spacebar Long-Press Switcher:
 * - Quickly switch between MSIME Lite's built-in schemes (小鹤双拼 / 自然码双拼 / 全拼 / English)
 * - Switch to any other installed Android input method via system InputMethodPicker
 */
class SchemeSwitcherPanelView(
    context: Context,
    private val prefs: LitePrefs,
    private val feedback: FeedbackManager,
) : LinearLayout(context) {

    interface Listener {
        fun onSelectScheme(scheme: String, shuangpinProfile: String, englishMode: Boolean)
        fun onOpenSystemImePicker()
        fun onCloseSwitcher()
    }

    var listener: Listener? = null

    private val density = context.resources.displayMetrics.density
    private var palette = MonetPalette.resolve(context)
    private var englishMode = false

    private val titleView = TextView(context).apply {
        text = "切换输入方案"
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private val closeBtn = ImageView(context).apply {
        setImageResource(R.drawable.ic_toolbar_close)
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        setPadding(dp(8), dp(8), dp(8), dp(8))
        setOnClickListener {
            feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
            listener?.onCloseSwitcher()
        }
    }

    private val schemeRowsContainer = LinearLayout(context).apply {
        orientation = VERTICAL
    }

    private val systemImeBtn = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER
        setPadding(dp(16), dp(8), dp(16), dp(8))
        isClickable = true
        isFocusable = true
        setOnClickListener {
            feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
            listener?.onOpenSystemImePicker()
        }
    }

    private val systemImeIcon = ImageView(context).apply {
        setImageResource(R.drawable.ic_toolbar_lang)
    }

    private val systemImeLabel = TextView(context).apply {
        text = "切换其他系统输入法"
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    init {
        orientation = VERTICAL
        setPadding(dp(14), dp(6), dp(14), dp(8))

        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), 0, 0, dp(6))
        }
        header.addView(titleView, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        header.addView(closeBtn, LayoutParams(dp(34), dp(34)))
        addView(header, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        addView(schemeRowsContainer, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        systemImeBtn.addView(systemImeIcon, LayoutParams(dp(19), dp(19)).apply { marginEnd = dp(8) })
        systemImeBtn.addView(systemImeLabel, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        addView(
            systemImeBtn,
            LayoutParams(LayoutParams.MATCH_PARENT, dp(42)).apply { topMargin = dp(6) }
        )

        applyPalette(palette)
    }

    private fun dp(v: Int): Int = (v * density).toInt()

    fun applyPalette(newPalette: MonetPalette) {
        palette = newPalette
        setBackgroundColor(newPalette.keyboardBg)
        titleView.setTextColor(newPalette.keyText)
        closeBtn.setColorFilter(newPalette.keyText)
        closeBtn.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(newPalette.keyFnBg)
        }
        systemImeBtn.background = GradientDrawable().apply {
            cornerRadius = 21f * density
            setColor(newPalette.keyFnBg)
        }
        systemImeIcon.setColorFilter(newPalette.keyText)
        systemImeLabel.setTextColor(newPalette.keyText)
        renderSchemes()
    }

    fun refresh(isEnglishMode: Boolean) {
        englishMode = isEnglishMode
        renderSchemes()
    }

    private fun renderSchemes() {
        schemeRowsContainer.removeAllViews()
        val isXiaohe = !englishMode && prefs.scheme == LitePrefs.SCHEME_SHUANGPIN && prefs.shuangpinProfile == LitePrefs.PROFILE_XIAOHE
        val isZrm = !englishMode && prefs.scheme == LitePrefs.SCHEME_SHUANGPIN && prefs.shuangpinProfile == LitePrefs.PROFILE_ZIRANMA
        val isQuanpin = !englishMode && prefs.scheme == LitePrefs.SCHEME_QUANPIN

        val items = listOf(
            Triple("小鹤双拼", isXiaohe) { listener?.onSelectScheme(LitePrefs.SCHEME_SHUANGPIN, LitePrefs.PROFILE_XIAOHE, false) },
            Triple("自然码双拼", isZrm) { listener?.onSelectScheme(LitePrefs.SCHEME_SHUANGPIN, LitePrefs.PROFILE_ZIRANMA, false) },
            Triple("全拼", isQuanpin) { listener?.onSelectScheme(LitePrefs.SCHEME_QUANPIN, prefs.shuangpinProfile, false) },
            Triple("English", englishMode) { listener?.onSelectScheme(prefs.scheme, prefs.shuangpinProfile, true) },
        )

        // 使用两行等权 LinearLayout 自适应剩余高度，任意键盘高度比例（80%-130%）下均不裁切底边
        for (rowItems in items.chunked(2)) {
            val row = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            for ((colIdx, item) in rowItems.withIndex()) {
                val (label, active, onClick) = item
                val pill = TextView(context).apply {
                    text = if (active) "✓  $label" else label
                    gravity = Gravity.CENTER
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    setTextColor(if (active) palette.chipActiveFg else palette.keyText)
                    background = GradientDrawable().apply {
                        cornerRadius = 20f * density
                        setColor(if (active) palette.chipActiveBg else palette.keyNormalBg)
                    }
                    setOnClickListener {
                        feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
                        onClick()
                    }
                }
                val lp = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply {
                    marginStart = if (colIdx == 0) 0 else dp(4)
                    marginEnd = if (colIdx == 0) dp(4) else 0
                    topMargin = dp(4)
                    bottomMargin = dp(4)
                }
                row.addView(pill, lp)
            }
            schemeRowsContainer.addView(row, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        }
    }
}
