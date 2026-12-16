package io.github.penghuichou.msime.lite.ui

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.github.penghuichou.msime.lite.feedback.FeedbackManager
import io.github.penghuichou.msime.lite.prefs.LitePrefs
import io.github.penghuichou.msime.lite.theme.MonetPalette

/**
 * Fixed-height local clipboard history panel matching Gboard's Monet card grid.
 */
class ClipboardPanelView(
    context: Context,
    private val prefs: LitePrefs,
    private val feedback: FeedbackManager,
) : LinearLayout(context) {

    interface Listener {
        fun onPasteText(text: String)
        fun onCloseClipboard()
    }

    var listener: Listener? = null

    private val density = context.resources.displayMetrics.density
    private var palette = MonetPalette.resolve(context)

    private val titleView = TextView(context).apply {
        text = "剪贴板"
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private val clearBtn = TextView(context).apply {
        text = "清空"
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
        setPadding(dp(12), dp(4), dp(12), dp(4))
        setOnClickListener {
            feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
            prefs.clearClipboardHistory()
            refresh()
        }
    }

    private val backBtn = TextView(context).apply {
        text = "返回"
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setPadding(dp(14), dp(4), dp(14), dp(4))
        setOnClickListener {
            feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
            listener?.onCloseClipboard()
        }
    }

    private val emptyView = TextView(context).apply {
        text = "暂无剪贴板记录\n复制文本后会自动出现在这里"
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
        visibility = View.GONE
    }

    private val grid = GridLayout(context).apply {
        columnCount = 2
        setPadding(dp(8), dp(4), dp(8), dp(8))
    }

    private val scrollView = ScrollView(context).apply {
        overScrollMode = OVER_SCROLL_NEVER
        addView(grid, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    init {
        orientation = VERTICAL
        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(4), dp(10), dp(4))
        }
        header.addView(backBtn, LayoutParams(LayoutParams.WRAP_CONTENT, dp(32)).apply { marginEnd = dp(10) })
        header.addView(titleView, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        header.addView(clearBtn, LayoutParams(LayoutParams.WRAP_CONTENT, dp(30)))
        addView(header, LayoutParams(LayoutParams.MATCH_PARENT, dp(42)))

        addView(emptyView, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        addView(scrollView, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        applyPalette(palette)
    }

    private fun dp(v: Int): Int = (v * density).toInt()

    fun applyPalette(newPalette: MonetPalette) {
        palette = newPalette
        setBackgroundColor(newPalette.keyboardBg)
        titleView.setTextColor(newPalette.keyText)
        emptyView.setTextColor(newPalette.toolbarIcon)

        backBtn.background = GradientDrawable().apply {
            cornerRadius = 16f * density
            setColor(newPalette.keyPillBg)
        }
        backBtn.setTextColor(newPalette.keyPillFg)

        clearBtn.background = GradientDrawable().apply {
            cornerRadius = 15f * density
            setColor(newPalette.chipInactiveBg)
        }
        clearBtn.setTextColor(newPalette.chipInactiveFg)

        refresh()
    }

    fun refresh() {
        val items = prefs.getClipboardHistory()
        grid.removeAllViews()
        if (items.isEmpty()) {
            emptyView.visibility = View.VISIBLE
            scrollView.visibility = View.GONE
            return
        }
        emptyView.visibility = View.GONE
        scrollView.visibility = View.VISIBLE
        scrollView.scrollTo(0, 0)

        for (text in items) {
            val card = TextView(context).apply {
                this.text = text
                maxLines = 3
                ellipsize = TextUtils.TruncateAt.END
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                setTextColor(palette.keyText)
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = GradientDrawable().apply {
                    cornerRadius = 12f * density
                    setColor(palette.keyNormalBg)
                }
                setOnClickListener {
                    feedback.performFeedback(FeedbackManager.KeyZone.LETTER)
                    listener?.onPasteText(text)
                }
            }
            val lp = GridLayout.LayoutParams().apply {
                width = 0
                height = ViewGroup.LayoutParams.WRAP_CONTENT
                columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                setMargins(dp(4), dp(4), dp(4), dp(4))
            }
            grid.addView(card, lp)
        }
    }
}
