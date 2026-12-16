package com.example.hamagicmirror.ha

import org.junit.Assert.assertEquals
import org.junit.Test

class HistoryParserTest {

    @Test
    fun parseHistoryFiltersNonNumericAndDownsamples() {
        val json = """
            [
              [
                {"state": "20.1"},
                {"state": "unavailable"},
                {"state": "20.5"},
                {"state": "unknown"},
                {"state": "21.0"},
                {"state": "21.4"}
              ]
            ]
        """.trimIndent()

        val all = HistoryParser.parseHistory(json, maxPoints = 10)
        assertEquals(listOf(20.1f, 20.5f, 21.0f, 21.4f), all)

        val sampled = HistoryParser.parseHistory(json, maxPoints = 3)
        assertEquals(3, sampled.size)
        assertEquals(20.1f, sampled.first(), 0.001f)
        assertEquals(21.4f, sampled.last(), 0.001f)
    }
}
