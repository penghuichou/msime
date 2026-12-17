package io.github.penghuichou.msime.lite.ui

import android.app.Dialog
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.IBinder
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.inputmethod.InputMethodInfo
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import io.github.penghuichou.msime.lite.R
import io.github.penghuichou.msime.lite.feedback.FeedbackManager
import io.github.penghuichou.msime.lite.theme.MonetPalette

/**
 * 1:1 复刻 Pixel Material 3 Expressive 居中圆角「键盘」悬浮选择器：
 * - 最上方固定展示当前输入法 MSIME Lite 的「简体中文」与「English (US)」连体分组卡片
 * - 最下方仅列出手机已启用的其他真实键盘（如 Gboard），自动过滤「Google 自动填充」「Google 语音输入」等非键盘项
 * - 选中态使用莫奈深色高亮胶囊，采用清晰透明文字徽标（拼 / US），绝不出现实心白圆点
 */
class KeyboardPickerDialog(
    private val context: Context,
    private val feedback: FeedbackManager,
) {

    interface Listener {
        fun onSelectChinese()
        fun onSelectEnglish()
        fun onSwitchToSystemIme(imeId: String)
        fun onOpenSystemImePicker()
        fun onOpenSettings()
    }

    private val density = context.resources.displayMetrics.density
    private var dialog: Dialog? = null

    private fun dp(v: Int): Int = (v * density).toInt()
    private fun dpf(v: Float): Float = v * density

    fun dismiss() {
        runCatching { dialog?.dismiss() }
        dialog = null
    }

    fun show(
        windowToken: IBinder?,
        palette: MonetPalette,
        isEnglish: Boolean,
        chineseSchemeLabel: String,
        listener: Listener,
    ) {
        if (windowToken == null) return
        dismiss()

        val selectedBg = palette.candidateFirstText
        val selectedFg = if (ColorUtils.calculateLuminance(selectedBg) > 0.42) {
            Color.parseColor("#111315")
        } else {
            Color.WHITE
        }
        val selectedSubFg = ColorUtils.setAlphaComponent(selectedFg, 200)
        val unselectedBg = if (palette.isDark) {
            palette.keyNormalBg
        } else {
            ColorUtils.blendARGB(palette.settingsBg, Color.WHITE, 0.72f)
        }
        val titleFg = palette.settingsTitle
        val subFg = palette.settingsSubtitle

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(18))
            background = GradientDrawable().apply {
                cornerRadius = dpf(28f)
                setColor(palette.settingsCardBg)
            }
            elevation = dpf(12f)
        }

        // 顶部标题栏：居中「键盘」+ 右侧设置齿轮
        val header = FrameLayout(context).apply {
            setPadding(dp(4), dp(2), dp(4), dp(14))
        }
        val titleView = TextView(context).apply {
            text = "键盘"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(titleFg)
            gravity = Gravity.CENTER
        }
        val settingsBtn = ImageView(context).apply {
            setImageResource(R.drawable.ic_toolbar_settings)
            setColorFilter(titleFg)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(7), dp(7), dp(7), dp(7))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
                dismiss()
                listener.onOpenSettings()
            }
        }
        header.addView(
            titleView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER,
            )
        )
        header.addView(
            settingsBtn,
            FrameLayout.LayoutParams(dp(36), dp(36), Gravity.END or Gravity.CENTER_VERTICAL)
        )
        root.addView(
            header,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )

        val contentList = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        // 分组标题：当前输入法 MSIME Lite 置顶
        val selfHeader = TextView(context).apply {
            text = "MSIME Lite"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(titleFg)
            setPadding(dp(8), 0, dp(8), dp(8))
        }
        contentList.addView(
            selfHeader,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )

        // 卡片 1：简体中文（连体上圆角大、下圆角小）
        contentList.addView(
            buildSubtypeCard(
                badgeText = "拼",
                title = "简体中文",
                subtitle = chineseSchemeLabel,
                selected = !isEnglish,
                topRadiusDp = 20f,
                bottomRadiusDp = 6f,
                selectedBg = selectedBg,
                selectedFg = selectedFg,
                selectedSubFg = selectedSubFg,
                unselectedBg = unselectedBg,
                titleFg = titleFg,
                subFg = subFg,
            ) {
                feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
                dismiss()
                listener.onSelectChinese()
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(3) }
        )

        // 卡片 2：English (US)（连体上圆角小、下圆角大）
        contentList.addView(
            buildSubtypeCard(
                badgeText = "US",
                title = "English (US)",
                subtitle = null,
                selected = isEnglish,
                topRadiusDp = 6f,
                bottomRadiusDp = 20f,
                selectedBg = selectedBg,
                selectedFg = selectedFg,
                selectedSubFg = selectedSubFg,
                unselectedBg = unselectedBg,
                titleFg = titleFg,
                subFg = subFg,
            ) {
                feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
                dismiss()
                listener.onSelectEnglish()
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )

        // 最下方：精简后的其他已启用键盘（如 Gboard），过滤掉自动填充与语音服务
        val otherImes = loadOtherKeyboardImes()
        if (otherImes.isNotEmpty()) {
            contentList.addView(
                View(context),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(14))
            )
            otherImes.forEachIndexed { idx, (imeId, label) ->
                contentList.addView(
                    buildOtherImeCard(
                        label = label,
                        cardBg = unselectedBg,
                        titleFg = titleFg,
                    ) {
                        feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
                        dismiss()
                        listener.onSwitchToSystemIme(imeId)
                    },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                        .apply { if (idx > 0) topMargin = dp(8) }
                )
            }
        } else {
            contentList.addView(
                View(context),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(14))
            )
            contentList.addView(
                buildOtherImeCard(
                    label = "切换其他系统输入法",
                    cardBg = unselectedBg,
                    titleFg = titleFg,
                ) {
                    feedback.performFeedback(FeedbackManager.KeyZone.MODIFIER)
                    dismiss()
                    listener.onOpenSystemImePicker()
                },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            )
        }

        val scroll = ScrollView(context).apply {
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(
                contentList,
                ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            )
        }
        root.addView(
            scroll,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )

        val d = Dialog(context).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setContentView(root)
            setCancelable(true)
            setCanceledOnTouchOutside(true)
            window?.apply {
                setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                val lp = attributes
                lp.token = windowToken
                lp.type = WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG
                lp.width = (context.resources.displayMetrics.widthPixels * 0.80f).toInt()
                    .coerceAtMost(dp(332))
                lp.height = WindowManager.LayoutParams.WRAP_CONTENT
                lp.gravity = Gravity.CENTER
                lp.dimAmount = 0.45f
                addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                addFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM)
                attributes = lp
            }
        }
        dialog = d
        runCatching { d.show() }.onFailure {
            dialog = null
            listener.onOpenSystemImePicker()
        }
    }

    private fun buildSubtypeCard(
        badgeText: String,
        title: String,
        subtitle: String?,
        selected: Boolean,
        topRadiusDp: Float,
        bottomRadiusDp: Float,
        selectedBg: Int,
        selectedFg: Int,
        selectedSubFg: Int,
        unselectedBg: Int,
        titleFg: Int,
        subFg: Int,
        onClick: () -> Unit,
    ): LinearLayout {
        val tr = dpf(topRadiusDp)
        val br = dpf(bottomRadiusDp)
        val fg = if (selected) selectedFg else titleFg
        val sfg = if (selected) selectedSubFg else subFg

        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(56)
            setPadding(dp(16), dp(11), dp(18), dp(11))
            background = GradientDrawable().apply {
                cornerRadii = floatArrayOf(tr, tr, tr, tr, br, br, br, br)
                setColor(if (selected) selectedBg else unselectedBg)
            }
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }

        val badge = TextView(context).apply {
            text = badgeText
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (badgeText.length == 1) 14.5f else 12.5f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(fg)
        }
        row.addView(badge, LinearLayout.LayoutParams(dp(32), ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginEnd = dp(12)
        })

        val textCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }
        textCol.addView(
            TextView(context).apply {
                text = title
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(fg)
            }
        )
        if (!subtitle.isNullOrEmpty()) {
            textCol.addView(
                TextView(context).apply {
                    text = subtitle
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                    setTextColor(sfg)
                },
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(1) }
            )
        }
        row.addView(textCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        return row
    }

    private fun buildOtherImeCard(
        label: String,
        cardBg: Int,
        titleFg: Int,
        onClick: () -> Unit,
    ): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(54)
            setPadding(dp(20), dp(12), dp(20), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dpf(20f)
                setColor(cardBg)
            }
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
            addView(
                TextView(context).apply {
                    text = label
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    setTextColor(titleFg)
                },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
        }
    }

    private fun loadOtherKeyboardImes(): List<Pair<String, String>> {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            ?: return emptyList()
        val pm = context.packageManager
        val selfPkg = context.packageName
        val out = ArrayList<Pair<String, String>>()
        for (imi in imm.enabledInputMethodList) {
            if (imi.packageName == selfPkg) continue
            if (isAuxiliaryOrNonKeyboardIme(imi, pm)) continue
            val label = runCatching { imi.loadLabel(pm).toString().trim() }.getOrDefault("")
            if (label.isEmpty()) continue
            out.add(imi.id to label)
        }
        return out
    }

    private fun isAuxiliaryOrNonKeyboardIme(imi: InputMethodInfo, pm: PackageManager): Boolean {
        val pkg = imi.packageName.lowercase()
        // 过滤 Google 自动填充、语音输入等非实体键盘服务
        if (pkg == "com.google.android.gms" ||
            pkg == "com.google.android.tts" ||
            pkg == "com.google.android.googlequicksearchbox" ||
            pkg.contains("autofill") ||
            pkg.contains("voice") ||
            pkg.contains("speech")
        ) {
            return true
        }
        val subtypeCount = imi.subtypeCount
        if (subtypeCount > 0) {
            val hasRealKeyboardSubtype = (0 until subtypeCount).any { idx ->
                val sub = imi.getSubtypeAt(idx)
                !sub.isAuxiliary && sub.mode.equals("keyboard", ignoreCase = true)
            }
            if (!hasRealKeyboardSubtype) return true
        }
        val label = runCatching { imi.loadLabel(pm).toString().lowercase() }.getOrDefault("")
        if (label.contains("自动填充") ||
            label.contains("语音输入") ||
            label.contains("autofill") ||
            label.contains("voice typing")
        ) {
            return true
        }
        return false
    }
}
