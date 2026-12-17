package io.github.penghuichou.msime.lite.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import io.github.penghuichou.msime.lite.R
import io.github.penghuichou.msime.lite.feedback.FeedbackManager
import io.github.penghuichou.msime.lite.prefs.LitePrefs
import io.github.penghuichou.msime.lite.theme.MonetPalette
import kotlin.math.hypot

/**
 * Pixel Gboard-faithful Feature Drawer (⊞):
 * - Normal mode: 2-column pill buttons for tools not pinned on the top toolbar + bottom-right [✎] edit button
 * - Edit mode: "按住并拖动即可自定义" header + outlined pill tray where any tool can be dragged onto
 *   any of the 5 toolbar slots to replace/customize it.
 */
class QuickMenuPanelView(
    context: Context,
    private val prefs: LitePrefs,
    private val feedback: FeedbackManager,
) : LinearLayout(context) {

    interface Listener {
        fun onDrawerToolClick(tool: ToolbarTool)
        fun onEnterEditMode()
        fun onStartDragFromDrawer(tool: ToolbarTool, startRawX: Float, startRawY: Float)
        fun onDragMove(rawX: Float, rawY: Float)
        fun onDragEnd(rawX: Float, rawY: Float, cancelled: Boolean)
    }

    var listener: Listener? = null

    private val density = context.resources.displayMetrics.density
    private var palette = MonetPalette.resolve(context)
    private var editMode = false
    private var pinnedTools: List<ToolbarTool> = ToolbarTool.DEFAULT_PINNED
    private var englishMode = false
    private var draggingTool: ToolbarTool? = null

    private val hintText = TextView(context).apply {
        text = "按住并拖动即可自定义"
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setPadding(0, dp(4), 0, dp(8))
        visibility = View.GONE
    }

    private val gridContainer = GridLayout(context).apply {
        columnCount = 2
    }

    private val scrollView = ScrollView(context).apply {
        overScrollMode = OVER_SCROLL_NEVER
        addView(
            gridContainer,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
    }

    private val footerRow = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.END or Gravity.CENTER_VERTICAL
        setPadding(dp(14), dp(4), dp(14), dp(8))
    }

    private val editBtn = ImageView(context).apply {
        setImageResource(R.drawable.ic_toolbar_edit)
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        setPadding(dp(12), dp(6), dp(12), dp(6))
        setOnClickListener {
            feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
            listener?.onEnterEditMode()
        }
    }

    init {
        orientation = VERTICAL
        setPadding(dp(10), dp(6), dp(10), dp(4))

        addView(hintText, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(scrollView, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        footerRow.addView(editBtn, LayoutParams(dp(56), dp(34)))
        addView(footerRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        applyPalette(palette)
    }

    private fun dp(v: Int): Int = (v * density).toInt()

    fun applyPalette(newPalette: MonetPalette) {
        palette = newPalette
        setBackgroundColor(newPalette.keyboardBg)
        hintText.setTextColor(newPalette.keyText)
        editBtn.setColorFilter(newPalette.keyText)
        editBtn.background = GradientDrawable().apply {
            cornerRadius = 17f * density
            setColor(Color.TRANSPARENT)
            setStroke((1.2f * density).toInt().coerceAtLeast(1), ColorUtils.setAlphaComponent(newPalette.keyText, 120))
        }
        render()
    }

    fun refresh(pinned: List<ToolbarTool>, isEditMode: Boolean, isEnglishMode: Boolean) {
        pinnedTools = pinned
        editMode = isEditMode
        englishMode = isEnglishMode
        draggingTool = null
        render()
    }

    fun setDraggingTool(tool: ToolbarTool?) {
        draggingTool = tool
        render()
    }

    fun getDrawerBoundsInWindow(): Rect {
        val loc = IntArray(2)
        scrollView.getLocationInWindow(loc)
        return Rect(loc[0], loc[1], loc[0] + scrollView.width, loc[1] + scrollView.height)
    }

    private fun render() {
        hintText.visibility = if (editMode) View.VISIBLE else View.GONE
        footerRow.visibility = if (editMode) View.GONE else View.VISIBLE

        scrollView.background = if (editMode) {
            GradientDrawable().apply {
                cornerRadius = 22f * density
                setColor(Color.TRANSPARENT)
                setStroke((1.5f * density).toInt().coerceAtLeast(1), ColorUtils.setAlphaComponent(palette.keyText, 130))
            }
        } else {
            null
        }
        val trayPad = if (editMode) dp(8) else dp(4)
        scrollView.setPadding(trayPad, trayPad, trayPad, trayPad)

        gridContainer.removeAllViews()
        val unpinned = ToolbarTool.entries.filter { it !in pinnedTools }

        for (tool in unpinned) {
            val pill = buildToolPill(tool)
            val lp = GridLayout.LayoutParams().apply {
                width = 0
                height = dp(48)
                columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                setMargins(dp(5), dp(5), dp(5), dp(5))
            }
            gridContainer.addView(pill, lp)
        }
    }

    private fun buildToolPill(tool: ToolbarTool): LinearLayout {
        val statusSuffix = when (tool) {
            ToolbarTool.DIRECT_HELPCODE -> if (prefs.helpcodeEnabled && prefs.directHelpcode) " · 开" else " · 关"
            ToolbarTool.COMMA_NARROW -> if (prefs.helpcodeEnabled && prefs.directHelpcode && prefs.commaNarrowing) " · 开" else " · 关"
            ToolbarTool.LANG_TOGGLE -> if (englishMode) " · En" else " · 中"
            ToolbarTool.INPUT_SCHEME -> when {
                englishMode -> " · En"
                prefs.scheme == LitePrefs.SCHEME_QUANPIN -> " · 全拼"
                prefs.shuangpinProfile == LitePrefs.PROFILE_ZIRANMA -> " · 自然码"
                else -> " · 小鹤"
            }
            ToolbarTool.ONE_HANDED -> when (prefs.oneHandedMode) {
                LitePrefs.ONE_HANDED_LEFT -> " · 左手"
                LitePrefs.ONE_HANDED_RIGHT -> " · 右手"
                else -> " · 关"
            }
            else -> ""
        }

        val pill = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), 0, dp(14), 0)
            background = GradientDrawable().apply {
                cornerRadius = 24f * density
                setColor(palette.keyNormalBg)
            }
            alpha = if (tool == draggingTool) 0.35f else 1f
            isClickable = true
            isFocusable = true
        }

        val icon = ImageView(context).apply {
            setImageResource(tool.iconRes)
            setColorFilter(palette.keyText)
        }
        pill.addView(icon, LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(10) })

        val title = TextView(context).apply {
            text = tool.label + statusSuffix
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(palette.keyText)
            maxLines = 1
        }
        pill.addView(title, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))

        if (tool.hasChevron) {
            val chevron = ImageView(context).apply {
                setImageResource(R.drawable.ic_toolbar_chevron_right)
                setColorFilter(palette.toolbarIcon)
            }
            pill.addView(chevron, LayoutParams(dp(18), dp(18)))
        }

        if (editMode) {
            val slopPx = 6f * density
            var downRawX = 0f
            var downRawY = 0f
            var dragging = false
            pill.setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        v.parent?.requestDisallowInterceptTouchEvent(true)
                        downRawX = event.rawX
                        downRawY = event.rawY
                        dragging = false
                        true
                    }

                    MotionEvent.ACTION_MOVE -> {
                        v.parent?.requestDisallowInterceptTouchEvent(true)
                        if (!dragging && hypot(event.rawX - downRawX, event.rawY - downRawY) > slopPx) {
                            dragging = true
                            listener?.onStartDragFromDrawer(tool, event.rawX, event.rawY)
                        }
                        if (dragging) {
                            listener?.onDragMove(event.rawX, event.rawY)
                        }
                        true
                    }

                    MotionEvent.ACTION_UP -> {
                        v.parent?.requestDisallowInterceptTouchEvent(false)
                        if (dragging) {
                            listener?.onDragEnd(event.rawX, event.rawY, cancelled = false)
                            dragging = false
                        }
                        true
                    }

                    MotionEvent.ACTION_CANCEL -> {
                        v.parent?.requestDisallowInterceptTouchEvent(false)
                        if (dragging) {
                            listener?.onDragEnd(event.rawX, event.rawY, cancelled = true)
                            dragging = false
                        }
                        true
                    }

                    else -> false
                }
            }
        } else {
            pill.setOnClickListener {
                feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
                listener?.onDrawerToolClick(tool)
            }
        }
        return pill
    }
}
