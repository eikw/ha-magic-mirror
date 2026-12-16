package com.example.hamagicmirror.ha

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherParserTest {

    @Test
    fun parseServiceResponseExtractsForecastAndMapsIcons() {
        val json = """
            {
              "weather.home": {
                "forecast": [
                  {"datetime": "2026-12-17T11:00:00+00:00", "condition": "partlycloudy", "temperature": 8.4, "templow": 2.1},
                  {"datetime": "2026-12-18T11:00:00+00:00", "condition": "rainy", "temperature": 5.0, "templow": 1.0}
                ]
              }
            }
        """.trimIndent()

        val map = WeatherParser.parseServiceResponse(JSONObject(json))
        val days = map["weather.home"]!!
        assertEquals(2, days.size)
        assertEquals("partlycloudy", days[0].condition)
        assertEquals(8.4f, days[0].tempHigh!!, 0.01f)
        assertEquals(2.1f, days[0].tempLow!!, 0.01f)
        assertEquals("mdi:weather-partly-cloudy", WeatherParser.mapConditionToMdi(days[0].condition))
        assertEquals("mdi:weather-rainy", WeatherParser.mapConditionToMdi(days[1].condition))
        assertTrue(days[0].dayLabel.isNotEmpty())
    }
}
