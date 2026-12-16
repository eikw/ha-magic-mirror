package com.example.hamagicmirror.ha

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class CalendarEventParserTest {

    @Test
    fun parseEventsFormatsDateTimeAndAllDayEvents() {
        val today = LocalDate.of(2026, 12, 16)
        val json = """
            [
              {
                "start": {"dateTime": "2026-12-16T09:30:00+00:00"},
                "end": {"dateTime": "2026-12-16T10:30:00+00:00"},
                "summary": "Zahnarzt",
                "location": "Praxis"
              },
              {
                "start": {"date": "2026-12-17"},
                "end": {"date": "2026-12-18"},
                "summary": "Geburtstag"
              },
              {
                "start": {"dateTime": "2026-12-20T18:00:00+00:00"},
                "end": {"dateTime": "2026-12-20T20:00:00+00:00"},
                "summary": "Abendessen"
              }
            ]
        """.trimIndent()

        val events = CalendarEventParser.parseEvents(json, today = today, zoneId = ZoneOffset.UTC)
        assertEquals(3, events.size)

        assertEquals("Zahnarzt", events[0].summary)
        assertEquals("Heute 09:30", events[0].startDisplay)
        assertEquals("Praxis", events[0].location)
        assertFalse(events[0].isAllDay)

        assertEquals("Geburtstag", events[1].summary)
        assertEquals("Morgen • Ganztägig", events[1].startDisplay)
        assertTrue(events[1].isAllDay)

        assertEquals("Abendessen", events[2].summary)
        assertEquals("20.12. 18:00", events[2].startDisplay)
        assertEquals("Heute", events[0].countdownDisplay(today))
        assertEquals("Morgen", events[1].countdownDisplay(today))
        assertEquals("in 4 Tagen", events[2].countdownDisplay(today))
        assertEquals("in 3 Tagen", CalendarEventParser.formatCountdownFromRaw("2026-12-19", today))
    }
}
