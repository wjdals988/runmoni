package com.runmoni.app.sharing

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageFormat
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.SystemClock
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
import kotlin.math.roundToInt
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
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
            assertEncodedClips(finish, course, footage)
        } finally {
            sourceFile.delete()
        }
    }

    @Test fun retainedMp4sStillContainTheExpectedRenderedPixels() {
        assumeTrue("Use -e verifyRetainedRunVideos true to validate the previously generated app-cache files",
            InstrumentationRegistry.getArguments().getString("verifyRetainedRunVideos") == "true")
        assertEncodedClips(File(directory, "finish.mp4"), File(directory, "course.mp4"), File(directory, "footage.mp4"))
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

    private fun assertEncodedClips(finish: File, course: File, footage: File) {
        assertVideo(finish, 5_000)
        assertVideo(course, 10_000)
        assertVideo(footage, 2_750)
        assertDifferentFrames(finish, 500_000, 4_000_000)
        assertDifferentFrames(course, 500_000, 8_000_000)
        val (early, late) = readFrames(footage, listOf(200_000, 1_700_000))
        val green = early.pixel(24, 90)
        val blue = early.pixel(24, 220)
        val letterbox = early.pixel(140, 15)
        val yellow = late.pixel(24, 90)
        assertTrue("Green trimmed image must appear above blue after rotating the source: ${describe(green)}",
            Color.green(green) > Color.red(green) + 35 && Color.green(green) > Color.blue(green) + 35)
        assertTrue("Lower half must remain blue: ${describe(blue)}", Color.blue(blue) > 135)
        assertTrue("Aspect-fit leaves a dark top band: ${describe(letterbox)}", Color.red(letterbox) < 70 && Color.green(letterbox) < 85)
        assertTrue("Source frames must cross from green to yellow during the cut: ${describe(yellow)}",
            Color.red(yellow) > 145 && Color.green(yellow) > 145 && Color.blue(yellow) < 90)
    }

    private fun assertVideo(file: File, durationMs: Long) {
        assertTrue("Missing retained MP4 ${file.name}", file.isFile && file.length() > 0)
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

    // The API 29 FrameDecoder used by MediaMetadataRetriever can give up on
    // the first WOULD_BLOCK. Poll an AVC decoder and inspect real output images.
    private fun readFrames(file: File, timesUs: List<Long>): List<DecodedFrame> = withTracks(file) { extractor ->
        extractor.selectTrack(0)
        extractor.seekTo(timesUs.first(), MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        val format = extractor.getTrackFormat(0)
        val mime = requireNotNull(format.getString(MediaFormat.KEY_MIME))
        val flexible = MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
        format.setInteger(MediaFormat.KEY_COLOR_FORMAT, flexible)
        val software = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.firstOrNull { info ->
            !info.isEncoder && info.isSoftwareOnly && mime in info.supportedTypes &&
                flexible in info.getCapabilitiesForType(mime).colorFormats
        }
        val codec = if (software == null) MediaCodec.createDecoderByType(mime) else MediaCodec.createByCodecName(software.name)
        var started = false
        try {
            codec.configure(format, null, null, 0)
            codec.start()
            started = true
            val targetFrames = mutableListOf<DecodedFrame>()
            val info = MediaCodec.BufferInfo()
            val deadline = SystemClock.elapsedRealtime() + 120_000
            var sentEnd = false
            var receivedEnd = false
            while (targetFrames.size < timesUs.size && !receivedEnd && SystemClock.elapsedRealtime() < deadline) {
                if (!sentEnd) {
                    val inputIndex = codec.dequeueInputBuffer(0)
                    if (inputIndex >= 0) {
                        val input = requireNotNull(codec.getInputBuffer(inputIndex))
                        input.clear()
                        val size = extractor.readSampleData(input, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(inputIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            sentEnd = true
                        } else {
                            codec.queueInputBuffer(inputIndex, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val outputIndex = codec.dequeueOutputBuffer(info, 10_000)
                if (outputIndex >= 0) {
                    try {
                        val wanted = timesUs[targetFrames.size]
                        if (info.size > 0 && info.presentationTimeUs >= wanted) {
                            assertTrue("${file.name}: sample at ${info.presentationTimeUs}us for $wanted us",
                                info.presentationTimeUs - wanted <= 85_000)
                            val image = requireNotNull(codec.getOutputImage(outputIndex)) {
                                "${codec.name} did not expose decoded planes for ${file.name}"
                            }
                            image.use { targetFrames += normalize(it, codec.getOutputFormat(outputIndex)) }
                        }
                        receivedEnd = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    } finally {
                        codec.releaseOutputBuffer(outputIndex, false)
                    }
                }
            }
            assertEquals("Decoded requested frames from ${file.name} with ${codec.name}", timesUs.size, targetFrames.size)
            targetFrames
        } finally {
            if (started) runCatching { codec.stop() }
            codec.release()
        }
    }

    private fun normalize(image: Image, format: MediaFormat): DecodedFrame {
        assertEquals(ImageFormat.YUV_420_888, image.format)
        val crop = image.cropRect
        val planes = image.planes
        val buffers = planes.map { it.buffer }
        val offsets = buffers.map { it.position() }
        fun sample(plane: Int, x: Int, y: Int) = buffers[plane].get(offsets[plane] + y * planes[plane].rowStride +
            x * planes[plane].pixelStride).toInt() and 0xff
        val fullRange = format.getInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED) == MediaFormat.COLOR_RANGE_FULL
        val bt709 = format.getInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT601_NTSC) == MediaFormat.COLOR_STANDARD_BT709
        val red = if (bt709) 1.5748 else 1.402
        val blue = if (bt709) 1.8556 else 1.772
        val greenFromBlue = if (bt709) .1873 else .3441
        val greenFromRed = if (bt709) .4681 else .7141
        val pixels = IntArray(FrameWidth * FrameHeight)
        for (y in 0 until FrameHeight) for (x in 0 until FrameWidth) {
            val sourceX = crop.left + (x * crop.width() + crop.width() / 2) / FrameWidth
            val sourceY = crop.top + (y * crop.height() + crop.height() / 2) / FrameHeight
            val luma = sample(0, sourceX, sourceY)
            val l = if (fullRange) luma.toDouble() else (luma - 16) * 255.0 / 219
            val chroma = if (fullRange) 1.0 else 255.0 / 224
            val u = (sample(1, sourceX / 2, sourceY / 2) - 128) * chroma
            val v = (sample(2, sourceX / 2, sourceY / 2) - 128) * chroma
            pixels[y * FrameWidth + x] = Color.rgb(channel(l + red * v), channel(l - greenFromBlue * u - greenFromRed * v), channel(l + blue * u))
        }
        return DecodedFrame(pixels)
    }

    private fun channel(value: Double): Int = value.roundToInt().coerceIn(0, 255)

    private fun assertDifferentFrames(file: File, start: Long, end: Long) {
        val (first, last) = readFrames(file, listOf(start, end))
        var changed = 0
        for (y in 8 until FrameHeight step 8) for (x in 8 until FrameWidth step 8) {
            val a = first.pixel(x, y)
            val b = last.pixel(x, y)
            if (abs(Color.red(a) - Color.red(b)) + abs(Color.green(a) - Color.green(b)) + abs(Color.blue(a) - Color.blue(b)) > 70) changed++
        }
        assertTrue("${file.name} must contain visually different frames", changed >= 8)
    }

    private class DecodedFrame(private val pixels: IntArray) {
        fun pixel(x: Int, y: Int) = pixels[y * FrameWidth + x]
    }

    private companion object {
        const val FrameWidth = 180
        const val FrameHeight = 320
    }

    private fun describe(color: Int) = "${Color.red(color)},${Color.green(color)},${Color.blue(color)}"
}
