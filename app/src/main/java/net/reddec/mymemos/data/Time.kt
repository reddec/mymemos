package net.reddec.mymemos.data

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Shared default so the pref, the settings field and the fallback formatter agree. */
const val DEFAULT_DATE_FORMAT = "dd MMMM yyyy HH:mm"

/**
 * Memos reports protobuf timestamps as `2026-11-09T09:04:17Z`, sometimes with nanoseconds.
 * Anything unparseable returns 0, which the mirror treats as "unknown" rather than "now".
 */
fun parseServerTime(raw: String?): Long {
    val text = raw?.trim().orEmpty()
    if (text.isEmpty()) return 0L

    parseOrNull { Instant.parse(text).toEpochMilli() }?.let { return it }
    parseOrNull { OffsetDateTime.parse(text).toInstant().toEpochMilli() }?.let { return it }
    parseOrNull { LocalDateTime.parse(text, DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")).toInstant(ZoneOffset.UTC).toEpochMilli() }?.let { return it }
    parseOrNull { LocalDateTime.parse(text).toInstant(ZoneOffset.UTC).toEpochMilli() }?.let { return it }
    parseOrNull { LocalDate.parse(text).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() }?.let { return it }
    return 0L
}

private inline fun parseOrNull(block: () -> Long): Long? = try {
    block()
} catch (_: Exception) {
    null
}

/** Whole-second UTC ISO form, the shape the server's CEL timestamp() accepts. */
fun isoSeconds(millis: Long): String =
    DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'").withZone(ZoneOffset.UTC).format(Instant.ofEpochMilli(millis))

private val zone: ZoneId get() = ZoneId.systemDefault()

private fun dateTime(millis: Long): LocalDateTime = Instant.ofEpochMilli(millis).atZone(zone).toLocalDateTime()

/** "now", "7m", "3h", "Yesterday", "9 Nov", "9 Nov 24" — calendar days win over raw hours. */
fun relativeTime(millis: Long, now: Long = System.currentTimeMillis()): String {
    if (millis <= 0L) return ""
    val diff = now - millis
    if (diff < 60_000L) return "now"

    val day = dateTime(millis).toLocalDate()
    val today = dateTime(now).toLocalDate()

    if (day == today) {
        if (diff < 3_600_000L) return "${diff / 60_000L}m"
        return "${diff / 3_600_000L}h"
    }
    if (day == today.minusDays(1)) return "Yesterday"
    val pattern = if (day.year == today.year) "d MMM" else "d MMM yy"
    return day.format(DateTimeFormatter.ofPattern(pattern, Locale.getDefault()))
}

/** Group header for the feed: Today / Yesterday / 9 November / 9 November 2024 */
fun dayHeader(millis: Long, now: Long = System.currentTimeMillis()): String {
    val day = dateTime(millis).toLocalDate()
    val today = dateTime(now).toLocalDate()
    return when {
        day == today -> "Today"
        day == today.minusDays(1) -> "Yesterday"
        day.year == today.year -> day.format(DateTimeFormatter.ofPattern("d MMMM", Locale.getDefault()))
        else -> day.format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.getDefault()))
    }
}

fun fullDate(millis: Long): String =
    dateTime(millis).format(DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.getDefault()))

fun clockTime(millis: Long): String =
    dateTime(millis).format(DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault()))

/** Start of the local day [daysAgo] days back, in epoch millis. */
fun startOfDay(daysAgo: Int = 0, now: Long = System.currentTimeMillis()): Long =
    dateTime(now).toLocalDate().minusDays(daysAgo.toLong()).atStartOfDay(zone).toInstant().toEpochMilli()

fun startOfYear(now: Long = System.currentTimeMillis()): Long =
    dateTime(now).toLocalDate().withDayOfYear(1).atStartOfDay(zone).toInstant().toEpochMilli()

fun startOfDayMillis(millis: Long): Long =
    Instant.ofEpochMilli(millis).atZone(zone).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()

fun endOfDayMillis(millis: Long): Long = startOfDayMillis(millis) + 86_400_000L

/** The device's wall clock at [dateMillis]'s calendar day — what the composer's picker produces. */
fun localMoment(dateMillis: Long, hour: Int, minute: Int): Long =
    Instant.ofEpochMilli(dateMillis)
        .atZone(ZoneOffset.UTC)
        .toLocalDate()
        .atTime(hour, minute)
        .atZone(zone)
        .toInstant()
        .toEpochMilli()

/** Formats a moment with the user's pattern; a broken pattern falls back to the default. */
fun formatMoment(millis: Long, pattern: String): String {
    val formatter = runCatching { DateTimeFormatter.ofPattern(pattern, Locale.getDefault()) }.getOrNull()
        ?: DateTimeFormatter.ofPattern(DEFAULT_DATE_FORMAT, Locale.getDefault())
    return dateTime(millis).format(formatter)
}

fun isValidDatePattern(pattern: String): Boolean =
    pattern.isNotBlank() && runCatching { DateTimeFormatter.ofPattern(pattern) }.isSuccess
