package com.example.hamagicmirror.ha

import org.json.JSONArray
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

data class CalendarEvent(
    val summary: String,
    val startDisplay: String,
    val isAllDay: Boolean,
    val location: String = "",
    val startDate: LocalDate? = null,
    val endTimeDisplay: String = ""
) {
    fun countdownDisplay(today: LocalDate = LocalDate.now()): String {
        val d = startDate ?: return startDisplay
        return CalendarEventParser.formatCountdown(d, today)
    }
}

object CalendarEventParser {

    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.GERMAN)
    private val dateFormatter = DateTimeFormatter.ofPattern("dd.MM.", Locale.GERMAN)

    fun parseEvents(
        jsonArrayText: String,
        today: LocalDate = LocalDate.now(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        maxEvents: Int = 6
    ): List<CalendarEvent> {
        val arr = try {
            JSONArray(jsonArrayText)
        } catch (_: Exception) {
            return emptyList()
        }

        val result = ArrayList<CalendarEvent>(minOf(arr.length(), maxEvents))
        for (i in 0 until arr.length()) {
            if (result.size >= maxEvents) break
            val obj = arr.optJSONObject(i) ?: continue
            val summary = obj.optString("summary", "").trim()
            if (summary.isEmpty()) continue
            val location = if (obj.isNull("location")) "" else obj.optString("location", "").trim()

            val startObj = obj.optJSONObject("start") ?: continue
            val dateTimeStr = startObj.optString("dateTime", "").trim()
            val dateStr = startObj.optString("date", "").trim()

            var parsedDate: LocalDate? = null
            val (display, allDay) = when {
                dateTimeStr.isNotEmpty() -> {
                    val (dStr, dLocal) = formatDateTime(dateTimeStr, today, zoneId)
                    parsedDate = dLocal
                    dStr to false
                }
                dateStr.isNotEmpty() -> {
                    val (dStr, dLocal) = formatAllDayDate(dateStr, today)
                    parsedDate = dLocal
                    dStr to true
                }
                else -> continue
            }

            val endObj = obj.optJSONObject("end")
            val endDateTimeStr = endObj?.optString("dateTime", "").orEmpty().trim()
            val endTimeStr = if (!allDay && endDateTimeStr.isNotEmpty()) {
                formatTimeOnly(endDateTimeStr, zoneId)
            } else ""

            result.add(
                CalendarEvent(
                    summary = summary,
                    startDisplay = display,
                    isAllDay = allDay,
                    location = location,
                    startDate = parsedDate,
                    endTimeDisplay = endTimeStr
                )
            )
        }
        return result
    }

    fun formatCountdown(targetDate: LocalDate, today: LocalDate = LocalDate.now()): String {
        val days = ChronoUnit.DAYS.between(today, targetDate)
        return when {
            days < 0 -> "vor ${-days} ${if (days == -1L) "Tag" else "Tagen"}"
            days == 0L -> "Heute"
            days == 1L -> "Morgen"
            else -> "in $days Tagen"
        }
    }

    fun formatCountdownFromRaw(raw: String, today: LocalDate = LocalDate.now()): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return "—"
        return try {
            val date = if (trimmed.length > 10) {
                LocalDate.parse(trimmed.substring(0, 10))
            } else {
                LocalDate.parse(trimmed)
            }
            formatCountdown(date, today)
        } catch (_: Exception) {
            trimmed
        }
    }

    private fun formatTimeOnly(raw: String, zoneId: ZoneId): String {
        return try {
            val zdt = OffsetDateTime.parse(raw).atZoneSameInstant(zoneId)
            zdt.format(timeFormatter)
        } catch (_: Exception) {
            ""
        }
    }

    private fun formatDateTime(
        raw: String,
        today: LocalDate,
        zoneId: ZoneId
    ): Pair<String, LocalDate?> {
        return try {
            val zdt = OffsetDateTime.parse(raw).atZoneSameInstant(zoneId)
            val date = zdt.toLocalDate()
            val datePrefix = formatDayPrefix(date, today)
            "$datePrefix ${zdt.format(timeFormatter)}" to date
        } catch (_: Exception) {
            raw.take(16).replace('T', ' ') to null
        }
    }

    private fun formatAllDayDate(raw: String, today: LocalDate): Pair<String, LocalDate?> {
        return try {
            val date = LocalDate.parse(raw)
            "${formatDayPrefix(date, today)} • Ganztägig" to date
        } catch (_: Exception) {
            raw to null
        }
    }

    private fun formatDayPrefix(date: LocalDate, today: LocalDate): String {
        return when (date) {
            today -> "Heute"
            today.plusDays(1) -> "Morgen"
            else -> date.format(dateFormatter)
        }
    }
}
