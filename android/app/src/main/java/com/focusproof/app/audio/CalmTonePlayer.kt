package com.focusproof.app.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import kotlin.math.PI
import kotlin.math.sin

/**
 * F7 "calming music" fallback: plays a gentle looping two-note drone that is
 * synthesised into a WAV in the cache dir on first use, so the demo works with
 * no bundled assets and no streaming. [stop] is called at session end.
 *
 * Using a plain MediaPlayer on a file URI keeps the dependency footprint at
 * zero (no ExoPlayer) and is reliable on every OEM.
 */
class CalmTonePlayer(private val context: Context) {

    private var player: MediaPlayer? = null
    private var uri: Uri? = null

    val isPlaying: Boolean get() = player?.isPlaying == true

    fun start() {
        if (isPlaying) return
        val source = uri ?: synthesize().also { uri = it }
        player?.release()
        player = MediaPlayer().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            setDataSource(context, source)
            isLooping = true
            setVolume(0.35f, 0.35f)
            prepare()
            start()
        }
    }

    fun stop() {
        player?.let {
            runCatching { it.stop() }
            it.release()
        }
        player = null
    }

    /**
     * Writes a 12 s mono 16-bit 22.05 kHz WAV: an A3/E4 fifth with a slow tremolo
     * and fade-in/out so the loop does not click.
     */
    private fun synthesize(): Uri {
        val sampleRate = 22_050
        val seconds = 12
        val n = sampleRate * seconds
        val data = ByteArray(n * 2)
        val a3 = 220.0
        val e4 = 329.63
        for (i in 0 until n) {
            val t = i.toDouble() / sampleRate
            val trem = 0.5 + 0.5 * sin(2 * PI * 0.25 * t)
            val fade = fadeEnvelope(t, seconds.toDouble(), 0.8)
            val v = (sin(2 * PI * a3 * t) * 0.5 + sin(2 * PI * e4 * t) * 0.3) * trem * fade
            val s = (v * 9_000.0).toInt().coerceIn(-32_768, 32_767)
            data[i * 2] = (s and 0xFF).toByte()
            data[i * 2 + 1] = ((s shr 8) and 0xFF).toByte()
        }
        val file = java.io.File(context.cacheDir, "focusproof_calm.wav")
        file.outputStream().use { out -> out.write(wavHeader(data.size, sampleRate)); out.write(data) }
        return Uri.fromFile(file)
    }

    private fun fadeEnvelope(t: Double, total: Double, edge: Double): Double {
        if (t < edge) return t / edge
        if (t > total - edge) return (total - t) / edge
        return 1.0
    }

    /** Standard 44-byte PCM WAV header for little-endian 16-bit mono. */
    private fun wavHeader(dataSize: Int, sampleRate: Int): ByteArray {
        val channels = 1
        val bitsPerSample = 16
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val blockAlign = channels * bitsPerSample / 8
        val header = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray())
        header.putInt(36 + dataSize)
        header.put("WAVE".toByteArray())
        header.put("fmt ".toByteArray())
        header.putInt(16) // PCM chunk size
        header.putShort(1) // PCM format
        header.putInt(sampleRate)
        header.putInt(byteRate)
        header.putShort(blockAlign.toShort())
        header.putShort(bitsPerSample.toShort())
        header.put("data".toByteArray())
        header.putInt(dataSize)
        return header.array()
    }
}
