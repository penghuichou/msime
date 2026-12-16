package io.github.penghuichou.msime.lite.ui

import androidx.annotation.DrawableRes
import io.github.penghuichou.msime.lite.R
import io.github.penghuichou.msime.lite.feedback.FeedbackManager

enum class KeyboardLayer {
    ALPHA_ZH,
    ALPHA_EN,
    SYMBOLS_1,
    SYMBOLS_2,
}

enum class KeyActionType {
    CHAR,
    SHIFT,
    BACKSPACE,
    LAYER_SYMBOLS_1,
    LAYER_SYMBOLS_2,
    LAYER_ALPHA,
    COMMA,
    PERIOD,
    EMOJI,
    LANG_TOGGLE,
    SPACE,
    ENTER,
    LITERAL,
}

enum class KeyVisualStyle {
    NORMAL,
    FUNCTION,
    PILL,
    ENTER,
}

data class KeySpec(
    val label: String = "",
    @DrawableRes val iconRes: Int = 0,
    val hint: String = "",
    val action: KeyActionType,
    val primaryChar: Char = '\u0000',
    val longPressText: String = "",
    val weight: Float = 1.0f,
    val style: KeyVisualStyle = KeyVisualStyle.NORMAL,
    val feedbackZone: FeedbackManager.KeyZone = FeedbackManager.KeyZone.LETTER,
)

/**
 * Pixel Gboard-aligned 4-row 26-key layout with uniform vector icons,
 * full-capsule ?123 and Enter pills, Emoji key, and swipe-down/long-press symbol hints.
 */
object KeyboardModel {

    fun buildRows(
        layer: KeyboardLayer,
        shifted: Boolean,
        spaceLabel: String,
        @DrawableRes enterIconRes: Int,
        enterLabel: String,
        commaNarrowingHint: Boolean,
    ): List<List<KeySpec>> {
        return when (layer) {
            KeyboardLayer.ALPHA_ZH -> buildAlphaRows(
                isEnglish = false,
                shifted = shifted,
                spaceLabel = spaceLabel,
                enterIconRes = enterIconRes,
                enterLabel = enterLabel,
                commaHint = if (commaNarrowingHint) "缩" else "",
            )

            KeyboardLayer.ALPHA_EN -> buildAlphaRows(
                isEnglish = true,
                shifted = shifted,
                spaceLabel = spaceLabel,
                enterIconRes = enterIconRes,
                enterLabel = enterLabel,
                commaHint = "",
            )

            KeyboardLayer.SYMBOLS_1 -> buildSymbols1Rows(enterIconRes, enterLabel)
            KeyboardLayer.SYMBOLS_2 -> buildSymbols2Rows(enterIconRes, enterLabel)
        }
    }

    private fun buildAlphaRows(
        isEnglish: Boolean,
        shifted: Boolean,
        spaceLabel: String,
        @DrawableRes enterIconRes: Int,
        enterLabel: String,
        commaHint: String,
    ): List<List<KeySpec>> {
        val r1Letters = "qwertyuiop"
        val r1Digits = "1234567890"
        val row1 = r1Letters.indices.map { i ->
            val ch = if (shifted) r1Letters[i].uppercaseChar() else r1Letters[i]
            val digit = r1Digits[i].toString()
            KeySpec(
                label = ch.toString(),
                hint = digit,
                action = KeyActionType.CHAR,
                primaryChar = ch,
                longPressText = digit,
            )
        }

        val r2Letters = "asdfghjkl"
        val r2Hints = listOf("@", "#", "$", "_", "&", "-", "+", "(", ")")
        val row2 = r2Letters.indices.map { i ->
            val ch = if (shifted) r2Letters[i].uppercaseChar() else r2Letters[i]
            KeySpec(
                label = ch.toString(),
                hint = r2Hints[i],
                action = KeyActionType.CHAR,
                primaryChar = ch,
                longPressText = r2Hints[i],
            )
        }

        val r3Letters = "zxcvbnm"
        val r3Hints = if (isEnglish) {
            listOf("`", "\"", "'", ":", ";", "!", "?")
        } else {
            listOf("`", "“", "’", "：", "；", "！", "？")
        }
        val row3 = buildList {
            add(
                KeySpec(
                    iconRes = if (shifted) R.drawable.ic_key_shift_filled else R.drawable.ic_key_shift,
                    action = KeyActionType.SHIFT,
                    weight = 1.5f,
                    style = KeyVisualStyle.FUNCTION,
                    feedbackZone = FeedbackManager.KeyZone.MODIFIER,
                )
            )
            for (i in r3Letters.indices) {
                val ch = if (shifted) r3Letters[i].uppercaseChar() else r3Letters[i]
                add(
                    KeySpec(
                        label = ch.toString(),
                        hint = r3Hints[i],
                        action = KeyActionType.CHAR,
                        primaryChar = ch,
                        longPressText = r3Hints[i],
                    )
                )
            }
            add(
                KeySpec(
                    iconRes = R.drawable.ic_key_backspace,
                    action = KeyActionType.BACKSPACE,
                    weight = 1.5f,
                    style = KeyVisualStyle.FUNCTION,
                    feedbackZone = FeedbackManager.KeyZone.BACKSPACE,
                )
            )
        }

        val commaLabel = if (isEnglish) "," else "，"
        val periodLabel = if (isEnglish) "." else "。"
        val langLabel = if (isEnglish) "中" else "En"
        val row4 = listOf(
            KeySpec(
                label = "?123",
                action = KeyActionType.LAYER_SYMBOLS_1,
                weight = 1.40f,
                style = KeyVisualStyle.PILL,
                feedbackZone = FeedbackManager.KeyZone.MODIFIER,
            ),
            KeySpec(
                label = commaLabel,
                hint = commaHint,
                action = KeyActionType.COMMA,
                primaryChar = ',',
                longPressText = commaLabel,
                weight = 0.90f,
                style = KeyVisualStyle.FUNCTION,
                feedbackZone = FeedbackManager.KeyZone.MODIFIER,
            ),
            KeySpec(
                iconRes = R.drawable.ic_key_emoji,
                action = KeyActionType.EMOJI,
                weight = 0.95f,
                style = KeyVisualStyle.FUNCTION,
                feedbackZone = FeedbackManager.KeyZone.MODIFIER,
            ),
            KeySpec(
                label = spaceLabel,
                action = KeyActionType.SPACE,
                weight = 3.40f,
                style = KeyVisualStyle.NORMAL,
                feedbackZone = FeedbackManager.KeyZone.SPACE,
            ),
            KeySpec(
                label = langLabel,
                action = KeyActionType.LANG_TOGGLE,
                weight = 0.95f,
                style = KeyVisualStyle.FUNCTION,
                feedbackZone = FeedbackManager.KeyZone.MODIFIER,
            ),
            KeySpec(
                label = periodLabel,
                hint = "…",
                action = KeyActionType.PERIOD,
                primaryChar = '.',
                longPressText = if (isEnglish) "..." else "……",
                weight = 0.90f,
                style = KeyVisualStyle.FUNCTION,
                feedbackZone = FeedbackManager.KeyZone.MODIFIER,
            ),
            KeySpec(
                label = enterLabel,
                iconRes = enterIconRes,
                action = KeyActionType.ENTER,
                weight = 1.50f,
                style = KeyVisualStyle.ENTER,
                feedbackZone = FeedbackManager.KeyZone.ENTER,
            ),
        )

        return listOf(row1, row2, row3, row4)
    }

    private fun buildSymbols1Rows(@DrawableRes enterIconRes: Int, enterLabel: String): List<List<KeySpec>> {
        val row1 = "1234567890".map { ch ->
            KeySpec(label = ch.toString(), action = KeyActionType.LITERAL, primaryChar = ch, longPressText = ch.toString())
        }
        val row2 = listOf("@", "#", "￥", "_", "&", "-", "+", "(", ")", "/").map { s ->
            KeySpec(label = s, action = KeyActionType.LITERAL, longPressText = s)
        }
        val row3 = buildList {
            add(
                KeySpec(
                    label = "=\\<",
                    action = KeyActionType.LAYER_SYMBOLS_2,
                    weight = 1.5f,
                    style = KeyVisualStyle.FUNCTION,
                    feedbackZone = FeedbackManager.KeyZone.MODIFIER,
                )
            )
            listOf("*", "“", "”", "：", "；", "！", "？").forEach { s ->
                add(KeySpec(label = s, action = KeyActionType.LITERAL, longPressText = s))
            }
            add(
                KeySpec(
                    iconRes = R.drawable.ic_key_backspace,
                    action = KeyActionType.BACKSPACE,
                    weight = 1.5f,
                    style = KeyVisualStyle.FUNCTION,
                    feedbackZone = FeedbackManager.KeyZone.BACKSPACE,
                )
            )
        }
        val row4 = listOf(
            KeySpec(
                label = "ABC",
                action = KeyActionType.LAYER_ALPHA,
                weight = 1.45f,
                style = KeyVisualStyle.PILL,
                feedbackZone = FeedbackManager.KeyZone.MODIFIER,
            ),
            KeySpec(label = "，", action = KeyActionType.LITERAL, longPressText = "，", weight = 0.95f, style = KeyVisualStyle.FUNCTION),
            KeySpec(label = "、", action = KeyActionType.LITERAL, longPressText = "、", weight = 0.95f, style = KeyVisualStyle.FUNCTION),
            KeySpec(label = "空格", action = KeyActionType.SPACE, weight = 4.20f, style = KeyVisualStyle.NORMAL, feedbackZone = FeedbackManager.KeyZone.SPACE),
            KeySpec(label = "。", action = KeyActionType.LITERAL, longPressText = "。", weight = 0.95f, style = KeyVisualStyle.FUNCTION),
            KeySpec(
                label = enterLabel,
                iconRes = enterIconRes,
                action = KeyActionType.ENTER,
                weight = 1.50f,
                style = KeyVisualStyle.ENTER,
                feedbackZone = FeedbackManager.KeyZone.ENTER,
            ),
        )
        return listOf(row1, row2, row3, row4)
    }

    private fun buildSymbols2Rows(@DrawableRes enterIconRes: Int, enterLabel: String): List<List<KeySpec>> {
        val row1 = listOf("~", "`", "|", "•", "√", "π", "÷", "×", "§", "Δ").map { s ->
            KeySpec(label = s, action = KeyActionType.LITERAL, longPressText = s)
        }
        val row2 = listOf("£", "¢", "€", "¥", "^", "°", "=", "{", "}", "\\").map { s ->
            KeySpec(label = s, action = KeyActionType.LITERAL, longPressText = s)
        }
        val row3 = buildList {
            add(
                KeySpec(
                    label = "?123",
                    action = KeyActionType.LAYER_SYMBOLS_1,
                    weight = 1.5f,
                    style = KeyVisualStyle.FUNCTION,
                    feedbackZone = FeedbackManager.KeyZone.MODIFIER,
                )
            )
            listOf("%", "©", "®", "™", "《", "》", "【").forEach { s ->
                add(KeySpec(label = s, action = KeyActionType.LITERAL, longPressText = s))
            }
            add(
                KeySpec(
                    iconRes = R.drawable.ic_key_backspace,
                    action = KeyActionType.BACKSPACE,
                    weight = 1.5f,
                    style = KeyVisualStyle.FUNCTION,
                    feedbackZone = FeedbackManager.KeyZone.BACKSPACE,
                )
            )
        }
        val row4 = listOf(
            KeySpec(
                label = "ABC",
                action = KeyActionType.LAYER_ALPHA,
                weight = 1.45f,
                style = KeyVisualStyle.PILL,
                feedbackZone = FeedbackManager.KeyZone.MODIFIER,
            ),
            KeySpec(label = "「", action = KeyActionType.LITERAL, longPressText = "「", weight = 0.95f, style = KeyVisualStyle.FUNCTION),
            KeySpec(label = "」", action = KeyActionType.LITERAL, longPressText = "」", weight = 0.95f, style = KeyVisualStyle.FUNCTION),
            KeySpec(label = "空格", action = KeyActionType.SPACE, weight = 4.20f, style = KeyVisualStyle.NORMAL, feedbackZone = FeedbackManager.KeyZone.SPACE),
            KeySpec(label = "】", action = KeyActionType.LITERAL, longPressText = "】", weight = 0.95f, style = KeyVisualStyle.FUNCTION),
            KeySpec(
                label = enterLabel,
                iconRes = enterIconRes,
                action = KeyActionType.ENTER,
                weight = 1.50f,
                style = KeyVisualStyle.ENTER,
                feedbackZone = FeedbackManager.KeyZone.ENTER,
            ),
        )
        return listOf(row1, row2, row3, row4)
    }
}
