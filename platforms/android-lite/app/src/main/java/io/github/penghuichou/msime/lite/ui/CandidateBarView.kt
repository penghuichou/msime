package io.github.penghuichou.msime.lite.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import io.github.penghuichou.msime.lite.R
import io.github.penghuichou.msime.lite.engine.CandidateItem
import io.github.penghuichou.msime.lite.prefs.ClipboardEntry
import io.github.penghuichou.msime.lite.theme.MonetPalette
import kotlin.math.hypot

/**
 * Pixel Gboard-style 48dp top bar:
 * - Idle mode: Fixed [⊞ / ✕ / ✓] on far left | 5 evenly distributed customizable larger tool icons | Fixed [🎙] on far right
 * - Edit mode: Outlined pill tray wrapping the 5 draggable tool pills (matches Gboard customize toolbar)
 * - Composing mode: Gboard-style floating wrap-content preedit tab + horizontally scrollable candidates + expand chevron
 */
class CandidateBarView(context: Context) : LinearLayout(context) {

    enum class LeftButtonMode {
        MENU,
        CLOSE,
        DONE_EDIT,
    }

    interface Listener {
        fun onCandidateClick(index: Int)
        fun onCandidateLongClick(anchor: View, item: CandidateItem)
        fun onToggleExpandCandidates()
        fun onLeftActionClick()
        fun onToolbarToolClick(tool: ToolbarTool)
        fun onToolbarToolLongPress(tool: ToolbarTool)
        fun onStartDragFromToolbar(slotIndex: Int, tool: ToolbarTool, startRawX: Float, startRawY: Float)
        fun onDragMove(rawX: Float, rawY: Float)
        fun onDragEnd(rawX: Float, rawY: Float, cancelled: Boolean)
        fun onVoiceClick()
        fun onClipboardSuggestionClick(entry: ClipboardEntry)
        fun onClipboardSuggestionDismiss(entry: ClipboardEntry)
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
        setPadding(dp(8), 0, dp(8), 0)
    }

    private val leftActionBtn = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        setImageResource(R.drawable.ic_toolbar_logo)
        setPadding(dp(7), dp(7), dp(7), dp(7))
        setOnClickListener { listener?.onLeftActionClick() }
    }

    private val middleTray = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    private val clipboardPillIcon = ImageView(context).apply {
        setImageResource(R.drawable.ic_toolbar_clipboard)
        scaleType = ImageView.ScaleType.CENTER_INSIDE
    }

    private val clipboardPillThumb = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        clipToOutline = true
        visibility = View.GONE
    }

    private val clipboardPillText = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        includeFontPadding = false
    }

    private val clipboardPill = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(12), 0, dp(14), 0)
        isClickable = true
        isFocusable = true
        setOnClickListener {
            activeClipboardSuggestion?.let { listener?.onClipboardSuggestionClick(it) }
        }
        setOnLongClickListener {
            val cur = activeClipboardSuggestion ?: return@setOnLongClickListener false
            listener?.onClipboardSuggestionDismiss(cur)
            true
        }
    }

    private val clipboardPillContainer = FrameLayout(context).apply {
        setPadding(dp(6), 0, dp(6), 0)
        visibility = View.GONE
    }

    private val statusTextView = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
        gravity = Gravity.CENTER
        setPadding(dp(8), 0, dp(8), 0)
        visibility = View.GONE
    }

    private val voiceBtn = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        setImageResource(R.drawable.ic_toolbar_mic)
        setPadding(dp(8), dp(8), dp(8), dp(8))
        setOnClickListener { listener?.onVoiceClick() }
    }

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

    private val expandBtn = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        setImageResource(R.drawable.ic_toolbar_chevron_down)
        setPadding(dp(9), dp(9), dp(9), dp(9))
        setOnClickListener { listener?.onToggleExpandCandidates() }
    }

    private var pinnedTools: List<ToolbarTool> = ToolbarTool.DEFAULT_PINNED
    private val slotViews = ArrayList<FrameLayout>(ToolbarTool.TOOLBAR_SLOT_COUNT)
    private val slotIcons = ArrayList<ImageView>(ToolbarTool.TOOLBAR_SLOT_COUNT)
    private var leftButtonMode = LeftButtonMode.MENU
    private var editMode = false
    private var highlightedDropSlot = -1
    private var draggingSlotIndex = -1
    private var expanded = false
    private var candidateFontSizeSp = 20f
    private var activeClipboardSuggestion: ClipboardEntry? = null
    private var statusMessageText: String? = null

    fun setCandidateFontSizeSp(sp: Int) {
        candidateFontSizeSp = sp.coerceIn(15, 26).toFloat()
    }

    init {
        orientation = VERTICAL

        clipboardPill.addView(
            clipboardPillIcon,
            LayoutParams(dp(16), dp(16)).apply { marginEnd = dp(6) }
        )
        clipboardPill.addView(
            clipboardPillThumb,
            LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(6) }
        )
        clipboardPill.addView(
            clipboardPillText,
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        )
        clipboardPillContainer.addView(
            clipboardPill,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                dp(34),
                Gravity.CENTER
            )
        )

        toolbarRow.addView(leftActionBtn, LayoutParams(dp(38), dp(38)).apply { marginEnd = dp(6) })
        toolbarRow.addView(middleTray, LayoutParams(0, dp(38), 1f))
        toolbarRow.addView(clipboardPillContainer, LayoutParams(0, dp(40), 1f))
        toolbarRow.addView(statusTextView, LayoutParams(0, dp(38), 1f))
        toolbarRow.addView(voiceBtn, LayoutParams(dp(38), dp(38)).apply { marginStart = dp(6) })
        addView(toolbarRow, LayoutParams(LayoutParams.MATCH_PARENT, dp(48)))

        candidateScroll.addView(
            candidateContainer,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        candidateRow.addView(candidateScroll, LayoutParams(0, dp(48), 1f))
        candidateRow.addView(expandBtn, LayoutParams(dp(44), dp(48)))
        addView(candidateRow, LayoutParams(LayoutParams.MATCH_PARENT, dp(48)))

        rebuildToolbarSlots()
        applyPalette(palette)
    }

    private fun dp(value: Int): Int = (value * density).toInt()

    fun setPinnedTools(tools: List<ToolbarTool>) {
        pinnedTools = tools
        rebuildToolbarSlots()
    }

    fun setToolbarMode(leftMode: LeftButtonMode, isEditMode: Boolean) {
        leftButtonMode = leftMode
        editMode = isEditMode
        highlightedDropSlot = -1
        draggingSlotIndex = -1
        styleLeftButton()
        rebuildToolbarSlots()
        syncToolbarMiddleVisibility()
    }

    fun setHighlightedDropSlot(slotIndex: Int) {
        if (highlightedDropSlot == slotIndex) return
        highlightedDropSlot = slotIndex
        styleMiddleSlots()
    }

    fun setDraggingSlot(slotIndex: Int) {
        if (draggingSlotIndex == slotIndex) return
        draggingSlotIndex = slotIndex
        styleMiddleSlots()
    }

    fun getToolbarSlotRectsInWindow(): List<Rect> {
        val loc = IntArray(2)
        return slotViews.map { v ->
            v.getLocationInWindow(loc)
            Rect(loc[0], loc[1], loc[0] + v.width, loc[1] + v.height)
        }
    }

    private fun rebuildToolbarSlots() {
        middleTray.removeAllViews()
        slotViews.clear()
        slotIcons.clear()

        val trayPadH = if (editMode) dp(4) else 0
        middleTray.setPadding(trayPadH, dp(3), trayPadH, dp(3))

        pinnedTools.forEachIndexed { idx, tool ->
            val slot = FrameLayout(context).apply {
                isClickable = true
                isFocusable = true
            }
            val icon = ImageView(context).apply {
                setImageResource(tool.iconRes)
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                // Generous, crisp icon sizing balanced across 5 slots (matches Gboard)
                val pad = if (editMode) dp(5) else dp(4)
                setPadding(pad, pad, pad, pad)
            }
            val iconSize = if (editMode) dp(30) else dp(32)
            slot.addView(icon, FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER))

            if (editMode) {
                attachEditDragTouch(slot, idx, tool)
            } else {
                slot.setOnClickListener { listener?.onToolbarToolClick(tool) }
                slot.setOnLongClickListener {
                    listener?.onToolbarToolLongPress(tool)
                    true
                }
            }

            slotViews.add(slot)
            slotIcons.add(icon)
            val lp = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply {
                if (editMode) {
                    marginStart = dp(2)
                    marginEnd = dp(2)
                }
            }
            middleTray.addView(slot, lp)
        }

        styleMiddleTray()
        styleMiddleSlots()
    }

    private fun attachEditDragTouch(view: View, slotIndex: Int, tool: ToolbarTool) {
        val slopPx = 6f * density
        var downRawX = 0f
        var downRawY = 0f
        var dragging = false

        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    dragging = false
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    if (!dragging && hypot(event.rawX - downRawX, event.rawY - downRawY) > slopPx) {
                        dragging = true
                        listener?.onStartDragFromToolbar(slotIndex, tool, event.rawX, event.rawY)
                    }
                    if (dragging) {
                        listener?.onDragMove(event.rawX, event.rawY)
                    }
                    true
                }

                MotionEvent.ACTION_UP -> {
                    if (dragging) {
                        listener?.onDragEnd(event.rawX, event.rawY, cancelled = false)
                        dragging = false
                    }
                    true
                }

                MotionEvent.ACTION_CANCEL -> {
                    if (dragging) {
                        listener?.onDragEnd(event.rawX, event.rawY, cancelled = true)
                        dragging = false
                    }
                    true
                }

                else -> false
            }
        }
    }

    private fun styleLeftButton() {
        when (leftButtonMode) {
            LeftButtonMode.MENU -> {
                leftActionBtn.setImageResource(R.drawable.ic_toolbar_logo)
                leftActionBtn.setPadding(dp(7), dp(7), dp(7), dp(7))
                leftActionBtn.background = null
                leftActionBtn.setColorFilter(palette.toolbarIcon)
            }

            LeftButtonMode.CLOSE -> {
                leftActionBtn.setImageResource(R.drawable.ic_toolbar_close)
                leftActionBtn.setPadding(dp(8), dp(8), dp(8), dp(8))
                leftActionBtn.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(palette.keyFnBg)
                }
                leftActionBtn.setColorFilter(palette.keyText)
            }

            LeftButtonMode.DONE_EDIT -> {
                leftActionBtn.setImageResource(R.drawable.ic_toolbar_check)
                leftActionBtn.setPadding(dp(8), dp(8), dp(8), dp(8))
                leftActionBtn.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(palette.chipActiveBg)
                }
                leftActionBtn.setColorFilter(palette.chipActiveFg)
            }
        }
    }

    private fun styleMiddleTray() {
        middleTray.background = if (editMode) {
            GradientDrawable().apply {
                cornerRadius = 20f * density
                setColor(Color.TRANSPARENT)
                setStroke((1.5f * density).toInt().coerceAtLeast(1), ColorUtils.setAlphaComponent(palette.keyText, 140))
            }
        } else {
            null
        }
    }

    private fun styleMiddleSlots() {
        for (i in slotViews.indices) {
            val slot = slotViews[i]
            val icon = slotIcons[i]
            if (editMode) {
                val isDropTarget = i == highlightedDropSlot
                val isDraggingSrc = i == draggingSlotIndex
                slot.background = GradientDrawable().apply {
                    cornerRadius = 16f * density
                    setColor(if (isDropTarget) palette.chipActiveBg else palette.keyNormalBg)
                    if (isDropTarget) {
                        setStroke((1.5f * density).toInt().coerceAtLeast(1), palette.candidateFirstText)
                    }
                }
                slot.alpha = if (isDraggingSrc) 0.35f else 1f
                icon.setColorFilter(if (isDropTarget) palette.chipActiveFg else palette.keyText)
            } else {
                slot.background = null
                slot.alpha = 1f
                icon.setColorFilter(palette.toolbarIcon)
            }
        }
    }

    fun applyPalette(newPalette: MonetPalette) {
        palette = newPalette
        setBackgroundColor(newPalette.keyboardBg)
        preeditBackground.setColor(
            if (newPalette.hasCustomBgImage) 0xDD181A1E.toInt() else newPalette.keyboardBg
        )
        preeditBubbleView.setTextColor(newPalette.candidateText)
        statusTextView.setTextColor(newPalette.toolbarIcon)
        expandBtn.setColorFilter(newPalette.toolbarIcon)

        styleLeftButton()
        styleMiddleTray()
        styleMiddleSlots()
        styleClipboardPill()

        voiceBtn.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(newPalette.keyFnBg)
        }
        voiceBtn.setColorFilter(newPalette.keyText)
    }

    private fun styleClipboardPill() {
        clipboardPill.background = GradientDrawable().apply {
            cornerRadius = 17f * density
            setColor(palette.keyNormalBg)
            setStroke(
                dp(1).coerceAtLeast(1),
                ColorUtils.setAlphaComponent(palette.toolbarIcon, 42)
            )
        }
        clipboardPillThumb.background = GradientDrawable().apply {
            cornerRadius = 6f * density
            setColor(palette.keyFnBg)
        }
        clipboardPillIcon.setColorFilter(palette.keyText)
        clipboardPillText.setTextColor(palette.keyText)
    }

    fun setClipboardSuggestion(entry: ClipboardEntry?, thumbnail: Bitmap?) {
        activeClipboardSuggestion = entry
        if (entry != null) {
            if (entry.isImage) {
                if (thumbnail != null) {
                    clipboardPillThumb.setImageBitmap(thumbnail)
                    clipboardPillThumb.visibility = View.VISIBLE
                } else {
                    clipboardPillThumb.setImageDrawable(null)
                    clipboardPillThumb.visibility = View.GONE
                }
                clipboardPillText.text = "粘贴图片"
            } else {
                clipboardPillThumb.setImageDrawable(null)
                clipboardPillThumb.visibility = View.GONE
                clipboardPillText.text = if (entry.sensitive) {
                    "••••••"
                } else {
                    entry.text.replace(Regex("\\s+"), " ").trim()
                }
            }
        } else {
            clipboardPillThumb.setImageDrawable(null)
            clipboardPillThumb.visibility = View.GONE
        }
        syncToolbarMiddleVisibility()
    }

    private fun syncToolbarMiddleVisibility() {
        val hasStatus = !statusMessageText.isNullOrEmpty()
        val showPill = !hasStatus &&
            activeClipboardSuggestion != null &&
            !editMode &&
            leftButtonMode == LeftButtonMode.MENU

        statusTextView.visibility = if (hasStatus) View.VISIBLE else View.GONE
        clipboardPillContainer.visibility = if (showPill) View.VISIBLE else View.GONE
        middleTray.visibility = if (!hasStatus && !showPill) View.VISIBLE else View.GONE
    }

    fun setStatusMessage(msg: String?) {
        statusMessageText = msg
        statusTextView.text = msg.orEmpty()
        syncToolbarMiddleVisibility()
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

    fun updateCandidates(
        preedit: String,
        candidates: List<CandidateItem>,
        emptyHint: String = "",
    ) {
        val visibleCandidates = GlyphFilter.filterRenderable(candidates)
        val hasPreedit = preedit.isNotEmpty()
        val hasCandidates = visibleCandidates.isNotEmpty()

        if (!hasPreedit && !hasCandidates) {
            dismissPreeditPopup()
            candidateRow.visibility = View.GONE
            toolbarRow.visibility = View.VISIBLE
            candidateContainer.removeAllViews()
            return
        }

        toolbarRow.visibility = View.GONE
        candidateRow.visibility = View.VISIBLE
        expandBtn.visibility = if (hasCandidates) View.VISIBLE else View.GONE
        if (hasPreedit) {
            showPreeditPopup(preedit)
        } else {
            dismissPreeditPopup()
        }

        candidateContainer.removeAllViews()
        candidateScroll.scrollTo(0, 0)

        if (!hasCandidates && emptyHint.isNotEmpty()) {
            val hint = TextView(context).apply {
                text = emptyHint
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), 0, dp(14), 0)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                setTextColor(palette.candidateAnnotationText)
                isSingleLine = true
            }
            candidateContainer.addView(hint, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
            return
        }

        for ((pos, item) in visibleCandidates.withIndex()) {
            if (pos > 0) {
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

                text = formatCandidateLabel(item, palette.candidateAnnotationText, 0.64f)
                setTextColor(if (pos == 0) palette.candidateFirstText else palette.candidateText)
                setOnClickListener { listener?.onCandidateClick(item.index) }
                setOnLongClickListener { v ->
                    listener?.onCandidateLongClick(v, item)
                    true
                }
            }
            candidateContainer.addView(tv, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
        }
    }

    companion object {
        /** 渲染候选词文本：优先使用带错字正音标注的 displayText（括号内容小号淡色），并附加辅助码/联系人注释。 */
        fun formatCandidateLabel(
            item: CandidateItem,
            annotationColor: Int,
            annotationScale: Float,
        ): CharSequence {
            val base = item.displayText.ifEmpty { item.word }
            val ssb = SpannableStringBuilder(base)
            if (item.displayText.isNotEmpty()) {
                var idx = 0
                while (idx < base.length) {
                    val open = base.indexOf('(', idx)
                    if (open < 0) break
                    val close = base.indexOf(')', open + 1)
                    if (close < 0) break
                    val end = close + 1
                    ssb.setSpan(RelativeSizeSpan(annotationScale), open, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    ssb.setSpan(ForegroundColorSpan(annotationColor), open, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    idx = end
                }
            }
            if (item.annotation.isNotEmpty()) {
                val start = ssb.length
                ssb.append(" ").append(item.annotation)
                ssb.setSpan(RelativeSizeSpan(annotationScale), start, ssb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                ssb.setSpan(ForegroundColorSpan(annotationColor), start, ssb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            return ssb
        }
    }
}
