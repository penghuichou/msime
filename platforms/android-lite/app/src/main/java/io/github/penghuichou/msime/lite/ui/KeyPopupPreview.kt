package io.github.penghuichou.msime.lite.ui

import android.content.Context
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.PopupWindow
import android.widget.TextView
import io.github.penghuichou.msime.lite.theme.MonetPalette

/**
 * Gboard-style floating rounded key preview bubble shown immediately on ACTION_DOWN.
 */
class KeyPopupPreview(context: Context) {
    private val density = context.resources.displayMetrics.density
    private val labelView = TextView(context).apply {
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
        includeFontPadding = false
    }
    private val backgroundDrawable = GradientDrawable().apply {
        cornerRadius = 12f * density
    }
    private val popup = PopupWindow(labelView, (46 * density).toInt(), (56 * density).toInt(), false).apply {
        isTouchable = false
        isClippingEnabled = false
        elevation = 8f * density
    }

    fun applyPalette(palette: MonetPalette) {
        backgroundDrawable.setColor(palette.popupBg)
        labelView.background = backgroundDrawable
        labelView.setTextColor(palette.popupFg)
    }

    fun show(anchor: View, keyRect: RectF, text: String) {
        if (text.isEmpty() || anchor.windowToken == null) return
        labelView.text = text
        val widthPx = (keyRect.width() * 1.25f).toInt().coerceAtLeast((44 * density).toInt())
        val heightPx = (keyRect.height() * 1.15f).toInt().coerceAtLeast((54 * density).toInt())
        popup.width = widthPx
        popup.height = heightPx

        val loc = IntArray(2)
        anchor.getLocationInWindow(loc)
        val x = loc[0] + keyRect.centerX().toInt() - widthPx / 2
        val y = loc[1] + keyRect.top.toInt() - heightPx - (6 * density).toInt()

        if (popup.isShowing) {
            popup.update(x, y, widthPx, heightPx)
        } else {
            runCatching { popup.showAtLocation(anchor, Gravity.NO_GRAVITY, x, y) }
        }
    }

    fun dismiss() {
        if (popup.isShowing) {
            runCatching { popup.dismiss() }
        }
    }
}
