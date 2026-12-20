package com.example.hamagicmirror.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Lightweight announcement / TTS audio player.
 * Downloads audio from HTTP/HTTPS URLs (including relative Home Assistant `/api/tts_proxy/...` paths)
 * or plays raw audio bytes via a single managed [MediaPlayer] instance.
 */
class AnnouncementPlayer(private val context: Context) {

    private val lock = Any()
    private var activePlayer: MediaPlayer? = null

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    fun playUrl(
        rawUrl: String,
        haBaseUrl: String = "",
        haToken: String = "",
        volume: Float? = null
    ) {
        val resolvedUrl = resolveUrl(rawUrl, haBaseUrl)
        if (resolvedUrl.isBlank()) {
            Log.w(TAG, "Ignoring empty audio URL")
            return
        }

        Thread({
            try {
                val reqBuilder = Request.Builder().url(resolvedUrl)
                if (haToken.isNotBlank() && isSameHost(resolvedUrl, haBaseUrl)) {
                    reqBuilder.header("Authorization", "Bearer $haToken")
                }
                httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        Log.w(TAG, "Audio download failed (HTTP ${resp.code}): $resolvedUrl")
                        return@Thread
                    }
                    val bytes = resp.body?.bytes()
                    if (bytes == null || bytes.isEmpty()) {
                        Log.w(TAG, "Audio download returned empty body: $resolvedUrl")
                        return@Thread
                    }
                    val ext = guessExtension(resolvedUrl, resp.header("Content-Type"))
                    playBytesInternal(bytes, volume, ext)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to play audio URL: $resolvedUrl", e)
            }
        }, "mirror-audio-url").apply {
            isDaemon = true
            start()
        }
    }

    fun playBytes(audioBytes: ByteArray, volume: Float? = null) {
        if (audioBytes.isEmpty()) return
        Thread({
            playBytesInternal(audioBytes, volume, ".wav")
        }, "mirror-audio-bytes").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        synchronized(lock) {
            releaseActiveLocked()
        }
    }

    private fun playBytesInternal(bytes: ByteArray, volume: Float?, ext: String) {
        try {
            val file = File(context.cacheDir, "announcement_audio$ext")
            file.writeBytes(bytes)

            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                setDataSource(file.absolutePath)
                if (volume != null) {
                    val v = volume.coerceIn(0f, 1f)
                    setVolume(v, v)
                }
                setOnCompletionListener { player ->
                    synchronized(lock) {
                        if (activePlayer === player) activePlayer = null
                    }
                    try {
                        player.release()
                    } catch (_: Exception) {
                    }
                }
                setOnErrorListener { player, what, extra ->
                    Log.w(TAG, "MediaPlayer error what=$what extra=$extra")
                    synchronized(lock) {
                        if (activePlayer === player) activePlayer = null
                    }
                    try {
                        player.release()
                    } catch (_: Exception) {
                    }
                    true
                }
                prepare()
            }

            synchronized(lock) {
                releaseActiveLocked()
                activePlayer = mp
            }
            mp.start()
            Log.i(TAG, "Playing announcement (${bytes.size} bytes, ext=$ext)")
        } catch (e: Exception) {
            Log.w(TAG, "Failed to start MediaPlayer playback", e)
        }
    }

    private fun releaseActiveLocked() {
        val prev = activePlayer ?: return
        activePlayer = null
        try {
            if (prev.isPlaying) prev.stop()
        } catch (_: Exception) {
        }
        try {
            prev.release()
        } catch (_: Exception) {
        }
    }

    private fun resolveUrl(rawUrl: String, haBaseUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return ""
        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return trimmed
        }
        val base = haBaseUrl.trim()
            .trimEnd('/')
            .replaceFirst("wss://", "https://", ignoreCase = true)
            .replaceFirst("ws://", "http://", ignoreCase = true)
            .removeSuffix("/api/websocket")
        if (base.isEmpty()) return ""
        return if (trimmed.startsWith("/")) "$base$trimmed" else "$base/$trimmed"
    }

    private fun isSameHost(url: String, haBaseUrl: String): Boolean {
        val base = haBaseUrl.trim()
            .replaceFirst("wss://", "https://", ignoreCase = true)
            .replaceFirst("ws://", "http://", ignoreCase = true)
        if (base.isEmpty()) return false
        val hostA = url.substringAfter("://", "").substringBefore("/").substringBefore(":")
        val hostB = base.substringAfter("://", "").substringBefore("/").substringBefore(":")
        return hostA.isNotEmpty() && hostA.equals(hostB, ignoreCase = true)
    }

    private fun guessExtension(url: String, contentType: String?): String {
        val ct = contentType?.lowercase().orEmpty()
        val path = url.substringBefore("?").lowercase()
        return when {
            ct.contains("mpeg") || ct.contains("mp3") || path.endsWith(".mp3") -> ".mp3"
            ct.contains("ogg") || path.endsWith(".ogg") -> ".ogg"
            ct.contains("mp4") || ct.contains("m4a") || path.endsWith(".m4a") -> ".m4a"
            ct.contains("flac") || path.endsWith(".flac") -> ".flac"
            else -> ".wav"
        }
    }

    companion object {
        private const val TAG = "AnnouncementPlayer"

        /**
         * Parses a volume string such as `"0.8"`, `"0.5"`, or `"80"` into `0f..1f`.
         */
        fun parseVolume(raw: String?): Float? {
            val value = raw?.trim()?.replace(',', '.')?.toFloatOrNull() ?: return null
            if (!value.isFinite()) return null
            return if (value > 1f) (value / 100f).coerceIn(0f, 1f) else value.coerceIn(0f, 1f)
        }
    }
}
