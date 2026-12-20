package com.example.hamagicmirror.ha

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Unified representation of a timer — either a standalone `timer.*` entity
 * or an individual item inside a `timer_list.*` entity.
 */
data class TimerEntry(
    val id: String,
    val label: String,
    val state: String,
    val duration: String = "",
    val remaining: String = "",
    val finishesAt: String = "",
    val finishesAtMs: Long? = null,
    val icon: String = ""
)

/**
 * Helper utilities for parsing and formatting Home Assistant `timer.*` and `timer_list.*` entities
 * without requiring `java.time` (compatible with Android 8.1 / API 27).
 */
object TimerUtils {

    private val TIMER_LIST_ATTR_KEYS = listOf(
        "timers",
        "active_timers",
        "items",
        "list",
        "entries",
        "sorted_active"
    )

    /**
     * Parses a Home Assistant duration/remaining string like `"0:05:00"`, `"1:23:45"`, or `"05:30"`
     * into total seconds. Returns `null` if invalid.
     */
    fun parseDurationSeconds(raw: String?): Long? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val parts = trimmed.split(":")
        return try {
            when (parts.size) {
                3 -> parts[0].toLong() * 3600L + parts[1].toLong() * 60L + parts[2].toLong()
                2 -> parts[0].toLong() * 60L + parts[1].toLong()
                1 -> parts[0].toLong()
                else -> null
            }.takeIf { it != null && it >= 0L }
        } catch (_: NumberFormatException) {
            null
        }
    }

    /**
     * Parses an ISO-8601 timestamp like `"2026-12-20T15:40:00+00:00"`, `"2026-12-20T15:40:00Z"`,
     * or `"2026-12-20T15:40:00.123456+01:00"` into epoch milliseconds.
     */
    fun parseIsoTimestampMillis(raw: String?): Long? {
        var s = raw?.trim().orEmpty()
        if (s.isEmpty()) return null

        // Strip fractional seconds (e.g. .123456) for SimpleDateFormat compatibility
        s = s.replace(Regex("\\.\\d+"), "")

        // Normalize trailing Z to +0000 and +HH:MM to +HHMM
        s = when {
            s.endsWith("Z", ignoreCase = true) -> s.dropLast(1) + "+0000"
            Regex("[+-]\\d{2}:\\d{2}$").containsMatchIn(s) -> {
                val colonIdx = s.lastIndexOf(':')
                s.removeRange(colonIdx, colonIdx + 1)
            }
            else -> s
        }

        val patterns = arrayOf(
            "yyyy-MM-dd'T'HH:mm:ssZ",
            "yyyy-MM-dd'T'HH:mm:ss"
        )
        for (pattern in patterns) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.US).apply {
                    isLenient = false
                    timeZone = TimeZone.getTimeZone("UTC")
                }
                val parsed = sdf.parse(s)
                if (parsed != null) return parsed.time
            } catch (_: Exception) {
            }
        }
        return null
    }

    /**
     * Computes remaining seconds for a Home Assistant timer entity at [nowMs].
     * Returns `null` when idle or when no remaining time can be determined.
     */
    fun computeRemainingSeconds(state: HaEntityState?, nowMs: Long = System.currentTimeMillis()): Long? {
        if (state == null) return null
        return computeRemainingSecondsForValues(
            status = state.state,
            finishesAt = state.finishesAt,
            finishesAtMs = null,
            remaining = state.remaining,
            duration = state.duration,
            nowMs = nowMs
        )
    }

    /**
     * Computes remaining seconds for a unified [TimerEntry] at [nowMs].
     */
    fun computeRemainingSeconds(entry: TimerEntry, nowMs: Long = System.currentTimeMillis()): Long? {
        return computeRemainingSecondsForValues(
            status = entry.state,
            finishesAt = entry.finishesAt,
            finishesAtMs = entry.finishesAtMs,
            remaining = entry.remaining,
            duration = entry.duration,
            nowMs = nowMs
        )
    }

    private fun computeRemainingSecondsForValues(
        status: String,
        finishesAt: String,
        finishesAtMs: Long?,
        remaining: String,
        duration: String,
        nowMs: Long
    ): Long? {
        return when (status.lowercase(Locale.ROOT)) {
            "active", "on", "running", "set" -> {
                val endMs = finishesAtMs ?: parseIsoTimestampMillis(finishesAt)
                if (endMs != null) {
                    ((endMs - nowMs + 500L) / 1000L).coerceAtLeast(0L)
                } else {
                    parseDurationSeconds(remaining) ?: parseDurationSeconds(duration)
                }
            }
            "paused" -> parseDurationSeconds(remaining) ?: parseDurationSeconds(duration)
            else -> null
        }
    }

    /**
     * Extracts individual [TimerEntry] objects from a `timer_list.*` (or compatible sensor) attribute object.
     * Supports JSON arrays under `timers`, `active_timers`, `items`, `list`, `entries`, or `sorted_active`.
     */
    fun parseTimerListAttributes(entityId: String, attrs: JSONObject?): List<TimerEntry> {
        if (attrs == null) return emptyList()
        val result = ArrayList<TimerEntry>()

        for (key in TIMER_LIST_ATTR_KEYS) {
            if (!attrs.has(key) || attrs.isNull(key)) continue
            val raw = attrs.opt(key)
            val arr: JSONArray = when (raw) {
                is JSONArray -> raw
                is String -> try {
                    val trimmed = raw.trim()
                    if (trimmed.startsWith("[")) JSONArray(trimmed) else null
                } catch (_: Exception) {
                    null
                }
                else -> null
            } ?: continue

            for (i in 0 until arr.length()) {
                val element = arr.opt(i) ?: continue
                val entry = when (element) {
                    is JSONObject -> parseTimerObject(entityId, i, element)
                    is JSONArray -> {
                        // Alexa Media Player tuple format: [id, {timerLabel, triggerTime, status, ...}]
                        val tupleId = element.optString(0, "$entityId#$i")
                        val tupleObj = element.optJSONObject(1)
                        if (tupleObj != null) parseTimerObject(tupleId, i, tupleObj) else null
                    }
                    else -> null
                }
                if (entry != null) result.add(entry)
            }
            if (result.isNotEmpty()) break
        }
        return result
    }

    /**
     * Parses a Home Assistant `timer_list.get_timers` WebSocket service response.
     * Example:
     * `{"timer_list.buro_gunther_timer": {"timers": [{"timer_id": "...", "name": null, "status": "active", "finishes_at": "..."}]}}`
     */
    fun parseServiceResponse(responseObj: JSONObject): Map<String, List<TimerEntry>> {
        val result = LinkedHashMap<String, List<TimerEntry>>()
        val keys = responseObj.keys()
        while (keys.hasNext()) {
            val entityId = keys.next()
            if (!entityId.startsWith("timer_list.")) continue
            val entityObj = responseObj.optJSONObject(entityId) ?: continue
            val entries = parseTimerListAttributes(entityId, entityObj)
            result[entityId] = entries
        }
        return result
    }

    private fun parseTimerObject(parentId: String, index: Int, obj: JSONObject): TimerEntry? {
        val rawId = optNonNullString(obj, "timer_id")
            .ifBlank { optNonNullString(obj, "entity_id") }
            .ifBlank { optNonNullString(obj, "id") }
            .ifBlank { "$parentId#$index" }

        val label = optNonNullString(obj, "label")
            .ifBlank { optNonNullString(obj, "name") }
            .ifBlank { optNonNullString(obj, "timerLabel") }
            .ifBlank { optNonNullString(obj, "friendly_name") }

        val status = optNonNullString(obj, "state")
            .ifBlank { optNonNullString(obj, "status") }
            .ifBlank { "active" }
            .lowercase(Locale.ROOT)
            .let {
                when (it) {
                    "on", "running", "set" -> "active"
                    else -> it
                }
            }

        val duration = optNonNullString(obj, "duration")
            .ifBlank { optNonNullString(obj, "total_duration") }
            .ifBlank { optNonNullString(obj, "created_duration") }
            .ifBlank { optNonNullString(obj, "originalTime") }
        val remaining = optNonNullString(obj, "remaining")
            .ifBlank { optNonNullString(obj, "paused_remaining") }
            .ifBlank { optNonNullString(obj, "remainingTime") }
        val finishesAt = optNonNullString(obj, "finishes_at")
            .ifBlank { optNonNullString(obj, "end_time") }
            .ifBlank { optNonNullString(obj, "ends_at") }

        val finishesAtMs = when {
            obj.has("triggerTime") && !obj.isNull("triggerTime") -> {
                obj.optLong("triggerTime").takeIf { it > 0L }
            }
            obj.has("finishes_at_ts") && !obj.isNull("finishes_at_ts") -> {
                val ts = obj.optDouble("finishes_at_ts")
                if (ts.isFinite() && ts > 0.0) {
                    if (ts < 10_000_000_000.0) (ts * 1000.0).toLong() else ts.toLong()
                } else null
            }
            else -> parseIsoTimestampMillis(finishesAt)
        }

        val icon = optNonNullString(obj, "icon")
        return TimerEntry(
            id = rawId,
            label = label,
            state = status,
            duration = duration,
            remaining = remaining,
            finishesAt = finishesAt,
            finishesAtMs = finishesAtMs,
            icon = icon
        )
    }

    private fun optNonNullString(obj: JSONObject, key: String): String {
        if (!obj.has(key) || obj.isNull(key)) return ""
        val value = obj.opt(key) ?: return ""
        if (value is Number) {
            return formatSeconds(value.toLong())
        }
        return value.toString().trim()
    }

    /**
     * Converts a [HaEntityState] into one or more [TimerEntry] objects.
     * For `timer_list.*` (or entities carrying nested timer attributes), returns the nested entries;
     * otherwise wraps the standalone `timer.*` entity as a single entry.
     */
    fun extractTimerEntries(state: HaEntityState): List<TimerEntry> {
        if (state.timerEntries.isNotEmpty()) {
            return state.timerEntries
        }
        if (state.entityId.startsWith("timer_list.")) {
            return emptyList()
        }
        return listOf(
            TimerEntry(
                id = state.entityId,
                label = state.friendlyName.ifBlank { state.entityId.substringAfter('.') },
                state = state.state.lowercase(Locale.ROOT),
                duration = state.duration,
                remaining = state.remaining,
                finishesAt = state.finishesAt,
                finishesAtMs = parseIsoTimestampMillis(state.finishesAt),
                icon = state.icon
            )
        )
    }

    /**
     * Formats seconds as `"MM:SS"` (under 1 hour) or `"H:MM:SS"` (1 hour or more).
     */
    fun formatSeconds(totalSeconds: Long): String {
        val safe = totalSeconds.coerceAtLeast(0L)
        val hours = safe / 3600L
        val minutes = (safe % 3600L) / 60L
        val seconds = safe % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    /**
     * Expands a widget's `entityId` string into subscribed entity IDs (supports comma-separated lists).
     */
    fun expandEntityIds(rawEntityId: String): List<String> {
        return rawEntityId
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    }
}
