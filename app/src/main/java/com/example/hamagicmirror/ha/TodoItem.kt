package com.example.hamagicmirror.ha

import org.json.JSONObject

data class TodoItem(
    val uid: String,
    val summary: String,
    val status: String,
    val due: String = ""
) {
    val isCompleted: Boolean
        get() = status.equals("completed", ignoreCase = true)

    fun identifier(): String = uid.ifBlank { summary }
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
            val openList = ArrayList<TodoItem>(minOf(itemsArr.length(), maxOpen))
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
                } else if (openList.size < maxOpen) {
                    openList.add(item)
                }
            }

            val combined = ArrayList<TodoItem>(openList.size + maxCompleted)
            combined.addAll(openList)
            if (maxCompleted > 0 && completedList.isNotEmpty()) {
                combined.addAll(completedList.takeLast(maxCompleted))
            }
            result[entityId] = combined
        }
        return result
    }
}
