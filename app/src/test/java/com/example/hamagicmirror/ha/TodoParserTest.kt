package com.example.hamagicmirror.ha

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TodoParserTest {

    @Test
    fun parseServiceResponseReturnsOpenAndLastThreeCompletedItems() {
        val json = """
            {
              "id": 5,
              "type": "result",
              "success": true,
              "result": {
                "response": {
                  "todo.einkaufsliste": {
                    "items": [
                      {"uid": "u1", "summary": "Milch", "status": "needs_action"},
                      {"uid": "c1", "summary": "Alt 1", "status": "completed"},
                      {"uid": "c2", "summary": "Alt 2", "status": "completed"},
                      {"uid": "c3", "summary": "Alt 3", "status": "completed"},
                      {"uid": "c4", "summary": "Alt 4", "status": "completed"},
                      {"uid": "u3", "summary": "Kaffee", "status": "needs_action", "due": "2026-12-17"}
                    ]
                  }
                }
              }
            }
        """.trimIndent()

        val msg = HaMessageParser.parse(json, emptySet())
        assertTrue(msg is HaServerMessage.TodoItemsResponse)
        val items = (msg as HaServerMessage.TodoItemsResponse).itemsByEntity["todo.einkaufsliste"]!!
        assertEquals(5, items.size)

        assertEquals("Milch", items[0].summary)
        assertFalse(items[0].isCompleted)
        assertEquals("Kaffee", items[1].summary)
        assertEquals("2026-12-17", items[1].due)

        assertEquals("Alt 2", items[2].summary)
        assertTrue(items[2].isCompleted)
        assertEquals("Alt 3", items[3].summary)
        assertEquals("Alt 4", items[4].summary)
    }
}
