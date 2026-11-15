package net.reddec.mymemos

import net.reddec.mymemos.data.dayHeader
import net.reddec.mymemos.data.formatMoment
import net.reddec.mymemos.data.isValidDatePattern
import net.reddec.mymemos.data.isoSeconds
import net.reddec.mymemos.data.localMoment
import net.reddec.mymemos.data.parseServerTime
import net.reddec.mymemos.data.relativeTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

class TimeTest {

    private fun millisOf(text: String): Long = LocalDateTime.parse(text).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Test
    fun parsesProtoTimestamps() {
        assertEquals(Instant.parse("2026-11-09T09:04:17Z").toEpochMilli(), parseServerTime("2026-11-09T09:04:17Z"))
        assertEquals(
            Instant.parse("2026-11-09T09:04:14.627Z").toEpochMilli(),
            parseServerTime("2026-11-09T09:04:14.627812409Z"),
        )
        assertEquals(
            Instant.parse("2026-11-09T09:04:17Z").toEpochMilli(),
            parseServerTime("2026-11-09T09:04:17+00:00"),
        )
        assertEquals(0L, parseServerTime(null))
        assertEquals(0L, parseServerTime("not a date"))
    }

    @Test
    fun writesWholeSecondUtcForTheCursorFilter() {
        assertEquals("2026-11-09T09:04:17Z", isoSeconds(Instant.parse("2026-11-09T09:04:17Z").toEpochMilli()))
        assertEquals("2026-11-09T09:04:17Z", isoSeconds(Instant.parse("2026-11-09T09:04:17.900Z").toEpochMilli()))
    }

    @Test
    fun saysRecentlyInHumanTerms() {
        val now = millisOf("2026-11-09T12:00:00")
        assertEquals("now", relativeTime(now - 20_000, now))
        assertEquals("7m", relativeTime(now - 7 * 60_000, now))
        assertEquals("3h", relativeTime(now - 3 * 3_600_000, now))
        assertEquals("Yesterday", relativeTime(now - 26 * 3_600_000, now))
        assertTrue(relativeTime(now - 5 * 86_400_000L, now).isNotEmpty())
        assertEquals("", relativeTime(0, now))
    }

    @Test
    fun groupsByCalendarDay() {
        val now = millisOf("2026-11-09T12:00:00")
        assertEquals("Today", dayHeader(now - 3_600_000, now))
        assertEquals("Yesterday", dayHeader(now - 30 * 3_600_000, now))
        assertTrue(dayHeader(millisOf("2025-03-04T10:00:00"), now).contains("2025"))
    }

    @Test
    fun formatsTheDateTheComposerInserts() {
        val moment = millisOf("2026-11-09T14:05:00")
        // A locale-independent pattern keeps the assertion stable on every machine.
        assertEquals("2026-11-09 14:05", formatMoment(moment, "yyyy-MM-dd HH:mm"))
        // A broken pattern falls back to the default instead of throwing under the cursor.
        assertEquals(formatMoment(moment, "dd MMMM yyyy HH:mm"), formatMoment(moment, "unclosed '"))
        assertTrue(isValidDatePattern("dd MMMM yyyy HH:mm"))
        assertFalse(isValidDatePattern(""))
        assertFalse(isValidDatePattern("unclosed '"))
    }

    @Test
    fun combinesAPickedDayWithAPickedTime() {
        // The date picker reports UTC midnight of the chosen day, the time picker local hours.
        val day = java.time.LocalDate.of(2026, 11, 9).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
        val moment = localMoment(day, 14, 5)
        assertEquals("2026-11-09 14:05", formatMoment(moment, "yyyy-MM-dd HH:mm"))
    }
}
