package io.github.penghuichou.msime.lite.ui

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.core.graphics.ColorUtils
import io.github.penghuichou.msime.lite.R
import io.github.penghuichou.msime.lite.engine.CandidateItem
import io.github.penghuichou.msime.lite.feedback.FeedbackManager
import io.github.penghuichou.msime.lite.prefs.LitePrefs
import io.github.penghuichou.msime.lite.theme.MonetPalette

/**
 * Pixel Gboard-faithful 3-column Expanded Candidate Panel:
 * - Left column: preedit summary + "单字" toggle (with active underline bar)
 * - Center area: clean scrollable rows with vertical hairline dividers & zero tofu glyphs
 * - Right column: Page Up (▲), Page Down (▼), Backspace (⌫), Enter (↵)
 */
class ExpandedCandidatesPanelView(
    context: Context,
    private val prefs: LitePrefs,
    private val feedback: FeedbackManager,
) : LinearLayout(context) {

    interface Listener {
        fun onSelectCandidate(index: Int)
        fun onCandidateLongClick(anchor: View, item: CandidateItem)
        fun onBackspace()
        fun onEnter()
    }

    var listener: Listener? = null

    private val density = context.resources.displayMetrics.density
    private var palette = MonetPalette.resolve(context)

    private var allCandidates: List<CandidateItem> = emptyList()
    private var currentPreedit: String = ""
    private var singleCharOnly: Boolean = false

    private val leftColumn = LinearLayout(context).apply {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(4), dp(8), dp(4), dp(8))
    }

    private val preeditColumnLabel = TextView(context).apply {
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        setPadding(dp(4), dp(6), dp(4), dp(6))
    }

    private val allModeBtn = TextView(context).apply {
        text = "全部"
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
        setPadding(dp(4), dp(8), dp(4), dp(8))
        setOnClickListener {
            if (singleCharOnly) {
                feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
                singleCharOnly = false
                renderGrid()
                styleLeftTabs()
            }
        }
    }

    private val singleCharBox = LinearLayout(context).apply {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(4), dp(8), dp(4), dp(6))
        isClickable = true
        isFocusable = true
        setOnClickListener {
            feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
            singleCharOnly = !singleCharOnly
            renderGrid()
            styleLeftTabs()
        }
    }

    private val singleCharText = TextView(context).apply {
        text = "单字"
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
    }

    private val singleCharUnderline = View(context)

    private val leftDivider = View(context)

    private val rowsContainer = LinearLayout(context).apply {
        orientation = VERTICAL
        setPadding(dp(4), dp(2), dp(4), dp(8))
    }

    private val centerScroll = ScrollView(context).apply {
        overScrollMode = OVER_SCROLL_NEVER
        isVerticalScrollBarEnabled = false
        addView(
            rowsContainer,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
    }

    private val rightColumn = LinearLayout(context).apply {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(4), dp(6), dp(6), dp(6))
    }

    private val pageUpBtn = createRightBtn(R.drawable.ic_toolbar_chevron_up, isPill = false) {
        feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
        val step = (centerScroll.height * 0.85f).toInt().coerceAtLeast(dp(120))
        centerScroll.smoothScrollBy(0, -step)
    }

    private val pageDownBtn = createRightBtn(R.drawable.ic_toolbar_chevron_down, isPill = false) {
        feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
        val step = (centerScroll.height * 0.85f).toInt().coerceAtLeast(dp(120))
        centerScroll.smoothScrollBy(0, step)
    }

    private val backspaceBtn = createRightBtn(R.drawable.ic_key_backspace, isPill = false) {
        feedback.performFeedback(FeedbackManager.KeyZone.BACKSPACE)
        listener?.onBackspace()
    }

    private val enterBtn = createRightBtn(R.drawable.ic_key_enter, isPill = true) {
        feedback.performFeedback(FeedbackManager.KeyZone.ENTER)
        listener?.onEnter()
    }

    init {
        orientation = HORIZONTAL

        singleCharBox.addView(singleCharText, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        singleCharBox.addView(
            singleCharUnderline,
            LayoutParams(dp(18), dp(2.5f)).apply { topMargin = dp(3) }
        )

        leftColumn.addView(preeditColumnLabel, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        leftColumn.addView(allModeBtn, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        leftColumn.addView(View(context), LayoutParams(1, 0, 1f))
        leftColumn.addView(singleCharBox, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        addView(leftColumn, LayoutParams(dp(56), LayoutParams.MATCH_PARENT))
        addView(leftDivider, LayoutParams(dp(1).coerceAtLeast(1), LayoutParams.MATCH_PARENT).apply {
            topMargin = dp(6)
            bottomMargin = dp(6)
        })
        addView(centerScroll, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))

        val btnLp = {
            LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply {
                topMargin = dp(4)
                bottomMargin = dp(4)
            }
        }
        rightColumn.addView(pageUpBtn, btnLp())
        rightColumn.addView(pageDownBtn, btnLp())
        rightColumn.addView(backspaceBtn, btnLp())
        rightColumn.addView(enterBtn, btnLp())
        addView(rightColumn, LayoutParams(dp(58), LayoutParams.MATCH_PARENT))

        applyPalette(palette)
    }

    private fun dp(v: Int): Int = (v * density).toInt()
    private fun dp(v: Float): Int = (v * density).toInt()

    private fun createRightBtn(@DrawableRes iconRes: Int, isPill: Boolean, onClick: () -> Unit): ImageView =
        ImageView(context).apply {
            setImageResource(iconRes)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(10), dp(8), dp(10), dp(8))
            tag = isPill
            setOnClickListener { onClick() }
        }

    fun applyPalette(newPalette: MonetPalette) {
        palette = newPalette
        setBackgroundColor(newPalette.keyboardBg)
        preeditColumnLabel.setTextColor(newPalette.toolbarIcon)
        leftDivider.setBackgroundColor(ColorUtils.setAlphaComponent(newPalette.toolbarIcon, 60))

        styleRightBtn(pageUpBtn, isEnter = false)
        styleRightBtn(pageDownBtn, isEnter = false)
        styleRightBtn(backspaceBtn, isEnter = false)
        styleRightBtn(enterBtn, isEnter = true)

        styleLeftTabs()
        renderGrid()
    }

    private fun styleRightBtn(btn: ImageView, isEnter: Boolean) {
        btn.background = GradientDrawable().apply {
            cornerRadius = if (isEnter) 24f * density else 8f * density
            setColor(if (isEnter) palette.keyEnterBg else palette.keyFnBg)
        }
        btn.setColorFilter(if (isEnter) palette.keyEnterFg else palette.keyText)
    }

    private fun styleLeftTabs() {
        allModeBtn.setTextColor(if (!singleCharOnly) palette.candidateFirstText else palette.toolbarIcon)
        allModeBtn.typeface = if (!singleCharOnly) Typeface.create("sans-serif-medium", Typeface.NORMAL) else Typeface.DEFAULT

        singleCharText.setTextColor(if (singleCharOnly) palette.candidateFirstText else palette.toolbarIcon)
        singleCharText.typeface = if (singleCharOnly) Typeface.create("sans-serif-medium", Typeface.NORMAL) else Typeface.DEFAULT
        singleCharUnderline.background = GradientDrawable().apply {
            cornerRadius = 2f * density
            setColor(if (singleCharOnly) palette.candidateFirstText else ColorUtils.setAlphaComponent(palette.toolbarIcon, 70))
        }
    }

    fun updateData(preedit: String, candidates: List<CandidateItem>, resetFilter: Boolean = false) {
        currentPreedit = preedit
        allCandidates = GlyphFilter.filterRenderable(candidates)
        if (resetFilter) {
            singleCharOnly = false
        }
        preeditColumnLabel.text = preedit.ifEmpty { "联想" }
        styleLeftTabs()
        renderGrid()
    }

    private fun renderGrid() {
        rowsContainer.removeAllViews()
        centerScroll.scrollTo(0, 0)

        val filtered = if (singleCharOnly) {
            allCandidates.filter { isSingleHanOrChar(it.word) }
        } else {
            allCandidates
        }

        if (filtered.isEmpty()) {
            rowsContainer.addView(TextView(context).apply {
                text = if (singleCharOnly) "当前无单字候选" else "暂无候选词"
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTextColor(palette.toolbarIcon)
                setPadding(dp(12), dp(48), dp(12), dp(12))
            })
            return
        }

        val fontSizeSp = (prefs.candidateFontSizeSp - 1).coerceIn(15, 23).toFloat()
        val dividerColor = ColorUtils.setAlphaComponent(palette.toolbarIcon, 68)

        // Adaptive Gboard-style columns: pack candidates cleanly into rows based on visual width
        var i = 0
        while (i < filtered.size) {
            val rowItems = ArrayList<CandidateItem>(6)
            var usedWeight = 0f
            val maxWeight = if (singleCharOnly) 5.0f else 5.2f

            while (i < filtered.size && rowItems.size < 5) {
                val item = filtered[i]
                val w = estimateSlotWeight(item)
                if (rowItems.isNotEmpty() && usedWeight + w > maxWeight) break
                rowItems.add(item)
                usedWeight += w
                i++
            }

            val rowView = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            rowItems.forEachIndexed { colIdx, item ->
                if (colIdx > 0) {
                    rowView.addView(
                        View(context).apply { setBackgroundColor(dividerColor) },
                        LayoutParams(dp(1).coerceAtLeast(1), dp(20)).apply {
                            gravity = Gravity.CENTER_VERTICAL
                        }
                    )
                }
                val cell = TextView(context).apply {
                    gravity = Gravity.CENTER
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, fontSizeSp)
                    setTextColor(palette.candidateText)
                    setPadding(dp(4), dp(10), dp(4), dp(10))
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END

                    val ssb = SpannableStringBuilder(item.word)
                    if (item.annotation.isNotEmpty()) {
                        val start = ssb.length
                        ssb.append(" ").append(item.annotation)
                        ssb.setSpan(RelativeSizeSpan(0.58f), start, ssb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        ssb.setSpan(
                            ForegroundColorSpan(palette.candidateAnnotationText),
                            start,
                            ssb.length,
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                        )
                    }
                    text = ssb
                    setOnClickListener {
                        feedback.performFeedback(FeedbackManager.KeyZone.LETTER)
                        listener?.onSelectCandidate(item.index)
                    }
                    setOnLongClickListener { v ->
                        feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
                        listener?.onCandidateLongClick(v, item)
                        true
                    }
                }
                val cellWeight = estimateSlotWeight(item)
                rowView.addView(cell, LayoutParams(0, dp(48), cellWeight))
            }

            rowsContainer.addView(rowView, LayoutParams(LayoutParams.MATCH_PARENT, dp(48)))
        }
    }

    private fun estimateSlotWeight(item: CandidateItem): Float {
        val cpCount = item.word.codePointCount(0, item.word.length)
        val hasAnn = item.annotation.isNotEmpty()
        return when {
            cpCount <= 1 && !hasAnn -> 1.0f
            cpCount <= 1 -> 1.3f
            cpCount == 2 && !hasAnn -> 1.55f
            cpCount == 2 -> 1.95f
            cpCount <= 4 -> 2.4f
            else -> 3.4f
        }
    }

    private fun isSingleHanOrChar(word: String): Boolean {
        if (word.isEmpty()) return false
        val cpCount = word.codePointCount(0, word.length)
        if (cpCount != 1) return false
        val cp = word.codePointAt(0)
        // Standard CJK Unified Ideographs & Extension A/B (excluding ASCII / Emoji)
        return (cp in 0x3400..0x9FFF) || (cp in 0xF900..0xFAFF) || (cp in 0x20000..0x2FA1F)
    }
}
