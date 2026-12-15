package com.focusproof.app.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/**
 * Soft "beep-beep-beep" nudge on the phone speaker (0.2 feature).
 *
 * Three short sine tones (~0.15 s each with ~0.12 s gaps) are synthesised into
 * a WAV at runtime — no audio asset — and played through [SoundPool] on the
 * media stream at [VOLUME] (30 %). SoundPool is used instead of MediaPlayer so
 * the nudge can overlap the calm-music pad and never blocks the UI thread.
 *
 * The caller (SessionViewModel) decides *when* to fire; this class only keeps
 * a small internal debounce so rapid double calls cannot stack.
 */
class NudgePlayer(context: Context) {

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private var pool: SoundPool? = null
    private var soundId = 0
    private var lastPlayedAt = 0L

    /** Plays the triple beep. Safe to call from any thread; no-op if not ready. */
    fun play() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastPlayedAt < MIN_INTERVAL_MS) return
        val p = pool ?: buildPool().also { pool = it; soundId = load(it) }
        if (soundId == 0) return
        val streamVolume = audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 1
        if (streamVolume <= 0) return // phone is muted: do not make noise
        // Quiet nudge: never louder than 30 % even at full media volume.
        val volume = VOLUME
        p.play(soundId, volume, volume, 1, 0, 1f)
        lastPlayedAt = now
    }

    fun release() {
        pool?.release()
        pool = null
        soundId = 0
    }

    private fun buildPool(): SoundPool =
        SoundPool.Builder()
            .setMaxStreams(2)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            .build()

    private fun load(p: SoundPool): Int = try {
        val file = synthesize()
        p.load(file.path, 1)
    } catch (e: Exception) {
        Log.w(TAG, "nudge synthesis failed: ${e.message}")
        0
    }

    /**
     * Writes a ~0.7 s WAV: 440 / 587 / 659 Hz tones, 150 ms on, 120 ms off,
     * 8 ms attack/release per tone so there are no clicks.
     */
    private fun synthesize(): File {
        val file = File(appContext.cacheDir, "focusproof_nudge.wav")
        if (file.exists() && file.length() > 44) return file

        val sampleRate = 22_050
        val toneMs = 150
        val gapMs = 120
        val toneSamples = sampleRate * toneMs / 1000
        val gapSamples = sampleRate * gapMs / 1000
        val freqs = doubleArrayOf(440.0, 587.33, 659.25)
        val total = toneSamples * freqs.size + gapSamples * (freqs.size - 1)
        val data = ByteArray(total * 2)
        var idx = 0
        for (f in freqs) {
            for (i in 0 until toneSamples) {
                val t = i.toDouble() / sampleRate
                val env = min(1.0, min(i, toneSamples - 1 - i) / (sampleRate * 0.008))
                val v = sin(2 * PI * f * t) * env * 0.35 // quiet: -9 dBFS
                val s = (v * 32_767).toInt().coerceIn(-32_768, 32_767)
                data[idx++] = (s and 0xFF).toByte()
                data[idx++] = ((s shr 8) and 0xFF).toByte()
            }
            for (i in 0 until gapSamples) {
                data[idx++] = 0
                data[idx++] = 0
            }
        }
        // Trim the trailing gap.
        val bytes = data.copyOf(idx - gapSamples * 2)
        file.outputStream().use { out ->
            out.write(wavHeader(bytes.size, sampleRate))
            out.write(bytes)
        }
        return file
    }

    private fun wavHeader(dataSize: Int, sampleRate: Int): ByteArray {
        val channels = 1
        val bitsPerSample = 16
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val blockAlign = channels * bitsPerSample / 8
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray())
        header.putInt(36 + dataSize)
        header.put("WAVE".toByteArray())
        header.put("fmt ".toByteArray())
        header.putInt(16)
        header.putShort(1) // PCM
        header.putShort(channels.toShort())
        header.putInt(sampleRate)
        header.putInt(byteRate)
        header.putShort(blockAlign.toShort())
        header.putShort(bitsPerSample.toShort())
        header.put("data".toByteArray())
        header.putInt(dataSize)
        return header.array()
    }

    companion object {
        private const val TAG = "NudgePlayer"
        /** Maximum volume (0..1) relative to the stream volume. */
        const val VOLUME = 0.3f
        /** Internal safety debounce; the ViewModel additionally enforces 20 s. */
        private const val MIN_INTERVAL_MS = 3_000L
    }
}
