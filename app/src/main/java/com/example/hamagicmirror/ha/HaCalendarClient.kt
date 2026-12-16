package com.example.hamagicmirror.ha

import android.os.Handler
import android.os.Looper
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Periodically fetches upcoming events for configured `calendar.*` entities
 * via Home Assistant's REST API (`/api/calendars/<entity_id>`).
 */
class HaCalendarClient(
    private val listener: Listener
) {

    interface Listener {
        fun onCalendarEventsUpdated(entityId: String, events: List<CalendarEvent>)
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val okHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    private val active = AtomicBoolean(false)
    private var httpBaseUrl: String = ""
    private var token: String = ""
    private var calendarIds: List<String> = emptyList()

    private val pollRunnable = object : Runnable {
        override fun run() {
            if (!active.get()) return
            fetchAll()
            mainHandler.postDelayed(this, POLL_INTERVAL_MS)
        }
    }

    fun start(rawUrl: String, accessToken: String, calendarEntityIds: List<String>) {
        stop()
        if (rawUrl.isBlank() || accessToken.isBlank() || calendarEntityIds.isEmpty()) return
        val wsUrl = HaMessageParser.normalizeWebSocketUrl(rawUrl)
        httpBaseUrl = wsUrl
            .replaceFirst("wss://", "https://", ignoreCase = true)
            .replaceFirst("ws://", "http://", ignoreCase = true)
            .removeSuffix("/api/websocket")
        token = accessToken.trim()
        calendarIds = calendarEntityIds
        active.set(true)
        mainHandler.post(pollRunnable)
    }

    fun refreshNow() {
        if (active.get()) {
            fetchAll()
        }
    }

    fun stop() {
        active.set(false)
        mainHandler.removeCallbacks(pollRunnable)
    }

    private fun fetchAll() {
        val ids = calendarIds
        if (ids.isEmpty()) return
        Thread({
            val now = ZonedDateTime.now(ZoneOffset.UTC)
            val startIso = URLEncoder.encode(now.format(DateTimeFormatter.ISO_INSTANT), "UTF-8")
            val endIso = URLEncoder.encode(now.plusDays(14).format(DateTimeFormatter.ISO_INSTANT), "UTF-8")

            for (entityId in ids) {
                if (!active.get()) return@Thread
                try {
                    val req = Request.Builder()
                        .url("$httpBaseUrl/api/calendars/$entityId?start=$startIso&end=$endIso")
                        .header("Authorization", "Bearer $token")
                        .build()
                    okHttpClient.newCall(req).execute().use { resp ->
                        if (resp.isSuccessful) {
                            val body = resp.body?.string().orEmpty()
                            val events = CalendarEventParser.parseEvents(body)
                            mainHandler.post {
                                if (active.get()) {
                                    listener.onCalendarEventsUpdated(entityId, events)
                                }
                            }
                        }
                    }
                } catch (_: Exception) {
                }
            }
        }, "ha-calendar-poll").apply {
            isDaemon = true
            start()
        }
    }

    companion object {
        private const val POLL_INTERVAL_MS = 5 * 60 * 1000L
    }
}
