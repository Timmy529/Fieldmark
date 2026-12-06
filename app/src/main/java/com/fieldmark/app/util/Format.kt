package com.fieldmark.app.util

import com.fieldmark.app.data.Checklist
import com.fieldmark.app.data.Regions
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

object Format {
    private val longDate = DateTimeFormatter.ofPattern("EEE, MMM d, yyyy", Locale.getDefault())
    private val shortDate = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.getDefault())
    private val monthYear = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault())
    private val time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(Locale.getDefault())

    fun longDate(epochDay: Long?): String = epochDay?.let { LocalDate.ofEpochDay(it).format(longDate) } ?: "No date"
    fun shortDate(epochDay: Long?): String = epochDay?.let { LocalDate.ofEpochDay(it).format(shortDate) } ?: "No date"
    fun monthYear(epochDay: Long?): String = epochDay?.let { LocalDate.ofEpochDay(it).format(monthYear) } ?: "No date"

    fun time(minuteOfDay: Int?): String =
        minuteOfDay?.let { LocalTime.of(it / 60, it % 60).format(time) } ?: ""

    /** "1 h 25 min", "45 min". */
    fun duration(minutes: Int?): String {
        if (minutes == null) return ""
        val h = minutes / 60
        val m = minutes % 60
        return when {
            h == 0 -> "$m min"
            m == 0 -> "$h h"
            else -> "$h h $m min"
        }
    }

    /** Live-timer style "1:05:09" or "5:09". */
    fun elapsed(millis: Long): String {
        val totalSeconds = (millis.coerceAtLeast(0) / 1000)
        val h = totalSeconds / 3600
        val m = (totalSeconds % 3600) / 60
        val s = totalSeconds % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    fun count(count: Int?): String = count?.toString() ?: "X"

    fun place(checklist: Checklist): String {
        val parts = listOfNotNull(
            checklist.county.takeIf { it.isNotBlank() }?.let { countyLabel(it, checklist.state) },
            checklist.state.takeIf { it.isNotBlank() }?.let { Regions.displayName(it) },
        )
        return parts.joinToString(", ")
    }

    /** "Travis" in TX reads as "Travis County"; Louisiana uses parishes. */
    fun countyLabel(county: String, state: String): String {
        val lower = county.lowercase()
        return when {
            listOf("county", "parish", "borough", "city", "area").any { lower.endsWith(it) } -> county
            state == "LA" -> "$county Parish"
            Regions.isUsState(state) && state != "AK" -> "$county County"
            else -> county
        }
    }

    fun title(checklist: Checklist): String =
        checklist.locationName.ifBlank { place(checklist).ifBlank { "Untitled list" } }

    fun timestamp(millis: Long): String =
        LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault())
            .format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT))
}

enum class TimeOfDay(val label: String) {
    DAWN("Early morning (before 8 AM)"),
    MORNING("Morning (8 AM – noon)"),
    AFTERNOON("Afternoon (noon – 5 PM)"),
    EVENING("Evening (5 – 9 PM)"),
    NIGHT("Night (after 9 PM)"),
    UNKNOWN("No start time");

    companion object {
        fun of(minuteOfDay: Int?): TimeOfDay = when {
            minuteOfDay == null -> UNKNOWN
            minuteOfDay < 4 * 60 -> NIGHT
            minuteOfDay < 8 * 60 -> DAWN
            minuteOfDay < 12 * 60 -> MORNING
            minuteOfDay < 17 * 60 -> AFTERNOON
            minuteOfDay < 21 * 60 -> EVENING
            else -> NIGHT
        }
    }
}

fun todayEpochDay(): Long = LocalDate.now().toEpochDay()

fun nowMinuteOfDay(): Int = LocalTime.now().let { it.hour * 60 + it.minute }

/** The millisecond instant for a local date + minute of day. */
fun localMillis(epochDay: Long, minuteOfDay: Int): Long =
    LocalDate.ofEpochDay(epochDay).atTime(minuteOfDay / 60, minuteOfDay % 60)
        .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

/** The live elapsed time for an in-progress checklist, or its recorded duration. */
fun Checklist.elapsedMillis(now: Long): Long? = when {
    timerStartMillis == null -> durationMinutes?.let { it * 60_000L }
    timerEndMillis != null -> timerEndMillis - timerStartMillis
    else -> now - timerStartMillis
}
