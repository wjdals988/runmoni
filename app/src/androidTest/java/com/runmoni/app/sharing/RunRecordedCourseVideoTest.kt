package com.runmoni.app.sharing

import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.core.content.FileProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.runmoni.app.domain.AvatarStyle
import com.runmoni.app.domain.RunEngine
import com.runmoni.app.domain.RunRecord
import com.runmoni.app.domain.RunShareRoute
import com.runmoni.app.domain.RunVideoMode
import com.runmoni.app.domain.TrackPoint
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class RunRecordedCourseVideoTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    // Public demonstration area around Bryant Park, not a user's activity.
    private fun demoRun(): RunRecord {
        val start = 1_770_000_000_000L
        val corners = listOf(40.75391 to -73.98429, 40.75517 to -73.98339, 40.75373 to -73.98007,
            40.75249 to -73.98098, 40.75391 to -73.98429)
        val vertices = corners.zipWithNext().flatMap { (first, next) ->
            (0 until 6).map { i -> val t = i / 6.0
                (first.first + (next.first - first.first) * t) to
                    (first.second + (next.second - first.second) * t) }
        } + corners.last()
        val points = vertices.mapIndexed { i, (lat, lon) -> TrackPoint(i, lat, lon, 5f, start + i * 14_000L) }
        val distance = points.zipWithNext().sumOf { (a, b) -> RunEngine.haversineMeters(a.latitude, a.longitude, b.latitude, b.longitude) }
        val end = points.last().recordedAtMillis
        return RunRecord("public-park-demo", start, end, distance, end - start, points = points)
    }

    @Test fun exportActualMap() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("onlineCourse") == "true")
        val record = demoRun()
        val segments = RunShareRoute.videoSegments(record.points)
        assertEquals(record.points, segments.single())
        val file = RunVideoFiles(context).render(record, AvatarStyle(), RunVideoMode.COURSE,
            segments, null, 0, 10_000, true) {}
        retain(file, "actual-course", 10_000)
    }

    @Test fun exportSelectedFootage() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("demoFootage") == "true")
        val source = File(context.cacheDir, "exports/filming-source.mp4")
        assertTrue(source.isFile)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", source)
        val length = minOf(videoDurationMs(context, uri), 3_000L)
        val file = RunVideoFiles(context).render(demoRun(), AvatarStyle(), RunVideoMode.FOOTAGE,
            null, uri, 0, length, true) {}
        retain(file, "filming-overlay", length)
    }

    private fun retain(file: File, name: String, duration: Long) {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.absolutePath)
            assertEquals(1, extractor.trackCount)
            val format = extractor.getTrackFormat(0)
            assertEquals("video/avc", format.getString(MediaFormat.KEY_MIME))
            assertEquals(duration.toDouble(), format.getLong(MediaFormat.KEY_DURATION) / 1000.0, 67.0)
            val output = File(context.cacheDir, "design-review/videos/$name.mp4")
            assertTrue(output.parentFile!!.isDirectory || output.parentFile!!.mkdirs())
            file.copyTo(output, overwrite = true)
        } finally { extractor.release(); file.delete() }
    }
}
