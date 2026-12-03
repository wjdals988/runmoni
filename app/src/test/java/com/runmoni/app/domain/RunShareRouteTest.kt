package com.runmoni.app.domain

import org.junit.Assert.*
import org.junit.Test

class RunShareRouteTest {
    private val start = 1_790_000_000_000L

    private fun point(index: Int, latitude: Double, longitude: Double, seconds: Long = index * 20L, segment: Int = 0) =
        TrackPoint(index, latitude, longitude, 4f, start + seconds * 1_000L, segment)

    @Test fun normalizedOutlinePreservesAspectAndDoesNotExposeAnAbsoluteOrigin() {
        fun outline(origin: Double) = requireNotNull(RunShareRoute.from(listOf(
            point(0, 0.0, origin), point(1, 0.0, origin + .002, seconds = 40),
            point(2, .001, origin + .002, seconds = 60),
        ))).segments.single()

        val near = outline(20.0)
        val far = outline(50.0)
        assertEquals(0f, near.minOf { it.x }, .0001f)
        assertEquals(1f, near.maxOf { it.x }, .0001f)
        assertEquals(.5f, near.maxOf { it.y } - near.minOf { it.y }, .0001f)
        near.zip(far).forEach { (a, b) ->
            assertEquals(a.x, b.x, .0001f)
            assertEquals(a.y, b.y, .0001f)
        }
    }

    @Test fun mapVideoKeepsRecordedCoordinatesOnBothSidesOfAPauseAndTheDateline() {
        val startLeg = listOf(point(0, 38.0, 179.9997), point(1, 38.0, -179.9998))
        val nextLeg = listOf(point(2, 38.001, -179.9998, segment = 1), point(3, 38.001, -179.9991, segment = 1))
        val segments = RunShareRoute.videoSegments(startLeg + nextLeg)
        assertEquals(listOf(startLeg, nextLeg), segments)
        assertTrue(RunShareRoute.videoSegments(listOf(startLeg.first())).isEmpty())
    }

    @Test fun unreliableFixesGapsAndOutOfOrderTimeAreNeverJoined() {
        val outline = requireNotNull(RunShareRoute.from(listOf(
            point(0, 0.0, .0), point(1, 0.0, .001),
            point(2, 0.0, .002).copy(accuracyMeters = 70f),
            point(3, 0.0, .003), point(4, 0.0, .004),
            point(5, 0.0, .005, seconds = 170), point(6, 0.0, .006, seconds = 190),
            point(7, 0.0, .007, seconds = 180), point(8, 0.0, .008, seconds = 200),
            point(9, 0.0, .009, seconds = 220, segment = 1),
        )))
        assertEquals(listOf(2, 2, 2, 2), outline.segments.map { it.size })
        assertTrue(outline.segments.flatten().all { it.x in 0f..1f && it.y in 0f..1f })
        assertNull(RunShareRoute.from(listOf(point(0, 0.0, 0.0), point(1, 40.0, 40.0))))
        assertNull(RunShareRoute.from(listOf(point(0, 0.0, 0.0), point(1, 0.0, 0.0))))
    }

    @Test fun boundedSamplesPreserveVisibleInteriorsOfClosedSegments() {
        val segments = List(340) { segment ->
            List(5) { index ->
                point(segment * 5 + index, 0.0, if (index % 2 == 0) 0.0 else .0002, segment = segment)
            }
        }
        val outline = requireNotNull(RunShareRoute.from(segments.flatten()))
        assertEquals(340, outline.segments.size)
        assertTrue(outline.segments.sumOf { it.size } <= 1_024)
        assertTrue(outline.segments.all { it.first() == it.last() && it.distinct().size >= 2 })
    }
}
