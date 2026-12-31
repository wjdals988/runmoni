package com.runmoni.app.domain

import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class RunVideoMonthTest {
    private val seoul = ZoneId.of("Asia/Seoul")
    private val start = Instant.parse("2026-02-28T15:00:00Z").toEpochMilli()
    private val anchor = RunRecord("anchor", start, start + 300_000, 1000.0, 300_000)

    @Test fun localMonthFiltersInvalidRowsDeduplicatesAndSeparatesElapsedTime() {
        val next = start + 86_400_000L
        val marchLast = Instant.parse("2026-03-31T14:59:59Z").toEpochMilli()
        val wearable = RunRecord("wear", next, next + 610_000, 2000.0, 600_000, 610_000, watchSource = "watch")
        val rows = listOf(anchor, anchor, wearable,
            anchor.copy(id = "repeat", interrupted = true),
            anchor.copy(id = "previous", startedAtMillis = start - 1),
            RunRecord("last", marchLast, marchLast + 60_000, 100.0, 60_000),
            RunRecord("next", marchLast + 1000, marchLast + 50_000, 100.0, 50_000),
            anchor.copy(id = "inProgress", finishedAtMillis = 0),
            anchor.copy(id = "corrupt", distanceMeters = Double.NaN),
            anchor.copy(id = " ", distanceMeters = 9000.0))
        val month = requireNotNull(RunVideoMonth.from(anchor, rows, seoul))
        assertEquals("2026년 3월", month.title)
        assertEquals(4, month.runs)
        assertEquals(3, month.days)
        assertEquals("4.10", month.kilometers)
        assertEquals("0:11:00", month.activeTime)
        assertEquals("0:10:10", month.watchElapsed)
        assertTrue(month.interrupted)
        assertNull(month.outline)
    }

    @Test fun deletedAnchorAndMissingDistanceNeverGenerateMisleadingTotals() {
        assertNull(RunVideoMonth.from(anchor, listOf(anchor.copy(id = "other")), seoul))
        val timer = anchor.copy(distanceMeters = 0.0, watchSource = "watch")
        val summary = requireNotNull(RunVideoMonth.from(timer, listOf(timer), seoul))
        assertNull(summary.kilometers)
        assertNull(summary.activeTime)
        assertEquals("0:05:00", summary.watchElapsed)
    }

    @Test fun courseIsOptInAndMonthDoesNotRetainAnyRawRoute() {
        val points = (0..50).map { TrackPoint(it, 37.0, 127.0 + it * .001, 4f, start + 20_000L * it) }
        val outdoor = anchor.copy(points = points)
        val safe = RoutePrivacy.checkedSegments(points, 200, emptyList())
        assertTrue(safe.flatten().none { it == points.first() || it == points.last() })
        val outline = requireNotNull(RunShareRoute.outlineOf(safe))
        val plain = requireNotNull(RunVideoMonth.from(outdoor, listOf(outdoor), seoul))
        val allowed = requireNotNull(RunVideoMonth.from(outdoor, listOf(outdoor), seoul, outline))
        assertNull(plain.outline)
        assertSame(outline, allowed.outline)
        assertFalse(allowed.toString().contains("127.0"))
        assertFalse(allowed.toString().contains(outdoor.id))
    }
}
