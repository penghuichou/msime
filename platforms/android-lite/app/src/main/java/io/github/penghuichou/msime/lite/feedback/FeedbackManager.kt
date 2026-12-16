package io.github.penghuichou.msime.lite.feedback

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.Build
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
 * Gboard-inspired low-latency tactile & acoustic feedback triggered on ACTION_DOWN:
 * - Haptics: Android 11+ VibrationEffect.Composition PRIMITIVE_TICK / PRIMITIVE_LOW_TICK
 *   with differentiated amplitude per key zone.
 * - Sound: Low-latency SoundPool playing 4 synthesized crisp key transient clicks
 *   (letter, space, backspace, enter) with zero external audio asset overhead.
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

    private val supportsPrimitiveTick: Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            vibrator?.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_TICK) == true

    private val supportsPrimitiveLowTick: Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            vibrator?.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_LOW_TICK) == true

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

    private fun triggerHaptic(zone: KeyZone) {
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        val userScale = prefs.hapticsStrength / 100f

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && supportsPrimitiveTick) {
            val (primitive, baseScale) = when (zone) {
                KeyZone.LETTER -> VibrationEffect.Composition.PRIMITIVE_TICK to 0.42f
                KeyZone.SPACE -> VibrationEffect.Composition.PRIMITIVE_TICK to 0.56f
                KeyZone.BACKSPACE -> (if (supportsPrimitiveLowTick) VibrationEffect.Composition.PRIMITIVE_LOW_TICK else VibrationEffect.Composition.PRIMITIVE_TICK) to 0.62f
                KeyZone.MODIFIER -> VibrationEffect.Composition.PRIMITIVE_TICK to 0.52f
                KeyZone.ENTER -> VibrationEffect.Composition.PRIMITIVE_TICK to 0.72f
                KeyZone.SLIDE_TICK -> (if (supportsPrimitiveLowTick) VibrationEffect.Composition.PRIMITIVE_LOW_TICK else VibrationEffect.Composition.PRIMITIVE_TICK) to 0.28f
            }
            val finalScale = (baseScale * userScale).coerceIn(0.08f, 1.0f)
            val effect = VibrationEffect.startComposition()
                .addPrimitive(primitive, finalScale)
                .compose()
            v.vibrate(effect)
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val predefined = when (zone) {
                KeyZone.SLIDE_TICK -> VibrationEffect.EFFECT_TICK
                KeyZone.ENTER, KeyZone.BACKSPACE -> VibrationEffect.EFFECT_CLICK
                else -> VibrationEffect.EFFECT_TICK
            }
            v.vibrate(VibrationEffect.createPredefined(predefined))
            return
        }

        val durationMs = when (zone) {
            KeyZone.SLIDE_TICK -> 4L
            KeyZone.LETTER -> 7L
            KeyZone.SPACE, KeyZone.MODIFIER -> 9L
            KeyZone.BACKSPACE, KeyZone.ENTER -> 11L
        }
        val amp = (140 * userScale).toInt().coerceIn(20, 255)
        v.vibrate(VibrationEffect.createOneShot(durationMs, amp))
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

    /**
     * Synthesizes crisp, short damped-transient tactile clicks into cache WAV files
     * so SoundPool plays them with sub-10ms latency without bundling proprietary audio.
     */
    private fun loadSynthesizedSounds() {
        val dir = File(appContext.cacheDir, "msime_key_clicks").apply { mkdirs() }
        val specs = mapOf(
            KeyZone.LETTER to Triple(1180.0, 420.0, 12),
            KeyZone.SPACE to Triple(760.0, 260.0, 16),
            KeyZone.BACKSPACE to Triple(920.0, 310.0, 14),
            KeyZone.ENTER to Triple(1380.0, 520.0, 16),
        )
        runCatching {
            for ((zone, spec) in specs) {
                val wavFile = File(dir, "click_${zone.name.lowercase()}.wav")
                if (!wavFile.isFile || wavFile.length() < 64) {
                    writeClickWav(wavFile, spec.first, spec.second, spec.third)
                }
                soundIds[zone] = soundPool.load(wavFile.absolutePath, 1)
            }
            soundsReady = true
        }
    }

    private fun writeClickWav(file: File, highHz: Double, lowHz: Double, durationMs: Int) {
        val sampleRate = 44100
        val numSamples = (sampleRate * durationMs) / 1000
        val pcm = ByteArray(numSamples * 2)
        for (i in 0 until numSamples) {
            val t = i.toDouble() / sampleRate
            // Sharp wood/keycap transient: fast attack (~0.5ms), exponential decay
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

        val dataSize = pcm.size
        val fileSize = 36 + dataSize
        FileOutputStream(file).use { out ->
            out.write("RIFF".toByteArray())
            out.writeIntLE(fileSize)
            out.write("WAVE".toByteArray())
            out.write("fmt ".toByteArray())
            out.writeIntLE(16) // PCM chunk size
            out.writeShortLE(1) // PCM format
            out.writeShortLE(1) // mono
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
