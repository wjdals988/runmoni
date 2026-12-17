package com.runmoni.app.domain

import com.runmoni.app.sharing.GpxCache
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class RoutePrivacyTest {
    private fun point(i: Int, x: Int = i) = TrackPoint(i,0.0,x*.001,5f,1000L+20000L*i)

    @Test fun hiddenShortCourseNeverFallsBackToTheOriginal() {
        val short = (0..3).map { point(it) }
        val safe = RoutePrivacy.protect(short,200,emptyList())
        assertNull(RunShareRoute.from(safe))
        assertTrue(RunShareRoute.videoSegments(safe).isEmpty())
        assertEquals(short,RoutePrivacy.protect(short,0,emptyList()))
    }

    @Test fun protectsRepeatedVisitsWithoutJoiningTheGap() {
        val points = (0..50).map { point(it) }
        val places = listOf("one" to point(25),"one" to point(25),"two" to point(25))
        assertTrue(RoutePrivacy.frequentPlaces(places).isEmpty())
        val frequent = RoutePrivacy.frequentPlaces(places + ("three" to point(25)))
        for (radius in listOf(200,500,1000)) {
            val safe = RoutePrivacy.protect(points,radius,frequent)
            val video = RunShareRoute.videoSegments(safe)
            assertEquals(2,video.size)
            assertEquals(2,requireNotNull(RunShareRoute.from(safe)).segments.size)
            assertTrue(video.flatten().all { p -> listOf(0,25,50).all { i ->
                RunEngine.haversineMeters(0.0,point(i).longitude,0.0,p.longitude) > radius
            } })
        }
        assertEquals(51,points.size)
    }

    @Test fun loopAndSparseCrossingsDoNotRevealTheStart() {
        val points = listOf(0,5,6,7,-7,-6,-5,0).mapIndexed { i,x -> point(i,x) }
        val safe = RoutePrivacy.protect(points,500,emptyList())
        assertEquals(2,safe.map { it.segment }.distinct().size)
        assertTrue(safe.none { it.longitude == 0.0 })
    }

    @Test fun gpxRejectsEmptyTracksAndCleansOnlyOwnedFiles() {
        val root = Files.createTempDirectory("gpx").toFile()
        try {
            val record = RunRecord("one",1234,points = listOf(point(0),point(1)))
            assertThrows(IllegalArgumentException::class.java) { GpxCache.create(root,record.copy(points = emptyList())) }
            val file = GpxCache.create(root,record)
            assertTrue(file.readText().contains("lon=\"0.001\""))
            val old = root.resolve("exports/run-99.gpx").apply { writeText("old"); setLastModified(1000) }
            val other = root.resolve("exports/other.gpx").apply { writeText("other"); setLastModified(1000) }
            GpxCache.prune(root)
            assertFalse(old.exists())
            assertTrue(file.exists())
            GpxCache.prune(root,record.startedAtMillis)
            assertFalse(file.exists())
            assertTrue(other.exists())
        } finally { root.deleteRecursively() }
    }
}
