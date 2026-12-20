package com.example.hamagicmirror.ha

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TimerUtilsTest {

    @Test
    fun parseDurationSeconds_handlesStandardFormats() {
        assertEquals(300L, TimerUtils.parseDurationSeconds("0:05:00"))
        assertEquals(5025L, TimerUtils.parseDurationSeconds("1:23:45"))
        assertEquals(90L, TimerUtils.parseDurationSeconds("01:30"))
        assertNull(TimerUtils.parseDurationSeconds(""))
        assertNull(TimerUtils.parseDurationSeconds("invalid"))
    }

    @Test
    fun formatSeconds_formatsMinutesAndHours() {
        assertEquals("00:00", TimerUtils.formatSeconds(0))
        assertEquals("04:09", TimerUtils.formatSeconds(249))
        assertEquals("1:02:03", TimerUtils.formatSeconds(3723))
    }

    @Test
    fun parseIsoTimestampMillis_parsesUtcAndOffset() {
        val utc = TimerUtils.parseIsoTimestampMillis("2026-12-20T15:40:00Z")
        val plusZero = TimerUtils.parseIsoTimestampMillis("2026-12-20T15:40:00+00:00")
        val plusOne = TimerUtils.parseIsoTimestampMillis("2026-12-20T16:40:00+01:00")
        val fractional = TimerUtils.parseIsoTimestampMillis("2026-12-20T15:40:00.123456+00:00")
        assertNotNull(utc)
        assertEquals(utc, plusZero)
        assertEquals(utc, plusOne)
        assertEquals(utc, fractional)
    }

    @Test
    fun computeRemainingSeconds_handlesActivePausedIdle() {
        val nowMs = TimerUtils.parseIsoTimestampMillis("2026-12-20T15:35:00Z")!!
        val active = HaEntityState(
            entityId = "timer.pasta",
            state = "active",
            finishesAt = "2026-12-20T15:40:00Z"
        )
        val paused = HaEntityState(
            entityId = "timer.tea",
            state = "paused",
            remaining = "0:02:15"
        )
        val idle = HaEntityState(
            entityId = "timer.egg",
            state = "idle",
            duration = "0:06:00"
        )

        assertEquals(300L, TimerUtils.computeRemainingSeconds(active, nowMs))
        assertEquals(135L, TimerUtils.computeRemainingSeconds(paused, nowMs))
        assertNull(TimerUtils.computeRemainingSeconds(idle, nowMs))
    }

    @Test
    fun expandEntityIds_splitsCommaSeparatedList() {
        assertEquals(
            listOf("timer.kueche", "timer.tee"),
            TimerUtils.expandEntityIds(" timer.kueche , timer.tee ")
        )
    }

    @Test
    fun parseTimerListAttributes_parsesTimersArray() {
        val attrs = JSONObject(
            """
            {
              "timers": [
                {"name": "Pasta", "state": "active", "finishes_at": "2026-12-20T15:40:00Z"},
                {"label": "Tee", "status": "paused", "remaining": "0:03:00"}
              ]
            }
            """.trimIndent()
        )
        val entries = TimerUtils.parseTimerListAttributes("timer_list.kueche", attrs)
        assertEquals(2, entries.size)
        assertEquals("Pasta", entries[0].label)
        assertEquals("active", entries[0].state)
        assertEquals("Tee", entries[1].label)
        assertEquals("paused", entries[1].state)
        assertEquals(180L, TimerUtils.computeRemainingSeconds(entries[1]))
    }

    @Test
    fun messageParser_supportsTimerListWildcardAndCombinedExtraction() {
        val json = """
            {
              "type": "result",
              "success": true,
              "result": [
                {
                  "entity_id": "timer_list.kueche",
                  "state": "1",
                  "attributes": {
                    "timers": [
                      {"name": "Brot", "state": "active", "finishes_at": "2026-12-20T16:00:00Z"}
                    ]
                  }
                },
                {
                  "entity_id": "timer.ei",
                  "state": "active",
                  "attributes": {
                    "friendly_name": "Ei",
                    "finishes_at": "2026-12-20T15:42:00Z"
                  }
                }
              ]
            }
        """.trimIndent()
        val msg = HaMessageParser.parse(json, setOf("timer.*", "timer_list.*"))
        assertTrue(msg is HaServerMessage.StatesSnapshot)
        val states = (msg as HaServerMessage.StatesSnapshot).states
        assertEquals(2, states.size)
        val combined = states.flatMap { TimerUtils.extractTimerEntries(it) }
        assertEquals(2, combined.size)
        assertEquals(listOf("Brot", "Ei"), combined.map { it.label })
    }

    @Test
    fun messageParser_parsesTimerListGetTimersServiceResponse() {
        val json = """
            {
              "id": 42,
              "type": "result",
              "success": true,
              "result": {
                "context": {"id": "abc"},
                "response": {
                  "timer_list.buro_gunther_timer": {
                    "timers": [
                      {
                        "timer_id": "01MAA1SDZ88HRF3KD2Z22QDPR3",
                        "name": null,
                        "status": "active",
                        "created_duration": 900.0,
                        "total_duration": 900.0,
                        "finishes_at": "2026-12-20T15:55:39.784688+00:00",
                        "paused_remaining": null,
                        "remaining": 785.281398
                      }
                    ]
                  }
                }
              }
            }
        """.trimIndent()
        val msg = HaMessageParser.parse(json, setOf("timer_list.buro_gunther_timer"))
        assertTrue(msg is HaServerMessage.TimerListResponse)
        val map = (msg as HaServerMessage.TimerListResponse).timersByEntity
        val list = map["timer_list.buro_gunther_timer"]
        assertNotNull(list)
        assertEquals(1, list!!.size)
        assertEquals("01MAA1SDZ88HRF3KD2Z22QDPR3", list[0].id)
        assertEquals("", list[0].label)
        assertEquals("active", list[0].state)
        assertNotNull(list[0].finishesAtMs)
    }
}
