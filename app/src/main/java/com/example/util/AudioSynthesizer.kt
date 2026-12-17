package com.example.util

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.sin

private const val TAG = "AudioSynthesizer"

object AudioSynthesizer {
    private const val SAMPLE_RATE = 22050
    private var currentTrack: AudioTrack? = null
    private var isPlaying = false

    fun stop() {
        isPlaying = false
        try {
            currentTrack?.stop()
            currentTrack?.release()
        } catch (e: Exception) {
            Log.w(TAG, "Error stopping track: ${e.message}")
        } finally {
            currentTrack = null
        }
    }

    suspend fun playProceduralTrack(genre: String, mood: String) = withContext(Dispatchers.Default) {
        stop()
        isPlaying = true

        val baseFreqs = when (genre.lowercase()) {
            "cinema", "cinematic", "سينمائي" -> listOf(220.0, 261.63, 329.63, 392.0, 440.0) // Am pentatonic
            "game", "arcade", "ألعاب" -> listOf(330.0, 392.0, 493.88, 587.33, 659.25) // E minor / 8-bit
            "calm", "relax", "هادئة" -> listOf(261.63, 293.66, 329.63, 392.0, 523.25) // C major
            else -> listOf(293.66, 349.23, 440.0, 523.25, 587.33) // D minor energetic
        }

        val noteDuration = 0.28 // seconds per note
        val totalNotes = 16
        val numSamples = (SAMPLE_RATE * noteDuration * totalNotes).toInt()
        val buffer = ShortArray(numSamples)

        var sampleIndex = 0
        for (i in 0 until totalNotes) {
            val freq = baseFreqs[i % baseFreqs.size] * if (i % 4 == 0) 1.5 else 1.0
            val samplesForNote = (SAMPLE_RATE * noteDuration).toInt()
            
            for (s in 0 until samplesForNote) {
                if (sampleIndex >= numSamples) break
                val t = s.toDouble() / SAMPLE_RATE
                // Sine wave with slight harmonic and envelope decay
                val envelope = 1.0 - (s.toDouble() / samplesForNote) * 0.8
                val sampleValue = (sin(2.0 * Math.PI * freq * t) * 0.7 +
                                   sin(4.0 * Math.PI * freq * t) * 0.3) * envelope
                buffer[sampleIndex++] = (sampleValue * Short.MAX_VALUE * 0.5).toInt().toShort()
            }
        }

        try {
            val minBufSize = AudioTrack.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )

            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(maxOf(minBufSize, buffer.size * 2))
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()

            currentTrack = track
            track.write(buffer, 0, buffer.size)
            track.play()
        } catch (e: Exception) {
            Log.e(TAG, "AudioTrack playback error: ${e.message}", e)
        }
    }
}
