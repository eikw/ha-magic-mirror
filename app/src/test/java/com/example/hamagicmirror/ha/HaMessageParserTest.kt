package com.example.hamagicmirror.ha

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HaMessageParserTest {

    @Test
    fun normalizeWebSocketUrlHandlesHttpHttpsAndBareHost() {
        assertEquals(
            "ws://192.168.1.10:8123/api/websocket",
            HaMessageParser.normalizeWebSocketUrl("http://192.168.1.10:8123")
        )
        assertEquals(
            "wss://ha.example.com/api/websocket",
            HaMessageParser.normalizeWebSocketUrl("https://ha.example.com/")
        )
        assertEquals(
            "ws://homeassistant.local:8123/api/websocket",
            HaMessageParser.normalizeWebSocketUrl("homeassistant.local:8123")
        )
    }

    @Test
    fun parseStateChangedFiltersBySubscribedEntityIds() {
        val json = """
            {
              "type": "event",
              "event": {
                "data": {
                  "entity_id": "sensor.outside_temp",
                  "new_state": {
                    "entity_id": "sensor.outside_temp",
                    "state": "18.5",
                    "attributes": {
                      "unit_of_measurement": "°C",
                      "icon": "mdi:thermometer",
                      "friendly_name": "Außentemperatur"
                    }
                  }
                }
              }
            }
        """.trimIndent()

        val matched = HaMessageParser.parse(json, setOf("sensor.outside_temp"))
        assertTrue(matched is HaServerMessage.StateChanged)
        val state = (matched as HaServerMessage.StateChanged).entityState
        assertEquals("18.5 °C", state.formattedValue())
        assertEquals("mdi:thermometer", state.icon)

        val ignored = HaMessageParser.parse(json, setOf("sensor.other"))
        assertTrue(ignored is HaServerMessage.Ignored)
    }

    @Test
    fun parseGetStatesResultExtractsMatchingEntities() {
        val json = """
            {
              "id": 1,
              "type": "result",
              "success": true,
              "result": [
                {
                  "entity_id": "sensor.a",
                  "state": "42",
                  "attributes": {"unit_of_measurement": "%"}
                },
                {
                  "entity_id": "sensor.b",
                  "state": "off",
                  "attributes": {}
                }
              ]
            }
        """.trimIndent()

        val msg = HaMessageParser.parse(json, setOf("sensor.a"))
        assertTrue(msg is HaServerMessage.StatesSnapshot)
        val states = (msg as HaServerMessage.StatesSnapshot).states
        assertEquals(1, states.size)
        assertEquals("42 %", states[0].formattedValue())
    }

    @Test
    fun parseMediaPlayerExtractsTitleArtistAndPicture() {
        val json = """
            {
              "type": "event",
              "event": {
                "data": {
                  "entity_id": "media_player.spotify",
                  "new_state": {
                    "entity_id": "media_player.spotify",
                    "state": "playing",
                    "attributes": {
                      "media_title": "Bohemian Rhapsody",
                      "media_artist": "Queen",
                      "entity_picture": "/api/media_player_proxy/media_player.spotify?token=abc"
                    }
                  }
                }
              }
            }
        """.trimIndent()

        val msg = HaMessageParser.parse(json, setOf("media_player.spotify"))
        assertTrue(msg is HaServerMessage.StateChanged)
        val state = (msg as HaServerMessage.StateChanged).entityState
        assertEquals("playing", state.state)
        assertEquals("Bohemian Rhapsody", state.mediaTitle)
        assertEquals("Queen", state.mediaArtist)
        assertEquals("/api/media_player_proxy/media_player.spotify?token=abc", state.entityPicture)
    }
}
