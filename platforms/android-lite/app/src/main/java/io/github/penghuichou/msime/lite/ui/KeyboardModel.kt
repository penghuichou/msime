package io.github.penghuichou.msime.lite.ui

import androidx.annotation.DrawableRes
import io.github.penghuichou.msime.lite.R
import io.github.penghuichou.msime.lite.feedback.FeedbackManager

enum class KeyboardLayer {
    ALPHA_ZH,
    ALPHA_EN,
    SYMBOLS_1,
    SYMBOLS_2,
    NUMPAD,
    PHONE_PAD,
}

enum class ShiftState {
    OFF,
    SHIFT_ONCE,
    CAPS_LOCK,
}

enum class KeyActionType {
    CHAR,
    SHIFT,
    BACKSPACE,
    LAYER_SYMBOLS_1,
    LAYER_SYMBOLS_2,
    LAYER_NUMPAD,
    LAYER_ALPHA,
    COMMA,
    PERIOD,
    EMOJI,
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
 * Exact 1:1 Pixel Gboard 4-row 26-key layout:
 * Row 4: ?123 (1.45u pill) | , (0.95u) | Emoji (0.95u) | Space (4.15u, long-press to switch scheme) | . (0.95u) | Enter (1.55u pill)
 */
object KeyboardModel {

    fun buildRows(
        layer: KeyboardLayer,
        shiftState: ShiftState,
        spaceLabel: String,
        @DrawableRes enterIconRes: Int,
        enterLabel: String,
        commaNarrowingHint: Boolean,
        isEnglishContext: Boolean = false,
        numericFieldOnly: Boolean = false,
        isDateTimeField: Boolean = false,
    ): List<List<KeySpec>> {
        return when (layer) {
            KeyboardLayer.ALPHA_ZH -> buildAlphaRows(
                isEnglish = false,
                shiftState = shiftState,
                spaceLabel = spaceLabel,
                enterIconRes = enterIconRes,
                enterLabel = enterLabel,
                commaHint = if (commaNarrowingHint) "缩" else "",
            )

            KeyboardLayer.ALPHA_EN -> buildAlphaRows(
                isEnglish = true,
                shiftState = shiftState,
                spaceLabel = spaceLabel,
                enterIconRes = enterIconRes,
                enterLabel = enterLabel,
                commaHint = "",
            )

            KeyboardLayer.SYMBOLS_1 -> buildSymbols1Rows(isEnglishContext, enterIconRes, enterLabel)
            KeyboardLayer.SYMBOLS_2 -> buildSymbols2Rows(isEnglishContext, enterIconRes, enterLabel)
            KeyboardLayer.NUMPAD -> buildNumpadRows(numericFieldOnly, isDateTimeField, enterIconRes, enterLabel)
            KeyboardLayer.PHONE_PAD -> buildPhonePadRows(enterIconRes, enterLabel)
        }
    }

    private fun buildAlphaRows(
        isEnglish: Boolean,
        shiftState: ShiftState,
        spaceLabel: String,
        @DrawableRes enterIconRes: Int,
        enterLabel: String,
        commaHint: String,
    ): List<List<KeySpec>> {
        val shifted = shiftState != ShiftState.OFF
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
            listOf("、", "“", "‘", "：", "；", "！", "？")
        }
        val shiftIcon = when (shiftState) {
            ShiftState.OFF -> R.drawable.ic_key_shift
            ShiftState.SHIFT_ONCE -> R.drawable.ic_key_shift_filled
            ShiftState.CAPS_LOCK -> R.drawable.ic_key_capslock
        }
        val row3 = buildList {
            add(
                KeySpec(
                    iconRes = shiftIcon,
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
        val row4 = listOf(
            KeySpec(
                label = "?123",
                action = KeyActionType.LAYER_SYMBOLS_1,
                weight = 1.45f,
                style = KeyVisualStyle.PILL,
                feedbackZone = FeedbackManager.KeyZone.MODIFIER,
            ),
            KeySpec(
                label = commaLabel,
                hint = commaHint,
                action = KeyActionType.COMMA,
                primaryChar = ',',
                longPressText = commaLabel,
                weight = 0.95f,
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
                weight = 4.15f,
                style = KeyVisualStyle.NORMAL,
                feedbackZone = FeedbackManager.KeyZone.SPACE,
            ),
            KeySpec(
                label = periodLabel,
                hint = "…",
                action = KeyActionType.PERIOD,
                primaryChar = '.',
                longPressText = if (isEnglish) "..." else "……",
                weight = 0.95f,
                style = KeyVisualStyle.FUNCTION,
                feedbackZone = FeedbackManager.KeyZone.MODIFIER,
            ),
            KeySpec(
                label = enterLabel,
                iconRes = enterIconRes,
                action = KeyActionType.ENTER,
                weight = 1.55f,
                style = KeyVisualStyle.ENTER,
                feedbackZone = FeedbackManager.KeyZone.ENTER,
            ),
        )

        return listOf(row1, row2, row3, row4)
    }

    /**
     * 数字与符号第一页（方案 1A）：
     * - 第 2–3 行跟随进入前的语言模式（英文半角 / 中文常用标点）
     * - 第 4 行空格两侧固定为英文半角 `,` / `.` 并在空格左二键提供 `1234` 九宫格入口
     */
    private fun buildSymbols1Rows(
        isEnglish: Boolean,
        @DrawableRes enterIconRes: Int,
        enterLabel: String,
    ): List<List<KeySpec>> {
        val row1 = "1234567890".map { ch ->
            KeySpec(label = ch.toString(), action = KeyActionType.LITERAL, primaryChar = ch, longPressText = ch.toString())
        }
        val row2Symbols = if (isEnglish) {
            listOf("@", "#", "$", "_", "&", "-", "+", "(", ")", "/")
        } else {
            listOf("@", "#", "￥", "_", "&", "-", "+", "(", ")", "/")
        }
        val row2 = row2Symbols.map { s ->
            KeySpec(label = s, action = KeyActionType.LITERAL, longPressText = s)
        }
        val row3Symbols = if (isEnglish) {
            listOf("*", "\"", "'", ":", ";", "!", "?")
        } else {
            listOf("*", "“", "”", "：", "；", "！", "？")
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
            row3Symbols.forEach { s ->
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
            KeySpec(
                label = ",",
                action = KeyActionType.LITERAL,
                longPressText = ",",
                weight = 0.95f,
                style = KeyVisualStyle.FUNCTION,
                feedbackZone = FeedbackManager.KeyZone.MODIFIER,
            ),
            KeySpec(
                iconRes = R.drawable.ic_key_numpad,
                action = KeyActionType.LAYER_NUMPAD,
                weight = 0.95f,
                style = KeyVisualStyle.FUNCTION,
                feedbackZone = FeedbackManager.KeyZone.MODIFIER,
            ),
            KeySpec(
                label = if (isEnglish) "English" else "空格",
                action = KeyActionType.SPACE,
                weight = 4.15f,
                style = KeyVisualStyle.NORMAL,
                feedbackZone = FeedbackManager.KeyZone.SPACE,
            ),
            KeySpec(
                label = ".",
                hint = "…",
                action = KeyActionType.LITERAL,
                longPressText = if (isEnglish) "..." else "……",
                weight = 0.95f,
                style = KeyVisualStyle.FUNCTION,
                feedbackZone = FeedbackManager.KeyZone.MODIFIER,
            ),
            KeySpec(
                label = enterLabel,
                iconRes = enterIconRes,
                action = KeyActionType.ENTER,
                weight = 1.55f,
                style = KeyVisualStyle.ENTER,
                feedbackZone = FeedbackManager.KeyZone.ENTER,
            ),
        )
        return listOf(row1, row2, row3, row4)
    }

    /**
     * 更多符号第二页：跟随进入前语言模式提供对应括号与标点
     */
    private fun buildSymbols2Rows(
        isEnglish: Boolean,
        @DrawableRes enterIconRes: Int,
        enterLabel: String,
    ): List<List<KeySpec>> {
        val row1 = listOf("~", "`", "|", "•", "√", "π", "÷", "×", "§", "Δ").map { s ->
            KeySpec(label = s, action = KeyActionType.LITERAL, longPressText = s)
        }
        val row2 = listOf("£", "¢", "€", "¥", "^", "°", "=", "{", "}", "\\").map { s ->
            KeySpec(label = s, action = KeyActionType.LITERAL, longPressText = s)
        }
        val row3Symbols = if (isEnglish) {
            listOf("%", "©", "®", "™", "✓", "[", "]")
        } else {
            listOf("%", "、", "《", "》", "【", "】", "…")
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
            row3Symbols.forEach { s ->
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
        val row4 = if (isEnglish) {
            listOf(
                KeySpec(
                    label = "ABC",
                    action = KeyActionType.LAYER_ALPHA,
                    weight = 1.45f,
                    style = KeyVisualStyle.PILL,
                    feedbackZone = FeedbackManager.KeyZone.MODIFIER,
                ),
                KeySpec(label = "<", action = KeyActionType.LITERAL, longPressText = "<", weight = 0.95f, style = KeyVisualStyle.FUNCTION),
                KeySpec(label = ">", action = KeyActionType.LITERAL, longPressText = ">", weight = 0.95f, style = KeyVisualStyle.FUNCTION),
                KeySpec(label = "English", action = KeyActionType.SPACE, weight = 4.15f, style = KeyVisualStyle.NORMAL, feedbackZone = FeedbackManager.KeyZone.SPACE),
                KeySpec(label = ".", action = KeyActionType.LITERAL, longPressText = "...", weight = 0.95f, style = KeyVisualStyle.FUNCTION),
                KeySpec(
                    label = enterLabel,
                    iconRes = enterIconRes,
                    action = KeyActionType.ENTER,
                    weight = 1.55f,
                    style = KeyVisualStyle.ENTER,
                    feedbackZone = FeedbackManager.KeyZone.ENTER,
                ),
            )
        } else {
            listOf(
                KeySpec(
                    label = "ABC",
                    action = KeyActionType.LAYER_ALPHA,
                    weight = 1.45f,
                    style = KeyVisualStyle.PILL,
                    feedbackZone = FeedbackManager.KeyZone.MODIFIER,
                ),
                KeySpec(label = "「", action = KeyActionType.LITERAL, longPressText = "「", weight = 0.95f, style = KeyVisualStyle.FUNCTION),
                KeySpec(label = "」", action = KeyActionType.LITERAL, longPressText = "」", weight = 0.95f, style = KeyVisualStyle.FUNCTION),
                KeySpec(label = "空格", action = KeyActionType.SPACE, weight = 4.15f, style = KeyVisualStyle.NORMAL, feedbackZone = FeedbackManager.KeyZone.SPACE),
                KeySpec(label = "。", action = KeyActionType.LITERAL, longPressText = "……", weight = 0.95f, style = KeyVisualStyle.FUNCTION),
                KeySpec(
                    label = enterLabel,
                    iconRes = enterIconRes,
                    action = KeyActionType.ENTER,
                    weight = 1.55f,
                    style = KeyVisualStyle.ENTER,
                    feedbackZone = FeedbackManager.KeyZone.ENTER,
                ),
            )
        }
        return listOf(row1, row2, row3, row4)
    }

    /**
     * Gboard 经典 4 列大键九宫格数字键盘（方案 2A）：
     * - 纯数字/密码/日期框自动切换时，提供 `, 0 .` 与 `-` / 空格（日期框为 `/`）
     * - 从 `?123` 手动点 `1234` 进入时，提供 `ABC` 与 `?123` 一键返回
     */
    private fun buildNumpadRows(
        numericFieldOnly: Boolean,
        isDateTimeField: Boolean,
        @DrawableRes enterIconRes: Int,
        enterLabel: String,
    ): List<List<KeySpec>> {
        val numW = 1.15f
        val actW = 0.95f

        fun digitKey(d: Char, hint: String = "", longPress: String = ""): KeySpec = KeySpec(
            label = d.toString(),
            hint = hint,
            action = KeyActionType.LITERAL,
            primaryChar = d,
            longPressText = longPress,
            weight = numW,
            style = KeyVisualStyle.NORMAL,
            feedbackZone = FeedbackManager.KeyZone.LETTER,
        )

        val row1 = listOf(
            digitKey('1'),
            digitKey('2'),
            digitKey('3'),
            KeySpec(
                label = "-",
                hint = "+",
                action = KeyActionType.LITERAL,
                longPressText = "+",
                weight = actW,
                style = KeyVisualStyle.FUNCTION,
                feedbackZone = FeedbackManager.KeyZone.MODIFIER,
            ),
        )

        val row2Right = when {
            !numericFieldOnly -> KeySpec(
                label = "?123",
                action = KeyActionType.LAYER_SYMBOLS_1,
                weight = actW,
                style = KeyVisualStyle.FUNCTION,
                feedbackZone = FeedbackManager.KeyZone.MODIFIER,
            )

            isDateTimeField -> KeySpec(
                label = "/",
                hint = ":",
                action = KeyActionType.LITERAL,
                longPressText = ":",
                weight = actW,
                style = KeyVisualStyle.FUNCTION,
                feedbackZone = FeedbackManager.KeyZone.MODIFIER,
            )

            else -> KeySpec(
                iconRes = R.drawable.ic_key_space,
                action = KeyActionType.SPACE,
                weight = actW,
                style = KeyVisualStyle.FUNCTION,
                feedbackZone = FeedbackManager.KeyZone.SPACE,
            )
        }

        val row2 = listOf(
            digitKey('4'),
            digitKey('5'),
            digitKey('6'),
            row2Right,
        )

        val row3 = listOf(
            digitKey('7'),
            digitKey('8'),
            digitKey('9'),
            KeySpec(
                iconRes = R.drawable.ic_key_backspace,
                action = KeyActionType.BACKSPACE,
                weight = actW,
                style = KeyVisualStyle.FUNCTION,
                feedbackZone = FeedbackManager.KeyZone.BACKSPACE,
            ),
        )

        val row4 = if (numericFieldOnly) {
            listOf(
                KeySpec(
                    label = ",",
                    hint = "*",
                    action = KeyActionType.LITERAL,
                    longPressText = "*",
                    weight = numW,
                    style = KeyVisualStyle.FUNCTION,
                    feedbackZone = FeedbackManager.KeyZone.MODIFIER,
                ),
                digitKey('0', hint = "+", longPress = "+"),
                KeySpec(
                    label = ".",
                    hint = "#",
                    action = KeyActionType.LITERAL,
                    longPressText = "#",
                    weight = numW,
                    style = KeyVisualStyle.FUNCTION,
                    feedbackZone = FeedbackManager.KeyZone.MODIFIER,
                ),
                KeySpec(
                    label = enterLabel,
                    iconRes = enterIconRes,
                    action = KeyActionType.ENTER,
                    weight = actW,
                    style = KeyVisualStyle.ENTER,
                    feedbackZone = FeedbackManager.KeyZone.ENTER,
                ),
            )
        } else {
            listOf(
                KeySpec(
                    label = "ABC",
                    action = KeyActionType.LAYER_ALPHA,
                    weight = numW,
                    style = KeyVisualStyle.PILL,
                    feedbackZone = FeedbackManager.KeyZone.MODIFIER,
                ),
                digitKey('0', hint = ",", longPress = ","),
                KeySpec(
                    label = ".",
                    hint = "+",
                    action = KeyActionType.LITERAL,
                    longPressText = "+",
                    weight = numW,
                    style = KeyVisualStyle.FUNCTION,
                    feedbackZone = FeedbackManager.KeyZone.MODIFIER,
                ),
                KeySpec(
                    label = enterLabel,
                    iconRes = enterIconRes,
                    action = KeyActionType.ENTER,
                    weight = actW,
                    style = KeyVisualStyle.ENTER,
                    feedbackZone = FeedbackManager.KeyZone.ENTER,
                ),
            )
        }

        return listOf(row1, row2, row3, row4)
    }

    /**
     * Gboard 经典 4 列电话九宫格键盘（TYPE_CLASS_PHONE）：含 `* 0 #` 与长按 `+ ( )`
     */
    private fun buildPhonePadRows(
        @DrawableRes enterIconRes: Int,
        enterLabel: String,
    ): List<List<KeySpec>> {
        val numW = 1.15f
        val actW = 0.95f

        fun phoneDigit(d: Char, hint: String = "", longPress: String = ""): KeySpec = KeySpec(
            label = d.toString(),
            hint = hint,
            action = KeyActionType.LITERAL,
            primaryChar = d,
            longPressText = longPress,
            weight = numW,
            style = KeyVisualStyle.NORMAL,
            feedbackZone = FeedbackManager.KeyZone.LETTER,
        )

        val row1 = listOf(
            phoneDigit('1'),
            phoneDigit('2', hint = "ABC"),
            phoneDigit('3', hint = "DEF"),
            KeySpec(
                label = "-",
                hint = "+",
                action = KeyActionType.LITERAL,
                longPressText = "+",
                weight = actW,
                style = KeyVisualStyle.FUNCTION,
                feedbackZone = FeedbackManager.KeyZone.MODIFIER,
            ),
        )
        val row2 = listOf(
            phoneDigit('4', hint = "GHI"),
            phoneDigit('5', hint = "JKL"),
            phoneDigit('6', hint = "MNO"),
            KeySpec(
                iconRes = R.drawable.ic_key_space,
                action = KeyActionType.SPACE,
                weight = actW,
                style = KeyVisualStyle.FUNCTION,
                feedbackZone = FeedbackManager.KeyZone.SPACE,
            ),
        )
        val row3 = listOf(
            phoneDigit('7', hint = "PQRS"),
            phoneDigit('8', hint = "TUV"),
            phoneDigit('9', hint = "WXYZ"),
            KeySpec(
                iconRes = R.drawable.ic_key_backspace,
                action = KeyActionType.BACKSPACE,
                weight = actW,
                style = KeyVisualStyle.FUNCTION,
                feedbackZone = FeedbackManager.KeyZone.BACKSPACE,
            ),
        )
        val row4 = listOf(
            KeySpec(
                label = "*",
                hint = "(",
                action = KeyActionType.LITERAL,
                longPressText = "(",
                weight = numW,
                style = KeyVisualStyle.FUNCTION,
                feedbackZone = FeedbackManager.KeyZone.MODIFIER,
            ),
            phoneDigit('0', hint = "+", longPress = "+"),
            KeySpec(
                label = "#",
                hint = ")",
                action = KeyActionType.LITERAL,
                longPressText = ")",
                weight = numW,
                style = KeyVisualStyle.FUNCTION,
                feedbackZone = FeedbackManager.KeyZone.MODIFIER,
            ),
            KeySpec(
                label = enterLabel,
                iconRes = enterIconRes,
                action = KeyActionType.ENTER,
                weight = actW,
                style = KeyVisualStyle.ENTER,
                feedbackZone = FeedbackManager.KeyZone.ENTER,
            ),
        )
        return listOf(row1, row2, row3, row4)
    }
}
