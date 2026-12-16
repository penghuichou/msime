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
 * Resolves Pixel Gboard-faithful Material You (Monet) dynamic color tokens on Android 12+,
 * automatically following system wallpaper and dark/light mode.
 */
data class MonetPalette(
    val isDark: Boolean,
    val keyboardBg: Int,
    val keyNormalBg: Int,
    val keyNormalPressedBg: Int,
    val keyFnBg: Int,
    val keyFnPressedBg: Int,
    val keyPillBg: Int,
    val keyPillPressedBg: Int,
    val keyPillFg: Int,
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
    val settingsBg: Int,
    val settingsCardBg: Int,
    val settingsTitle: Int,
    val settingsSubtitle: Int,
    val settingsIcon: Int,
) {
    companion object {
        fun resolve(baseContext: Context): MonetPalette {
            val themed = DynamicColors.wrapContextIfAvailable(
                ContextThemeWrapper(baseContext, R.style.Theme_MsimeLite)
            )
            val nightMask = baseContext.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            val isDark = nightMask == Configuration.UI_MODE_NIGHT_YES

            val surface = MaterialColors.getColor(
                themed,
                com.google.android.material.R.attr.colorSurface,
                if (isDark) Color.parseColor("#131314") else Color.parseColor("#F7F9FC")
            )
            val surfaceContainerLow = MaterialColors.getColor(
                themed,
                com.google.android.material.R.attr.colorSurfaceContainerLow,
                if (isDark) Color.parseColor("#1B1C1E") else Color.parseColor("#F1F4F9")
            )
            val surfaceContainer = MaterialColors.getColor(
                themed,
                com.google.android.material.R.attr.colorSurfaceContainer,
                if (isDark) Color.parseColor("#202124") else Color.parseColor("#EAEFF6")
            )
            val surfaceLowest = MaterialColors.getColor(
                themed,
                com.google.android.material.R.attr.colorSurfaceContainerLowest,
                if (isDark) Color.parseColor("#0F1012") else Color.parseColor("#FFFFFF")
            )
            val surfaceHigh = MaterialColors.getColor(
                themed,
                com.google.android.material.R.attr.colorSurfaceContainerHigh,
                if (isDark) Color.parseColor("#2D2F33") else Color.parseColor("#E2E8F0")
            )
            val surfaceHighest = MaterialColors.getColor(
                themed,
                com.google.android.material.R.attr.colorSurfaceContainerHighest,
                if (isDark) Color.parseColor("#383B40") else Color.parseColor("#D6DFEB")
            )
            val secondaryContainer = MaterialColors.getColor(
                themed,
                com.google.android.material.R.attr.colorSecondaryContainer,
                if (isDark) Color.parseColor("#3B424D") else Color.parseColor("#D3E3FD")
            )
            val onSecondaryContainer = MaterialColors.getColor(
                themed,
                com.google.android.material.R.attr.colorOnSecondaryContainer,
                if (isDark) Color.parseColor("#E3E8F0") else Color.parseColor("#041E49")
            )
            val primaryContainer = MaterialColors.getColor(
                themed,
                com.google.android.material.R.attr.colorPrimaryContainer,
                if (isDark) Color.parseColor("#3C4759") else Color.parseColor("#C2E7FF")
            )
            val onPrimaryContainer = MaterialColors.getColor(
                themed,
                com.google.android.material.R.attr.colorOnPrimaryContainer,
                if (isDark) Color.parseColor("#E2ECF8") else Color.parseColor("#001D35")
            )
            val primary = MaterialColors.getColor(
                themed,
                androidx.appcompat.R.attr.colorPrimary,
                if (isDark) Color.parseColor("#A8C7FA") else Color.parseColor("#0B57D0")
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

            // Pixel Gboard dark & light tonal hierarchy:
            // Crisp separation between deep Monet canvas and elevated keycaps + high-clarity key text.
            val kbBg = if (isDark) {
                ColorUtils.blendARGB(surfaceLowest, surfaceContainerLow, 0.55f)
            } else {
                surfaceContainer
            }
            val keyNormal = if (isDark) {
                ColorUtils.blendARGB(surfaceHigh, surfaceHighest, 0.42f)
            } else {
                surfaceLowest
            }
            val keyNormalPressed = if (isDark) {
                ColorUtils.blendARGB(surfaceHighest, onSurface, 0.20f)
            } else {
                ColorUtils.blendARGB(surfaceLowest, primary, 0.14f)
            }
            val keyFn = if (isDark) {
                ColorUtils.blendARGB(surfaceContainer, secondaryContainer, 0.42f)
            } else {
                secondaryContainer
            }
            val keyFnPressed = ColorUtils.blendARGB(keyFn, onSurface, 0.18f)

            val keyPill = if (isDark) {
                ColorUtils.blendARGB(surfaceHighest, secondaryContainer, 0.48f)
            } else {
                secondaryContainer
            }
            val keyPillPressed = ColorUtils.blendARGB(keyPill, onSecondaryContainer, 0.18f)

            val keyEnter = if (isDark) {
                ColorUtils.blendARGB(surfaceHighest, primaryContainer, 0.55f)
            } else {
                primaryContainer
            }
            val keyEnterPressed = ColorUtils.blendARGB(keyEnter, onPrimaryContainer, 0.20f)

            val crispKeyText = if (isDark) {
                ColorUtils.blendARGB(onSurface, Color.WHITE, 0.35f)
            } else {
                onSurface
            }

            return MonetPalette(
                isDark = isDark,
                keyboardBg = kbBg,
                keyNormalBg = keyNormal,
                keyNormalPressedBg = keyNormalPressed,
                keyFnBg = keyFn,
                keyFnPressedBg = keyFnPressed,
                keyPillBg = keyPill,
                keyPillPressedBg = keyPillPressed,
                keyPillFg = crispKeyText,
                keyEnterBg = keyEnter,
                keyEnterPressedBg = keyEnterPressed,
                keyEnterFg = if (isDark) crispKeyText else onPrimaryContainer,
                keyText = crispKeyText,
                keyHintText = ColorUtils.setAlphaComponent(onSurfaceVariant, 205),
                toolbarIcon = onSurfaceVariant,
                candidateText = onSurface,
                candidateFirstText = primary,
                candidateAnnotationText = ColorUtils.setAlphaComponent(onSurfaceVariant, 185),
                chipActiveBg = secondaryContainer,
                chipActiveFg = onSecondaryContainer,
                chipInactiveBg = ColorUtils.setAlphaComponent(surfaceHighest, 145),
                chipInactiveFg = onSurfaceVariant,
                popupBg = secondaryContainer,
                popupFg = onSecondaryContainer,
                divider = ColorUtils.setAlphaComponent(onSurfaceVariant, 42),
                settingsBg = surface,
                settingsCardBg = surfaceContainer,
                settingsTitle = onSurface,
                settingsSubtitle = onSurfaceVariant,
                settingsIcon = onSurfaceVariant,
            )
        }
    }
}
