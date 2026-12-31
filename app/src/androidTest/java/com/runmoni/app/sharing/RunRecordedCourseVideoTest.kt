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
import com.runmoni.app.domain.RunVideoMonth
import java.time.ZoneId
import com.runmoni.app.domain.TrackPoint
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class RunRecordedCourseVideoTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    // Public Bryant Park footway from OpenFreeMap z14/4824/6157. Times are synthesized.
    private fun demoRun(): RunRecord {
        val start = 1_770_000_000_000L
        val loop = listOf(
            40.7538323 to -73.9841276, 40.7538404 to -73.9840043, 40.7538648 to -73.9839560,
            40.7538932 to -73.9839184, 40.7539745 to -73.9838916, 40.7540111 to -73.9838916,
            40.7540517 to -73.9839131, 40.7540924 to -73.9839506, 40.7541899 to -73.9838701,
            40.7537917 to -73.9829153, 40.7533365 to -73.9832479, 40.7537307 to -73.9841974,
            40.7538323 to -73.9841276,
        )
        val vertices = loop.zipWithNext().flatMap { (first, next) ->
            val meters = RunEngine.haversineMeters(first.first, first.second, next.first, next.second)
            val steps = kotlin.math.ceil(meters / 12.0).toInt().coerceAtLeast(1)
            (0 until steps).map { i -> val t = i.toDouble() / steps
                (first.first + (next.first - first.first) * t) to
                    (first.second + (next.second - first.second) * t) }
        } + loop.last()
        var distance = 0.0
        var elapsed = 0L
        val points = vertices.mapIndexed { i, (lat, lon) ->
            if (i > 0) {
                val previous = vertices[i - 1]
                val meters = RunEngine.haversineMeters(previous.first, previous.second, lat, lon)
                distance += meters
                elapsed += (meters * 400).toLong().coerceAtLeast(1L)
            }
            TrackPoint(i, lat, lon, 5f, start + elapsed)
        }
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

    @Test fun exportPrivateMonthlyRecap() = runBlocking {
        val record = demoRun()
        val month = requireNotNull(RunVideoMonth.from(record, listOf(record, record.copy(id = "another")), ZoneId.of("UTC")))
        assertNull(month.outline)
        val file = RunVideoFiles(context).render(record, AvatarStyle(), RunVideoMode.MONTH,
            null, null, 0, 10_000, true, month = month) {}
        retain(file, "monthly-recap", 10_000)
    }

    @Test fun rejectRawRouteForRecapEvenWithAnExistingMonth() = runBlocking {
        val record = demoRun()
        val month = requireNotNull(RunVideoMonth.from(record, listOf(record), ZoneId.of("UTC")))
        val invalid = runCatching {
            RunVideoFiles(context).render(record, AvatarStyle(), RunVideoMode.MONTH,
                listOf(record.points), null, 0, 10_000, true, month = month) {}
        }
        assertTrue(invalid.exceptionOrNull() is IllegalArgumentException)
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
