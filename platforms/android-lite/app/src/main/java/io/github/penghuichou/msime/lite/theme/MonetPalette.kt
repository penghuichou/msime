package io.github.penghuichou.msime.lite.theme

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.view.ContextThemeWrapper
import androidx.core.graphics.ColorUtils
import com.google.android.material.color.DynamicColors
import com.google.android.material.color.MaterialColors
import io.github.penghuichou.msime.lite.R

/**
 * Resolves Gboard-aligned Material You (Monet) dynamic color tokens on Android 12+,
 * with a clean Material 3 fallback on Android 9-11. Automatically adapts to dark/light mode
 * and wallpaper changes.
 */
data class MonetPalette(
    val isDark: Boolean,
    val keyboardBg: Int,
    val keyNormalBg: Int,
    val keyNormalPressedBg: Int,
    val keyFnBg: Int,
    val keyFnPressedBg: Int,
    val keyEnterBg: Int,
    val keyEnterPressedBg: Int,
    val keyEnterFg: Int,
    val keyText: Int,
    val keyHintText: Int,
    val toolbarIcon: Int,
    val candidateText: Int,
    val candidateFirstText: Int,
    val candidateAnnotationText: Int,
    val chipActiveBg: Int,
    val chipActiveFg: Int,
    val chipInactiveBg: Int,
    val chipInactiveFg: Int,
    val popupBg: Int,
    val popupFg: Int,
    val divider: Int,
) {
    companion object {
        fun resolve(baseContext: Context): MonetPalette {
            val themed = DynamicColors.wrapContextIfAvailable(
                ContextThemeWrapper(baseContext, R.style.Theme_MsimeLite)
            )
            val nightMask = baseContext.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            val isDark = nightMask == Configuration.UI_MODE_NIGHT_YES

            val surfaceContainer = MaterialColors.getColor(
                themed,
                com.google.android.material.R.attr.colorSurfaceContainer,
                if (isDark) Color.parseColor("#1D1F22") else Color.parseColor("#EFF2F7")
            )
            val surfaceLowest = MaterialColors.getColor(
                themed,
                com.google.android.material.R.attr.colorSurfaceContainerLowest,
                if (isDark) Color.parseColor("#121316") else Color.parseColor("#FFFFFF")
            )
            val surfaceHigh = MaterialColors.getColor(
                themed,
                com.google.android.material.R.attr.colorSurfaceContainerHigh,
                if (isDark) Color.parseColor("#2B2E33") else Color.parseColor("#E3E8F0")
            )
            val surfaceHighest = MaterialColors.getColor(
                themed,
                com.google.android.material.R.attr.colorSurfaceContainerHighest,
                if (isDark) Color.parseColor("#363A40") else Color.parseColor("#D8DFE9")
            )
            val secondaryContainer = MaterialColors.getColor(
                themed,
                com.google.android.material.R.attr.colorSecondaryContainer,
                if (isDark) Color.parseColor("#394452") else Color.parseColor("#D6E3F5")
            )
            val onSecondaryContainer = MaterialColors.getColor(
                themed,
                com.google.android.material.R.attr.colorOnSecondaryContainer,
                if (isDark) Color.parseColor("#E1EBF8") else Color.parseColor("#162A42")
            )
            val primary = MaterialColors.getColor(
                themed,
                androidx.appcompat.R.attr.colorPrimary,
                if (isDark) Color.parseColor("#A8C7FA") else Color.parseColor("#0B57D0")
            )
            val onPrimary = MaterialColors.getColor(
                themed,
                com.google.android.material.R.attr.colorOnPrimary,
                if (isDark) Color.parseColor("#062E6F") else Color.parseColor("#FFFFFF")
            )
            val onSurface = MaterialColors.getColor(
                themed,
                com.google.android.material.R.attr.colorOnSurface,
                if (isDark) Color.parseColor("#E8EAED") else Color.parseColor("#1F1F1F")
            )
            val onSurfaceVariant = MaterialColors.getColor(
                themed,
                com.google.android.material.R.attr.colorOnSurfaceVariant,
                if (isDark) Color.parseColor("#AEB4BE") else Color.parseColor("#5E636B")
            )

            // Gboard Material You color mapping:
            // Light mode: crisp white keys on tinted Monet container; tinted modifier keys; primary pill Enter.
            // Dark mode: elevated neutral keys on dark Monet container; deeper tinted modifiers; primary pill Enter.
            val keyNormal = if (isDark) surfaceHigh else surfaceLowest
            val keyNormalPressed = if (isDark) {
                ColorUtils.blendARGB(surfaceHighest, onSurface, 0.14f)
            } else {
                ColorUtils.blendARGB(surfaceLowest, primary, 0.14f)
            }
            val keyFn = secondaryContainer
            val keyFnPressed = ColorUtils.blendARGB(secondaryContainer, onSecondaryContainer, 0.18f)
            val keyEnterPressed = ColorUtils.blendARGB(primary, onPrimary, 0.18f)

            return MonetPalette(
                isDark = isDark,
                keyboardBg = surfaceContainer,
                keyNormalBg = keyNormal,
                keyNormalPressedBg = keyNormalPressed,
                keyFnBg = keyFn,
                keyFnPressedBg = keyFnPressed,
                keyEnterBg = primary,
                keyEnterPressedBg = keyEnterPressed,
                keyEnterFg = onPrimary,
                keyText = onSurface,
                keyHintText = ColorUtils.setAlphaComponent(onSurfaceVariant, 175),
                toolbarIcon = onSurfaceVariant,
                candidateText = onSurface,
                candidateFirstText = primary,
                candidateAnnotationText = ColorUtils.setAlphaComponent(onSurfaceVariant, 185),
                chipActiveBg = secondaryContainer,
                chipActiveFg = onSecondaryContainer,
                chipInactiveBg = ColorUtils.setAlphaComponent(surfaceHighest, 150),
                chipInactiveFg = onSurfaceVariant,
                popupBg = secondaryContainer,
                popupFg = onSecondaryContainer,
                divider = ColorUtils.setAlphaComponent(onSurfaceVariant, 45),
            )
        }
    }
}
