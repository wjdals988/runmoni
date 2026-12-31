package com.runmoni.app.domain

import org.junit.Assert.*
import org.junit.Test

class PaceInsightsTest {
    private fun measured(): RunRecord {
        var time = 1_000L
        val points = (0..520).map { i ->
            time += when (i) {
                0 -> 0L
                in 21..60 -> 2_000L
                else -> 4_000L
            }
            TrackPoint(i,0.0,Math.toDegrees(i * 10.0 / 6_371_000.0),3f,time)
        }
        return RunRecord("test",1_000L,time,5200.0,time-1_000,time-1_000, points = points)
    }

    @Test fun fastestWindowCanStartBetweenKilometers() {
        val record = measured()
        val trace = requireNotNull(PaceTrace.from(record))
        assertEquals(listOf(400,1000,3000,5000), trace.best.map { it.meters })
        assertEquals(200.0, trace.best.first().start, .01)
        assertEquals(80_000L, trace.best.first().millis)
        assertEquals(320_000L, trace.best[1].millis)
        assertEquals(200, trace.samples[30].secondsPerKm)
        assertEquals(400, trace.samples[130].secondsPerKm)
        assertEquals(record.activeDurationMillis, trace.movingMillis)
    }

    @Test fun pausedMissingJumpingOrMismatchedTraceDoesNotProduceTime() {
        val r = measured()
        assertNull(PaceTrace.from(r.copy(timingEvidence="paused")))
        assertNull(PaceTrace.from(r.copy(interrupted=true)))
        assertNull(PaceTrace.from(r.copy(distanceMeters=6000.0)))
        fun modified(point: TrackPoint) = r.copy(points = r.points.toMutableList().apply { this[100] = point })
        assertNull(PaceTrace.from(modified(r.points[100].copy(accuracyMeters=100f))))
        assertNull(PaceTrace.from(modified(r.points[100].copy(segment=2))))
        assertNull(PaceTrace.from(modified(r.points[100].copy(latitude=0.3))))
        assertNull(PaceTrace.from(modified(r.points[100].copy(sequence=120))))
    }

    @Test fun recordAwardRequiresAnImprovementWithPriorHistory() {
        val before = RunRecord("old", 1_000L, 700_000L, 2000.0, 650_000L, 650_000L,
            splits = listOf(KmSplit(1,320_000L), KmSplit(2,330_000L)))
        val same = before.copy(id="same",startedAtMillis=800_000,finishedAtMillis=1_500_000)
        val faster = same.copy(splits = listOf(KmSplit(1,300_000L), KmSplit(2,320_000L)))
        assertTrue(PaceInsights.from(same, listOf(before)).awards.isEmpty())
        assertTrue(PaceInsights.from(faster, emptyList()).awards.isEmpty())
        assertTrue(PaceInsights.from(faster.copy(watchSource="watch"), listOf(before)).awards.isEmpty())
        val best = PaceInsights.from(faster, listOf(before,same))
        assertEquals(listOf("1 km 구간"), best.awards)
        assertEquals(10, best.deviation)
        assertNull(PaceInsights.from(faster.copy(splits = faster.splits.take(1)), listOf(before)).deviation)
    }
}
