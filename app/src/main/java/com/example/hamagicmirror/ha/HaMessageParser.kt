package com.example.hamagicmirror.ha

import org.json.JSONObject

data class HaEntityState(
    val entityId: String,
    val state: String,
    val unit: String = "",
    val icon: String = "",
    val friendlyName: String = "",
    val mediaTitle: String = "",
    val mediaArtist: String = "",
    val entityPicture: String = "",
    val temperature: Float? = null,
    val currentTemperature: Float? = null,
    val temperatureUnit: String = "°C",
    val hvacAction: String = "",
    val duration: String = "",
    val remaining: String = "",
    val finishesAt: String = "",
    val timerEntries: List<TimerEntry> = emptyList(),
    val humidity: Int? = null,
    val windSpeed: Float? = null,
    val windSpeedUnit: String = "km/h"
) {
    fun formattedValue(): String {
        return if (unit.isNotEmpty()) "$state $unit" else state
    }
}

sealed class HaServerMessage {
    object AuthRequired : HaServerMessage()
    object AuthOk : HaServerMessage()
    data class AuthInvalid(val message: String) : HaServerMessage()
    data class StatesSnapshot(val states: List<HaEntityState>) : HaServerMessage()
    data class TodoItemsResponse(val itemsByEntity: Map<String, List<TodoItem>>) : HaServerMessage()
    data class TimerListResponse(val timersByEntity: Map<String, List<TimerEntry>>) : HaServerMessage()
    data class WeatherForecastResponse(val forecastsByEntity: Map<String, List<WeatherForecastDay>>) : HaServerMessage()
    data class CameraStreamResponse(val requestId: Int, val url: String) : HaServerMessage()
    data class StateChanged(val entityState: HaEntityState) : HaServerMessage()
    object Ignored : HaServerMessage()
}

object HaMessageParser {

    fun normalizeWebSocketUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim().trimEnd('/')
        if (trimmed.isEmpty()) return ""
        val withScheme = when {
            trimmed.startsWith("ws://", ignoreCase = true) ||
                trimmed.startsWith("wss://", ignoreCase = true) -> trimmed
            trimmed.startsWith("https://", ignoreCase = true) ->
                "wss://" + trimmed.substring(8)
            trimmed.startsWith("http://", ignoreCase = true) ->
                "ws://" + trimmed.substring(7)
            else -> "ws://$trimmed"
        }
        return if (withScheme.endsWith("/api/websocket", ignoreCase = true)) {
            withScheme
        } else {
            "$withScheme/api/websocket"
        }
    }

    fun parse(jsonText: String, filterEntityIds: Set<String>): HaServerMessage {
        val obj = try {
            JSONObject(jsonText)
        } catch (_: Exception) {
            return HaServerMessage.Ignored
        }

        return when (obj.optString("type")) {
            "auth_required" -> HaServerMessage.AuthRequired
            "auth_ok" -> HaServerMessage.AuthOk
            "auth_invalid" -> HaServerMessage.AuthInvalid(
                obj.optString("message", "Invalid access token")
            )
            "result" -> {
                if (!obj.optBoolean("success", false)) return HaServerMessage.Ignored
                val arr = obj.optJSONArray("result")
                if (arr != null) {
                    val list = ArrayList<HaEntityState>()
                    for (i in 0 until arr.length()) {
                        val stateObj = arr.optJSONObject(i) ?: continue
                        val entityId = stateObj.optString("entity_id", "")
                        if (entityId.isEmpty() || !matchesFilter(entityId, filterEntityIds)) {
                            continue
                        }
                        parseStateObject(stateObj)?.let { list.add(it) }
                    }
                    return HaServerMessage.StatesSnapshot(list)
                }
                val resObj = obj.optJSONObject("result") ?: return HaServerMessage.Ignored
                val streamUrl = if (resObj.isNull("url")) "" else resObj.optString("url", "").trim()
                if (streamUrl.isNotEmpty()) {
                    return HaServerMessage.CameraStreamResponse(obj.optInt("id", -1), streamUrl)
                }
                val responseObj = resObj.optJSONObject("response") ?: return HaServerMessage.Ignored
                val todoMap = TodoParser.parseServiceResponse(responseObj)
                if (todoMap.isNotEmpty()) {
                    return HaServerMessage.TodoItemsResponse(todoMap)
                }
                val weatherMap = WeatherParser.parseServiceResponse(responseObj)
                if (weatherMap.isNotEmpty()) {
                    return HaServerMessage.WeatherForecastResponse(weatherMap)
                }
                val timerListMap = TimerUtils.parseServiceResponse(responseObj)
                if (timerListMap.isNotEmpty()) {
                    return HaServerMessage.TimerListResponse(timerListMap)
                }
                HaServerMessage.Ignored
            }
            "event" -> {
                val eventObj = obj.optJSONObject("event") ?: return HaServerMessage.Ignored
                val dataObj = eventObj.optJSONObject("data") ?: return HaServerMessage.Ignored
                val entityId = dataObj.optString("entity_id", "")
                if (entityId.isEmpty() || !matchesFilter(entityId, filterEntityIds)) {
                    return HaServerMessage.Ignored
                }
                val newStateObj = dataObj.optJSONObject("new_state") ?: return HaServerMessage.Ignored
                val parsed = parseStateObject(newStateObj) ?: return HaServerMessage.Ignored
                HaServerMessage.StateChanged(parsed)
            }
            else -> HaServerMessage.Ignored
        }
    }

    private fun parseStateObject(stateObj: JSONObject): HaEntityState? {
        val entityId = stateObj.optString("entity_id", "")
        if (entityId.isEmpty()) return null
        val state = stateObj.optString("state", "")
        val attrs = stateObj.optJSONObject("attributes")
        val unit = attrs?.optString("unit_of_measurement", "").orEmpty()
        val icon = attrs?.optString("icon", "").orEmpty()
        val friendlyName = attrs?.optString("friendly_name", "").orEmpty()
        val mediaTitle = attrs?.optString("media_title", "").orEmpty()
        val mediaArtist = attrs?.optString("media_artist", "").orEmpty()
        val entityPicture = attrs?.optString("entity_picture", "").orEmpty()
        val temperature = attrs?.let {
            if (it.has("temperature") && !it.isNull("temperature")) it.optDouble("temperature").toFloat() else null
        }
        val currentTemperature = attrs?.let {
            if (it.has("current_temperature") && !it.isNull("current_temperature")) {
                it.optDouble("current_temperature").toFloat()
            } else null
        }
        val temperatureUnit = attrs?.optString("temperature_unit", "°C").orEmpty().ifBlank { "°C" }
        val hvacAction = attrs?.optString("hvac_action", "").orEmpty()
        val duration = attrs?.let { if (it.isNull("duration")) "" else it.optString("duration", "") }.orEmpty()
        val remaining = attrs?.let { if (it.isNull("remaining")) "" else it.optString("remaining", "") }.orEmpty()
        val finishesAt = attrs?.let { if (it.isNull("finishes_at")) "" else it.optString("finishes_at", "") }.orEmpty()
        val timerEntries = if (entityId.startsWith("timer_list.") || entityId.startsWith("sensor.")) {
            TimerUtils.parseTimerListAttributes(entityId, attrs)
        } else {
            emptyList()
        }
        val humidity = attrs?.let {
            if (it.has("humidity") && !it.isNull("humidity")) it.optInt("humidity") else null
        }
        val windSpeed = attrs?.let {
            if (it.has("wind_speed") && !it.isNull("wind_speed")) it.optDouble("wind_speed").toFloat() else null
        }
        val windSpeedUnit = attrs?.optString("wind_speed_unit", "km/h").orEmpty().ifBlank { "km/h" }
        return HaEntityState(
            entityId = entityId,
            state = state,
            unit = unit,
            icon = icon,
            friendlyName = friendlyName,
            mediaTitle = mediaTitle,
            mediaArtist = mediaArtist,
            entityPicture = entityPicture,
            temperature = temperature,
            currentTemperature = currentTemperature,
            temperatureUnit = temperatureUnit,
            hvacAction = hvacAction,
            duration = duration,
            remaining = remaining,
            finishesAt = finishesAt,
            timerEntries = timerEntries,
            humidity = humidity,
            windSpeed = windSpeed,
            windSpeedUnit = windSpeedUnit
        )
    }

    private fun matchesFilter(entityId: String, filterEntityIds: Set<String>): Boolean {
        if (filterEntityIds.isEmpty()) return true
        if (entityId in filterEntityIds) return true
        if ("*" in filterEntityIds && (entityId.startsWith("timer.") || entityId.startsWith("timer_list."))) {
            return true
        }
        if (entityId.startsWith("timer.") && "timer.*" in filterEntityIds) {
            return true
        }
        if (entityId.startsWith("timer_list.") && "timer_list.*" in filterEntityIds) {
            return true
        }
        return false
    }
}
