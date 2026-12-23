package io.github.penghuichou.msime.lite.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import io.github.penghuichou.msime.lite.R
import io.github.penghuichou.msime.lite.feedback.FeedbackManager
import io.github.penghuichou.msime.lite.prefs.LitePrefs
import io.github.penghuichou.msime.lite.theme.MonetPalette
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Pixel Gboard 风格功能抽屉（支持左右整页滑动翻页，每页固定 6 个功能，3 行 × 2 列）：
 * - 普通模式：每页 6 枚圆角胶囊按钮 + 底部居中分页指示点 + 右下角 [✎] 编辑按钮
 * - 编辑模式：支持左右翻页，支持抽屉内自由拖拽排序、拖到顶部 5 槽工具栏、以及把工具栏图标拖回抽屉互换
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

    private data class PillRefs(
        val pageIndex: Int,
        val container: LinearLayout,
        val icon: ImageView,
        val title: TextView,
        val chevron: ImageView?,
    )

    companion object {
        private const val ITEMS_PER_PAGE = 6
        private const val ROWS_PER_PAGE = 3
        private const val COLS_PER_PAGE = 2
        private const val EDIT_LONG_PRESS_MS = 180L
        private const val EDGE_FLIP_DELAY_MS = 450L
    }

    var listener: Listener? = null

    private val density = context.resources.displayMetrics.density
    private var palette = MonetPalette.resolve(context)
    private var editMode = false
    private var pinnedTools: List<ToolbarTool> = ToolbarTool.DEFAULT_PINNED
    private var drawerTools: List<ToolbarTool> = ToolbarTool.sanitizeDrawerOrder(emptyList(), ToolbarTool.DEFAULT_PINNED)
    private var englishMode = false
    private var draggingTool: ToolbarTool? = null
    private var highlightedDrawerTool: ToolbarTool? = null
    private var currentPage = 0
    private var pageCount = 1
    private var edgeHoverDir = 0
    private var edgeHoverStartMs = 0L

    private val pillViewsByTool = LinkedHashMap<ToolbarTool, PillRefs>()

    private val hintText = TextView(context).apply {
        text = "按住并拖动即可自定义"
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setPadding(0, dp(2), 0, dp(4))
        visibility = View.GONE
    }

    private val pagesContainer = LinearLayout(context).apply {
        orientation = HORIZONTAL
    }

    private val pager = SnapHorizontalPager(context).apply {
        isHorizontalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
        isFillViewport = false
        addView(
            pagesContainer,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        onPageChanged = { newPage ->
            if (currentPage != newPage) {
                currentPage = newPage
                renderPageDots()
            }
        }
    }

    private val dotsRow = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER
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

    private val footerContainer = FrameLayout(context).apply {
        setPadding(dp(10), dp(4), dp(10), dp(4))
        clipToPadding = false
        clipChildren = false
    }

    init {
        orientation = VERTICAL
        setPadding(dp(8), dp(4), dp(8), dp(2))
        clipToPadding = false
        clipChildren = false

        addView(hintText, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(pager, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        footerContainer.addView(
            dotsRow,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        )
        footerContainer.addView(
            editBtn,
            FrameLayout.LayoutParams(dp(54), dp(32), Gravity.END or Gravity.CENTER_VERTICAL)
        )
        // 高度 44dp - 上下 4dp 内边距 = 36dp，给 32dp 胶囊描边留足上下余量，彻底避免描边被裁切
        addView(footerContainer, LayoutParams(LayoutParams.MATCH_PARENT, dp(44)))

        applyPalette(palette)
    }

    private fun dp(v: Int): Int = (v * density).toInt()

    fun applyPalette(newPalette: MonetPalette) {
        palette = newPalette
        setBackgroundColor(newPalette.keyboardBg)
        hintText.setTextColor(newPalette.keyText)
        editBtn.setColorFilter(newPalette.keyText)
        editBtn.background = GradientDrawable().apply {
            cornerRadius = 16f * density
            setColor(Color.TRANSPARENT)
            setStroke(
                (1.5f * density).toInt().coerceAtLeast(2),
                ColorUtils.setAlphaComponent(newPalette.keyText, 130)
            )
        }
        render()
    }

    fun refresh(
        pinned: List<ToolbarTool>,
        drawerOrder: List<ToolbarTool>,
        isEditMode: Boolean,
        isEnglishMode: Boolean,
    ) {
        pinnedTools = pinned
        drawerTools = drawerOrder
        editMode = isEditMode
        englishMode = isEnglishMode
        draggingTool = null
        highlightedDrawerTool = null
        edgeHoverDir = 0
        render()
    }

    /**
     * 仅就地更新现有胶囊的透明度与高亮状态，严禁在拖拽触摸期间调用 render()/removeAllViews()，
     * 否则正在接收触摸事件的视图会被瞬间从视图树移除，导致手势中断甚至进程崩溃。
     */
    fun setDraggingTool(tool: ToolbarTool?) {
        if (draggingTool == tool) return
        draggingTool = tool
        if (tool == null) {
            edgeHoverDir = 0
        }
        updateAllPillVisuals()
    }

    fun setHighlightedDrawerTool(tool: ToolbarTool?) {
        if (highlightedDrawerTool == tool) return
        highlightedDrawerTool = tool
        updateAllPillVisuals()
    }

    fun getDrawerBoundsOnScreen(): Rect {
        val loc = IntArray(2)
        pager.getLocationOnScreen(loc)
        return Rect(loc[0], loc[1], loc[0] + pager.width, loc[1] + pager.height)
    }

    /** 查找手指当前悬停在当前页的哪枚抽屉胶囊上（支持抽屉内排序与工具栏→抽屉互换） */
    fun findHoveredDrawerTool(rawX: Float, rawY: Float): ToolbarTool? {
        val loc = IntArray(2)
        for ((tool, refs) in pillViewsByTool) {
            if (refs.pageIndex != currentPage) continue
            val v = refs.container
            if (!v.isAttachedToWindow || v.width <= 0 || v.height <= 0) continue
            v.getLocationOnScreen(loc)
            if (rawX >= loc[0] && rawX <= loc[0] + v.width && rawY >= loc[1] && rawY <= loc[1] + v.height) {
                return tool
            }
        }
        return null
    }

    /** 拖拽过程中手指贴近抽屉左右边缘并停留约 450ms 时自动翻页，支持跨页排序 */
    fun maybeAutoFlipPageForDrag(rawX: Float, rawY: Float): Boolean {
        if (pageCount <= 1) return false
        val bounds = getDrawerBoundsOnScreen()
        if (rawY < bounds.top || rawY > bounds.bottom) {
            edgeHoverDir = 0
            return false
        }
        val edgeZonePx = dp(28)
        val dir = when {
            rawX <= bounds.left + edgeZonePx && currentPage > 0 -> -1
            rawX >= bounds.right - edgeZonePx && currentPage < pageCount - 1 -> 1
            else -> 0
        }
        if (dir == 0) {
            edgeHoverDir = 0
            return false
        }
        val now = SystemClock.uptimeMillis()
        if (dir != edgeHoverDir) {
            edgeHoverDir = dir
            edgeHoverStartMs = now
            return false
        }
        if (now - edgeHoverStartMs >= EDGE_FLIP_DELAY_MS) {
            edgeHoverStartMs = now
            pager.snapToPage(currentPage + dir, animated = true)
            return true
        }
        return false
    }

    private fun stylePill(tool: ToolbarTool, refs: PillRefs) {
        val isDragging = tool == draggingTool
        val isDropTarget = tool == highlightedDrawerTool && !isDragging
        refs.container.alpha = if (isDragging) 0.35f else 1f
        refs.container.background = GradientDrawable().apply {
            cornerRadius = 24f * density
            setColor(if (isDropTarget) palette.chipActiveBg else palette.keyNormalBg)
            if (isDropTarget) {
                setStroke((1.5f * density).toInt().coerceAtLeast(1), palette.candidateFirstText)
            }
        }
        val fg = if (isDropTarget) palette.chipActiveFg else palette.keyText
        refs.icon.setColorFilter(fg)
        refs.title.setTextColor(fg)
        refs.chevron?.setColorFilter(if (isDropTarget) palette.chipActiveFg else palette.toolbarIcon)
    }

    private fun updateAllPillVisuals() {
        for ((tool, refs) in pillViewsByTool) {
            stylePill(tool, refs)
        }
    }

    private fun render() {
        hintText.visibility = if (editMode) View.VISIBLE else View.GONE
        editBtn.visibility = if (editMode) View.GONE else View.VISIBLE

        pager.background = if (editMode) {
            GradientDrawable().apply {
                cornerRadius = 22f * density
                setColor(Color.TRANSPARENT)
                setStroke(
                    (1.5f * density).toInt().coerceAtLeast(1),
                    ColorUtils.setAlphaComponent(palette.keyText, 130)
                )
            }
        } else {
            null
        }
        val trayPad = if (editMode) dp(6) else dp(2)
        pager.setPadding(trayPad, trayPad, trayPad, trayPad)

        val unpinned = drawerTools.filter { it !in pinnedTools }
        val chunks = if (unpinned.isEmpty()) {
            listOf(emptyList())
        } else {
            unpinned.chunked(ITEMS_PER_PAGE)
        }
        pageCount = chunks.size
        currentPage = currentPage.coerceIn(0, pageCount - 1)

        pagesContainer.removeAllViews()
        pillViewsByTool.clear()
        val viewportW = pager.viewportWidth()
        val viewportH = pager.viewportHeight()

        chunks.forEachIndexed { pageIdx, pageTools ->
            val pageView = buildPageGrid(pageIdx, pageTools)
            val lp = LayoutParams(
                if (viewportW > 0) viewportW else LayoutParams.MATCH_PARENT,
                if (viewportH > 0) viewportH else LayoutParams.MATCH_PARENT
            )
            pagesContainer.addView(pageView, lp)
        }

        pager.syncPages(pageCount, currentPage)
        footerContainer.visibility = if (!editMode || pageCount > 1) View.VISIBLE else View.GONE
        renderPageDots()
    }

    private fun buildPageGrid(pageIdx: Int, pageTools: List<ToolbarTool>): LinearLayout {
        val pageCol = LinearLayout(context).apply {
            orientation = VERTICAL
        }
        for (rowIdx in 0 until ROWS_PER_PAGE) {
            val row = LinearLayout(context).apply {
                orientation = HORIZONTAL
            }
            for (colIdx in 0 until COLS_PER_PAGE) {
                val idx = rowIdx * COLS_PER_PAGE + colIdx
                val cellLp = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply {
                    setMargins(dp(4), dp(4), dp(4), dp(4))
                }
                if (idx < pageTools.size) {
                    row.addView(buildToolPill(pageIdx, pageTools[idx]), cellLp)
                } else {
                    row.addView(View(context), cellLp)
                }
            }
            pageCol.addView(row, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        }
        return pageCol
    }

    private fun renderPageDots() {
        dotsRow.removeAllViews()
        if (pageCount <= 1) {
            dotsRow.visibility = View.GONE
            return
        }
        dotsRow.visibility = View.VISIBLE
        for (i in 0 until pageCount) {
            val active = i == currentPage
            val dot = View(context).apply {
                background = GradientDrawable().apply {
                    cornerRadius = 3f * density
                    setColor(
                        if (active) {
                            palette.candidateFirstText
                        } else {
                            ColorUtils.setAlphaComponent(palette.toolbarIcon, 95)
                        }
                    )
                }
                setOnClickListener {
                    feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
                    pager.snapToPage(i, animated = true)
                }
            }
            val w = if (active) dp(16) else dp(6)
            dotsRow.addView(
                dot,
                LayoutParams(w, dp(6)).apply {
                    marginStart = dp(3)
                    marginEnd = dp(3)
                }
            )
        }
    }

    private fun buildToolPill(pageIdx: Int, tool: ToolbarTool): LinearLayout {
        val statusSuffix = when (tool) {
            ToolbarTool.DIRECT_HELPCODE -> if (prefs.helpcodeEnabled && prefs.directHelpcode) " · 开" else " · 关"
            ToolbarTool.COMMA_NARROW -> if (prefs.helpcodeEnabled && prefs.directHelpcode && prefs.commaNarrowing) " · 开" else " · 关"
            ToolbarTool.LANG_TOGGLE -> if (englishMode) " · En" else " · 中"
            ToolbarTool.TRADITIONAL -> if (prefs.traditionalChinese) " · 繁" else " · 简"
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
            setPadding(dp(14), 0, dp(12), 0)
            isClickable = true
            isFocusable = true
        }

        val icon = ImageView(context).apply {
            setImageResource(tool.iconRes)
        }
        pill.addView(icon, LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(9) })

        val title = TextView(context).apply {
            text = tool.label + statusSuffix
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            includeFontPadding = false
        }
        pill.addView(title, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))

        val chevron = if (tool.hasChevron) {
            ImageView(context).apply {
                setImageResource(R.drawable.ic_toolbar_chevron_right)
            }.also {
                pill.addView(it, LayoutParams(dp(16), dp(16)))
            }
        } else {
            null
        }

        val refs = PillRefs(pageIdx, pill, icon, title, chevron)
        pillViewsByTool[tool] = refs
        stylePill(tool, refs)

        if (editMode) {
            val slopPx = 8f * density
            var downRawX = 0f
            var downRawY = 0f
            var dragging = false
            var yieldedToPager = false
            var longPressRunnable: Runnable? = null

            pill.setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downRawX = event.rawX
                        downRawY = event.rawY
                        dragging = false
                        yieldedToPager = false
                        longPressRunnable?.let { v.removeCallbacks(it) }
                        val r = Runnable {
                            if (!dragging && !yieldedToPager && v.isAttachedToWindow) {
                                dragging = true
                                v.parent?.requestDisallowInterceptTouchEvent(true)
                                listener?.onStartDragFromDrawer(tool, downRawX, downRawY)
                            }
                        }
                        longPressRunnable = r
                        v.postDelayed(r, EDIT_LONG_PRESS_MS)
                        true
                    }

                    MotionEvent.ACTION_MOVE -> {
                        if (yieldedToPager) return@setOnTouchListener false
                        val dx = event.rawX - downRawX
                        val dy = event.rawY - downRawY
                        if (!dragging && hypot(dx, dy) > slopPx) {
                            longPressRunnable?.let { v.removeCallbacks(it) }
                            // 编辑模式下横向轻扫优先翻页；长按或纵向拖动则抓起胶囊排序/拖到工具栏
                            if (pageCount > 1 && abs(dx) > abs(dy) * 1.15f) {
                                yieldedToPager = true
                                v.parent?.requestDisallowInterceptTouchEvent(false)
                                return@setOnTouchListener false
                            }
                            dragging = true
                            v.parent?.requestDisallowInterceptTouchEvent(true)
                            listener?.onStartDragFromDrawer(tool, event.rawX, event.rawY)
                        }
                        if (dragging) {
                            v.parent?.requestDisallowInterceptTouchEvent(true)
                            listener?.onDragMove(event.rawX, event.rawY)
                            true
                        } else {
                            true
                        }
                    }

                    MotionEvent.ACTION_UP -> {
                        longPressRunnable?.let { v.removeCallbacks(it) }
                        v.parent?.requestDisallowInterceptTouchEvent(false)
                        if (dragging) {
                            listener?.onDragEnd(event.rawX, event.rawY, cancelled = false)
                            dragging = false
                        }
                        !yieldedToPager
                    }

                    MotionEvent.ACTION_CANCEL -> {
                        longPressRunnable?.let { v.removeCallbacks(it) }
                        v.parent?.requestDisallowInterceptTouchEvent(false)
                        if (dragging) {
                            listener?.onDragEnd(event.rawX, event.rawY, cancelled = true)
                            dragging = false
                        }
                        false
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

    /**
     * 零依赖横向整页吸附滚动容器：支持手势轻扫翻页与精确页宽对齐。
     */
    private class SnapHorizontalPager(context: Context) : HorizontalScrollView(context) {
        var onPageChanged: ((Int) -> Unit)? = null

        private var totalPages = 1
        private var activePage = 0
        private var downX = 0f
        private var lastFlingHandled = false

        fun viewportWidth(): Int = (width - paddingLeft - paddingRight).coerceAtLeast(0)
        fun viewportHeight(): Int = (height - paddingTop - paddingBottom).coerceAtLeast(0)

        fun syncPages(count: Int, page: Int) {
            totalPages = count.coerceAtLeast(1)
            activePage = page.coerceIn(0, totalPages - 1)
            applyChildPageDimensions(viewportWidth(), viewportHeight())
            requestLayout()
            post { snapToPage(activePage, animated = false) }
        }

        fun snapToPage(target: Int, animated: Boolean) {
            val clamped = target.coerceIn(0, totalPages - 1)
            activePage = clamped
            val pw = viewportWidth()
            if (pw > 0) {
                val targetX = clamped * pw
                if (animated) {
                    smoothScrollTo(targetX, 0)
                } else {
                    scrollTo(targetX, 0)
                }
            }
            onPageChanged?.invoke(clamped)
        }

        private fun applyChildPageDimensions(pw: Int, ph: Int) {
            if (pw <= 0 || ph <= 0) return
            val container = getChildAt(0) as? ViewGroup ?: return
            for (i in 0 until container.childCount) {
                val child = container.getChildAt(i)
                val lp = child.layoutParams
                if (lp.width != pw || lp.height != ph) {
                    lp.width = pw
                    lp.height = ph
                    child.layoutParams = lp
                }
            }
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            // 在 super.onMeasure 前直接写入每页精确像素宽高，避免 HorizontalScrollView 的 UNSPECIFIED 水平测量导致页宽塌缩露边
            val pw = (MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight).coerceAtLeast(0)
            val ph = (MeasureSpec.getSize(heightMeasureSpec) - paddingTop - paddingBottom).coerceAtLeast(0)
            applyChildPageDimensions(pw, ph)
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            post {
                applyChildPageDimensions(viewportWidth(), viewportHeight())
                requestLayout()
                snapToPage(activePage, animated = false)
            }
        }

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
            if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
                downX = ev.x
                lastFlingHandled = false
            }
            return super.onInterceptTouchEvent(ev)
        }

        override fun fling(velocityX: Int) {
            if (totalPages <= 1) return
            val pw = viewportWidth()
            if (pw <= 0) return
            val threshold = 420
            val next = when {
                velocityX > threshold -> activePage + 1
                velocityX < -threshold -> activePage - 1
                else -> (scrollX.toFloat() / pw).roundToInt()
            }
            lastFlingHandled = true
            snapToPage(next, animated = true)
        }

        override fun onTouchEvent(ev: MotionEvent): Boolean {
            if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
                downX = ev.x
                lastFlingHandled = false
            }
            val handled = super.onTouchEvent(ev)
            if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
                if (!lastFlingHandled && totalPages > 1) {
                    val pw = viewportWidth()
                    if (pw > 0) {
                        val deltaX = ev.x - downX
                        val swipeStep = pw * 0.22f
                        val next = when {
                            deltaX < -swipeStep -> activePage + 1
                            deltaX > swipeStep -> activePage - 1
                            else -> (scrollX.toFloat() / pw).roundToInt()
                        }
                        snapToPage(next, animated = true)
                    }
                }
                lastFlingHandled = false
            }
            return handled
        }
    }
}
