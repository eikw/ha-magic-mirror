package com.example.hamagicmirror.ha

import android.os.Handler
import android.os.Looper
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.net.URLEncoder
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

object HistoryParser {

    fun parseHistory(jsonText: String, maxPoints: Int = 120): List<Float> {
        val outer = try {
            JSONArray(jsonText)
        } catch (_: Exception) {
            return emptyList()
        }
        if (outer.length() == 0) return emptyList()
        val series = outer.optJSONArray(0) ?: return emptyList()

        val raw = ArrayList<Float>(series.length())
        for (i in 0 until series.length()) {
            val item = series.optJSONObject(i) ?: continue
            val value = item.optString("state", "").trim().toFloatOrNull() ?: continue
            if (value.isFinite()) {
                raw.add(value)
            }
        }
        return downsample(raw, maxPoints)
    }

    fun downsample(points: List<Float>, maxPoints: Int): List<Float> {
        if (points.size <= maxPoints || maxPoints < 2) return points
        val out = ArrayList<Float>(maxPoints)
        val step = (points.size - 1).toDouble() / (maxPoints - 1)
        for (i in 0 until maxPoints) {
            val idx = (i * step).toInt().coerceIn(0, points.lastIndex)
            out.add(points[idx])
        }
        return out
    }
}

/**
 * Periodically fetches 24h numeric history for GRAPH widgets via Home Assistant REST API
 * (`/api/history/period/...&minimal_response&no_attributes`).
 */
class HaHistoryClient(
    private val listener: Listener
) {

    interface Listener {
        fun onHistoryUpdated(entityId: String, points: List<Float>)
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val okHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    private val active = AtomicBoolean(false)
    private var httpBaseUrl: String = ""
    private var token: String = ""
    private var entityIds: List<String> = emptyList()
    private var hoursByEntity: Map<String, Long> = emptyMap()

    private val pollRunnable = object : Runnable {
        override fun run() {
            if (!active.get()) return
            fetchAll()
            mainHandler.postDelayed(this, POLL_INTERVAL_MS)
        }
    }

    fun start(
        rawUrl: String,
        accessToken: String,
        graphEntityIds: List<String>,
        graphHoursByEntity: Map<String, Long> = emptyMap()
    ) {
        stop()
        if (rawUrl.isBlank() || accessToken.isBlank() || graphEntityIds.isEmpty()) return
        val wsUrl = HaMessageParser.normalizeWebSocketUrl(rawUrl)
        httpBaseUrl = wsUrl
            .replaceFirst("wss://", "https://", ignoreCase = true)
            .replaceFirst("ws://", "http://", ignoreCase = true)
            .removeSuffix("/api/websocket")
        token = accessToken.trim()
        entityIds = graphEntityIds
        hoursByEntity = graphHoursByEntity
        active.set(true)
        mainHandler.post(pollRunnable)
    }

    fun stop() {
        active.set(false)
        mainHandler.removeCallbacks(pollRunnable)
    }

    private fun fetchAll() {
        val ids = entityIds
        if (ids.isEmpty()) return
        Thread({
            val hoursMap = hoursByEntity
            for (entityId in ids) {
                if (!active.get()) return@Thread
                try {
                    val hours = (hoursMap[entityId] ?: 24L).coerceIn(1L, 168L)
                    val start = ZonedDateTime.now(ZoneOffset.UTC).minusHours(hours)
                    val startIso = URLEncoder.encode(start.format(DateTimeFormatter.ISO_INSTANT), "UTF-8")
                    val encodedId = URLEncoder.encode(entityId, "UTF-8")
                    val url = "$httpBaseUrl/api/history/period/$startIso" +
                        "?filter_entity_id=$encodedId&minimal_response&no_attributes"
                    val req = Request.Builder()
                        .url(url)
                        .header("Authorization", "Bearer $token")
                        .build()
                    okHttpClient.newCall(req).execute().use { resp ->
                        if (resp.isSuccessful) {
                            val body = resp.body?.string().orEmpty()
                            val points = HistoryParser.parseHistory(body)
                            mainHandler.post {
                                if (active.get()) {
                                    listener.onHistoryUpdated(entityId, points)
                                }
                            }
                        }
                    }
                } catch (_: Exception) {
                }
            }
        }, "ha-history-poll").apply {
            isDaemon = true
            start()
        }
    }

    companion object {
        private const val POLL_INTERVAL_MS = 5 * 60 * 1000L
    }
}
