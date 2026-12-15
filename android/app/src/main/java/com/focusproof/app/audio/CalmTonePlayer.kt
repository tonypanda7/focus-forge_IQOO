package com.focusproof.app.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.util.Log
import kotlin.math.PI
import kotlin.math.sin

/**
 * Soft looping ambient pad for the "Calming music" feature (0.2) and the
 * automatic music prompt (F7).
 *
 * A 24 s chord progression (Am9 → Fmaj7 → Cmaj7 → G6) is synthesised at
 * runtime into a WAV in the cache dir, with a slow tremolo and a fade at both
 * loop edges so the repeat is seamless. No assets, no ExoPlayer: a plain
 * [MediaPlayer] on a file URI is reliable on every OEM.
 *
 * One instance is shared by the manual button and the prompt's "Yes" so the
 * two can never play competing tracks. [MEDIA_ATTRS] keeps the track on the
 * media stream, so it follows the phone's media volume.
 */
class CalmTonePlayer(private val context: Context) {

    private var player: MediaPlayer? = null
    private var uri: Uri? = null

    val isPlaying: Boolean get() = player?.isPlaying == true

    /** Starts looping the pad. Idempotent while already playing. */
    fun start() {
        if (isPlaying) return
        val source = uri ?: synthesize().also { uri = it }
        player?.release()
        player = MediaPlayer().apply {
            setAudioAttributes(MEDIA_ATTRS)
            setDataSource(context, source)
            isLooping = true
            setVolume(0.32f, 0.32f) // quiet background pad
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
     * 24 s mono 16-bit 22.05 kHz WAV: four soft chords, each two sine partials
     * per note with a gentle detune, 6 s per chord, 0.6 s cross-fade.
     */
    private fun synthesize(): Uri {
        val sampleRate = 22_050
        val seconds = 24
        val n = sampleRate * seconds
        val data = ByteArray(n * 2)

        // Am9, Fmaj7, Cmaj7, G6 (root, fifth, third, extra colour note).
        val chords = arrayOf(
            doubleArrayOf(220.00, 261.63, 329.63), // A3 C4 E4
            doubleArrayOf(174.61, 220.00, 261.63), // F3 A3 C4
            doubleArrayOf(196.00, 246.94, 329.63), // G3 B3 E4
            doubleArrayOf(261.63, 329.63, 392.00), // C4 E4 G4
        )
        val chordLen = seconds.toDouble() / chords.size
        val fadeLen = 0.8

        for (i in 0 until n) {
            val t = i.toDouble() / sampleRate
            val chordIndex = (t / chordLen).toInt().coerceIn(0, chords.size - 1)
            val inChord = t - chordIndex * chordLen
            val chord = chords[chordIndex]

            // Cross-fade between chords: fade in from the previous one.
            val gain = when {
                inChord < fadeLen -> inChord / fadeLen
                inChord > chordLen - fadeLen -> (chordLen - inChord) / fadeLen
                else -> 1.0
            }.coerceIn(0.0, 1.0)

            val trem = 0.75 + 0.25 * sin(2 * PI * 0.12 * t)
            var v = 0.0
            for (f in chord) {
                v += sin(2 * PI * f * t) * 0.30
                v += sin(2 * PI * (f * 1.003) * t) * 0.12 // slight detune = warmth
            }
            // Very soft low-pass-ish: add a sub sine one octave down at low gain.
            v += sin(2 * PI * chord[0] / 2 * t) * 0.10
            v *= gain * trem * 0.6

            val s = (v * 12_000.0).toInt().coerceIn(-32_768, 32_767)
            data[i * 2] = (s and 0xFF).toByte()
            data[i * 2 + 1] = ((s shr 8) and 0xFF).toByte()
        }

        val file = java.io.File(context.cacheDir, "focusproof_calm.wav")
        file.outputStream().use { out ->
            out.write(wavHeader(data.size, sampleRate))
            out.write(data)
        }
        Log.d(TAG, "calm pad written: ${file.length()} bytes")
        return Uri.fromFile(file)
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
        private const val TAG = "CalmTonePlayer"

        private val MEDIA_ATTRS: AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()

        /** Kept for call sites that want to check the stream type. */
        const val STREAM = AudioManager.STREAM_MUSIC
    }
}
