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
import io.github.penghuichou.msime.lite.R
import io.github.penghuichou.msime.lite.feedback.FeedbackManager
import io.github.penghuichou.msime.lite.prefs.LitePrefs
import io.github.penghuichou.msime.lite.theme.MonetPalette

/**
 * Fixed-height Gboard-style Material You emoji picker that scrolls cleanly inside the keyboard footprint.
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
        setPadding(dp(8), dp(2), dp(8), dp(2))
    }

    private val emojiGrid = GridLayout(context).apply {
        columnCount = 8
        setPadding(dp(6), dp(2), dp(6), dp(6))
    }

    private val scrollView = ScrollView(context).apply {
        overScrollMode = OVER_SCROLL_NEVER
        isVerticalScrollBarEnabled = true
        addView(emojiGrid, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private val backBtn = TextView(context).apply {
        text = "返回"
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
                "😀", "😃", "😄", "😁", "😆", "😅", "🤣", "😂", "🙂", "😉", "😊", "😇", "🥰", "😍", "🤩", "😘",
                "😗", "😋", "😛", "😜", "🤪", "😝", "🤑", "🤗", "🤭", "🤫", "🤔", "🫡", "🤐", "🤨", "😐", "😑",
                "😶", "😏", "😒", "🙄", "😬", "😌", "😔", "😪", "🤤", "😴", "😷", "🤒", "🤕", "🤢", "🤮", "🤧",
                "🥵", "🥶", "🥴", "😵", "🤯", "🤠", "🥳", "😎", "🤓", "🧐", "😕", "😟", "🙁", "😮", "😯", "😲",
                "😳", "🥺", "🥹", "😦", "😧", "😨", "😰", "😥", "😢", "😭", "😱", "😖", "😣", "😞", "😓", "😩",
                "😫", "🥱", "😤", "😡", "😠", "🤬", "😈", "💀", "💩", "🤡", "👻", "👽", "🤖", "🙈", "🙉", "🙊"
            )
        ),
        Category(
            "手势",
            listOf(
                "👋", "🤚", "🖐️", "✋", "🖖", "👌", "🤌", "🤏", "✌️", "🤞", "🫰", "🤟", "🤘", "🤙", "👈", "👉",
                "👆", "👇", "☝️", "👍", "👎", "✊", "👊", "🤛", "🤜", "👏", "🙌", "🫶", "👐", "🤲", "🤝", "🙏",
                "✍️", "💅", "💪", "🦵", "👀", "👁️", "🧠", "🫀", "🗣️", "👤", "🫂", "💃", "🕺", "🏃", "🚶", "🧘"
            )
        ),
        Category(
            "心形",
            listOf(
                "❤️", "🩷", "🧡", "💛", "💚", "💙", "🩵", "💜", "🖤", "🩶", "🤍", "🤎", "💔", "❤️‍🔥", "💕", "💞",
                "💓", "💗", "💖", "💘", "💝", "💯", "💢", "💥", "💫", "💦", "💨", "💤", "✨", "⭐", "🌟", "🔥",
                "🎉", "🎊", "🎈", "🎁", "🏆", "🥇", "✅", "❌", "⚠️", "❓", "❗", "💡", "🔔", "🎵", "🎶", "💬"
            )
        ),
        Category(
            "食物",
            listOf(
                "🍏", "🍎", "🍐", "🍊", "🍋", "🍌", "🍉", "🍇", "🍓", "🫐", "🍒", "🍑", "🥭", "🍍", "🥥", "🥑",
                "🍅", "🌽", "🌶️", "🥕", "🥔", "🍞", "🥐", "🧀", "🥚", "🥓", "🍔", "🍟", "🍕", "🌭", "🥪", "🌮",
                "🍜", "🍲", "🍛", "🍣", "🍱", "🥟", "🍤", "🍦", "🍰", "🎂", "🍩", "🍪", "🍫", "🍬", "☕", "🍵",
                "🧋", "🍺", "🍻", "🥂", "🍷", "🥤", "🧃", "🥛"
            )
        ),
        Category(
            "动物",
            listOf(
                "🐶", "🐱", "🐭", "🐹", "🐰", "🦊", "🐻", "🐼", "🐻‍❄️", "🐨", "🐯", "🦁", "🐮", "🐷", "🐸", "🐵",
                "🐔", "🐧", "🐦", "🐤", "🦆", "🦅", "🦉", "🦇", "🐺", "🐴", "🦄", "🐝", "🦋", "🐌", "🐞", "🐢",
                "🐍", "🦖", "🐙", "🐠", "🐬", "🐳", "🦈", "🌸", "🌺", "🌻", "🌹", "🌷", "🌱", "🌲", "🌳", "🍀",
                "🍁", "🌈", "☀️", "🌤️", "🌧️", "❄️", "⚡", "🌙"
            )
        ),
        Category(
            "日常",
            listOf(
                "📱", "💻", "⌨️", "🖥️", "📷", "🎧", "🎮", "🕹️", "📺", "🔋", "💡", "🔦", "📚", "📖", "📝", "✏️",
                "📌", "📎", "📅", "⏰", "🔒", "🔑", "🛠️", "⚙️", "💊", "🩹", "🚗", "🚕", "🚌", "🚆", "✈️", "🚀",
                "🚲", "🏠", "🏢", "🏥", "🏫", "🗺️", "🧭", "⚽", "🏀", "🎾", "🎯", "🎲", "🧩", "♟️", "🎸", "🎹"
            )
        ),
    )

    init {
        orientation = VERTICAL
        // Scrollable emoji grid fills remaining fixed height
        addView(scrollView, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        // Gboard-style bottom bar: [返回] [scrollable category pills] [⌫]
        val tabScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = OVER_SCROLL_NEVER
            addView(tabContainer, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        val bottomBar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(4), dp(8), dp(6))
        }
        bottomBar.addView(backBtn, LayoutParams(dp(58), dp(36)).apply { marginEnd = dp(4) })
        bottomBar.addView(tabScroll, LayoutParams(0, dp(36), 1f))
        bottomBar.addView(backspaceBtn, LayoutParams(dp(48), dp(36)).apply { marginStart = dp(4) })
        addView(bottomBar, LayoutParams(LayoutParams.MATCH_PARENT, dp(46)))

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
                setPadding(dp(11), dp(4), dp(11), dp(4))
                setOnClickListener {
                    feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
                    renderCategory(idx)
                }
            }
            tabViews.add(tv)
            tabContainer.addView(tv, LayoutParams(LayoutParams.WRAP_CONTENT, dp(28)).apply {
                marginEnd = dp(5)
            })
        }
    }

    fun applyPalette(newPalette: MonetPalette) {
        palette = newPalette
        setBackgroundColor(newPalette.keyboardBg)

        backBtn.background = GradientDrawable().apply {
            cornerRadius = 18f * density
            setColor(newPalette.keyPillBg)
        }
        backBtn.setTextColor(newPalette.keyPillFg)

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
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 23f)
                setPadding(dp(2), dp(7), dp(2), dp(7))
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
