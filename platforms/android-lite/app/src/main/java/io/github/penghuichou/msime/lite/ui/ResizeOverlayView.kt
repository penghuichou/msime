package io.github.penghuichou.msime.lite.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import io.github.penghuichou.msime.lite.feedback.FeedbackManager
import io.github.penghuichou.msime.lite.prefs.LitePrefs
import io.github.penghuichou.msime.lite.theme.MonetPalette

/**
 * Interactive Gboard-style resize overlay (matches Pixel Gboard's resize mode):
 * - Rounded outline frame wrapping the live keyboard
 * - Top drag bar: drag up/down to resize keyboard height in real time (80%..130%)
 * - Bottom drag bar: drag up/down to adjust bottom clearance in real time (0..64dp)
 * - Center floating [重置] and [完成] pills + live dimension indicator
 */
class ResizeOverlayView(
    context: Context,
    private val prefs: LitePrefs,
    private val feedback: FeedbackManager,
) : FrameLayout(context) {

    interface Listener {
        fun onHeightPercentChanged(percent: Int)
        fun onBottomPaddingChanged(extraDp: Int)
        fun onResetResize()
        fun onFinishResize()
    }

    var listener: Listener? = null

    private val density = context.resources.displayMetrics.density
    private var palette = MonetPalette.resolve(context)

    private val frameDrawable = GradientDrawable().apply {
        cornerRadius = 20f * density
    }

    private val topHandleBar = View(context)
    private val bottomHandleBar = View(context)

    private val infoLabel = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        gravity = Gravity.CENTER
        setPadding(dp(12), dp(4), dp(12), dp(4))
    }

    private val resetBtn = TextView(context).apply {
        text = "↺  重置"
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setPadding(dp(20), dp(10), dp(20), dp(10))
        setOnClickListener {
            feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
            listener?.onResetResize()
            refreshInfo()
        }
    }

    private val doneBtn = TextView(context).apply {
        text = "✓  完成"
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setPadding(dp(20), dp(10), dp(20), dp(10))
        setOnClickListener {
            feedback.performFeedback(FeedbackManager.KeyZone.ENTER)
            listener?.onFinishResize()
        }
    }

    private var dragStartRawY = 0f
    private var dragStartHeightPct = 100
    private var dragStartBottomDp = 32
    private var lastAppliedHeightPct = 100
    private var lastAppliedBottomDp = 32

    init {
        isClickable = true
        isFocusable = true

        // Top drag zone (drag up = taller, drag down = shorter)
        val topZone = FrameLayout(context).apply {
            addView(
                topHandleBar,
                LayoutParams(dp(44), dp(4.5f), Gravity.CENTER_HORIZONTAL or Gravity.TOP).apply {
                    topMargin = dp(8)
                }
            )
            setOnTouchListener { _, event -> handleTopDrag(event) }
        }
        addView(topZone, LayoutParams(LayoutParams.MATCH_PARENT, dp(48), Gravity.TOP))

        // Bottom drag zone (drag up = more bottom clearance, drag down = less bottom clearance)
        val bottomZone = FrameLayout(context).apply {
            addView(
                bottomHandleBar,
                LayoutParams(dp(44), dp(4.5f), Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM).apply {
                    bottomMargin = dp(8)
                }
            )
            setOnTouchListener { _, event -> handleBottomDrag(event) }
        }
        addView(bottomZone, LayoutParams(LayoutParams.MATCH_PARENT, dp(48), Gravity.BOTTOM))

        // Center floating controls (info pill + Reset / Done pills)
        val centerCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        centerCol.addView(
            infoLabel,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(12)
            }
        )

        val btnRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        btnRow.addView(
            resetBtn,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = dp(16)
            }
        )
        btnRow.addView(
            doneBtn,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        )
        centerCol.addView(btnRow)

        addView(
            centerCol,
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        )

        applyPalette(palette)
        refreshInfo()
    }

    private fun dp(v: Int): Int = (v * density).toInt()
    private fun dp(v: Float): Int = (v * density).toInt()

    private fun handleTopDrag(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragStartRawY = event.rawY
                dragStartHeightPct = prefs.keyboardHeightPercent
                lastAppliedHeightPct = dragStartHeightPct
                feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val dyPx = dragStartRawY - event.rawY // dragging up increases height
                val deltaPct = (dyPx / (2.34f * density)).toInt()
                val nextPct = (dragStartHeightPct + deltaPct).coerceIn(80, 130)
                if (nextPct != lastAppliedHeightPct) {
                    if (kotlin.math.abs(nextPct - lastAppliedHeightPct) >= 4) {
                        feedback.performFeedback(FeedbackManager.KeyZone.SLIDE_TICK)
                    }
                    lastAppliedHeightPct = nextPct
                    prefs.keyboardHeightPercent = nextPct
                    listener?.onHeightPercentChanged(nextPct)
                    refreshInfo()
                }
                return true
            }
        }
        return true
    }

    private fun handleBottomDrag(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragStartRawY = event.rawY
                dragStartBottomDp = prefs.bottomPaddingExtraDp
                lastAppliedBottomDp = dragStartBottomDp
                feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val dyDp = ((dragStartRawY - event.rawY) / density).toInt() // dragging up lifts keyboard higher
                val nextDp = (dragStartBottomDp + dyDp).coerceIn(0, 64)
                if (nextDp != lastAppliedBottomDp) {
                    if (kotlin.math.abs(nextDp - lastAppliedBottomDp) >= 4) {
                        feedback.performFeedback(FeedbackManager.KeyZone.SLIDE_TICK)
                    }
                    lastAppliedBottomDp = nextDp
                    prefs.bottomPaddingExtraDp = nextDp
                    listener?.onBottomPaddingChanged(nextDp)
                    refreshInfo()
                }
                return true
            }
        }
        return true
    }

    fun applyPalette(newPalette: MonetPalette) {
        palette = newPalette
        val scrim = if (newPalette.isDark) Color.parseColor("#88121316") else Color.parseColor("#77EEF2F8")
        val borderColor = ColorUtils.setAlphaComponent(newPalette.keyText, 195)
        frameDrawable.setColor(scrim)
        frameDrawable.setStroke(dp(1.6f), borderColor)
        background = frameDrawable

        val handleDrawable = {
            GradientDrawable().apply {
                cornerRadius = 4f * density
                setColor(ColorUtils.setAlphaComponent(newPalette.keyText, 220))
            }
        }
        topHandleBar.background = handleDrawable()
        bottomHandleBar.background = handleDrawable()

        infoLabel.background = GradientDrawable().apply {
            cornerRadius = 14f * density
            setColor(ColorUtils.setAlphaComponent(newPalette.keyboardBg, 220))
        }
        infoLabel.setTextColor(newPalette.keyText)

        resetBtn.background = GradientDrawable().apply {
            cornerRadius = 22f * density
            setColor(newPalette.keyFnBg)
        }
        resetBtn.setTextColor(newPalette.keyText)

        doneBtn.background = GradientDrawable().apply {
            cornerRadius = 22f * density
            setColor(newPalette.chipActiveBg)
        }
        doneBtn.setTextColor(newPalette.chipActiveFg)
    }

    fun refreshInfo() {
        infoLabel.text = "拖动上下边线调整 · 高度 ${prefs.keyboardHeightPercent}% · 底部留白 ${prefs.bottomPaddingExtraDp}dp"
    }
}
