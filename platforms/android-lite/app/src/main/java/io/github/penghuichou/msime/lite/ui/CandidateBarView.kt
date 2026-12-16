package io.github.penghuichou.msime.lite.ui

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import io.github.penghuichou.msime.lite.engine.CandidateItem
import io.github.penghuichou.msime.lite.theme.MonetPalette

/**
 * Gboard-style top bar:
 * - Idle mode: quick scheme toggle (双/全), direct helpcode toggle (辅), Google Voice mic, Settings, Hide.
 * - Composing mode: compact preedit strip + horizontally scrollable candidates with optional helpcode annotations + expand arrow.
 */
class CandidateBarView(context: Context) : LinearLayout(context) {

    interface Listener {
        fun onCandidateClick(index: Int)
        fun onCandidateLongClick(index: Int)
        fun onToggleExpandCandidates()
        fun onToggleScheme()
        fun onToggleDirectHelpcode()
        fun onVoiceClick()
        fun onSettingsClick()
        fun onHideKeyboardClick()
    }

    var listener: Listener? = null

    private val density = context.resources.displayMetrics.density
    private var palette = MonetPalette.resolve(context)

    private val preeditView = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        setPadding(dp(12), dp(2), dp(12), 0)
        maxLines = 1
        visibility = View.GONE
    }

    private val toolbarRow = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(8), 0, dp(8), 0)
    }

    private val statusTextView = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        gravity = Gravity.CENTER_VERTICAL
        visibility = View.GONE
    }

    private val schemeChip = createChip("小鹤") { listener?.onToggleScheme() }
    private val helpcodeChip = createChip("直辅") { listener?.onToggleDirectHelpcode() }
    private val voiceBtn = createToolbarButton("🎙") { listener?.onVoiceClick() }
    private val settingsBtn = createToolbarButton("⚙") { listener?.onSettingsClick() }
    private val hideBtn = createToolbarButton("⌄") { listener?.onHideKeyboardClick() }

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

    private val expandBtn = createToolbarButton("⌄") { listener?.onToggleExpandCandidates() }

    private var expanded = false
    private var currentScheme = "shuangpin"
    private var directHelpcodeOn = true

    init {
        orientation = VERTICAL
        addView(preeditView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // Build toolbar row
        toolbarRow.addView(schemeChip, LayoutParams(LayoutParams.WRAP_CONTENT, dp(30)).apply {
            marginEnd = dp(6)
        })
        toolbarRow.addView(helpcodeChip, LayoutParams(LayoutParams.WRAP_CONTENT, dp(30)).apply {
            marginEnd = dp(8)
        })
        toolbarRow.addView(statusTextView, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        toolbarRow.addView(voiceBtn, LayoutParams(dp(40), dp(36)))
        toolbarRow.addView(settingsBtn, LayoutParams(dp(40), dp(36)))
        toolbarRow.addView(hideBtn, LayoutParams(dp(38), dp(36)))
        addView(toolbarRow, LayoutParams(LayoutParams.MATCH_PARENT, dp(42)))

        // Build candidate row
        candidateScroll.addView(
            candidateContainer,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        candidateRow.addView(candidateScroll, LayoutParams(0, dp(42), 1f))
        candidateRow.addView(expandBtn, LayoutParams(dp(40), dp(42)))
        addView(candidateRow, LayoutParams(LayoutParams.MATCH_PARENT, dp(42)))

        applyPalette(palette)
    }

    private fun dp(value: Int): Int = (value * density).toInt()

    private fun createChip(text: String, onClick: () -> Unit): TextView = TextView(context).apply {
        this.text = text
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setPadding(dp(11), 0, dp(11), 0)
        setOnClickListener { onClick() }
    }

    private fun createToolbarButton(symbol: String, onClick: () -> Unit): TextView = TextView(context).apply {
        text = symbol
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
        setOnClickListener { onClick() }
    }

    fun applyPalette(newPalette: MonetPalette) {
        palette = newPalette
        setBackgroundColor(newPalette.keyboardBg)
        preeditView.setTextColor(newPalette.candidateFirstText)
        statusTextView.setTextColor(newPalette.toolbarIcon)
        voiceBtn.setTextColor(newPalette.toolbarIcon)
        settingsBtn.setTextColor(newPalette.toolbarIcon)
        hideBtn.setTextColor(newPalette.toolbarIcon)
        expandBtn.setTextColor(newPalette.toolbarIcon)
        updateChipVisuals()
    }

    fun setStatusMessage(msg: String?) {
        if (msg.isNullOrEmpty()) {
            statusTextView.visibility = View.INVISIBLE
            statusTextView.text = ""
        } else {
            statusTextView.visibility = View.VISIBLE
            statusTextView.text = msg
        }
    }

    fun updateToolbarState(scheme: String, helpcodeEnabled: Boolean, directHelpcode: Boolean) {
        currentScheme = scheme
        directHelpcodeOn = helpcodeEnabled && directHelpcode
        schemeChip.text = if (scheme == "quanpin") "全拼" else "小鹤"
        helpcodeChip.text = if (directHelpcodeOn) "直辅 开" else "直辅 关"
        updateChipVisuals()
    }

    private fun updateChipVisuals() {
        schemeChip.background = GradientDrawable().apply {
            cornerRadius = 15f * density
            setColor(palette.chipActiveBg)
        }
        schemeChip.setTextColor(palette.chipActiveFg)

        helpcodeChip.background = GradientDrawable().apply {
            cornerRadius = 15f * density
            setColor(if (directHelpcodeOn) palette.chipActiveBg else palette.chipInactiveBg)
        }
        helpcodeChip.setTextColor(if (directHelpcodeOn) palette.chipActiveFg else palette.chipInactiveFg)
    }

    fun setExpanded(isExpanded: Boolean) {
        expanded = isExpanded
        expandBtn.text = if (isExpanded) "⌃" else "⌄"
    }

    fun updateCandidates(preedit: String, candidates: List<CandidateItem>) {
        val hasPreedit = preedit.isNotEmpty()
        val hasCandidates = candidates.isNotEmpty()

        if (!hasPreedit && !hasCandidates) {
            preeditView.visibility = View.GONE
            candidateRow.visibility = View.GONE
            toolbarRow.visibility = View.VISIBLE
            candidateContainer.removeAllViews()
            return
        }

        toolbarRow.visibility = View.GONE
        candidateRow.visibility = View.VISIBLE
        if (hasPreedit) {
            preeditView.visibility = View.VISIBLE
            preeditView.text = preedit
        } else {
            preeditView.visibility = View.GONE
        }

        candidateContainer.removeAllViews()
        candidateScroll.scrollTo(0, 0)

        for ((pos, item) in candidates.withIndex()) {
            val tv = TextView(context).apply {
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(4), dp(12), dp(4))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
                typeface = if (pos == 0) Typeface.create("sans-serif-medium", Typeface.NORMAL) else Typeface.DEFAULT

                val ssb = SpannableStringBuilder(item.word)
                if (item.annotation.isNotEmpty()) {
                    val start = ssb.length
                    ssb.append(" ").append(item.annotation)
                    ssb.setSpan(RelativeSizeSpan(0.66f), start, ssb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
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
