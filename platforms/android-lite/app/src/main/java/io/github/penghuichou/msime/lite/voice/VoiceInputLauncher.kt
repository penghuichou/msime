package io.github.penghuichou.msime.lite.voice

import android.content.Context
import android.content.Intent
import android.inputmethodservice.InputMethodService
import android.provider.Settings
import android.view.inputmethod.InputMethodInfo
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.InputMethodSubtype
import android.widget.Toast

/**
 * Seamlessly invokes Google Voice Typing (the same system voice IME Gboard uses)
 * without bundling any speech recognition SDK or offline models into MSIME Lite.
 */
object VoiceInputLauncher {

    private val PREFERRED_VOICE_PACKAGES = listOf(
        "com.google.android.googlequicksearchbox",
        "com.google.android.tts",
        "com.google.android.inputmethod.latin",
    )

    fun launch(service: InputMethodService): Boolean {
        val imm = service.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            ?: return false

        val target = findVoiceSubtype(imm)
        if (target != null) {
            return runCatching {
                service.switchInputMethod(target.first.id, target.second)
                true
            }.getOrDefault(false)
        }

        Toast.makeText(
            service,
            "未检测到已启用的 Google 语音输入，请在系统「输入法设置」中开启 Google 语音输入",
            Toast.LENGTH_LONG
        ).show()

        runCatching {
            val intent = Intent(Settings.ACTION_INPUT_METHOD_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            service.startActivity(intent)
        }
        return false
    }

    private fun findVoiceSubtype(imm: InputMethodManager): Pair<InputMethodInfo, InputMethodSubtype>? {
        val enabled = imm.enabledInputMethodList
        var fallback: Pair<InputMethodInfo, InputMethodSubtype>? = null

        for (info in enabled) {
            val subtypes = imm.getEnabledInputMethodSubtypeList(info, true)
            for (sub in subtypes) {
                if (!sub.mode.equals("voice", ignoreCase = true)) continue
                if (PREFERRED_VOICE_PACKAGES.any { info.packageName.startsWith(it) }) {
                    return info to sub
                }
                if (fallback == null) {
                    fallback = info to sub
                }
            }
        }
        return fallback
    }
}
