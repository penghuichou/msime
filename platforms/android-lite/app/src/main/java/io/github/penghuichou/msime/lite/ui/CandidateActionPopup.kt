package io.github.penghuichou.msime.lite.ui

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import io.github.penghuichou.msime.lite.engine.CandidateItem
import io.github.penghuichou.msime.lite.theme.MonetPalette

/**
 * Compact floating action menu shown when long-pressing a candidate word:
 * - 置顶 (Pin to first slot)
 * - 删除 (Delete user phrase / hide dictionary phrase)
 * - 首字 (Commit first Han character only)
 */
class CandidateActionPopup(private val context: Context) {

    interface Listener {
        fun onPin(item: CandidateItem)
        fun onRemove(item: CandidateItem)
        fun onFirstChar(item: CandidateItem)
    }

    private val density = context.resources.displayMetrics.density
    private var popup: PopupWindow? = null

    private fun dp(v: Int): Int = (v * density).toInt()

    fun show(anchor: View, item: CandidateItem, palette: MonetPalette, listener: Listener) {
        dismiss()
        if (anchor.windowToken == null || !anchor.isAttachedToWindow) return

        val bg = GradientDrawable().apply {
            cornerRadius = 18f * density
            setColor(if (palette.isDark) 0xFF2B2D31.toInt() else 0xFFFFFFFF.toInt())
            setStroke((1f * density).toInt().coerceAtLeast(1), ColorUtils.setAlphaComponent(palette.keyText, 48))
        }
        val fgColor = if (palette.isDark) 0xFFFFFFFF.toInt() else 0xFF1F1F1F.toInt()
        val divColor = ColorUtils.setAlphaComponent(fgColor, 42)

        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = bg
            setPadding(dp(6), dp(4), dp(6), dp(4))
        }

        fun addBtn(label: String, textColor: Int = fgColor, onClick: () -> Unit) {
            val tv = TextView(context).apply {
                text = label
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(textColor)
                setPadding(dp(14), dp(8), dp(14), dp(8))
                setOnClickListener {
                    dismiss()
                    onClick()
                }
            }
            row.addView(tv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }

        fun addDivider() {
            row.addView(
                View(context).apply { setBackgroundColor(divColor) },
                LinearLayout.LayoutParams(dp(1).coerceAtLeast(1), dp(18)).apply {
                    gravity = Gravity.CENTER_VERTICAL
                }
            )
        }

        addBtn("置顶") { listener.onPin(item) }
        addDivider()
        addBtn("删除", if (palette.isDark) 0xFFF28B82.toInt() else 0xFFC5221F.toInt()) { listener.onRemove(item) }
        if (item.word.codePointCount(0, item.word.length) > 1) {
            addDivider()
            addBtn("首字") { listener.onFirstChar(item) }
        }

        row.measure(
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val w = row.measuredWidth
        val h = row.measuredHeight

        val loc = IntArray(2)
        anchor.getLocationInWindow(loc)
        val screenW = context.resources.displayMetrics.widthPixels
        val x = (loc[0] + anchor.width / 2 - w / 2).coerceIn(dp(8), (screenW - w - dp(8)).coerceAtLeast(dp(8)))
        val y = (loc[1] - h - dp(6)).coerceAtLeast(dp(8))

        val pw = PopupWindow(row, w, h, false).apply {
            isTouchable = true
            isOutsideTouchable = true
            isClippingEnabled = false
            elevation = 10f * density
        }
        popup = pw
        runCatching { pw.showAtLocation(anchor, Gravity.NO_GRAVITY, x, y) }
    }

    fun dismiss() {
        popup?.let { pw ->
            if (pw.isShowing) runCatching { pw.dismiss() }
        }
        popup = null
    }
}
