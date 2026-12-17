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
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.core.graphics.ColorUtils
import io.github.penghuichou.msime.lite.R
import io.github.penghuichou.msime.lite.engine.CandidateItem
import io.github.penghuichou.msime.lite.theme.MonetPalette

/**
 * Clean Pixel Gboard-style 46dp icon toolbar (no cluttered status labels):
 * - Idle mode: [⊞ Quick Menu] [📋 Clipboard] [☺ Emoji] [中/En Lang] [⚙ Settings] ... [🎙 Voice]
 * - Composing mode: compact preedit line + horizontally scrollable candidates + expand chevron.
 */
class CandidateBarView(context: Context) : LinearLayout(context) {

    interface Listener {
        fun onCandidateClick(index: Int)
        fun onCandidateLongClick(index: Int)
        fun onToggleExpandCandidates()
        fun onQuickMenuClick()
        fun onClipboardClick()
        fun onEmojiToolbarClick()
        fun onLangToggleClick()
        fun onSettingsClick()
        fun onVoiceClick()
    }

    var listener: Listener? = null

    private val density = context.resources.displayMetrics.density
    private var palette = MonetPalette.resolve(context)

    private val preeditBackground = GradientDrawable().apply {
        val r = 8f * density
        cornerRadii = floatArrayOf(0f, 0f, r, r, 0f, 0f, 0f, 0f)
    }

    private val preeditBubbleView = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
        setPadding(dp(12), dp(3), dp(12), dp(3))
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.START
        includeFontPadding = false
        background = preeditBackground
    }

    private val preeditPopup = PopupWindow(
        preeditBubbleView,
        ViewGroup.LayoutParams.WRAP_CONTENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
        false
    ).apply {
        isTouchable = false
        isClippingEnabled = false
        elevation = 0f
    }

    private val toolbarRow = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(8), 0, dp(10), 0)
    }

    private val statusTextView = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(6), 0, dp(6), 0)
        visibility = View.GONE
    }

    private val quickMenuBtn = createToolbarIcon(R.drawable.ic_toolbar_grid) { listener?.onQuickMenuClick() }
    private val clipboardBtn = createToolbarIcon(R.drawable.ic_toolbar_clipboard) { listener?.onClipboardClick() }
    private val emojiBtn = createToolbarIcon(R.drawable.ic_key_emoji) { listener?.onEmojiToolbarClick() }
    private val langBtn = createToolbarIcon(R.drawable.ic_toolbar_lang) { listener?.onLangToggleClick() }
    private val settingsBtn = createToolbarIcon(R.drawable.ic_toolbar_settings) { listener?.onSettingsClick() }
    private val voiceBtn = createToolbarIcon(R.drawable.ic_toolbar_mic) { listener?.onVoiceClick() }

    private val candidateRow = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        visibility = View.GONE
    }

    private val candidateScroll = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
    }

    private val candidateContainer = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(6), 0, dp(6), 0)
    }

    private val expandBtn = createToolbarIcon(R.drawable.ic_toolbar_chevron_down) {
        listener?.onToggleExpandCandidates()
    }

    private var expanded = false
    private var candidateFontSizeSp = 20f

    fun setCandidateFontSizeSp(sp: Int) {
        candidateFontSizeSp = sp.coerceIn(15, 26).toFloat()
    }

    init {
        orientation = VERTICAL

        // Gboard-style evenly distributed tool icons + far-right circular mic (fixed 48dp height = zero vertical jump)
        val iconLP = { LayoutParams(dp(42), dp(38)).apply { marginEnd = dp(4) } }
        toolbarRow.addView(quickMenuBtn, iconLP())
        toolbarRow.addView(clipboardBtn, iconLP())
        toolbarRow.addView(emojiBtn, iconLP())
        toolbarRow.addView(langBtn, iconLP())
        toolbarRow.addView(settingsBtn, iconLP())
        toolbarRow.addView(statusTextView, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
        toolbarRow.addView(View(context), LayoutParams(0, 1, 1f))
        toolbarRow.addView(voiceBtn, LayoutParams(dp(36), dp(36)))
        addView(toolbarRow, LayoutParams(LayoutParams.MATCH_PARENT, dp(48)))

        // Candidate row
        candidateScroll.addView(
            candidateContainer,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        candidateRow.addView(candidateScroll, LayoutParams(0, dp(48), 1f))
        candidateRow.addView(expandBtn, LayoutParams(dp(42), dp(48)))
        addView(candidateRow, LayoutParams(LayoutParams.MATCH_PARENT, dp(48)))

        applyPalette(palette)
    }

    private fun dp(value: Int): Int = (value * density).toInt()

    private fun createToolbarIcon(@DrawableRes iconRes: Int, onClick: () -> Unit): ImageView = ImageView(context).apply {
        setImageResource(iconRes)
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        setPadding(dp(9), dp(8), dp(9), dp(8))
        setOnClickListener { onClick() }
    }

    fun applyPalette(newPalette: MonetPalette) {
        palette = newPalette
        setBackgroundColor(newPalette.keyboardBg)
        preeditBackground.setColor(newPalette.keyboardBg)
        preeditBubbleView.setTextColor(newPalette.candidateText)
        statusTextView.setTextColor(newPalette.toolbarIcon)

        quickMenuBtn.setColorFilter(newPalette.toolbarIcon)
        clipboardBtn.setColorFilter(newPalette.toolbarIcon)
        emojiBtn.setColorFilter(newPalette.toolbarIcon)
        langBtn.setColorFilter(newPalette.toolbarIcon)
        settingsBtn.setColorFilter(newPalette.toolbarIcon)
        expandBtn.setColorFilter(newPalette.toolbarIcon)

        voiceBtn.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(newPalette.keyFnBg)
        }
        voiceBtn.setColorFilter(newPalette.keyText)
    }

    fun setStatusMessage(msg: String?) {
        if (msg.isNullOrEmpty()) {
            statusTextView.visibility = View.GONE
            statusTextView.text = ""
        } else {
            statusTextView.visibility = View.VISIBLE
            statusTextView.text = msg
        }
    }

    fun setExpanded(isExpanded: Boolean) {
        expanded = isExpanded
        expandBtn.setImageResource(
            if (isExpanded) R.drawable.ic_toolbar_chevron_up else R.drawable.ic_toolbar_chevron_down
        )
    }

    fun dismissPreeditPopup() {
        if (preeditPopup.isShowing) {
            runCatching { preeditPopup.dismiss() }
        }
    }

    private fun showPreeditPopup(text: String) {
        if (text.isEmpty() || windowToken == null || !isAttachedToWindow) {
            dismissPreeditPopup()
            return
        }
        preeditBubbleView.text = text
        val maxW = (resources.displayMetrics.widthPixels * 0.85f).toInt().coerceAtLeast(dp(120))
        preeditBubbleView.maxWidth = maxW
        preeditBubbleView.measure(
            MeasureSpec.makeMeasureSpec(maxW, MeasureSpec.AT_MOST),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        )
        val w = preeditBubbleView.measuredWidth
        val h = preeditBubbleView.measuredHeight
        if (w <= 0 || h <= 0) return

        val loc = IntArray(2)
        getLocationInWindow(loc)
        val x = loc[0]
        val y = loc[1] - h

        if (preeditPopup.isShowing) {
            runCatching { preeditPopup.update(x, y, w, h) }
        } else {
            preeditPopup.width = w
            preeditPopup.height = h
            runCatching { preeditPopup.showAtLocation(this, Gravity.NO_GRAVITY, x, y) }
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        dismissPreeditPopup()
    }

    fun updateCandidates(preedit: String, candidates: List<CandidateItem>) {
        val hasPreedit = preedit.isNotEmpty()
        val hasCandidates = candidates.isNotEmpty()

        if (!hasPreedit && !hasCandidates) {
            dismissPreeditPopup()
            candidateRow.visibility = View.GONE
            toolbarRow.visibility = View.VISIBLE
            candidateContainer.removeAllViews()
            return
        }

        toolbarRow.visibility = View.GONE
        candidateRow.visibility = View.VISIBLE
        if (hasPreedit) {
            showPreeditPopup(preedit)
        } else {
            dismissPreeditPopup()
        }

        candidateContainer.removeAllViews()
        candidateScroll.scrollTo(0, 0)

        for ((pos, item) in candidates.withIndex()) {
            if (pos > 0) {
                // Gboard-style crisp vertical divider between candidates
                val divider = View(context).apply {
                    setBackgroundColor(ColorUtils.setAlphaComponent(palette.toolbarIcon, 78))
                }
                candidateContainer.addView(
                    divider,
                    LayoutParams(dp(1).coerceAtLeast(1), dp(20)).apply {
                        gravity = Gravity.CENTER_VERTICAL
                    }
                )
            }
            val tv = TextView(context).apply {
                gravity = Gravity.CENTER
                minWidth = dp(48)
                setPadding(dp(15), dp(4), dp(15), dp(4))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, candidateFontSizeSp)
                typeface = if (pos == 0) Typeface.create("sans-serif-medium", Typeface.NORMAL) else Typeface.DEFAULT

                val ssb = SpannableStringBuilder(item.word)
                if (item.annotation.isNotEmpty()) {
                    val start = ssb.length
                    ssb.append(" ").append(item.annotation)
                    ssb.setSpan(RelativeSizeSpan(0.62f), start, ssb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    ssb.setSpan(
                        ForegroundColorSpan(palette.candidateAnnotationText),
                        start,
                        ssb.length,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                }
                text = ssb
                setTextColor(if (pos == 0) palette.candidateFirstText else palette.candidateText)
                setOnClickListener { listener?.onCandidateClick(item.index) }
                setOnLongClickListener {
                    listener?.onCandidateLongClick(item.index)
                    true
                }
            }
            candidateContainer.addView(tv, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
        }
    }
}
