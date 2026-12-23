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
import kotlin.math.abs
import kotlin.math.cos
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
        val id = soundIds[zone] ?: soundIds[KeyZone.LETTER] ?: return
        val vol = (prefs.soundVolume / 100f).coerceIn(0.05f, 1.0f)
        soundPool.play(id, vol, vol, 1, 0, 1.0f)
    }

    private data class ThockSpec(
        val durationMs: Int,
        val lpfHz: Double,
        val hpfHz: Double,
        val noiseDecay: Double,
        val thumpStartHz: Double,
        val thumpEndHz: Double,
        val thumpDecay: Double,
        val noiseMix: Double,
        val thumpMix: Double,
        val peakAmp: Double,
        val seed: Int,
    )

    private fun loadSynthesizedSounds() {
        runCatching { File(appContext.cacheDir, "msime_key_clicks_v2").deleteRecursively() }
        runCatching { File(appContext.cacheDir, "msime_key_clicks_v3").deleteRecursively() }
        runCatching { File(appContext.cacheDir, "msime_key_clicks_v4").deleteRecursively() }
        val dir = File(appContext.cacheDir, "msime_key_clicks_v5").apply { mkdirs() }
        // 对齐 Gboard 无音高沉闷触感声：二阶低通滤波宽带瞬态噪声 + 极短下扫低频敲击体，彻底消除纯正弦共振带来的“鼻音感”
        val specs = mapOf(
            KeyZone.LETTER to ThockSpec(
                durationMs = 10,
                lpfHz = 740.0,
                hpfHz = 95.0,
                noiseDecay = 620.0,
                thumpStartHz = 185.0,
                thumpEndHz = 68.0,
                thumpDecay = 680.0,
                noiseMix = 0.65,
                thumpMix = 0.35,
                peakAmp = 23500.0,
                seed = 0x1A2B3C4D,
            ),
            KeyZone.MODIFIER to ThockSpec(
                durationMs = 10,
                lpfHz = 640.0,
                hpfHz = 90.0,
                noiseDecay = 660.0,
                thumpStartHz = 165.0,
                thumpEndHz = 62.0,
                thumpDecay = 700.0,
                noiseMix = 0.62,
                thumpMix = 0.38,
                peakAmp = 21500.0,
                seed = 0x2B3C4D5E,
            ),
            KeyZone.SPACE to ThockSpec(
                durationMs = 12,
                lpfHz = 520.0,
                hpfHz = 75.0,
                noiseDecay = 500.0,
                thumpStartHz = 148.0,
                thumpEndHz = 56.0,
                thumpDecay = 540.0,
                noiseMix = 0.56,
                thumpMix = 0.44,
                peakAmp = 24000.0,
                seed = 0x3C4D5E6F,
            ),
            KeyZone.ENTER to ThockSpec(
                durationMs = 12,
                lpfHz = 650.0,
                hpfHz = 85.0,
                noiseDecay = 540.0,
                thumpStartHz = 172.0,
                thumpEndHz = 64.0,
                thumpDecay = 580.0,
                noiseMix = 0.60,
                thumpMix = 0.40,
                peakAmp = 24000.0,
                seed = 0x4D5E6F7A,
            ),
            KeyZone.BACKSPACE to ThockSpec(
                durationMs = 9,
                lpfHz = 1120.0,
                hpfHz = 175.0,
                noiseDecay = 780.0,
                thumpStartHz = 215.0,
                thumpEndHz = 88.0,
                thumpDecay = 820.0,
                noiseMix = 0.72,
                thumpMix = 0.28,
                peakAmp = 16200.0,
                seed = 0x5E6F7A8B,
            ),
        )
        runCatching {
            for ((zone, spec) in specs) {
                val wavFile = File(dir, "click_${zone.name.lowercase()}.wav")
                if (!wavFile.isFile || wavFile.length() < 64) {
                    writeMutedThockWav(wavFile, spec)
                }
                soundIds[zone] = soundPool.load(wavFile.absolutePath, 1)
            }
            soundsReady = true
        }
    }

    /**
     * 合成 Gboard 风格无音高敲击声：
     * 1) 确定性白噪声经串联二阶低通 + 一阶高通塑形，模拟指腹敲击哑光键帽的短促瞬态
     * 2) 叠加极短下扫低频闷击体（无持续中高频正弦共振），获得温暖沉闷的手感
     */
    private fun writeMutedThockWav(file: File, spec: ThockSpec) {
        val sampleRate = 44100
        val numSamples = (sampleRate * spec.durationMs) / 1000
        val raw = DoubleArray(numSamples)
        val lpfAlpha = 1.0 - exp(-2.0 * PI * spec.lpfHz / sampleRate)
        val hpfAlpha = exp(-2.0 * PI * spec.hpfHz / sampleRate)

        var rng = spec.seed
        var lp1 = 0.0
        var lp2 = 0.0
        var prevLp2 = 0.0
        var hp = 0.0
        var phase = 0.0
        var maxAbs = 1e-6

        val attackSamples = 12.0
        val fadeStart = (numSamples * 0.72).toInt().coerceAtLeast(1)
        val fadeLen = (numSamples - fadeStart).coerceAtLeast(1)

        for (i in 0 until numSamples) {
            val t = i.toDouble() / sampleRate
            // Xorshift32 确定性白噪声 [-1.0, 1.0]
            rng = rng xor (rng shl 13)
            rng = rng xor (rng ushr 17)
            rng = rng xor (rng shl 5)
            val white = (rng.toDouble() / Int.MAX_VALUE.toDouble()).coerceIn(-1.0, 1.0)

            lp1 += lpfAlpha * (white - lp1)
            lp2 += lpfAlpha * (lp1 - lp2)
            hp = hpfAlpha * (hp + lp2 - prevLp2)
            prevLp2 = lp2

            val noiseEnv = exp(-t * spec.noiseDecay)
            val thumpEnv = exp(-t * spec.thumpDecay)
            val instFreq = spec.thumpEndHz + (spec.thumpStartHz - spec.thumpEndHz) * exp(-t * 480.0)
            phase += 2.0 * PI * instFreq / sampleRate

            val attack = (i / attackSamples).coerceAtMost(1.0)
            val tail = if (i >= fadeStart) {
                val p = (i - fadeStart).toDouble() / fadeLen.toDouble()
                0.5 * (1.0 + cos(PI * p))
            } else {
                1.0
            }

            val sampleVal = (spec.noiseMix * hp * noiseEnv * 2.6 + spec.thumpMix * sin(phase) * thumpEnv) * attack * tail
            raw[i] = sampleVal
            val a = abs(sampleVal)
            if (a > maxAbs) maxAbs = a
        }

        val scale = spec.peakAmp / maxAbs
        val pcm = ByteArray(numSamples * 2)
        for (i in 0 until numSamples) {
            val s = (raw[i] * scale).toInt().coerceIn(-32767, 32767)
            pcm[i * 2] = (s and 0xFF).toByte()
            pcm[i * 2 + 1] = ((s shr 8) and 0xFF).toByte()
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
