package io.github.penghuichou.msime.lite.ui

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import io.github.penghuichou.msime.lite.R
import io.github.penghuichou.msime.lite.feedback.FeedbackManager
import io.github.penghuichou.msime.lite.prefs.LitePrefs
import io.github.penghuichou.msime.lite.theme.MonetPalette

/**
 * Clean Material You Monet emoji picker panel matching Gboard's keyboard footprint.
 */
class EmojiPanelView(
    context: Context,
    private val prefs: LitePrefs,
    private val feedback: FeedbackManager,
) : LinearLayout(context) {

    interface Listener {
        fun onEmojiSelected(emoji: String)
        fun onEmojiBackspace()
        fun onCloseEmojiPanel()
    }

    var listener: Listener? = null

    private val density = context.resources.displayMetrics.density
    private var palette = MonetPalette.resolve(context)
    private var selectedCategoryIndex = 0

    private val tabContainer = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(8), dp(4), dp(8), dp(4))
    }

    private val emojiGrid = GridLayout(context).apply {
        columnCount = 7
        setPadding(dp(6), dp(4), dp(6), dp(8))
    }

    private val scrollView = ScrollView(context).apply {
        overScrollMode = OVER_SCROLL_NEVER
        addView(emojiGrid, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private val abcBtn = TextView(context).apply {
        text = "ABC"
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setOnClickListener {
            feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
            listener?.onCloseEmojiPanel()
        }
    }

    private val backspaceBtn = ImageView(context).apply {
        setImageResource(R.drawable.ic_key_backspace)
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        setPadding(dp(10), dp(8), dp(10), dp(8))
        setOnClickListener {
            feedback.performFeedback(FeedbackManager.KeyZone.BACKSPACE)
            listener?.onEmojiBackspace()
        }
    }

    private val tabViews = ArrayList<TextView>()

    private data class Category(val title: String, val emojis: List<String>)

    private val staticCategories = listOf(
        Category(
            "笑脸",
            listOf(
                "😀", "😃", "😄", "😁", "😆", "😅", "🤣", "😂", "🙂", "😉", "😊", "😇", "🥰", "😍",
                "🤩", "😘", "😗", "😋", "😛", "😜", "🤪", "😝", "🤑", "🤗", "🤭", "🤫", "🤔", "🫡",
                "🤐", "🤨", "😐", "😑", "😶", "😏", "😒", "🙄", "😬", "😌", "😔", "😪", "🤤", "😴",
                "😷", "🤒", "🤕", "🤢", "🤮", "🤧", "🥵", "🥶", "🥴", "😵", "🤯", "🤠", "🥳", "😎",
                "🤓", "🧐", "😕", "😟", "🙁", "😮", "😯", "😲", "😳", "🥺", "🥹", "😦", "😧", "😨",
                "😰", "😥", "😢", "😭", "😱", "😖", "😣", "😞", "😓", "😩", "😫", "🥱", "😤", "😡",
                "😠", "🤬", "😈", "💀", "💩", "🤡", "👻", "👽", "🤖", "🙈", "🙉", "🙊"
            )
        ),
        Category(
            "手势",
            listOf(
                "👋", "🤚", "🖐️", "✋", "🖖", "👌", "🤌", "🤏", "✌️", "🤞", "🫰", "🤟", "🤘", "🤙",
                "👈", "👉", "👆", "👇", "☝️", "👍", "👎", "✊", "👊", "🤛", "🤜", "👏", "🙌", "🫶",
                "👐", "🤲", "🤝", "🙏", "✍️", "💅", "💪", "🦵", "👀", "👁️", "🧠", "🫀", "🗣️", "👤"
            )
        ),
        Category(
            "心形",
            listOf(
                "❤️", "🩷", "🧡", "💛", "💚", "💙", "🩵", "💜", "🖤", "🩶", "🤍", "🤎", "💔", "❤️‍🔥",
                "💕", "💞", "💓", "💗", "💖", "💘", "💝", "💯", "💢", "💥", "💫", "💦", "💨", "💤",
                "✨", "⭐", "🌟", "🔥", "🎉", "🎊", "🎈", "🎁", "🏆", "🥇", "✅", "❌", "⚠️", "❓"
            )
        ),
        Category(
            "食物",
            listOf(
                "🍏", "🍎", "🍐", "🍊", "🍋", "🍌", "🍉", "🍇", "🍓", "🫐", "🍒", "🍑", "🥭", "🍍",
                "🥥", "🥑", "🍅", "🌽", "🌶️", "🥕", "🥔", "🍞", "🥐", "🧀", "🥚", "🥓", "🍔", "🍟",
                "🍕", "🌭", "🥪", "🌮", "🍜", "🍲", "🍛", "🍣", "🍱", "🥟", "🍤", "🍦", "🍰", "🎂",
                "🍩", "🍪", "🍫", "🍬", "☕", "🍵", "🧋", "🍺", "🍻", "🥂", "🍷", "🥤"
            )
        ),
        Category(
            "动物",
            listOf(
                "🐶", "🐱", "🐭", "🐹", "🐰", "🦊", "🐻", "🐼", "🐻‍❄️", "🐨", "🐯", "🦁", "🐮", "🐷",
                "🐸", "🐵", "🐔", "🐧", "🐦", "🐤", "🦆", "🦅", "🦉", "🦇", "🐺", "🐴", "🦄", "🐝",
                "🦋", "🐌", "🐞", "🐢", "🐍", "🦖", "🐙", "🐠", "🐬", "🐳", "🦈", "🌸", "🌺", "🌻",
                "🌹", "🌷", "🌱", "🌲", "🌳", "🍀", "🍁", "🌈", "☀️", "🌤️", "🌧️", "❄️", "⚡", "🌙"
            )
        ),
        Category(
            "日常",
            listOf(
                "📱", "💻", "⌨️", "🖥️", "📷", "🎧", "🎮", "🕹️", "📺", "🔋", "💡", "🔦", "📚", "📖",
                "📝", "✏️", "📌", "📎", "📅", "⏰", "🔒", "🔑", "🛠️", "⚙️", "💊", "🩹", "🚗", "🚕",
                "🚌", "🚆", "✈️", "🚀", "🚲", "🏠", "🏢", "🏥", "🏫", "🗺️", "🧭", "⚽", "🏀", "🎾"
            )
        ),
    )

    init {
        orientation = VERTICAL
        val tabScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = OVER_SCROLL_NEVER
            addView(tabContainer, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        addView(tabScroll, LayoutParams(LayoutParams.MATCH_PARENT, dp(38)))
        addView(scrollView, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        val bottomBar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(4), dp(8), dp(6))
        }
        bottomBar.addView(abcBtn, LayoutParams(dp(64), dp(38)))
        bottomBar.addView(android.view.View(context), LayoutParams(0, 1, 1f))
        bottomBar.addView(backspaceBtn, LayoutParams(dp(54), dp(38)))
        addView(bottomBar, LayoutParams(LayoutParams.MATCH_PARENT, dp(48)))

        buildTabs()
        applyPalette(palette)
        renderCategory(0)
    }

    private fun dp(v: Int): Int = (v * density).toInt()

    private fun buildTabs() {
        tabContainer.removeAllViews()
        tabViews.clear()
        val titles = buildList {
            add("常用")
            staticCategories.forEach { add(it.title) }
        }
        titles.forEachIndexed { idx, title ->
            val tv = TextView(context).apply {
                text = title
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setPadding(dp(12), dp(4), dp(12), dp(4))
                setOnClickListener {
                    feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
                    renderCategory(idx)
                }
            }
            tabViews.add(tv)
            tabContainer.addView(tv, LayoutParams(LayoutParams.WRAP_CONTENT, dp(28)).apply {
                marginEnd = dp(6)
            })
        }
    }

    fun applyPalette(newPalette: MonetPalette) {
        palette = newPalette
        setBackgroundColor(newPalette.keyboardBg)

        abcBtn.background = GradientDrawable().apply {
            cornerRadius = 19f * density
            setColor(newPalette.keyPillBg)
        }
        abcBtn.setTextColor(newPalette.keyPillFg)

        backspaceBtn.background = GradientDrawable().apply {
            cornerRadius = 10f * density
            setColor(newPalette.keyFnBg)
        }
        backspaceBtn.setColorFilter(newPalette.keyText)

        updateTabStyles()
    }

    fun refreshRecent() {
        if (selectedCategoryIndex == 0) {
            renderCategory(0)
        }
    }

    private fun updateTabStyles() {
        tabViews.forEachIndexed { idx, tv ->
            val active = idx == selectedCategoryIndex
            tv.background = GradientDrawable().apply {
                cornerRadius = 14f * density
                setColor(if (active) palette.chipActiveBg else palette.chipInactiveBg)
            }
            tv.setTextColor(if (active) palette.chipActiveFg else palette.chipInactiveFg)
        }
    }

    private fun renderCategory(index: Int) {
        selectedCategoryIndex = index
        updateTabStyles()
        val list = if (index == 0) {
            prefs.getRecentEmojis()
        } else {
            staticCategories.getOrNull(index - 1)?.emojis.orEmpty()
        }

        emojiGrid.removeAllViews()
        scrollView.scrollTo(0, 0)
        for (emoji in list) {
            val tv = TextView(context).apply {
                text = emoji
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
                setPadding(dp(4), dp(8), dp(4), dp(8))
                setOnClickListener {
                    feedback.performFeedback(FeedbackManager.KeyZone.LETTER)
                    prefs.recordRecentEmoji(emoji)
                    listener?.onEmojiSelected(emoji)
                }
            }
            val lp = GridLayout.LayoutParams().apply {
                width = 0
                height = ViewGroup.LayoutParams.WRAP_CONTENT
                columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
            }
            emojiGrid.addView(tv, lp)
        }
    }
}
