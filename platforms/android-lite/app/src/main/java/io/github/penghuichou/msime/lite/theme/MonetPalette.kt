package io.github.penghuichou.msime.lite.theme

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.view.ContextThemeWrapper
import androidx.core.graphics.ColorUtils
import com.google.android.material.color.DynamicColors
import com.google.android.material.color.MaterialColors
import io.github.penghuichou.msime.lite.R
import io.github.penghuichou.msime.lite.prefs.LitePrefs

/**
 * Resolves Gboard-faithful themes:
 * - Material You (Monet) dynamic wallpaper colors with Follow System / Force Light / Force Dark
 * - Classic Google Blue & 8 curated solid color presets
 * - Custom user background image with configurable scrim dimness & keycap opacity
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
    val hasCustomBgImage: Boolean = false,
    val customBgScrimColor: Int = Color.TRANSPARENT,
) {
    companion object {
        fun resolve(baseContext: Context): MonetPalette {
            val prefs = LitePrefs(baseContext)
            val systemDark =
                (baseContext.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            val effectiveDark = when (prefs.themeDarkMode) {
                LitePrefs.DARK_MODE_LIGHT -> false
                LitePrefs.DARK_MODE_DARK -> true
                else -> systemDark
            }

            // Build Monet base (used for Settings UI and Monet / Custom Image presets)
            val monetBase = resolveMonetBase(baseContext, effectiveDark)

            val preset = prefs.themePreset
            if (preset == LitePrefs.THEME_MONET) {
                return monetBase
            }

            if (preset == LitePrefs.THEME_CUSTOM_IMAGE && LitePrefs.customBackgroundFile(baseContext).isFile) {
                val dimAlpha = (prefs.customBgDimPercent * 255 / 100).coerceIn(20, 225)
                val keyAlpha = (prefs.customBgKeyAlphaPercent * 255 / 100).coerceIn(60, 245)
                val scrimColor = Color.argb(dimAlpha, 0, 0, 0)
                val keyNormal = ColorUtils.setAlphaComponent(Color.parseColor("#2A2C30"), keyAlpha)
                val keyPressed = ColorUtils.setAlphaComponent(Color.parseColor("#474A52"), (keyAlpha + 30).coerceAtMost(250))
                val keyFn = ColorUtils.setAlphaComponent(Color.parseColor("#1D1F23"), (keyAlpha + 15).coerceAtMost(248))
                val keyEnter = ColorUtils.setAlphaComponent(monetBase.keyEnterBg, (keyAlpha + 35).coerceAtMost(250))
                return monetBase.copy(
                    isDark = true,
                    keyboardBg = Color.TRANSPARENT,
                    keyNormalBg = keyNormal,
                    keyNormalPressedBg = keyPressed,
                    keyFnBg = keyFn,
                    keyFnPressedBg = keyPressed,
                    keyPillBg = keyFn,
                    keyPillPressedBg = keyPressed,
                    keyPillFg = Color.WHITE,
                    keyEnterBg = keyEnter,
                    keyEnterPressedBg = keyPressed,
                    keyEnterFg = Color.WHITE,
                    keyText = Color.WHITE,
                    keyHintText = ColorUtils.setAlphaComponent(Color.WHITE, 200),
                    toolbarIcon = ColorUtils.setAlphaComponent(Color.WHITE, 225),
                    candidateText = Color.WHITE,
                    candidateFirstText = Color.parseColor("#A8C7FA"),
                    candidateAnnotationText = ColorUtils.setAlphaComponent(Color.WHITE, 180),
                    hasCustomBgImage = true,
                    customBgScrimColor = scrimColor,
                )
            }

            return when (preset) {
                LitePrefs.THEME_DEFAULT_BLUE -> buildPreset(
                    monetBase = monetBase,
                    isDark = effectiveDark,
                    kbBg = if (effectiveDark) "#1B1C1F" else "#ECEFF4",
                    keyNormal = if (effectiveDark) "#2F3136" else "#FFFFFF",
                    keyFn = if (effectiveDark) "#25272C" else "#D8E0EB",
                    enterBg = if (effectiveDark) "#4C8DF6" else "#1A73E8",
                    enterFg = "#FFFFFF",
                    accent = if (effectiveDark) "#8AB4F8" else "#1A73E8",
                )

                LitePrefs.THEME_PURE_LIGHT -> buildPreset(
                    monetBase = monetBase,
                    isDark = false,
                    kbBg = "#F5F6F8",
                    keyNormal = "#FFFFFF",
                    keyFn = "#E3E6EC",
                    enterBg = "#1A73E8",
                    enterFg = "#FFFFFF",
                    accent = "#1A73E8",
                )

                LitePrefs.THEME_AMOLED_DARK -> buildPreset(
                    monetBase = monetBase,
                    isDark = true,
                    kbBg = "#000000",
                    keyNormal = "#1C1D20",
                    keyFn = "#121316",
                    enterBg = "#3B5BDB",
                    enterFg = "#FFFFFF",
                    accent = "#8AB4F8",
                )

                LitePrefs.THEME_SLATE_DARK -> buildPreset(
                    monetBase = monetBase,
                    isDark = true,
                    kbBg = "#263238",
                    keyNormal = "#37474F",
                    keyFn = "#2E3B42",
                    enterBg = "#4DB6AC",
                    enterFg = "#00251A",
                    accent = "#80CBC4",
                )

                LitePrefs.THEME_OCEAN_BLUE -> buildPreset(
                    monetBase = monetBase,
                    isDark = true,
                    kbBg = "#134E8E",
                    keyNormal = "#1E60A8",
                    keyFn = "#175496",
                    enterBg = "#64B5F6",
                    enterFg = "#0D2B4E",
                    accent = "#BBDEFB",
                )

                LitePrefs.THEME_FOREST_GREEN -> buildPreset(
                    monetBase = monetBase,
                    isDark = true,
                    kbBg = "#2E6930",
                    keyNormal = "#3B7E3E",
                    keyFn = "#326F35",
                    enterBg = "#A5D6A7",
                    enterFg = "#123514",
                    accent = "#C8E6C9",
                )

                LitePrefs.THEME_TEAL -> buildPreset(
                    monetBase = monetBase,
                    isDark = true,
                    kbBg = "#005B52",
                    keyNormal = "#006F64",
                    keyFn = "#006157",
                    enterBg = "#80CBC4",
                    enterFg = "#002B26",
                    accent = "#B2DFDB",
                )

                LitePrefs.THEME_CRIMSON -> buildPreset(
                    monetBase = monetBase,
                    isDark = true,
                    kbBg = "#9A1C1C",
                    keyNormal = "#B42626",
                    keyFn = "#A11F1F",
                    enterBg = "#FFCDD2",
                    enterFg = "#520A0A",
                    accent = "#FFCDD2",
                )

                LitePrefs.THEME_WARM_SAND -> buildPreset(
                    monetBase = monetBase,
                    isDark = false,
                    kbBg = "#EFE9E0",
                    keyNormal = "#FBF8F3",
                    keyFn = "#E1D7C8",
                    enterBg = "#8C6D46",
                    enterFg = "#FFFFFF",
                    accent = "#7A5B36",
                )

                else -> monetBase
            }
        }

        private fun buildPreset(
            monetBase: MonetPalette,
            isDark: Boolean,
            kbBg: String,
            keyNormal: String,
            keyFn: String,
            enterBg: String,
            enterFg: String,
            accent: String,
        ): MonetPalette {
            val kb = Color.parseColor(kbBg)
            val kn = Color.parseColor(keyNormal)
            val kf = Color.parseColor(keyFn)
            val ke = Color.parseColor(enterBg)
            val kef = Color.parseColor(enterFg)
            val acc = Color.parseColor(accent)
            val textColor = if (isDark) Color.WHITE else Color.parseColor("#1F1F1F")
            val subText = if (isDark) ColorUtils.setAlphaComponent(Color.WHITE, 200) else Color.parseColor("#5C6066")

            return monetBase.copy(
                isDark = isDark,
                keyboardBg = kb,
                keyNormalBg = kn,
                keyNormalPressedBg = ColorUtils.blendARGB(kn, textColor, 0.18f),
                keyFnBg = kf,
                keyFnPressedBg = ColorUtils.blendARGB(kf, textColor, 0.18f),
                keyPillBg = kf,
                keyPillPressedBg = ColorUtils.blendARGB(kf, textColor, 0.18f),
                keyPillFg = textColor,
                keyEnterBg = ke,
                keyEnterPressedBg = ColorUtils.blendARGB(ke, textColor, 0.18f),
                keyEnterFg = kef,
                keyText = textColor,
                keyHintText = ColorUtils.setAlphaComponent(subText, 210),
                toolbarIcon = subText,
                candidateText = textColor,
                candidateFirstText = acc,
                candidateAnnotationText = ColorUtils.setAlphaComponent(subText, 190),
                chipActiveBg = ke,
                chipActiveFg = kef,
                chipInactiveBg = kf,
                chipInactiveFg = subText,
                popupBg = ke,
                popupFg = kef,
                divider = ColorUtils.setAlphaComponent(subText, 55),
            )
        }

        private fun resolveMonetBase(baseContext: Context, isDark: Boolean): MonetPalette {
            val cfg = Configuration(baseContext.resources.configuration).apply {
                uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                    if (isDark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
            }
            val modeContext = baseContext.createConfigurationContext(cfg)
            val themed = DynamicColors.wrapContextIfAvailable(
                ContextThemeWrapper(modeContext, R.style.Theme_MsimeLite)
            )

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

            // 深色动态色对齐 Pixel Gboard 灰黑层级（约 Tone 13-14），避免混入 surfaceLowest 变成纯黑
            val kbBg = if (isDark) {
                ColorUtils.blendARGB(surfaceContainer, surfaceHigh, 0.14f)
            } else {
                surfaceContainer
            }
            val keyNormal = if (isDark) {
                ColorUtils.blendARGB(surfaceHighest, onSurface, 0.06f)
            } else {
                surfaceLowest
            }
            val keyNormalPressed = if (isDark) {
                ColorUtils.blendARGB(keyNormal, onSurface, 0.18f)
            } else {
                ColorUtils.blendARGB(surfaceLowest, primary, 0.14f)
            }
            val keyFn = if (isDark) {
                ColorUtils.blendARGB(surfaceHigh, secondaryContainer, 0.36f)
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
                ColorUtils.blendARGB(surfaceHighest, primaryContainer, 0.58f)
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
