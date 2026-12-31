package com.runmoni.app.domain

import com.runmoni.app.sharing.GpxCache
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class GhostReplayTest {
    private fun record(id: String, start: Long, duration: Long): RunRecord {
        val points = (0..100).map { i -> TrackPoint(i, 37.0, 127.0+i*.00012, 4f, start+i*duration/100) }
        val distance = points.zipWithNext().sumOf { (a,b) ->
            RunEngine.haversineMeters(a.latitude,a.longitude,b.latitude,b.longitude)
        }
        return RunRecord(id,start,start+duration,distance,duration,duration,points)
    }
    private val latest = record("today", 3_000_000, 300_000)
    private val older = record("prior", 1_000_000, 338_000)

    @Test fun interpolatesMeasuredGapsAndClipsBothRunnersToOneSafeWindow() = runBlocking {
        val replay = requireNotNull(GhostReplay.find(latest, listOf(latest,older)))
        assertEquals(0, replay.frame(0f).gapSeconds)
        assertEquals(19, replay.frame(.5f).gapSeconds)
        assertEquals(38, replay.frame(1f).gapSeconds)
        assertTrue(replay.frame(.5f).previousFraction < .5f)
        val segments = RoutePrivacy.checkedSegments(latest.points,200,emptyList())
        val window = requireNotNull(replay.window(segments))
        assertNull(window.visible(0f))
        assertNull(window.visible(1f))
        assertNull(window.previousPosition(replay.frame(0f)))
        assertNull(replay.window(segments + segments))
        assertNull(replay.window(emptyList()))
    }

    @Test fun reversedPausedAndMissingTracksAreNotGhosts() = runBlocking {
        val reversed = older.points.mapIndexed { i,p -> p.copy(longitude = older.points[100-i].longitude) }
        for (invalid in listOf(older.copy(points = reversed), older.copy(interrupted = true),
            older.copy(points = emptyList()), older.copy(finishedAtMillis = older.finishedAtMillis + 70_000),
            older.copy(points = older.points.map { it.copy(recordedAtMillis = older.startedAtMillis) }))) {
            assertNull(GhostReplay.find(latest,listOf(invalid)))
        }
    }

    @Test fun timeOnlyExportsDoNotImplyZeroDistanceAndDoNotCopyPrivateMetrics() {
        val content = requireNotNull(RunShareContent.from(latest.copy(points = emptyList(), distanceMeters = 0.0,
            indoor = IndoorMetrics(IndoorSource.TIMER, heartRate = 189))))
        assertTrue(content.timeOnly && content.indoor)
        assertEquals("05:00",content.duration)
        assertTrue(content.distance.isEmpty() && content.pace.isEmpty())
        assertFalse(content.toString().contains("189"))
        assertFalse(requireNotNull(RunShareContent.from(latest.copy(distanceMeters = 0.0))).timeOnly)
        val watch = requireNotNull(RunShareContent.from(latest.copy(distanceMeters = 0.0, watchSource = "tracker")))
        assertTrue(watch.timeOnly)
        assertFalse(watch.indoor)
    }

    @Test fun protectedGpxOmitsTimesAndKeepsBreaksAtFrequentPlaces() {
        val dir = Files.createTempDirectory("safe-gpx").toFile()
        try {
            val safe = GpxCache.createProtected(dir,latest,200,listOf(latest.points[50]))
            val xml = safe.readText()
            assertFalse(safe.name.contains(latest.startedAtMillis.toString()))
            assertFalse(xml.contains("<time>"))
            assertEquals(2, Regex("<trkseg>").findAll(xml).count())
            for (index in listOf(0,50,100)) assertFalse(xml.contains("lon=\"${latest.points[index].longitude}\""))
            assertTrue(GpxCache.create(dir,latest).readText().contains("<time>"))
            GpxCache.prune(dir,deletedId = "other")
            assertTrue(safe.exists())
            GpxCache.prune(dir,deletedId = latest.id)
            assertFalse(safe.exists())
            assertThrows(IllegalArgumentException::class.java) { GpxCache.createProtected(dir,latest,0,emptyList()) }
            assertThrows(IllegalArgumentException::class.java) { GpxCache.createProtected(dir,latest,1000,emptyList()) }
        } finally { dir.deleteRecursively() }
    }
}
