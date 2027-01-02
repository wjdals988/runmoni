package com.runmoni.app.domain

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.ceil
import kotlin.math.hypot

class SameCourseComparisonTest {
    private val course = listOf(0.0 to 0.0, 240.0 to 0.0, 240.0 to 240.0, 0.0 to 240.0, 0.0 to 0.0)

    @Test fun recognizesDifferentSamplingAndOrdinaryGpsDriftWithPacesInDateOrder() = runBlocking {
        val current = run("now", 10, pace = 300)
        val prior = run("last", 2, pace = 320, spacing = 18.0, offset = 6.0)
        val earliest = run("first", 1, pace = 365, spacing = 7.0, offset = -5.0)
        val found = SameCourseComparison.find(current, listOf(prior, earliest))

        assertEquals(listOf("first", "last", "now"), found.map { it.recordId })
        assertEquals(listOf(365L, 320L, 300L), found.map { it.paceSeconds })
    }

    @Test fun sharedEndpointsAndDistancesDoNotProveTheSameCourseOrDirection() = runBlocking {
        val current = run("now", 10)
        val reversed = run("reverse", 3, bends = course.reversed())
        val differentLoop = run("different", 2, bends = course.map { (x, y) -> x to -y })
        val shiftedParallel = run("parallel", 1, offset = 28.0)
        val found = SameCourseComparison.find(current, listOf(reversed, differentLoop, shiftedParallel))

        assertTrue(found.isEmpty())
    }

    @Test fun rejectsLocationGapsPartialDenseTracksLegacySummariesAndInaccurateFixes() = runBlocking {
        val longCourse = course.map { (x, y) -> x * 3 to y * 3 }
        val current = run("now", 10, bends = longCourse)
        val segmented = run("segment", 6, bends = longCourse).editPoints { index, point ->
            if (index >= 22) point.copy(segment = 1) else point
        }
        val gap = run("gap", 5, bends = longCourse).let { record ->
            record.editPoints { index, point ->
                if (index >= 18) point.copy(recordedAtMillis = point.recordedAtMillis + 20_000) else point
            }.copy(finishedAtMillis = record.finishedAtMillis + 20_000)
        }
        val sparse = run("sparse", 4, bends = longCourse, spacing = 50.0)
        val summary = run("legacy", 3, bends = longCourse).copy(points = emptyList())
        val inaccurate = run("inaccurate", 2, bends = longCourse).editPoints { _, point -> point.copy(accuracyMeters = 25f) }
        val partial = run("partial", 1, bends = longCourse).editPoints { index, point ->
            if (index >= 25) point.copy(sequence = point.sequence + 1) else point
        }

        assertTrue(SameCourseComparison.find(current, listOf(segmented, gap, sparse, summary, inaccurate, partial)).isEmpty())
        assertTrue(SameCourseComparison.find(segmented, listOf(partial)).isEmpty())
    }

    @Test fun showsAtMostTheFourLatestUniqueCompletedPredecessors() = runBlocking {
        val current = run("now", 10)
        val future = run("future", 11)
        val interrupted = run("interrupted", 9).copy(interrupted = true)
        val prior = (8 downTo 1).map { run("run-$it", it) }
        val found = SameCourseComparison.find(current, listOf(future, current, interrupted, prior.first()) + prior)

        assertEquals(listOf("run-5", "run-6", "run-7", "run-8", "now"), found.map { it.recordId })
    }

    @Test fun bestCanBeIncludedBeyondMostRecentFourWithoutChangingTheirOrder() = runBlocking {
        val recent = (9 downTo 2).map { run("run-$it", it, pace = 330) }
        val olderBest = run("fast", 1, pace = 270)
        val found = SameCourseComparison.find(run("now", 10), recent + olderBest, includeBest = true)
        assertEquals(listOf("fast","run-6","run-7","run-8","run-9","now"), found.map { it.recordId })
    }

    @Test fun matchesActualRoutesCrossingTheAntimeridian() = runBlocking {
        val current = run("now", 4, startLongitude = 179.999)
        val prior = run("older", 2, startLongitude = 179.999, spacing = 9.0, offset = 3.0)
        val found = SameCourseComparison.find(current, listOf(prior))

        assertTrue(current.points.any { it.longitude > 179.0 })
        assertTrue(current.points.any { it.longitude < -179.0 })
        assertEquals(listOf("older", "now"), found.map { it.recordId })
    }

    private fun run(id: String, day: Int, pace: Int = 300, bends: List<Pair<Double, Double>> = course,
                    spacing: Double = 12.0, offset: Double = 0.0, startLongitude: Double = 127.0): RunRecord {
        val started = 1_700_000_000_000 + day * 86_400_000L
        val locations = bends.zipWithNext().flatMap { (start, end) ->
            val steps = ceil(hypot(end.first - start.first, end.second - start.second) / spacing).toInt()
            List(steps) { index ->
                val fraction = index.toDouble() / steps
                start.first + (end.first - start.first) * fraction to start.second + (end.second - start.second) * fraction
            }
        } + bends.last()
        val raw = locations.mapIndexed { index, (x, y) ->
            val longitude = (startLongitude + x / 88_800.0 + 180) % 360 - 180
            TrackPoint(index, 37.0 + (y + offset) / 111_200.0, longitude, 5f, started)
        }
        val distance = raw.zipWithNext().sumOf { (a, b) -> RunEngine.haversineMeters(a.latitude, a.longitude, b.latitude, b.longitude) }
        val active = ceil(distance * pace).toLong()
        val points = raw.map { it.copy(recordedAtMillis = started + 1_000 + active * it.sequence / raw.lastIndex) }
        return RunRecord(id, started, points.last().recordedAtMillis + 1_000, distance, active, active + 2_000, points)
    }

    private fun RunRecord.editPoints(edit: (Int, TrackPoint) -> TrackPoint) = copy(points = points.mapIndexed(edit))
}
