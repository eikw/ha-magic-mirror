package com.example.hamagicmirror.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Generates and plays a soft two-tone chime via AudioTrack without relying on
 * external audio files or system notification ringtones.
 */
object ChimePlayer {

    private const val SAMPLE_RATE = 44_100

    fun playImportantChime() {
        Thread({
            try {
                val pcm = synthesizeTwoToneChime()
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                val format = AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()

                val track = AudioTrack.Builder()
                    .setAudioAttributes(attrs)
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(pcm.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()

                track.write(pcm, 0, pcm.size)
                track.play()
                Thread.sleep(750L)
                track.stop()
                track.release()
            } catch (_: Exception) {
            }
        }, "mirror-chime").apply {
            isDaemon = true
            start()
        }
    }

    private fun synthesizeTwoToneChime(): ShortArray {
        val totalSamples = (SAMPLE_RATE * 0.65).toInt()
        val secondNoteStart = (SAMPLE_RATE * 0.16).toInt()
        val pcm = ShortArray(totalSamples)

        for (i in 0 until totalSamples) {
            val t1 = i.toDouble() / SAMPLE_RATE
            val env1 = fadeIn(i, 400) * exp(-5.5 * t1)
            var sample = sin(2.0 * PI * 1046.50 * t1) * env1 * 0.45

            if (i >= secondNoteStart) {
                val j = i - secondNoteStart
                val t2 = j.toDouble() / SAMPLE_RATE
                val env2 = fadeIn(j, 400) * exp(-4.8 * t2)
                sample += sin(2.0 * PI * 1318.51 * t2) * env2 * 0.50
            }

            pcm[i] = (sample.coerceIn(-1.0, 1.0) * Short.MAX_VALUE).toInt().toShort()
        }
        return pcm
    }

    private fun fadeIn(sampleIndex: Int, rampSamples: Int): Double {
        return if (sampleIndex < rampSamples) sampleIndex.toDouble() / rampSamples else 1.0
    }
}
