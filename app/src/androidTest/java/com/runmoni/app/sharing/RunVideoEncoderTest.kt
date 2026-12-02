package com.runmoni.app.sharing

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.runmoni.app.domain.AvatarStyle
import com.runmoni.app.domain.RunRecord
import com.runmoni.app.domain.RunShareContent
import com.runmoni.app.domain.RunShareRoute
import com.runmoni.app.domain.RunVideoMode
import com.runmoni.app.domain.TrackPoint
import com.runmoni.app.ui.avatarBitmap
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Real video export using a synthetic, rotated colored source with audio. */
@RunWith(AndroidJUnit4::class)
class RunVideoEncoderTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val directory get() = File(context.cacheDir, "design-review/videos").apply { mkdirs() }

    @Test fun finishCourseAndTrimmedRotatedFootageProduceActualSilentMp4s() = runBlocking {
        val sourceFile = source()
        try {
            val source = Uri.fromFile(sourceFile)
            val videoTrackDurationMs = withTracks(sourceFile) { extractor ->
                val formats = (0 until extractor.trackCount).map(extractor::getTrackFormat)
                assertTrue(formats.any { it.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true })
                formats.first { it.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }.getLong(MediaFormat.KEY_DURATION) / 1_000
            }
            assertEquals(4_000L, videoTrackDurationMs)
            assertEquals(videoTrackDurationMs, videoDurationMs(context, source))
            val frames = (0..7).mapNotNull { frame -> avatarBitmap(context, AvatarStyle(), frame, running = true) }
            assertTrue("Approved animation should be drawable in the retained review clips", frames.size == 8)
            val painter = painter(frames)
            val encoder = RunVideoEncoder(context)
            val finish = File(directory, "finish.mp4")
            val course = File(directory, "course.mp4")
            val footage = File(directory, "footage.mp4")
            val progress = mutableListOf<Float>()
            encoder.encode(finish, RunVideoMode.CARD, painter, null, 0, 5_000, true) { progress += it }
            assertEquals(0f, progress.first(), 0f)
            assertEquals(1f, progress.last(), 0f)
            assertTrue(progress.zipWithNext().all { (before, after) -> before <= after })
            encoder.encode(course, RunVideoMode.COURSE, painter, null, 0, 10_000, true) {}
            encoder.encode(footage, RunVideoMode.FOOTAGE, painter, source, 1_250, 2_750, true) {}
            assertVideo(finish, 5_000)
            assertVideo(course, 10_000)
            assertVideo(footage, 2_750)
            assertDifferentFrames(finish, 500_000, 4_000_000)
            assertDifferentFrames(course, 500_000, 8_000_000)
            frame(footage, 200_000) { early ->
                val top = early.getPixel(24, 90)
                val bottom = early.getPixel(24, 220)
                val letterbox = early.getPixel(140, 15)
                assertTrue("Green trimmed image must appear above blue after rotating the source: ${describe(top)}",
                    Color.green(top) > Color.red(top) + 35 && Color.green(top) > Color.blue(top) + 35)
                assertTrue("Lower half must remain blue: ${describe(bottom)}", Color.blue(bottom) > 135)
                assertTrue("Aspect-fit leaves a dark top band: ${describe(letterbox)}", Color.red(letterbox) < 70 && Color.green(letterbox) < 85)
            }
            frame(footage, 1_700_000) { late ->
                val top = late.getPixel(24, 90)
                assertTrue("Source frames must cross from green to yellow during the cut: ${describe(top)}",
                    Color.red(top) > 145 && Color.green(top) > 145 && Color.blue(top) < 90)
            }
        } finally {
            sourceFile.delete()
        }
    }

    @Test fun invalidTrimOrCancellationDoesNotPublishPartialVideo() = runBlocking {
        val sourceFile = source()
        val output = File(directory, "cancelled.mp4").apply { delete() }
        try {
            val painter = painter(emptyList())
            val encoder = RunVideoEncoder(context)
            val invalid = runCatching {
                // The test source's AAC makes the container last 4023ms on API 29.
                // A cut ending at 4015ms must still stop at the 4000ms video track.
                encoder.encode(output, RunVideoMode.FOOTAGE, painter, Uri.fromFile(sourceFile), 3_900, 115, false) {}
            }.exceptionOrNull()
            assertTrue(invalid is IllegalArgumentException)
            assertFalse(output.exists())
            val export = launch {
                val exportScope = this
                encoder.encode(output, RunVideoMode.CARD, painter, null, 0, 5_000, true) { progress ->
                    if (progress > 0f) exportScope.cancel()
                }
            }
            export.join()
            assertTrue(export.isCancelled)
            assertFalse(output.exists())
            assertFalse(directory.listFiles().orEmpty().any { it.name.startsWith(".run-video-") })
        } finally {
            sourceFile.delete()
            output.delete()
        }
    }

    private fun source(): File = File.createTempFile("video-instrumented-source-", ".mp4", directory).apply {
        InstrumentationRegistry.getInstrumentation().context.assets.open("run-video-source.mp4").use { input ->
            outputStream().use { input.copyTo(it) }
        }
    }

    private fun painter(frames: List<Bitmap>): RunVideoPainter {
        val start = 1_770_000_000_000L
        val corners = listOf(37.01 to 127.01, 37.0106 to 127.0102, 37.0106 to 127.0109,
            37.0099 to 127.011, 37.0096 to 127.01, 37.0101 to 127.0097)
        val track = corners.mapIndexed { index, coordinate -> TrackPoint(index, coordinate.first, coordinate.second,
            5f, start + index * 20_000L) }
        val record = RunRecord("video-fixture", start, start + 2_000_000, 5_240.0, 1_880_000, points = track)
        return RunVideoPainter(requireNotNull(RunShareContent.from(record)), requireNotNull(RunShareRoute.from(track)), frames)
    }

    private fun assertVideo(file: File, durationMs: Long) {
        assertTrue(file.isFile && file.length() > 0)
        withTracks(file) { extractor ->
            assertEquals("No source audio or other tracks may be copied", 1, extractor.trackCount)
            val format = extractor.getTrackFormat(0)
            assertEquals("video/avc", format.getString(MediaFormat.KEY_MIME))
            assertEquals(720, format.getInteger(MediaFormat.KEY_WIDTH))
            assertEquals(1280, format.getInteger(MediaFormat.KEY_HEIGHT))
            val durationUs = format.getLong(MediaFormat.KEY_DURATION)
            assertTrue("Duration of ${file.name} is ${durationUs / 1_000}ms", abs(durationUs - durationMs * 1_000) <= 42_000)
        }
    }

    private fun <T> withTracks(file: File, block: (MediaExtractor) -> T): T {
        val extractor = MediaExtractor()
        try { extractor.setDataSource(file.absolutePath); return block(extractor) } finally { extractor.release() }
    }

    private fun frame(file: File, timeUs: Long, inspect: (Bitmap) -> Unit) {
        val reader = MediaMetadataRetriever()
        try {
            reader.setDataSource(file.absolutePath)
            val bitmap = requireNotNull(reader.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST, 180, 320))
            try { inspect(bitmap) } finally { bitmap.recycle() }
        } finally { reader.release() }
    }

    private fun assertDifferentFrames(file: File, start: Long, end: Long) {
        var first = IntArray(0)
        frame(file, start) { first = frameSamples(it) }
        frame(file, end) { later ->
            val last = frameSamples(later)
            assertTrue("${file.name} must contain visually different frames", first.indices.count { index ->
                val a = first[index]; val b = last[index]
                abs(Color.red(a) - Color.red(b)) + abs(Color.green(a) - Color.green(b)) + abs(Color.blue(a) - Color.blue(b)) > 70
            } >= 8)
        }
    }

    private fun frameSamples(bitmap: Bitmap): IntArray = (8 until bitmap.height step 8).flatMap { y ->
        (8 until bitmap.width step 8).map { x -> bitmap.getPixel(x, y) }
    }.toIntArray()

    private fun describe(color: Int) = "${Color.red(color)},${Color.green(color)},${Color.blue(color)}"
}
