package io.github.penghuichou.msime.lite.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import io.github.penghuichou.msime.lite.feedback.FeedbackManager
import io.github.penghuichou.msime.lite.prefs.LitePrefs
import io.github.penghuichou.msime.lite.theme.MonetPalette
import kotlin.math.abs

/**
 * High-performance Canvas-rendered Gboard 26-key surface with:
 * - Instant ACTION_DOWN haptics & SoundPool audio
 * - Material You Monet color palette
 * - Spacebar horizontal swipe cursor movement
 * - Backspace long-press repeat & swipe-left clear/delete
 * - Long-press secondary digits/symbols and smart comma long-press
 */
class GboardKeyboardView(
    context: Context,
    private val prefs: LitePrefs,
    private val feedback: FeedbackManager,
) : View(context) {

    interface Listener {
        fun onKeyTap(key: KeySpec)
        fun onKeyLongPress(key: KeySpec)
        fun onSpaceCursorMove(deltaSteps: Int)
        fun onBackspaceSwipeLeft()
    }

    private data class LaidOutKey(
        val spec: KeySpec,
        val drawRect: RectF,
        val hitRect: RectF,
    )

    var listener: Listener? = null

    private val density = context.resources.displayMetrics.density
    private val popupPreview = KeyPopupPreview(context)
    private val handler = Handler(Looper.getMainLooper())

    private var palette: MonetPalette = MonetPalette.resolve(context)
    private var rows: List<List<KeySpec>> = emptyList()
    private var laidOutKeys: List<LaidOutKey> = emptyList()

    private val keyFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }
    private val fnLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.RIGHT
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }

    private var activePointerId = MotionEvent.INVALID_POINTER_ID
    private var pressedKey: LaidOutKey? = null
    private var downX = 0f
    private var downY = 0f
    private var longPressTriggered = false
    private var spaceSliding = false
    private var spaceLastStepX = 0f
    private var backspaceSwiped = false

    private val spaceStepPx = 12f * density
    private val backspaceSwipeThresholdPx = 44f * density

    private val longPressRunnable = Runnable {
        val k = pressedKey ?: return@Runnable
        if (spaceSliding || backspaceSwiped) return@Runnable
        if (k.spec.action == KeyActionType.BACKSPACE) {
            longPressTriggered = true
            startBackspaceRepeat()
            return@Runnable
        }
        if (k.spec.longPressText.isNotEmpty()) {
            longPressTriggered = true
            feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
            if (prefs.keyPopupEnabled) {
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
            listener?.onKeyTap(k.spec)
            handler.postDelayed(this, 55L)
        }
    }

    private fun startBackspaceRepeat() {
        listener?.onKeyTap(pressedKey!!.spec)
        handler.postDelayed(backspaceRepeatRunnable, 85L)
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
        val baseHeightDp = 224f * (prefs.keyboardHeightPercent / 100f)
        val h = (baseHeightDp * density).toInt()
        setMeasuredDimension(w, h)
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
        val padTop = 6f * density
        val padBottom = 8f * density
        val keyGapH = 5f * density
        val rowGapV = 9f * density

        val availW = w - padH * 2f
        val availH = h - padTop - padBottom
        val rowCount = rows.size
        val rowH = (availH - rowGapV * (rowCount - 1)) / rowCount

        val out = ArrayList<LaidOutKey>(36)
        for (r in 0 until rowCount) {
            val row = rows[r]
            val totalWeight = row.sumOf { it.weight.toDouble() }.toFloat()
            // Gboard row 2 (9 keys) has a 0.5u indent on both sides so keys match row 1's width.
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
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val normalRadius = 8f * density
        val pillRadius = 22f * density

        labelPaint.textSize = sp(21f)
        fnLabelPaint.textSize = sp(14.5f)
        hintPaint.textSize = sp(9.5f)

        for (item in laidOutKeys) {
            val isPressed = item === pressedKey
            val spec = item.spec
            keyFillPaint.color = when (spec.style) {
                KeyVisualStyle.NORMAL -> if (isPressed) palette.keyNormalPressedBg else palette.keyNormalBg
                KeyVisualStyle.FUNCTION -> if (isPressed) palette.keyFnPressedBg else palette.keyFnBg
                KeyVisualStyle.ENTER -> if (isPressed) palette.keyEnterPressedBg else palette.keyEnterBg
            }

            val corner = if (spec.style == KeyVisualStyle.ENTER) pillRadius else normalRadius
            canvas.drawRoundRect(item.drawRect, corner, corner, keyFillPaint)

            // Subtle corner hint (digits 1-0 on top row, symbols on row 2, '缩' on comma)
            if (spec.hint.isNotEmpty()) {
                hintPaint.color = palette.keyHintText
                canvas.drawText(
                    spec.hint,
                    item.drawRect.right - 4.5f * density,
                    item.drawRect.top + 11.5f * density,
                    hintPaint
                )
            }

            val paint = if (spec.label.length > 1 || spec.style != KeyVisualStyle.NORMAL) fnLabelPaint else labelPaint
            paint.color = if (spec.style == KeyVisualStyle.ENTER) palette.keyEnterFg else palette.keyText
            val fm = paint.fontMetrics
            val baseline = item.drawRect.centerY() - (fm.ascent + fm.descent) / 2f
            canvas.drawText(spec.label, item.drawRect.centerX(), baseline, paint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val idx = event.actionIndex
                activePointerId = event.getPointerId(idx)
                downX = event.getX(idx)
                downY = event.getY(idx)
                longPressTriggered = false
                spaceSliding = false
                backspaceSwiped = false

                val hit = findKey(downX, downY)
                pressedKey = hit
                if (hit != null) {
                    // Instant ACTION_DOWN feedback — core secret of Gboard's crisp feel!
                    feedback.performFeedback(hit.spec.feedbackZone)
                    if (prefs.keyPopupEnabled &&
                        (hit.spec.action == KeyActionType.CHAR || hit.spec.action == KeyActionType.LITERAL)
                    ) {
                        popupPreview.show(this, hit.drawRect, hit.spec.label)
                    }
                    spaceLastStepX = downX
                    handler.removeCallbacks(longPressRunnable)
                    handler.removeCallbacks(backspaceRepeatRunnable)
                    val delay = if (hit.spec.action == KeyActionType.BACKSPACE) 340L else 360L
                    handler.postDelayed(longPressRunnable, delay)
                }
                invalidate()
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val ptrIdx = event.findPointerIndex(activePointerId)
                if (ptrIdx < 0) return true
                val x = event.getX(ptrIdx)
                val y = event.getY(ptrIdx)
                val k = pressedKey ?: return true

                // Gboard Spacebar swipe cursor control
                if (k.spec.action == KeyActionType.SPACE) {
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

                // Gboard Backspace swipe-left gesture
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

                // Allow smooth finger slide across letter keys if not yet long-pressed
                if (!longPressTriggered) {
                    val movedHit = findKey(x, y)
                    if (movedHit != null && movedHit !== pressedKey &&
                        (movedHit.spec.action == KeyActionType.CHAR || movedHit.spec.action == KeyActionType.LITERAL)
                    ) {
                        pressedKey = movedHit
                        handler.removeCallbacks(longPressRunnable)
                        handler.postDelayed(longPressRunnable, 360L)
                        if (prefs.keyPopupEnabled) {
                            popupPreview.show(this, movedHit.drawRect, movedHit.spec.label)
                        }
                        invalidate()
                    }
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                handler.removeCallbacks(longPressRunnable)
                handler.removeCallbacks(backspaceRepeatRunnable)
                popupPreview.dismiss()
                val k = pressedKey
                pressedKey = null
                activePointerId = MotionEvent.INVALID_POINTER_ID
                if (k != null && !longPressTriggered && !spaceSliding && !backspaceSwiped) {
                    listener?.onKeyTap(k.spec)
                }
                invalidate()
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                handler.removeCallbacks(longPressRunnable)
                handler.removeCallbacks(backspaceRepeatRunnable)
                popupPreview.dismiss()
                pressedKey = null
                activePointerId = MotionEvent.INVALID_POINTER_ID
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
