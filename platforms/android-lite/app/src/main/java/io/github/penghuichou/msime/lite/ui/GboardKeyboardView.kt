package io.github.penghuichou.msime.lite.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.DrawableCompat
import io.github.penghuichou.msime.lite.feedback.FeedbackManager
import io.github.penghuichou.msime.lite.prefs.LitePrefs
import io.github.penghuichou.msime.lite.theme.MonetPalette
import kotlin.math.abs

/**
 * High-performance Canvas-rendered Gboard 26-key surface:
 * - Fixed 252dp*heightPercent footprint shared with Emoji/Clipboard/QuickMenu panels
 * - Uniform Material Rounded vector drawables on Shift, Backspace, Emoji, Enter
 * - Instant ACTION_DOWN haptics & SoundPool audio
 * - Swipe-down on keys to emit corner digits/symbols
 * - Spacebar horizontal swipe cursor movement + Spacebar long-press scheme switcher
 * - Backspace long-press repeat & swipe-left delete
 */
class GboardKeyboardView(
    context: Context,
    private val prefs: LitePrefs,
    private val feedback: FeedbackManager,
) : View(context) {

    interface Listener {
        fun onKeyTap(key: KeySpec, touchX: Float, touchY: Float)
        fun onKeyLongPress(key: KeySpec)
        fun onSpaceCursorMove(deltaSteps: Int)
        fun onSpaceLongPress()
        fun onBackspaceSwipeLeft()
        fun onKeyGeometryChanged(geometryJson: String)
    }

    private data class LaidOutKey(
        val spec: KeySpec,
        val drawRect: RectF,
        val hitRect: RectF,
    )

    var listener: Listener? = null

    /** 密码输入框下关闭按键放大气泡预览以保护隐私 */
    var suppressPopupPreview: Boolean = false

    private val density = context.resources.displayMetrics.density
    private val popupPreview = KeyPopupPreview(context)
    private val handler = Handler(Looper.getMainLooper())
    private val iconCache = HashMap<Int, Drawable>()

    private var palette: MonetPalette = MonetPalette.resolve(context)
    private var rows: List<List<KeySpec>> = emptyList()
    private var laidOutKeys: List<LaidOutKey> = emptyList()

    private val keyFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        textAlign = Paint.Align.CENTER
        isLinearText = true
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }
    private val fnLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        textAlign = Paint.Align.CENTER
        isLinearText = true
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        textAlign = Paint.Align.RIGHT
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private var activePointerId = MotionEvent.INVALID_POINTER_ID
    private var pressedKey: LaidOutKey? = null
    private var downX = 0f
    private var downY = 0f
    private var lastTouchX = -1f
    private var lastTouchY = -1f
    private var downTimeMs = 0L
    private var longPressTriggered = false
    private var swipeDownArmed = false
    private var spaceSliding = false
    private var spaceLastStepX = 0f
    private var backspaceSwiped = false
    private var geometrySeq = 0
    private var lastGeometrySignature = ""

    private val spaceStepPx = 12f * density
    private val backspaceSwipeThresholdPx = 44f * density
    private val swipeDownLockPx = 14f * density
    private val swipeDownCancelPx = 16f * density

    private fun swipeDownThresholdPx(): Float = when (prefs.swipeDownSensitivity) {
        0 -> 38f * density
        2 -> 24f * density
        else -> 32f * density
    }

    private fun swipeDownFastThresholdPx(): Float = when (prefs.swipeDownSensitivity) {
        0 -> 50f * density
        2 -> 32f * density
        else -> 42f * density
    }

    private fun swipeDownMinHoldMs(): Long = when (prefs.swipeDownSensitivity) {
        0 -> 70L
        2 -> 35L
        else -> 55L
    }

    private val longPressRunnable = Runnable {
        val k = pressedKey ?: return@Runnable
        if (spaceSliding || backspaceSwiped || swipeDownArmed) return@Runnable
        if (k.spec.action == KeyActionType.BACKSPACE) {
            longPressTriggered = true
            startBackspaceRepeat()
            return@Runnable
        }
        if (k.spec.action == KeyActionType.SPACE) {
            // 九宫格右侧紧凑空格键不触发输入法选择器，仅宽空格条触发
            if (isWideSpacebar(k)) {
                longPressTriggered = true
                feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
                listener?.onSpaceLongPress()
            }
            return@Runnable
        }
        if (k.spec.longPressText.isNotEmpty()) {
            if (k.spec.action == KeyActionType.CHAR && !prefs.longPressSymbolEnabled) {
                return@Runnable
            }
            longPressTriggered = true
            feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
            if (prefs.keyPopupEnabled && !suppressPopupPreview) {
                popupPreview.show(this, k.drawRect, k.spec.longPressText)
            }
            listener?.onKeyLongPress(k.spec)
        }
    }

    private val backspaceRepeatRunnable = object : Runnable {
        override fun run() {
            val k = pressedKey ?: return
            if (k.spec.action != KeyActionType.BACKSPACE) return
            feedback.performFeedback(FeedbackManager.KeyZone.SLIDE_TICK)
            listener?.onKeyTap(k.spec, -1f, -1f)
            handler.postDelayed(this, 55L)
        }
    }

    private fun startBackspaceRepeat() {
        listener?.onKeyTap(pressedKey!!.spec, -1f, -1f)
        handler.postDelayed(backspaceRepeatRunnable, 85L)
    }

    fun computeKeyboardHeightPx(): Int {
        val baseHeightDp = 234f * (prefs.keyboardHeightPercent / 100f)
        return (baseHeightDp * density).toInt()
    }

    fun applyPalette(newPalette: MonetPalette) {
        palette = newPalette
        popupPreview.applyPalette(newPalette)
        setBackgroundColor(newPalette.keyboardBg)
        invalidate()
    }

    fun setRows(newRows: List<List<KeySpec>>) {
        rows = newRows
        layoutKeys(width, height)
        invalidate()
    }

    private fun sp(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, computeKeyboardHeightPx())
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        layoutKeys(w, h)
    }

    private fun layoutKeys(w: Int, h: Int) {
        if (w <= 0 || h <= 0 || rows.isEmpty()) {
            laidOutKeys = emptyList()
            return
        }
        val padH = 3f * density
        val padTop = 5f * density
        val padBottom = 5f * density
        val keyGapH = 4.8f * density
        val rowGapV = 10.5f * density

        val availW = w - padH * 2f
        val availH = h - padTop - padBottom
        val rowCount = rows.size
        val rowH = (availH - rowGapV * (rowCount - 1)) / rowCount

        val out = ArrayList<LaidOutKey>(36)
        for (r in 0 until rowCount) {
            val row = rows[r]
            val totalWeight = row.sumOf { it.weight.toDouble() }.toFloat()
            val rowIndent = if (r == 1 && row.size == 9) availW * 0.05f else 0f
            val rowAvailW = availW - rowIndent * 2f
            val top = padTop + r * (rowH + rowGapV)
            val bottom = top + rowH

            var cursorX = padH + rowIndent
            for (c in row.indices) {
                val spec = row[c]
                val cellW = rowAvailW * (spec.weight / totalWeight)
                val drawLeft = cursorX + keyGapH / 2f
                val drawRight = cursorX + cellW - keyGapH / 2f

                val hitLeft = if (c == 0) 0f else cursorX
                val hitRight = if (c == row.lastIndex) w.toFloat() else cursorX + cellW
                val hitTop = if (r == 0) 0f else top - rowGapV / 2f
                val hitBottom = if (r == rowCount - 1) h.toFloat() else bottom + rowGapV / 2f

                out.add(
                    LaidOutKey(
                        spec = spec,
                        drawRect = RectF(drawLeft, top, drawRight, bottom),
                        hitRect = RectF(hitLeft, hitTop, hitRight, hitBottom),
                    )
                )
                cursorX += cellW
            }
        }
        laidOutKeys = out
        emitKeyGeometryIfChanged(w, h, out)
    }

    private fun emitKeyGeometryIfChanged(w: Int, h: Int, keys: List<LaidOutKey>) {
        val rectsByLetter = arrayOfNulls<RectF>(26)
        var count = 0
        for (item in keys) {
            if (item.spec.action != KeyActionType.CHAR) continue
            val lower = item.spec.primaryChar.lowercaseChar()
            if (lower in 'a'..'z') {
                val idx = lower - 'a'
                if (rectsByLetter[idx] == null) {
                    rectsByLetter[idx] = item.drawRect
                    count++
                }
            }
        }
        if (count != 26) return
        val sig = "${w}x${h}_${rectsByLetter[0]?.left?.toInt()}_${rectsByLetter[25]?.right?.toInt()}"
        if (sig == lastGeometrySignature) return
        lastGeometrySignature = sig
        geometrySeq++
        val sb = StringBuilder(768)
        sb.append("{\"id\":").append(geometrySeq).append(",\"keys\":[")
        for (i in 0 until 26) {
            if (i > 0) sb.append(',')
            val r = rectsByLetter[i]!!
            sb.append('[')
                .append(r.centerX()).append(',')
                .append(r.centerY()).append(',')
                .append(r.width()).append(',')
                .append(r.height()).append(']')
        }
        sb.append("]}")
        listener?.onKeyGeometryChanged(sb.toString())
    }

    private fun getIcon(resId: Int): Drawable? {
        return iconCache.getOrPut(resId) {
            ContextCompat.getDrawable(context, resId)?.mutate() ?: return null
        }
    }

    private fun isWideSpacebar(key: LaidOutKey): Boolean =
        key.spec.action == KeyActionType.SPACE && key.drawRect.width() > key.drawRect.height() * 2.0f

    private fun isNumpadGrid(): Boolean =
        rows.isNotEmpty() && rows.all { it.size <= 4 }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val numpadMode = isNumpadGrid()
        val normalRadius = if (numpadMode) 11f * density else 7.5f * density

        labelPaint.textSize = if (numpadMode) sp(26.5f) else sp(24.5f)
        fnLabelPaint.textSize = if (numpadMode) sp(16f) else sp(14.5f)
        hintPaint.textSize = if (numpadMode) sp(10.5f) else sp(10.5f)

        for (item in laidOutKeys) {
            val isPressed = item === pressedKey
            val spec = item.spec
            keyFillPaint.color = when (spec.style) {
                KeyVisualStyle.NORMAL -> if (isPressed) palette.keyNormalPressedBg else palette.keyNormalBg
                KeyVisualStyle.FUNCTION -> if (isPressed) palette.keyFnPressedBg else palette.keyFnBg
                KeyVisualStyle.PILL -> if (isPressed) palette.keyPillPressedBg else palette.keyPillBg
                KeyVisualStyle.ENTER -> if (isPressed) palette.keyEnterPressedBg else palette.keyEnterBg
            }

            val corner = when (spec.style) {
                KeyVisualStyle.PILL, KeyVisualStyle.ENTER -> item.drawRect.height() / 2f
                else -> normalRadius
            }
            canvas.drawRoundRect(item.drawRect, corner, corner, keyFillPaint)

            if (spec.hint.isNotEmpty()) {
                hintPaint.color = if (isPressed && swipeDownArmed) palette.candidateFirstText else palette.keyHintText
                val hintPadRight = if (numpadMode) 8f * density else 4f * density
                val hintPadTop = if (numpadMode) 13f * density else 11.5f * density
                canvas.drawText(
                    spec.hint,
                    item.drawRect.right - hintPadRight,
                    item.drawRect.top + hintPadTop,
                    hintPaint
                )
            }

            val fgColor = when (spec.style) {
                KeyVisualStyle.PILL -> palette.keyPillFg
                KeyVisualStyle.ENTER -> palette.keyEnterFg
                else -> palette.keyText
            }

            if (spec.iconRes != 0) {
                val drawable = getIcon(spec.iconRes)
                if (drawable != null) {
                    val iconSize = (22f * density).toInt()
                    val cx = item.drawRect.centerX().toInt()
                    val cy = item.drawRect.centerY().toInt()
                    drawable.setBounds(
                        cx - iconSize / 2,
                        cy - iconSize / 2,
                        cx + iconSize / 2,
                        cy + iconSize / 2
                    )
                    DrawableCompat.setTint(drawable, fgColor)
                    drawable.draw(canvas)
                }
            } else if (spec.label.isNotEmpty()) {
                val isSingleLetter = spec.label.length == 1 &&
                    (spec.style == KeyVisualStyle.NORMAL || (numpadMode && spec.style == KeyVisualStyle.FUNCTION))
                val paint = if (!isSingleLetter) fnLabelPaint else labelPaint
                paint.color = fgColor
                val fm = paint.fontMetrics
                // 单字符含右上角提示时略微下移以保持视觉居中（对齐 Gboard）
                val yBias = if (isSingleLetter && spec.hint.isNotEmpty()) 1.2f * density else 0f
                val baseline = item.drawRect.centerY() - (fm.ascent + fm.descent) / 2f + yBias
                canvas.drawText(spec.label, item.drawRect.centerX(), baseline, paint)
            }
        }
    }

    private fun beginPointerOnKey(pointerId: Int, x: Float, y: Float) {
        activePointerId = pointerId
        downX = x
        downY = y
        lastTouchX = x
        lastTouchY = y
        downTimeMs = SystemClock.uptimeMillis()
        longPressTriggered = false
        swipeDownArmed = false
        spaceSliding = false
        backspaceSwiped = false

        val hit = findKey(x, y)
        pressedKey = hit
        if (hit != null) {
            feedback.performFeedback(hit.spec.feedbackZone)
            if (prefs.keyPopupEnabled && !suppressPopupPreview && !isNumpadGrid() &&
                (hit.spec.action == KeyActionType.CHAR || hit.spec.action == KeyActionType.LITERAL)
            ) {
                popupPreview.show(this, hit.drawRect, hit.spec.label)
            }
            spaceLastStepX = x
            handler.removeCallbacks(longPressRunnable)
            handler.removeCallbacks(backspaceRepeatRunnable)
            val delay = when (hit.spec.action) {
                KeyActionType.BACKSPACE -> 340L
                KeyActionType.SPACE -> 420L
                else -> prefs.longPressDelayMs.toLong()
            }
            handler.postDelayed(longPressRunnable, delay)
        }
    }

    private fun finishActiveKey(commitKey: Boolean) {
        handler.removeCallbacks(longPressRunnable)
        handler.removeCallbacks(backspaceRepeatRunnable)
        popupPreview.dismiss()
        val k = pressedKey
        val wasSwipeDown = swipeDownArmed
        val tx = lastTouchX
        val ty = lastTouchY
        val shouldEmit = commitKey && k != null && !longPressTriggered && !spaceSliding && !backspaceSwiped
        pressedKey = null
        swipeDownArmed = false
        activePointerId = MotionEvent.INVALID_POINTER_ID
        if (shouldEmit && k != null) {
            if (wasSwipeDown) {
                listener?.onKeyLongPress(k.spec)
            } else {
                listener?.onKeyTap(k.spec, tx, ty)
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val idx = event.actionIndex
                beginPointerOnKey(event.getPointerId(idx), event.getX(idx), event.getY(idx))
                invalidate()
                return true
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                // Fast two-thumb typing rollover: commit the previous finger's key cleanly
                // and immediately transfer active focus to the newly pressed finger.
                if (activePointerId != MotionEvent.INVALID_POINTER_ID && pressedKey != null) {
                    finishActiveKey(commitKey = true)
                }
                val idx = event.actionIndex
                beginPointerOnKey(event.getPointerId(idx), event.getX(idx), event.getY(idx))
                invalidate()
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val ptrIdx = event.findPointerIndex(activePointerId)
                if (ptrIdx < 0) return true
                val x = event.getX(ptrIdx)
                val y = event.getY(ptrIdx)
                lastTouchX = x
                lastTouchY = y
                val k = pressedKey ?: return true

                if (isWideSpacebar(k)) {
                    val totalDx = x - downX
                    if (!spaceSliding && abs(totalDx) > spaceStepPx) {
                        spaceSliding = true
                        handler.removeCallbacks(longPressRunnable)
                    }
                    if (spaceSliding) {
                        val delta = x - spaceLastStepX
                        val steps = (delta / spaceStepPx).toInt()
                        if (steps != 0) {
                            spaceLastStepX += steps * spaceStepPx
                            feedback.performFeedback(FeedbackManager.KeyZone.SLIDE_TICK)
                            listener?.onSpaceCursorMove(steps)
                        }
                    }
                    return true
                }

                if (k.spec.action == KeyActionType.BACKSPACE && !backspaceSwiped) {
                    if (downX - x > backspaceSwipeThresholdPx) {
                        backspaceSwiped = true
                        handler.removeCallbacks(longPressRunnable)
                        handler.removeCallbacks(backspaceRepeatRunnable)
                        feedback.performFeedback(FeedbackManager.KeyZone.BACKSPACE)
                        listener?.onBackspaceSwipeLeft()
                    }
                    return true
                }

                val swipeMode = prefs.keySwipeSymbolMode
                val dx = abs(x - downX)
                val pull = when (swipeMode) {
                    LitePrefs.KEY_SWIPE_UP -> downY - y
                    LitePrefs.KEY_SWIPE_DOWN -> y - downY
                    else -> 0f
                }
                val canSwipeSymbol = swipeMode != LitePrefs.KEY_SWIPE_OFF &&
                    !longPressTriggered &&
                    k.spec.longPressText.isNotEmpty() &&
                    (k.spec.action == KeyActionType.CHAR || k.spec.action == KeyActionType.COMMA || k.spec.action == KeyActionType.PERIOD)
                var pullingSymbolIntent = false

                if (canSwipeSymbol) {
                    val holdMs = SystemClock.uptimeMillis() - downTimeMs
                    val verticalCone = pull > dx * 1.55f
                    if (!swipeDownArmed && verticalCone &&
                        ((pull > swipeDownThresholdPx() && holdMs >= swipeDownMinHoldMs()) || pull > swipeDownFastThresholdPx())
                    ) {
                        swipeDownArmed = true
                        handler.removeCallbacks(longPressRunnable)
                        feedback.performFeedback(FeedbackManager.KeyZone.SLIDE_TICK)
                        if (prefs.keyPopupEnabled && !suppressPopupPreview) {
                            popupPreview.show(this, k.drawRect, k.spec.longPressText)
                        }
                        invalidate()
                        return true
                    } else if (swipeDownArmed && pull < swipeDownCancelPx) {
                        swipeDownArmed = false
                        if (prefs.keyPopupEnabled && !suppressPopupPreview && k.spec.action == KeyActionType.CHAR) {
                            popupPreview.show(this, k.drawRect, k.spec.label)
                        }
                        invalidate()
                        return true
                    } else if (swipeDownArmed) {
                        return true
                    } else if (pull > swipeDownLockPx && pull > dx * 1.35f) {
                        // 手指正沿设定方向（下滑或上滑）拉动以触发角标符号，锁定当前键防止误切到上下行按键
                        pullingSymbolIntent = true
                    }
                }

                if (!longPressTriggered && !swipeDownArmed && !pullingSymbolIntent) {
                    val movedHit = findKey(x, y)
                    if (movedHit != null && movedHit !== pressedKey &&
                        (movedHit.spec.action == KeyActionType.CHAR || movedHit.spec.action == KeyActionType.LITERAL)
                    ) {
                        pressedKey = movedHit
                        downX = x
                        downY = y
                        downTimeMs = SystemClock.uptimeMillis()
                        handler.removeCallbacks(longPressRunnable)
                        handler.postDelayed(longPressRunnable, prefs.longPressDelayMs.toLong())
                        if (prefs.keyPopupEnabled && !suppressPopupPreview && !isNumpadGrid()) {
                            popupPreview.show(this, movedHit.drawRect, movedHit.spec.label)
                        }
                        invalidate()
                    }
                }
                return true
            }

            MotionEvent.ACTION_POINTER_UP -> {
                val idx = event.actionIndex
                if (event.getPointerId(idx) == activePointerId) {
                    finishActiveKey(commitKey = true)
                    invalidate()
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                val idx = event.actionIndex
                if (event.getPointerId(idx) == activePointerId) {
                    finishActiveKey(commitKey = true)
                } else {
                    finishActiveKey(commitKey = false)
                }
                invalidate()
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                finishActiveKey(commitKey = false)
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun findKey(x: Float, y: Float): LaidOutKey? {
        for (item in laidOutKeys) {
            if (item.hitRect.contains(x, y)) return item
        }
        return null
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        handler.removeCallbacksAndMessages(null)
        popupPreview.dismiss()
    }
}
