package com.example.hamagicmirror.ha

import org.json.JSONObject
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.format.TextStyle
import java.util.Locale

data class WeatherForecastDay(
    val dayLabel: String,
    val condition: String,
    val tempHigh: Float?,
    val tempLow: Float?
)

object WeatherParser {

    fun mapConditionToMdi(condition: String): String {
        return when (condition.trim().lowercase()) {
            "sunny" -> "mdi:weather-sunny"
            "clear-night" -> "mdi:weather-night"
            "partlycloudy" -> "mdi:weather-partly-cloudy"
            "cloudy" -> "mdi:weather-cloudy"
            "rainy" -> "mdi:weather-rainy"
            "pouring" -> "mdi:weather-pouring"
            "snowy" -> "mdi:weather-snowy"
            "snowy-rainy" -> "mdi:weather-snowy-rainy"
            "lightning", "lightning-rainy" -> "mdi:weather-lightning-rainy"
            "fog" -> "mdi:weather-fog"
            "windy", "windy-variant" -> "mdi:weather-windy"
            "hail" -> "mdi:weather-hail"
            else -> "mdi:weather-partly-cloudy"
        }
    }

    fun parseServiceResponse(
        responseObj: JSONObject,
        maxDays: Int = 5
    ): Map<String, List<WeatherForecastDay>> {
        val result = HashMap<String, List<WeatherForecastDay>>()
        val keys = responseObj.keys()
        while (keys.hasNext()) {
            val entityId = keys.next()
            val entityObj = responseObj.optJSONObject(entityId) ?: continue
            val arr = entityObj.optJSONArray("forecast") ?: continue
            val list = ArrayList<WeatherForecastDay>(minOf(arr.length(), maxDays))
            for (i in 0 until arr.length()) {
                if (list.size >= maxDays) break
                val item = arr.optJSONObject(i) ?: continue
                val dt = item.optString("datetime", "").trim()
                val condition = item.optString("condition", "").trim()
                val high = if (item.has("temperature") && !item.isNull("temperature")) {
                    item.optDouble("temperature").toFloat()
                } else null
                val low = if (item.has("templow") && !item.isNull("templow")) {
                    item.optDouble("templow").toFloat()
                } else null
                list.add(
                    WeatherForecastDay(
                        dayLabel = formatDayLabel(dt),
                        condition = condition,
                        tempHigh = high,
                        tempLow = low
                    )
                )
            }
            result[entityId] = list
        }
        return result
    }

    private fun formatDayLabel(rawDatetime: String): String {
        if (rawDatetime.isEmpty()) return ""
        return try {
            val date = if (rawDatetime.length > 10) {
                OffsetDateTime.parse(rawDatetime).toLocalDate()
            } else {
                LocalDate.parse(rawDatetime)
            }
            date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.GERMAN).trimEnd('.')
        } catch (_: Exception) {
            rawDatetime.take(10)
        }
    }
}
