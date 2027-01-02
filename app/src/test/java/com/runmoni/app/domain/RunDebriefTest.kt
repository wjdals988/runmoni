package com.runmoni.app.domain

import org.junit.Assert.*
import org.junit.Test

class RunDebriefTest {
    private val base = 1_700_000_000_000L
    private val runner = RunRecord("a", base, base + 300000L, 1000.0, 300000L)
    private val config = CoachConfig(pace = 300, tolerance = 10)
    private fun sample(i: Int, distance: Double, time: Long, pace: Int, segment: Int = 0) =
        PaceSample(TrackPoint(i, 37.0, 127.0 + i / 10000.0, 5f, base + time, segment), distance, pace)

    @Test fun undoRemovesOnlyThatSupplyAndSnoozeUsesActualTime() {
        val first = SupplyMark.changed(null, 300000, 300899)
        val both = SupplyMark.changed(first, 600000, 900300)
        assertEquals(listOf(300899L, 900300L), SupplyMark.read(both).map { it.actual })
        assertEquals(first, SupplyMark.changed(both, 600000, null))
        assertEquals(emptyList<SupplyMark>(), SupplyMark.read("bad:3;60000:-12;0:42"))
    }

    @Test fun exerciseDistanceAndTimeExcludeStationarySamplesAndTheBrokenSegment() {
        val trace = PaceTrace(listOf(
            sample(0,0.0,0,300), sample(1,35.0,10500,300), sample(2,35.0,12000,300),
            sample(3,70.0,22500,320), sample(4,70.0,82000,360,1), sample(5,105.0,94600,360,1)
        ), emptyList(), 0, 0)
        val result = requireNotNull(ZoneReport.from(runner, trace, config))
        assertEquals(67, result.distancePercent)
        assertEquals(63, result.timePercent)
        assertEquals(21000L, result.held)
        assertEquals(33600L, result.millis)
        assertNull(ZoneReport.from(runner, trace, config.copy(custom = true)))
        assertNull(ZoneReport.from(runner.copy(interrupted = true), trace, config))
        assertNull(ZoneReport.from(runner, trace, config.copy(pace = 0)))
    }

    @Test fun weakFixAndPauseMarkOnlyRealNeighbouringValidPoints() {
        val start = sample(0, 0.0, 0, 300).point
        val weak = sample(1, 4.0, 1000, 300).point.copy(accuracyMeters = 80f)
        val end = sample(2, 8.0, 2000, 300).point
        val resume = sample(3, 8.0, 7000, 300,1).point
        assertEquals(listOf(SignalBreak(start,end), SignalBreak(end,resume)), SignalBreak.of(listOf(start, weak, end, resume)))
        assertTrue(SignalBreak.of(listOf(start,weak)).isEmpty())
    }

    @Test fun comparableEffortsUsePastSimilarDistancesAndExcludeUnmeasuredValues() {
        val old = runner.copy(id = "good", startedAtMillis = base - 500000, finishedAtMillis = base - 1000)
        val rows = listOf(old, old, old.copy(id = "bad", distanceMeters = 890.0),
            old.copy(id = "future", finishedAtMillis = base + 1), old.copy(id = "watch", watchSource = "watch"))
        val matches = comparableEfforts(runner, rows) { effortSample(it, RunCondition(effort = 6), 14) }
        assertEquals(listOf(EffortSample(300,6,14)), matches)
        assertNull(effortSample(old, RunCondition(), 10))
        assertNull(effortSample(old.copy(distanceMeters = Double.NaN), RunCondition(effort = 7), 15))
    }
}
