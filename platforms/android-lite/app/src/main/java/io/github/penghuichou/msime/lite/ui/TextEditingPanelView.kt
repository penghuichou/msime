package io.github.penghuichou.msime.lite.ui

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import io.github.penghuichou.msime.lite.R
import io.github.penghuichou.msime.lite.feedback.FeedbackManager
import io.github.penghuichou.msime.lite.theme.MonetPalette

/**
 * Pixel Gboard-faithful Text Editing Panel (文本编辑):
 * - Header: circular back button [←] + "文本编辑"
 * - Left 3 columns: Tall [‹] | Stacked [∧] [选择] [∨] | Tall [›], with [|‹] [›|] underneath
 * - Right column: [全选] [复制] [粘贴] [⌫]
 * - Supports hold-to-repeat on directional arrows & Backspace, and real Shift-selection via [选择]
 */
class TextEditingPanelView(
    context: Context,
    private val feedback: FeedbackManager,
) : LinearLayout(context) {

    interface Listener {
        fun onMoveCursor(keyCode: Int, selecting: Boolean)
        fun onSelectAll()
        fun onCopy()
        fun onPaste()
        fun onBackspace()
        fun onCloseTextEdit()
    }

    var listener: Listener? = null

    private val density = context.resources.displayMetrics.density
    private val handler = Handler(Looper.getMainLooper())
    private var palette = MonetPalette.resolve(context)
    private var selectMode = false

    private val backBtn = ImageView(context).apply {
        setImageResource(R.drawable.ic_arrow_back)
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        setPadding(dp(8), dp(8), dp(8), dp(8))
        setOnClickListener {
            feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
            selectMode = false
            updateSelectStyle()
            listener?.onCloseTextEdit()
        }
    }

    private val headerTitle = TextView(context).apply {
        text = "文本编辑"
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private val leftArrowBtn = createIconKey(R.drawable.ic_toolbar_chevron_left)
    private val rightArrowBtn = createIconKey(R.drawable.ic_toolbar_chevron_right)
    private val upArrowBtn = createIconKey(R.drawable.ic_toolbar_chevron_up)
    private val downArrowBtn = createIconKey(R.drawable.ic_toolbar_chevron_down)
    private val homeBtn = createIconKey(R.drawable.ic_text_home)
    private val endBtn = createIconKey(R.drawable.ic_text_end)
    private val delBtn = createIconKey(R.drawable.ic_key_backspace)

    private val selectBtn = createTextKey("选择")
    private val selectAllBtn = createTextKey("全选")
    private val copyBtn = createTextKey("复制")
    private val pasteBtn = createTextKey("粘贴")

    private val normalKeys = listOf(leftArrowBtn, rightArrowBtn, upArrowBtn, downArrowBtn, homeBtn, endBtn)
    private val fnKeys = listOf(selectAllBtn, copyBtn, pasteBtn, delBtn)

    init {
        orientation = VERTICAL
        setPadding(dp(8), dp(4), dp(8), dp(6))

        // Header row
        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), 0, dp(4), dp(6))
        }
        header.addView(backBtn, LayoutParams(dp(34), dp(34)).apply { marginEnd = dp(10) })
        header.addView(headerTitle, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        addView(header, LayoutParams(LayoutParams.MATCH_PARENT, dp(40)))

        // Main body: Left 3-col navigation area (weight 3) + Right 1-col actions (weight 1)
        val body = LinearLayout(context).apply { orientation = HORIZONTAL }

        val navArea = LinearLayout(context).apply { orientation = VERTICAL }

        // Top 3-row block: [Tall Left] | [Up / Select / Down] | [Tall Right]
        val dpadRow = LinearLayout(context).apply { orientation = HORIZONTAL }

        val midCol = LinearLayout(context).apply { orientation = VERTICAL }
        midCol.addView(upArrowBtn, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply { bottomMargin = dp(6) })
        midCol.addView(selectBtn, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply { bottomMargin = dp(6) })
        midCol.addView(downArrowBtn, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        dpadRow.addView(leftArrowBtn, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply { marginEnd = dp(6) })
        dpadRow.addView(midCol, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply { marginEnd = dp(6) })
        dpadRow.addView(rightArrowBtn, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))

        // Bottom Home / End row
        val homeEndRow = LinearLayout(context).apply { orientation = HORIZONTAL }
        homeEndRow.addView(homeBtn, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply { marginEnd = dp(6) })
        homeEndRow.addView(endBtn, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))

        navArea.addView(dpadRow, LayoutParams(LayoutParams.MATCH_PARENT, 0, 3f).apply { bottomMargin = dp(6) })
        navArea.addView(homeEndRow, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        // Right action column (4 equal stacked keys)
        val rightCol = LinearLayout(context).apply { orientation = VERTICAL }
        rightCol.addView(selectAllBtn, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply { bottomMargin = dp(6) })
        rightCol.addView(copyBtn, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply { bottomMargin = dp(6) })
        rightCol.addView(pasteBtn, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply { bottomMargin = dp(6) })
        rightCol.addView(delBtn, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        body.addView(navArea, LayoutParams(0, LayoutParams.MATCH_PARENT, 3f).apply { marginEnd = dp(6) })
        body.addView(rightCol, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))

        addView(body, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        attachRepeatable(leftArrowBtn, FeedbackManager.KeyZone.SLIDE_TICK) {
            listener?.onMoveCursor(KeyEvent.KEYCODE_DPAD_LEFT, selectMode)
        }
        attachRepeatable(rightArrowBtn, FeedbackManager.KeyZone.SLIDE_TICK) {
            listener?.onMoveCursor(KeyEvent.KEYCODE_DPAD_RIGHT, selectMode)
        }
        attachRepeatable(upArrowBtn, FeedbackManager.KeyZone.SLIDE_TICK) {
            listener?.onMoveCursor(KeyEvent.KEYCODE_DPAD_UP, selectMode)
        }
        attachRepeatable(downArrowBtn, FeedbackManager.KeyZone.SLIDE_TICK) {
            listener?.onMoveCursor(KeyEvent.KEYCODE_DPAD_DOWN, selectMode)
        }
        attachRepeatable(delBtn, FeedbackManager.KeyZone.BACKSPACE) {
            listener?.onBackspace()
        }

        homeBtn.setOnClickListener {
            feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
            listener?.onMoveCursor(KeyEvent.KEYCODE_MOVE_HOME, selectMode)
        }
        endBtn.setOnClickListener {
            feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
            listener?.onMoveCursor(KeyEvent.KEYCODE_MOVE_END, selectMode)
        }
        selectBtn.setOnClickListener {
            feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
            selectMode = !selectMode
            updateSelectStyle()
        }
        selectAllBtn.setOnClickListener {
            feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
            listener?.onSelectAll()
        }
        copyBtn.setOnClickListener {
            feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
            selectMode = false
            updateSelectStyle()
            listener?.onCopy()
        }
        pasteBtn.setOnClickListener {
            feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
            selectMode = false
            updateSelectStyle()
            listener?.onPaste()
        }

        applyPalette(palette)
    }

    private fun dp(v: Int): Int = (v * density).toInt()

    private fun createIconKey(@DrawableRes iconRes: Int): ImageView = ImageView(context).apply {
        setImageResource(iconRes)
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        setPadding(dp(10), dp(10), dp(10), dp(10))
        isClickable = true
        isFocusable = true
    }

    private fun createTextKey(label: String): TextView = TextView(context).apply {
        text = label
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        isClickable = true
        isFocusable = true
    }

    private fun attachRepeatable(view: View, zone: FeedbackManager.KeyZone, action: () -> Unit) {
        val repeatRunnable = object : Runnable {
            override fun run() {
                feedback.performFeedback(zone)
                action()
                handler.postDelayed(this, 65L)
            }
        }
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.isPressed = true
                    feedback.performFeedback(zone)
                    action()
                    handler.removeCallbacks(repeatRunnable)
                    handler.postDelayed(repeatRunnable, 340L)
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.isPressed = false
                    handler.removeCallbacks(repeatRunnable)
                    true
                }

                else -> false
            }
        }
    }

    fun resetState() {
        selectMode = false
        handler.removeCallbacksAndMessages(null)
        updateSelectStyle()
    }

    fun applyPalette(newPalette: MonetPalette) {
        palette = newPalette
        setBackgroundColor(newPalette.keyboardBg)
        headerTitle.setTextColor(newPalette.keyText)
        backBtn.setColorFilter(newPalette.keyText)
        backBtn.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(newPalette.keyNormalBg)
        }

        val r = 10f * density
        for (v in normalKeys) {
            v.background = GradientDrawable().apply {
                cornerRadius = r
                setColor(newPalette.keyNormalBg)
            }
            v.setColorFilter(newPalette.keyText)
        }
        for (v in fnKeys) {
            v.background = GradientDrawable().apply {
                cornerRadius = r
                setColor(newPalette.keyFnBg)
            }
            when (v) {
                is TextView -> v.setTextColor(newPalette.keyText)
                is ImageView -> v.setColorFilter(newPalette.keyText)
            }
        }
        updateSelectStyle()
    }

    private fun updateSelectStyle() {
        selectBtn.background = GradientDrawable().apply {
            cornerRadius = 10f * density
            setColor(if (selectMode) palette.chipActiveBg else palette.keyNormalBg)
        }
        selectBtn.setTextColor(if (selectMode) palette.chipActiveFg else palette.keyText)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        handler.removeCallbacksAndMessages(null)
    }
}
