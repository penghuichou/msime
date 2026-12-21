package io.github.penghuichou.msime.lite.feedback

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import io.github.penghuichou.msime.lite.prefs.LitePrefs
import java.io.File
import java.io.FileOutputStream
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Gboard-aligned tactile & acoustic feedback triggered on ACTION_DOWN:
 * - Android 13+ (API 33+): uses VibrationAttributes.USAGE_TOUCH so the system haptics
 *   pipeline treats IME clicks with full tactile priority (fixes weak/suppressed haptics on Pixel!).
 * - Uses PRIMITIVE_CLICK (crisp mechanical snap on Pixel X-axis linear motors) with a strong,
 *   responsive strength curve plus differentiated amplitudes per key zone.
 * - SoundPool plays 4 short synthesized tactile transients with sub-10ms latency.
 */
class FeedbackManager(context: Context, private val prefs: LitePrefs) {

    enum class KeyZone {
        LETTER,
        SPACE,
        BACKSPACE,
        MODIFIER,
        ENTER,
        SLIDE_TICK,
    }

    private val appContext = context.applicationContext
    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    private val supportsPrimitiveClick: Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            vibrator?.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_CLICK) == true

    private val supportsPrimitiveTick: Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            vibrator?.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_TICK) == true

    private val touchVibrationAttributes: VibrationAttributes? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            VibrationAttributes.Builder()
                .setUsage(VibrationAttributes.USAGE_TOUCH)
                .build()
        } else {
            null
        }

    private val soundPool: SoundPool
    private val soundIds = HashMap<KeyZone, Int>()
    private var soundsReady = false

    init {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        soundPool = SoundPool.Builder()
            .setMaxStreams(6)
            .setAudioAttributes(attrs)
            .build()
        loadSynthesizedSounds()
    }

    fun performFeedback(zone: KeyZone) {
        if (prefs.hapticsEnabled) {
            triggerHaptic(zone)
        }
        if (prefs.soundEnabled && zone != KeyZone.SLIDE_TICK) {
            triggerSound(zone)
        }
    }

    private fun vibrateWithTouchAttrs(v: Vibrator, effect: VibrationEffect) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && touchVibrationAttributes != null) {
            v.vibrate(effect, touchVibrationAttributes)
        } else {
            @Suppress("DEPRECATION")
            v.vibrate(effect)
        }
    }

    private fun triggerHaptic(zone: KeyZone) {
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        val strength = prefs.hapticsStrength / 100f

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && (supportsPrimitiveClick || supportsPrimitiveTick)) {
            // Slide ticks use light PRIMITIVE_TICK; normal keystrokes use fuller PRIMITIVE_CLICK
            if (zone == KeyZone.SLIDE_TICK && supportsPrimitiveTick) {
                val scale = (0.35f + 0.45f * strength).coerceIn(0.20f, 0.85f)
                val effect = VibrationEffect.startComposition()
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, scale)
                    .compose()
                vibrateWithTouchAttrs(v, effect)
                return
            }

            val primitive = if (supportsPrimitiveClick) {
                VibrationEffect.Composition.PRIMITIVE_CLICK
            } else {
                VibrationEffect.Composition.PRIMITIVE_TICK
            }

            // Generous tactile curve calibrated for Pixel X-axis linear motors:
            // At default 65%: letter ~0.78, enter/backspace ~0.92; at 100%: full 1.0 crisp snap.
            val zoneBias = when (zone) {
                KeyZone.LETTER -> 0.0f
                KeyZone.SPACE -> 0.08f
                KeyZone.MODIFIER -> 0.06f
                KeyZone.BACKSPACE -> 0.14f
                KeyZone.ENTER -> 0.18f
                KeyZone.SLIDE_TICK -> -0.25f
            }
            val finalScale = (0.35f + 0.65f * strength + zoneBias).coerceIn(0.25f, 1.0f)

            val comp = VibrationEffect.startComposition()
                .addPrimitive(primitive, finalScale)
            // When user cranks strength near maximum (>= 85%), add a micro follow-up pulse on heavy keys
            if (prefs.hapticsStrength >= 85 && (zone == KeyZone.ENTER || zone == KeyZone.BACKSPACE)) {
                comp.addPrimitive(primitive, 0.55f, 8)
            }
            vibrateWithTouchAttrs(v, comp.compose())
            return
        }

        // Fallback for older devices without primitive support
        val baseMs = when (zone) {
            KeyZone.SLIDE_TICK -> 6L
            KeyZone.LETTER -> 12L
            KeyZone.SPACE, KeyZone.MODIFIER -> 15L
            KeyZone.BACKSPACE, KeyZone.ENTER -> 18L
        }
        val durationMs = (baseMs * (0.65f + 0.65f * strength)).toLong().coerceIn(5L, 30L)
        val amp = (110 + 145 * strength).toInt().coerceIn(80, 255)
        vibrateWithTouchAttrs(v, VibrationEffect.createOneShot(durationMs, amp))
    }

    private fun triggerSound(zone: KeyZone) {
        if (!soundsReady) return
        val key = when (zone) {
            KeyZone.MODIFIER -> KeyZone.LETTER
            else -> zone
        }
        val id = soundIds[key] ?: return
        val vol = (prefs.soundVolume / 100f).coerceIn(0.05f, 1.0f)
        val rate = when (zone) {
            KeyZone.MODIFIER -> 0.94f
            else -> 1.0f
        }
        soundPool.play(id, vol, vol, 1, 0, rate)
    }

    private fun loadSynthesizedSounds() {
        runCatching { File(appContext.cacheDir, "msime_key_clicks_v2").deleteRecursively() }
        val dir = File(appContext.cacheDir, "msime_key_clicks_v3").apply { mkdirs() }
        val specs = mapOf(
            KeyZone.LETTER to Triple(1180.0, 420.0, 12),
            KeyZone.SPACE to Triple(760.0, 260.0, 16),
            KeyZone.BACKSPACE to Triple(1960.0, 960.0, 10),
            KeyZone.ENTER to Triple(1380.0, 520.0, 16),
        )
        runCatching {
            for ((zone, spec) in specs) {
                val wavFile = File(dir, "click_${zone.name.lowercase()}.wav")
                if (!wavFile.isFile || wavFile.length() < 64) {
                    if (zone == KeyZone.BACKSPACE) {
                        writeCrispBackspaceWav(wavFile, spec.first, spec.second, spec.third)
                    } else {
                        writeClickWav(wavFile, spec.first, spec.second, spec.third)
                    }
                }
                soundIds[zone] = soundPool.load(wavFile.absolutePath, 1)
            }
            soundsReady = true
        }
    }

    /** 对齐 Gboard 删除键清脆高音短促点击声（快起音 + 高频谐波 + 迅速衰减） */
    private fun writeCrispBackspaceWav(file: File, highHz: Double, midHz: Double, durationMs: Int) {
        val sampleRate = 44100
        val numSamples = (sampleRate * durationMs) / 1000
        val pcm = ByteArray(numSamples * 2)
        for (i in 0 until numSamples) {
            val t = i.toDouble() / sampleRate
            val attack = (i / 8.0).coerceAtMost(1.0)
            val envSnap = exp(-t * 920.0)
            val envHigh = exp(-t * 580.0)
            val envMid = exp(-t * 380.0)
            val wave = (
                0.58 * envHigh * sin(2.0 * PI * highHz * t) +
                    0.28 * envMid * sin(2.0 * PI * midHz * t) +
                    0.14 * envSnap * sin(2.0 * PI * 3350.0 * t)
                ) * attack
            val sample = (wave * 25500.0).toInt().coerceIn(-32767, 32767)
            pcm[i * 2] = (sample and 0xFF).toByte()
            pcm[i * 2 + 1] = ((sample shr 8) and 0xFF).toByte()
        }
        writeWavFile(file, sampleRate, pcm)
    }

    private fun writeClickWav(file: File, highHz: Double, lowHz: Double, durationMs: Int) {
        val sampleRate = 44100
        val numSamples = (sampleRate * durationMs) / 1000
        val pcm = ByteArray(numSamples * 2)
        for (i in 0 until numSamples) {
            val t = i.toDouble() / sampleRate
            val attack = (i / 18.0).coerceAtMost(1.0)
            val envHigh = exp(-t * 420.0)
            val envLow = exp(-t * 210.0)
            val wave = (
                0.55 * envHigh * sin(2.0 * PI * highHz * t) +
                    0.45 * envLow * sin(2.0 * PI * lowHz * t)
                ) * attack
            val sample = (wave * 24000.0).toInt().coerceIn(-32767, 32767)
            pcm[i * 2] = (sample and 0xFF).toByte()
            pcm[i * 2 + 1] = ((sample shr 8) and 0xFF).toByte()
        }
        writeWavFile(file, sampleRate, pcm)
    }

    private fun writeWavFile(file: File, sampleRate: Int, pcm: ByteArray) {
        val dataSize = pcm.size
        val fileSize = 36 + dataSize
        FileOutputStream(file).use { out ->
            out.write("RIFF".toByteArray())
            out.writeIntLE(fileSize)
            out.write("WAVE".toByteArray())
            out.write("fmt ".toByteArray())
            out.writeIntLE(16)
            out.writeShortLE(1)
            out.writeShortLE(1)
            out.writeIntLE(sampleRate)
            out.writeIntLE(sampleRate * 2)
            out.writeShortLE(2)
            out.writeShortLE(16)
            out.write("data".toByteArray())
            out.writeIntLE(dataSize)
            out.write(pcm)
        }
    }

    private fun FileOutputStream.writeIntLE(v: Int) {
        write(v and 0xFF)
        write((v shr 8) and 0xFF)
        write((v shr 16) and 0xFF)
        write((v shr 24) and 0xFF)
    }

    private fun FileOutputStream.writeShortLE(v: Int) {
        write(v and 0xFF)
        write((v shr 8) and 0xFF)
    }

    fun release() {
        soundPool.release()
    }
}
