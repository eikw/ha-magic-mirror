package com.example.hamagicmirror.ha

import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

data class TodoItem(
    val uid: String,
    val summary: String,
    val status: String,
    val due: String = ""
) {
    val isCompleted: Boolean
        get() = status.equals("completed", ignoreCase = true)

    fun identifier(): String = uid.ifBlank { summary }

    fun formattedDue(): String {
        val raw = due.trim()
        if (raw.isEmpty()) return ""
        return try {
            val date = if (raw.length > 10) {
                LocalDate.parse(raw.substring(0, 10))
            } else {
                LocalDate.parse(raw)
            }
            date.format(DUE_FORMATTER)
        } catch (_: Exception) {
            raw
        }
    }

    fun dueSortKey(): Long {
        val raw = due.trim()
        if (raw.isEmpty()) return Long.MAX_VALUE
        return try {
            val date = if (raw.length > 10) {
                LocalDate.parse(raw.substring(0, 10))
            } else {
                LocalDate.parse(raw)
            }
            date.toEpochDay()
        } catch (_: Exception) {
            Long.MAX_VALUE
        }
    }

    companion object {
        private val DUE_FORMATTER = DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.GERMAN)
    }
}

object TodoParser {

    fun parseServiceResponse(
        responseObj: JSONObject,
        maxOpen: Int = 10,
        maxCompleted: Int = 3
    ): Map<String, List<TodoItem>> {
        val result = HashMap<String, List<TodoItem>>()
        val keys = responseObj.keys()
        while (keys.hasNext()) {
            val entityId = keys.next()
            val entityObj = responseObj.optJSONObject(entityId) ?: continue
            val itemsArr = entityObj.optJSONArray("items") ?: continue
            val openList = ArrayList<TodoItem>(itemsArr.length())
            val completedList = ArrayList<TodoItem>()

            for (i in 0 until itemsArr.length()) {
                val itemObj = itemsArr.optJSONObject(i) ?: continue
                val summary = itemObj.optString("summary", "").trim()
                if (summary.isEmpty()) continue
                val status = itemObj.optString("status", "needs_action").trim()
                val item = TodoItem(
                    uid = if (itemObj.isNull("uid")) "" else itemObj.optString("uid", "").trim(),
                    summary = summary,
                    status = status,
                    due = if (itemObj.isNull("due")) "" else itemObj.optString("due", "").trim()
                )
                if (item.isCompleted) {
                    completedList.add(item)
                } else {
                    openList.add(item)
                }
            }

            openList.sortBy { it.dueSortKey() }
            completedList.sortBy { it.dueSortKey() }

            val openTrimmed = openList.take(maxOpen)
            val combined = ArrayList<TodoItem>(openTrimmed.size + maxCompleted)
            combined.addAll(openTrimmed)
            if (maxCompleted > 0 && completedList.isNotEmpty()) {
                combined.addAll(completedList.takeLast(maxCompleted))
            }
            result[entityId] = combined
        }
        return result
    }
}
