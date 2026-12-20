package com.example.hamagicmirror.ha

import android.os.Handler
import android.os.Looper
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Lightweight Home Assistant WebSocket client using OkHttp.
 * Handles auth, initial `get_states`, `state_changed` event subscription,
 * and exponential-backoff reconnection.
 */
class HaWebSocketClient(
    private val listener: Listener
) {

    interface Listener {
        fun onConnectionStateChanged(connected: Boolean, statusText: String?)
        fun onEntityStatesUpdated(states: List<HaEntityState>)
        fun onTodoItemsUpdated(itemsByEntity: Map<String, List<TodoItem>>) {}
        fun onTimerListUpdated(timersByEntity: Map<String, List<TimerEntry>>) {}
        fun onWeatherForecastsUpdated(forecastsByEntity: Map<String, List<WeatherForecastDay>>) {}
        fun onCameraStreamReady(entityId: String, streamUrl: String) {}
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val okHttpClient = OkHttpClient.Builder()
        .pingInterval(30, TimeUnit.SECONDS)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    private val active = AtomicBoolean(false)
    private val nextId = AtomicInteger(1)
    private val pendingCameraStreams = ConcurrentHashMap<Int, String>()
    private var webSocket: WebSocket? = null
    private var url: String = ""
    private var token: String = ""
    private var entityIds: Set<String> = emptySet()
    private var backoffMs = INITIAL_BACKOFF_MS
    @Volatile
    private var lastActivityMs: Long = System.currentTimeMillis()

    private val reconnectRunnable = Runnable {
        if (active.get()) {
            openSocket()
        }
    }

    fun isHealthy(): Boolean {
        if (!active.get()) return false
        val age = System.currentTimeMillis() - lastActivityMs
        return webSocket != null && age < STALE_TIMEOUT_MS
    }

    fun start(rawUrl: String, accessToken: String, subscribedEntities: Set<String>) {
        stop()
        val normalized = HaMessageParser.normalizeWebSocketUrl(rawUrl)
        if (normalized.isEmpty() || accessToken.isBlank()) return
        url = normalized
        token = accessToken.trim()
        entityIds = subscribedEntities
        backoffMs = INITIAL_BACKOFF_MS
        lastActivityMs = System.currentTimeMillis()
        active.set(true)
        openSocket()
    }

    fun stop() {
        active.set(false)
        mainHandler.removeCallbacks(reconnectRunnable)
        webSocket?.close(1000, "Client stopped")
        webSocket = null
    }

    fun toggleEntity(entityId: String): Boolean {
        val ws = webSocket ?: return false
        val domain = entityId.substringBefore('.', "")
        if (domain.isEmpty()) return false
        val msg = JSONObject()
            .put("id", nextId.getAndIncrement())
            .put("type", "call_service")
            .put("domain", domain)
            .put("service", "toggle")
            .put("target", JSONObject().put("entity_id", entityId))
            .toString()
        return ws.send(msg)
    }

    fun requestTimerList(entityId: String): Boolean {
        val ws = webSocket ?: return false
        val statuses = JSONArray().put("active").put("paused")
        val msg = JSONObject()
            .put("id", nextId.getAndIncrement())
            .put("type", "call_service")
            .put("domain", "timer_list")
            .put("service", "get_timers")
            .put("service_data", JSONObject().put("status", statuses))
            .put("target", JSONObject().put("entity_id", entityId))
            .put("return_response", true)
            .toString()
        return ws.send(msg)
    }

    fun requestTodoItems(entityId: String): Boolean {
        val ws = webSocket ?: return false
        val statuses = JSONArray().put("needs_action").put("completed")
        val msg = JSONObject()
            .put("id", nextId.getAndIncrement())
            .put("type", "call_service")
            .put("domain", "todo")
            .put("service", "get_items")
            .put("service_data", JSONObject().put("status", statuses))
            .put("target", JSONObject().put("entity_id", entityId))
            .put("return_response", true)
            .toString()
        return ws.send(msg)
    }

    fun completeTodoItem(entityId: String, itemIdentifier: String): Boolean {
        val ws = webSocket ?: return false
        val msg = JSONObject()
            .put("id", nextId.getAndIncrement())
            .put("type", "call_service")
            .put("domain", "todo")
            .put("service", "update_item")
            .put(
                "service_data",
                JSONObject()
                    .put("item", itemIdentifier)
                    .put("status", "completed")
            )
            .put("target", JSONObject().put("entity_id", entityId))
            .toString()
        return ws.send(msg)
    }

    fun callMediaService(entityId: String, service: String): Boolean {
        val ws = webSocket ?: return false
        val msg = JSONObject()
            .put("id", nextId.getAndIncrement())
            .put("type", "call_service")
            .put("domain", "media_player")
            .put("service", service)
            .put("target", JSONObject().put("entity_id", entityId))
            .toString()
        return ws.send(msg)
    }

    fun requestWeatherForecast(entityId: String): Boolean {
        val ws = webSocket ?: return false
        val msg = JSONObject()
            .put("id", nextId.getAndIncrement())
            .put("type", "call_service")
            .put("domain", "weather")
            .put("service", "get_forecasts")
            .put("service_data", JSONObject().put("type", "daily"))
            .put("target", JSONObject().put("entity_id", entityId))
            .put("return_response", true)
            .toString()
        return ws.send(msg)
    }

    fun triggerActionEntity(entityId: String): Boolean {
        val ws = webSocket ?: return false
        val domain = entityId.substringBefore('.', "")
        val service = when (domain) {
            "switch", "input_boolean", "light" -> "toggle"
            "scene", "script" -> "turn_on"
            "button", "input_button" -> "press"
            else -> return false
        }
        val msg = JSONObject()
            .put("id", nextId.getAndIncrement())
            .put("type", "call_service")
            .put("domain", domain)
            .put("service", service)
            .put("target", JSONObject().put("entity_id", entityId))
            .toString()
        return ws.send(msg)
    }

    fun setClimateTemperature(entityId: String, targetTemperature: Float): Boolean {
        val ws = webSocket ?: return false
        val msg = JSONObject()
            .put("id", nextId.getAndIncrement())
            .put("type", "call_service")
            .put("domain", "climate")
            .put("service", "set_temperature")
            .put("service_data", JSONObject().put("temperature", targetTemperature.toDouble()))
            .put("target", JSONObject().put("entity_id", entityId))
            .toString()
        return ws.send(msg)
    }

    fun requestCameraStream(entityId: String): Boolean {
        val ws = webSocket ?: return false
        val reqId = nextId.getAndIncrement()
        pendingCameraStreams[reqId] = entityId
        val msg = JSONObject()
            .put("id", reqId)
            .put("type", "camera/stream")
            .put("entity_id", entityId)
            .toString()
        return ws.send(msg)
    }

    private fun openSocket() {
        if (!active.get()) return
        mainHandler.post {
            listener.onConnectionStateChanged(false, "Verbinde mit Home Assistant…")
        }
        val request = Request.Builder().url(url).build()
        webSocket = okHttpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                lastActivityMs = System.currentTimeMillis()
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                lastActivityMs = System.currentTimeMillis()
                when (val msg = HaMessageParser.parse(text, entityIds)) {
                    is HaServerMessage.AuthRequired -> {
                        val authJson = JSONObject()
                            .put("type", "auth")
                            .put("access_token", token)
                            .toString()
                        webSocket.send(authJson)
                    }
                    is HaServerMessage.AuthOk -> {
                        backoffMs = INITIAL_BACKOFF_MS
                        mainHandler.post {
                            listener.onConnectionStateChanged(true, null)
                        }
                        val getStates = JSONObject()
                            .put("id", nextId.getAndIncrement())
                            .put("type", "get_states")
                            .toString()
                        webSocket.send(getStates)

                        val subscribe = JSONObject()
                            .put("id", nextId.getAndIncrement())
                            .put("type", "subscribe_events")
                            .put("event_type", "state_changed")
                            .toString()
                        webSocket.send(subscribe)
                    }
                    is HaServerMessage.AuthInvalid -> {
                        active.set(false)
                        mainHandler.post {
                            listener.onConnectionStateChanged(false, "HA Auth-Fehler: ${msg.message}")
                        }
                    }
                    is HaServerMessage.StatesSnapshot -> {
                        if (msg.states.isNotEmpty()) {
                            mainHandler.post {
                                listener.onEntityStatesUpdated(msg.states)
                            }
                        }
                    }
                    is HaServerMessage.TodoItemsResponse -> {
                        mainHandler.post {
                            listener.onTodoItemsUpdated(msg.itemsByEntity)
                        }
                    }
                    is HaServerMessage.TimerListResponse -> {
                        mainHandler.post {
                            listener.onTimerListUpdated(msg.timersByEntity)
                        }
                    }
                    is HaServerMessage.WeatherForecastResponse -> {
                        mainHandler.post {
                            listener.onWeatherForecastsUpdated(msg.forecastsByEntity)
                        }
                    }
                    is HaServerMessage.CameraStreamResponse -> {
                        val entityId = pendingCameraStreams.remove(msg.requestId)
                        if (entityId != null) {
                            mainHandler.post {
                                listener.onCameraStreamReady(entityId, msg.url)
                            }
                        }
                    }
                    is HaServerMessage.StateChanged -> {
                        mainHandler.post {
                            listener.onEntityStatesUpdated(listOf(msg.entityState))
                        }
                    }
                    HaServerMessage.Ignored -> Unit
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                scheduleReconnect("Home Assistant getrennt")
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (active.get()) {
                    scheduleReconnect("Home Assistant getrennt")
                }
            }
        })
    }

    private fun scheduleReconnect(status: String) {
        if (!active.get()) return
        mainHandler.post {
            listener.onConnectionStateChanged(false, status)
        }
        val delay = backoffMs
        backoffMs = (backoffMs * 2).coerceAtMost(MAX_BACKOFF_MS)
        mainHandler.removeCallbacks(reconnectRunnable)
        mainHandler.postDelayed(reconnectRunnable, delay)
    }

    companion object {
        private const val INITIAL_BACKOFF_MS = 2_000L
        private const val MAX_BACKOFF_MS = 60_000L
        private const val STALE_TIMEOUT_MS = 5 * 60 * 1000L
    }
}
