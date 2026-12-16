package io.github.penghuichou.msime.lite.settings

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.util.TypedValue
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import io.github.penghuichou.msime.lite.engine.AssetExtractor
import io.github.penghuichou.msime.lite.engine.NativeEngine
import io.github.penghuichou.msime.lite.feedback.FeedbackManager
import io.github.penghuichou.msime.lite.prefs.LitePrefs
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * Clean Material You (Monet) settings activity for MSIME Lite:
 * - Enable / Switch IME quick actions
 * - Scheme selector (Xiaohe Shuangpin / Quanpin)
 * - Auxiliary code settings (Xiaohe / Ziranma / Custom import, Direct Helpcode switch, Comma 4-code narrowing)
 * - Haptics & Sound sliders with live tactile preview
 * - User dictionary backup export / import (SAF)
 */
class SettingsActivity : AppCompatActivity() {

    private lateinit var prefs: LitePrefs
    private lateinit var feedback: FeedbackManager

    private val exportDictLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri: Uri? ->
        if (uri != null) exportUserDictionary(uri)
    }

    private val importDictLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) importUserDictionary(uri)
    }

    private val importHelpcodeLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) importCustomHelpcode(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = LitePrefs(this)
        feedback = FeedbackManager(this, prefs)

        val density = resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(36), dp(16), dp(32))
        }

        // Title header
        content.addView(TextView(this).apply {
            text = "MSIME Lite"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f)
            setPadding(dp(4), dp(4), dp(4), dp(2))
        })
        content.addView(TextView(this).apply {
            text = "极简莫奈取色 · Gboard 布局手感 · 全拼 / 小鹤双拼 + 辅助码"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            alpha = 0.72f
            setPadding(dp(4), 0, dp(4), dp(16))
        })

        // 1. Quick setup card
        content.addView(buildCard("快速启用") { box ->
            val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            btnRow.addView(MaterialButton(this).apply {
                text = "1. 启用输入法"
                setOnClickListener {
                    startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
                }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(8)
            })
            btnRow.addView(MaterialButton(this).apply {
                text = "2. 切换输入法"
                setOnClickListener {
                    val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
                    imm.showInputMethodPicker()
                }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            box.addView(btnRow)
        })

        // 2. Input scheme card
        content.addView(buildCard("输入方案") { box ->
            val group = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
            val rbShuangpin = RadioButton(this).apply {
                text = "小鹤双拼（默认）"
                id = ViewGroup.generateViewId()
            }
            val rbQuanpin = RadioButton(this).apply {
                text = "全拼"
                id = ViewGroup.generateViewId()
            }
            group.addView(rbShuangpin)
            group.addView(rbQuanpin)
            group.check(if (prefs.scheme == LitePrefs.SCHEME_QUANPIN) rbQuanpin.id else rbShuangpin.id)
            group.setOnCheckedChangeListener { _, checkedId ->
                prefs.scheme = if (checkedId == rbQuanpin.id) LitePrefs.SCHEME_QUANPIN else LitePrefs.SCHEME_SHUANGPIN
            }
            box.addView(group)

            box.addView(buildSwitch("双拼预编辑显示原始按键", prefs.shuangpinPreeditRaw) {
                prefs.shuangpinPreeditRaw = it
            })
            box.addView(buildSwitch("拼写纠错", prefs.autocorrect) {
                prefs.autocorrect = it
            })
        })

        // 3. Auxiliary code card
        content.addView(buildCard("辅助码与四码收缩") { box ->
            box.addView(buildSwitch("启用辅助码", prefs.helpcodeEnabled) {
                prefs.helpcodeEnabled = it
            })
            box.addView(buildSwitch("直接辅助码（无需引导键，直接跟打）", prefs.directHelpcode) {
                prefs.directHelpcode = it
            })
            box.addView(buildSwitch("编码中短按逗号（,）四码收缩（长按上屏逗号）", prefs.commaNarrowing) {
                prefs.commaNarrowing = it
            })
            box.addView(buildSwitch("候选词旁显示辅助码提示", prefs.showHelpcodeHint) {
                prefs.showHelpcodeHint = it
            })

            val hcGroup = RadioGroup(this).apply {
                orientation = RadioGroup.VERTICAL
                setPadding(0, dp(6), 0, dp(4))
            }
            val rbXiaohe = RadioButton(this).apply {
                text = "小鹤形码"
                id = ViewGroup.generateViewId()
            }
            val rbZrm = RadioButton(this).apply {
                text = "自然码辅助码"
                id = ViewGroup.generateViewId()
            }
            val rbCustom = RadioButton(this).apply {
                text = if (prefs.customHelpcodeLabel.isNotEmpty()) "自定义：${prefs.customHelpcodeLabel}" else "自定义辅助码表（未导入）"
                id = ViewGroup.generateViewId()
                isEnabled = prefs.customHelpcodeLabel.isNotEmpty()
            }
            hcGroup.addView(rbXiaohe)
            hcGroup.addView(rbZrm)
            hcGroup.addView(rbCustom)
            when {
                prefs.helpcodeSchema == LitePrefs.HELPCODE_ZIRANMA -> hcGroup.check(rbZrm.id)
                prefs.helpcodeSchema.startsWith("custom/") && rbCustom.isEnabled -> hcGroup.check(rbCustom.id)
                else -> hcGroup.check(rbXiaohe.id)
            }
            hcGroup.setOnCheckedChangeListener { _, checkedId ->
                prefs.helpcodeSchema = when (checkedId) {
                    rbZrm.id -> LitePrefs.HELPCODE_ZIRANMA
                    rbCustom.id -> "custom/user_helpcode"
                    else -> LitePrefs.HELPCODE_XIAOHE
                }
            }
            box.addView(hcGroup)

            box.addView(MaterialButton(this).apply {
                text = "导入自定义辅助码表 (.txt)"
                setOnClickListener {
                    importHelpcodeLauncher.launch(arrayOf("text/plain", "*/*"))
                }
            })
        })

        // 4. Tactile & acoustic feedback card
        content.addView(buildCard("Gboard 触觉与按键音") { box ->
            box.addView(buildSwitch("按键震动（线性马达 PRIMITIVE_TICK）", prefs.hapticsEnabled) {
                prefs.hapticsEnabled = it
            })
            box.addView(buildSlider("震动强度", 10f, 100f, prefs.hapticsStrength.toFloat()) { v ->
                prefs.hapticsStrength = v.toInt()
                feedback.performFeedback(FeedbackManager.KeyZone.LETTER)
            })
            box.addView(buildSwitch("低延迟按键音（SoundPool）", prefs.soundEnabled) {
                prefs.soundEnabled = it
            })
            box.addView(buildSlider("按键音量", 5f, 100f, prefs.soundVolume.toFloat()) { v ->
                prefs.soundVolume = v.toInt()
                feedback.performFeedback(FeedbackManager.KeyZone.LETTER)
            })
            box.addView(buildSwitch("按键弹出预览气泡", prefs.keyPopupEnabled) {
                prefs.keyPopupEnabled = it
            })
            box.addView(buildSlider("键盘高度比例 (%)", 85f, 125f, prefs.keyboardHeightPercent.toFloat()) { v ->
                prefs.keyboardHeightPercent = v.toInt()
            })
        })

        // 5. User lexicon persistence card
        content.addView(buildCard("个人词库持久化与备份（告别丢失词库）") { box ->
            box.addView(buildSwitch("启用本地词频与自造词学习", prefs.learning) {
                prefs.learning = it
            })
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(8), 0, 0)
            }
            row.addView(MaterialButton(this).apply {
                text = "导出词库备份"
                setOnClickListener {
                    exportDictLauncher.launch("msime_lite_user_dict.db")
                }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(8)
            })
            row.addView(MaterialButton(this).apply {
                text = "恢复词库备份"
                setOnClickListener {
                    importDictLauncher.launch(arrayOf("application/octet-stream", "*/*"))
                }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            box.addView(row)
        })

        // 6. About & Open Source card
        content.addView(buildCard("开源许可") { box ->
            box.addView(TextView(this).apply {
                text = "基于水杉输入法（MSIME）纯 Rust 引擎构建，采用 GPL-3.0-only 协议开源。\n" +
                    "· 零遥测、零云端上传、零广告\n" +
                    "· 语音输入直接调用系统 Google 语音输入\n" +
                    "· 词库数据保留上游 rime-ice (GPL-3.0) / CC-BY-SA-4.0 / SCOWL 许可声明"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                alpha = 0.78f
            })
        })

        val scroll = ScrollView(this).apply { addView(content) }
        setContentView(scroll)
    }

    override fun onDestroy() {
        super.onDestroy()
        feedback.release()
    }

    private fun buildCard(title: String, populate: (LinearLayout) -> Unit): MaterialCardView {
        val density = resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val inner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        inner.addView(TextView(this).apply {
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
            setPadding(0, 0, 0, dp(8))
        })
        populate(inner)

        return MaterialCardView(this).apply {
            radius = 16f * density
            cardElevation = 0f
            addView(inner)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(12)
            }
        }
    }

    private fun buildSwitch(label: String, initial: Boolean, onChanged: (Boolean) -> Unit): MaterialSwitch {
        return MaterialSwitch(this).apply {
            text = label
            isChecked = initial
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setOnCheckedChangeListener { _, checked -> onChanged(checked) }
        }
    }

    private fun buildSlider(label: String, from: Float, to: Float, value: Float, onChanged: (Float) -> Unit): LinearLayout {
        val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val title = TextView(this).apply {
            text = "$label: ${value.toInt()}"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            alpha = 0.8f
        }
        val slider = Slider(this).apply {
            valueFrom = from
            valueTo = to
            stepSize = 5f
            this.value = value.coerceIn(from, to)
            addOnChangeListener { _, v, fromUser ->
                title.text = "$label: ${v.toInt()}"
                if (fromUser) onChanged(v)
            }
        }
        container.addView(title)
        container.addView(slider)
        return container
    }

    private fun exportUserDictionary(uri: Uri) {
        runCatching {
            val tmp = File(cacheDir, "export_user_dict.db")
            val dirs = AssetExtractor.ensureExtracted(this)
            val journal = File(dirs.userDataDir, "msime_user.db")
            // Try active engine flush first; fallback to direct file copy if IME service isn't running yet
            val resp = runCatching { NativeEngine.exportUserDictionary(tmp.absolutePath) }.getOrNull()
            val source = if (resp?.ok == true && tmp.isFile) tmp else journal
            require(source.isFile) { "尚未产生个人词库记录，请先使用输入法打字后再导出" }
            contentResolver.openOutputStream(uri)?.use { out ->
                FileInputStream(source).use { inp -> inp.copyTo(out) }
            } ?: error("无法写入目标文件")
            tmp.delete()
        }.onSuccess {
            Toast.makeText(this, "个人词库备份导出成功", Toast.LENGTH_SHORT).show()
        }.onFailure { e ->
            Toast.makeText(this, "导出失败: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun importUserDictionary(uri: Uri) {
        runCatching {
            val tmp = File(cacheDir, "import_user_dict.db")
            contentResolver.openInputStream(uri)?.use { inp ->
                FileOutputStream(tmp).use { out -> inp.copyTo(out) }
            } ?: error("无法读取备份文件")

            val resp = runCatching { NativeEngine.importUserDictionary(tmp.absolutePath) }.getOrNull()
            if (resp?.ok != true) {
                // If IME service isn't active yet, stage directly into userDataDir and clear generation dir for replay
                val dirs = AssetExtractor.ensureExtracted(this)
                tmp.copyTo(File(dirs.userDataDir, "msime_user.db"), overwrite = true)
                File(dirs.userDataDir, "dictionaries/${AssetExtractor.CONTENT_ID}").deleteRecursively()
            }
            tmp.delete()
        }.onSuccess {
            Toast.makeText(this, "个人词库已恢复，下次调出键盘立即生效", Toast.LENGTH_LONG).show()
        }.onFailure { e ->
            Toast.makeText(this, "恢复失败: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun importCustomHelpcode(uri: Uri) {
        runCatching {
            val dirs = AssetExtractor.ensureExtracted(this)
            val destDir = File(dirs.userDataDir, "helpcodes/custom").apply { mkdirs() }
            val destFile = File(destDir, "user_helpcode.txt")
            contentResolver.openInputStream(uri)?.use { inp ->
                FileOutputStream(destFile).use { out -> inp.copyTo(out) }
            } ?: error("无法读取辅助码文件")
            prefs.customHelpcodeLabel = "user_helpcode.txt"
            prefs.helpcodeSchema = "custom/user_helpcode"
            prefs.helpcodeEnabled = true
        }.onSuccess {
            Toast.makeText(this, "自定义辅助码表导入成功，已自动启用", Toast.LENGTH_LONG).show()
            recreate()
        }.onFailure { e ->
            Toast.makeText(this, "导入失败: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }
}
