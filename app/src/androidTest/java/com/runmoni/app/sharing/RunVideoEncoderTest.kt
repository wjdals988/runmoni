package com.runmoni.app.sharing

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageFormat
import android.graphics.PixelFormat
import android.media.Image
import android.media.ImageReader
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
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
import java.nio.ByteBuffer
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

    @Test fun courseProducesSixHundredEvenlyTimedFrames() = runBlocking {
        val output = File(directory,"course60.mp4")
        val frames = List(com.runmoni.app.avatar.Stride.COUNT) {
            com.runmoni.app.ui.strideBitmap(context,AvatarStyle(),it)
        }
        RunVideoEncoder(context).encode(output,RunVideoMode.COURSE,painter(frames),null,0,10_000,true) {}
        assertVideo(output,10_000)
        withTracks(output) { extractor ->
            extractor.selectTrack(0)
            repeat(600) { frame ->
                assertTrue("Timestamp at $frame", abs(extractor.sampleTime - frame*1_000_000L/60) < 100)
                extractor.advance()
            }
            assertEquals(-1L,extractor.sampleTime)
        }
    }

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

    @Test fun consentedAacUsesOnlyTheTrimmedWindowAtTheOriginalRate() = runBlocking {
        val input = source()
        val output = File(directory,"with-audio.mp4")
        try {
            val uri = Uri.fromFile(input)
            val clip = inspectRunVideoInput(context,uri)
            assertTrue(clip.hasAudio)
            assertTrue(!clip.supports30)
            RunVideoEncoder(context).encode(output, RunVideoMode.FOOTAGE, painter(emptyList()), uri,
                1_250L, 1_000L, true, audio = true) {}
            withTracks(output) { extractor ->
                assertEquals(2, extractor.trackCount)
                val audio = (0 until extractor.trackCount).single {
                    extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_AUDIO_AAC
                }
                extractor.selectTrack(audio)
                assertTrue(extractor.sampleTime in 0L..50_000L)
                var last = -1L
                while (extractor.sampleTime >= 0L) {
                    assertTrue(extractor.sampleTime in (last+1)..999_999L)
                    last = extractor.sampleTime
                    if (!extractor.advance()) break
                }
                assertTrue(last > 900_000L)
            }
        } finally { input.delete(); output.delete() }
    }

    @Test fun retainedMp4sStillContainTheExpectedRenderedPixels() {
        assumeTrue("Use -e verifyRetainedRunVideos true to validate the previously generated app-cache files",
            InstrumentationRegistry.getArguments().getString("verifyRetainedRunVideos") == "true")
        assertEncodedClips(File(directory, "finish.mp4"), File(directory, "course.mp4"), File(directory, "footage.mp4"))
    }

    @Test fun unrotatedFourByThreeKeepsBothSourceEdgesAndCompositesInsideTheFrame() = runBlocking {
        val rotated = source()
        val landscape = File.createTempFile("video-source-landscape-", ".mp4", directory)
        val output = File(directory, "footage-landscape.mp4")
        try {
            copyVideoWithoutRotation(rotated, landscape)
            val source = Uri.fromFile(landscape)
            assertEquals(4f / 3, inspectRunVideoInput(context, source).outputAspect, .001f)
            val frames = (0..7).map { avatarBitmap(context, AvatarStyle(), it, running = true) }
            RunVideoEncoder(context).encode(output, RunVideoMode.FOOTAGE, painter(frames), source,
                1_250, 750, overlayRight = false) { }
            assertVideo(output, 750, width = 960, height = 720)
            val frame = readLandscapeSurfaceFrame(output, 200_000)
            val leftEdge = frame.pixel(2, 300)
            val rightEdge = frame.pixel(177, 310)
            assertTrue("Left edge ${describe(leftEdge)}, right edge ${describe(rightEdge)}, " +
                "upper corners ${describe(frame.pixel(2, 15))} / ${describe(frame.pixel(177, 15))}, ${frame.layout}", isGreen(leftEdge))
            assertTrue("Right edge ${describe(rightEdge)}, ${frame.layout}", isBlue(rightEdge))
            assertPixels(frame, 118..172, 32..67, "Metrics over the recorded right side", ::isLime)
            assertPixels(frame, 8..45, 184..302, "Minimi over the recorded left side", ::isSpriteWarmPixel)
            assertPixels(frame, 8..45, 184..302, "Left-side footage is visible around Minimi", ::isGreen)
        } finally {
            rotated.delete()
            landscape.delete()
        }
    }

    @Test fun alignedFootageSizesKeepPortraitLandscapeAndSquareWithinTheExportBudget() {
        fun assertSize(aspect: Float, width: Int, height: Int) {
            val size = footageOutputSize(aspect, 2, 2)
            assertEquals(width, size.width)
            assertEquals(height, size.height)
            assertTrue(size.width * size.height <= 720 * 1280)
        }
        assertSize(16f / 9, 1280, 720)
        assertSize(4f / 3, 960, 720)
        assertSize(1f, 720, 720)
        assertSize(3f / 4, 720, 960)
        assertSize(9f / 16, 720, 1280)
        assertSize(12f, 1280, 320)
        assertSize(1f / 12, 320, 1280)
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, 640, 480).apply {
            setInteger("crop-right", 599)
            setInteger("sar-width", 6)
            setInteger("sar-height", 5)
        }
        assertEquals(1.5f, videoDisplayAspect(format, 0), .001f)
        assertEquals(2f / 3, videoDisplayAspect(format, 90), .001f)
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
        return RunVideoPainter(requireNotNull(RunShareContent.from(record)), videoTestMap(requireNotNull(RunShareRoute.from(track))), frames)
    }

    private fun assertEncodedClips(finish: File, course: File, footage: File) {
        assertVideo(finish, 5_000)
        assertVideo(course, 10_000)
        assertVideo(footage, 2_750, width = 720, height = 960)
        assertDifferentFrames(finish, 500_000, 4_000_000)
        assertDifferentFrames(course, 500_000, 8_000_000)
        val (early, late) = readFrames(footage, listOf(200_000, 1_700_000))
        val green = early.pixel(140, 12)
        val blue = early.pixel(10, 310)
        val yellow = late.pixel(140, 12)
        assertTrue("Green trimmed image must appear above blue after rotating the source: ${describe(green)}",
            isGreen(green))
        assertTrue("The lower edge must be blue source video: ${describe(blue)}", isBlue(blue))
        assertPixels(early, 14..84, 25..48, "Metrics over the rotated upper source", ::isLime)
        assertPixels(early, 126..170, 220..307, "Minimi over the rotated lower source", ::isSpriteWarmPixel)
        assertPixels(early, 126..170, 220..307, "Rotated footage is visible around Minimi", ::isBlue)
        assertTrue("Source frames must cross from green to yellow during the cut: ${describe(yellow)}",
            Color.red(yellow) > 145 && Color.green(yellow) > 145 && Color.blue(yellow) < 90)
    }

    private fun assertVideo(file: File, durationMs: Long, width: Int = 720, height: Int = 1280) {
        assertTrue("Missing retained MP4 ${file.name}", file.isFile && file.length() > 0)
        withTracks(file) { extractor ->
            assertEquals("No source audio or other tracks may be copied", 1, extractor.trackCount)
            val format = extractor.getTrackFormat(0)
            assertEquals("video/avc", format.getString(MediaFormat.KEY_MIME))
            assertEquals(width, format.getInteger(MediaFormat.KEY_WIDTH))
            assertEquals(height, format.getInteger(MediaFormat.KEY_HEIGHT))
            val durationUs = format.getLong(MediaFormat.KEY_DURATION)
            assertTrue("Duration of ${file.name} is ${durationUs / 1_000}ms", abs(durationUs - durationMs * 1_000) <= 42_000)
        }
    }

    private fun <T> withTracks(file: File, block: (MediaExtractor) -> T): T {
        val extractor = MediaExtractor()
        try { extractor.setDataSource(file.absolutePath); return block(extractor) } finally { extractor.release() }
    }

    private fun copyVideoWithoutRotation(source: File, output: File) = withTracks(source) { extractor ->
        val index = (0 until extractor.trackCount).first { extractor.getTrackFormat(it)
            .getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
        val format = extractor.getTrackFormat(index).apply { setInteger(MediaFormat.KEY_ROTATION, 0) }
        extractor.selectTrack(index)
        val muxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            muxer.setOrientationHint(0)
            val track = muxer.addTrack(format)
            muxer.start()
            val buffer = ByteBuffer.allocateDirect(256 * 1024)
            val info = MediaCodec.BufferInfo()
            while (true) {
                buffer.clear()
                val count = extractor.readSampleData(buffer, 0)
                if (count < 0) break
                info.set(0, count, extractor.sampleTime, extractor.sampleFlags)
                muxer.writeSampleData(track, buffer, info)
                extractor.advance()
            }
            muxer.stop()
        } finally { muxer.release() }
    }

    private fun assertPixels(frame: DecodedFrame, xs: IntRange, ys: IntRange, label: String, matches: (Int) -> Boolean) {
        val count = ys.sumOf { y -> xs.count { x -> matches(frame.pixel(x, y)) } }
        assertTrue("$label contains $count matching pixels", count >= 12)
    }

    private fun isGreen(color: Int): Boolean = Color.green(color) > 125 &&
        Color.green(color) > Color.red(color) + 35 && Color.green(color) > Color.blue(color) + 35

    private fun isBlue(color: Int): Boolean = Color.blue(color) > 135 && Color.blue(color) > Color.red(color) + 50

    private fun isLime(color: Int): Boolean = Color.red(color) > 145 && Color.green(color) > 160 &&
        Color.blue(color) in 90..188 && Color.green(color) > Color.blue(color) + 30

    private fun isSpriteWarmPixel(color: Int): Boolean = Color.red(color) > 140 &&
        Color.red(color) > Color.green(color) + 14 && Color.green(color) > Color.blue(color) + 15

    private data class SurfaceFrameReader(val clip: ClipSurface, val capture: (Long) -> DecodedFrame)

    private fun readLandscapeSurfaceFrame(file: File, timeUs: Long): DecodedFrame {
        // This AOSP 29 CPU Image decoder supplied neutral lower chroma for 960×720.
        // Use a playback Surface and sample its RGB without changing the probes.
        ImageReader.newInstance(960, 720, PixelFormat.RGBA_8888, 2).use { reader ->
            VideoRenderSurface(reader.surface, reader.width, reader.height).use { renderer ->
                renderer.openClip(0).use { clip ->
                    val readback = SurfaceFrameReader(clip) { presentationUs ->
                        renderer.frame(presentationUs, clip) { }
                        val deadline = SystemClock.elapsedRealtime() + 5_000
                        var pending = reader.acquireNextImage()
                        while (pending == null && SystemClock.elapsedRealtime() < deadline) {
                            SystemClock.sleep(10)
                            pending = reader.acquireNextImage()
                        }
                        requireNotNull(pending) { "Decoded landscape surface did not yield an RGBA frame" }.use(::normalizeRgba)
                    }
                    return readFrames(file, listOf(timeUs), readback).single()
                }
            }
        }
    }

    // The API 29 FrameDecoder used by MediaMetadataRetriever can give up on
    // the first WOULD_BLOCK. Poll an AVC decoder and inspect real output images.
    private fun readFrames(file: File, timesUs: List<Long>, surfaceReader: SurfaceFrameReader? = null): List<DecodedFrame> = withTracks(file) { extractor ->
        extractor.selectTrack(0)
        extractor.seekTo(timesUs.first(), MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        val format = extractor.getTrackFormat(0)
        val mime = requireNotNull(format.getString(MediaFormat.KEY_MIME))
        val flexible = MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
        val software = if (surfaceReader == null) {
            format.setInteger(MediaFormat.KEY_COLOR_FORMAT, flexible)
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.firstOrNull { info ->
                !info.isEncoder && info.isSoftwareOnly && mime in info.supportedTypes &&
                    flexible in info.getCapabilitiesForType(mime).colorFormats
            }
        } else {
            surfaceReader.clip.configure(format)
            null
        }
        val codec = if (software == null) MediaCodec.createDecoderByType(mime) else MediaCodec.createByCodecName(software.name)
        var started = false
        try {
            codec.configure(format, surfaceReader?.clip?.surface, null, 0)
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
                if (outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED)
                    surfaceReader?.clip?.configure(codec.outputFormat)
                if (outputIndex >= 0) {
                    var released = false
                    try {
                        val wanted = timesUs[targetFrames.size]
                        if (info.size > 0 && info.presentationTimeUs >= wanted) {
                            assertTrue("${file.name}: sample at ${info.presentationTimeUs}us for $wanted us",
                                info.presentationTimeUs - wanted <= 85_000)
                            if (surfaceReader == null) {
                                val image = requireNotNull(codec.getOutputImage(outputIndex)) {
                                    "${codec.name} did not expose decoded planes for ${file.name}"
                                }
                                image.use { targetFrames += normalize(it, codec.getOutputFormat(outputIndex)) }
                            } else {
                                codec.releaseOutputBuffer(outputIndex, true)
                                released = true
                                surfaceReader.clip.acquire { check(SystemClock.elapsedRealtime() < deadline) }
                                targetFrames += surfaceReader.capture(info.presentationTimeUs)
                            }
                        }
                        receivedEnd = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    } finally {
                        if (!released) codec.releaseOutputBuffer(outputIndex, false)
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

    private fun normalizeRgba(image: Image): DecodedFrame {
        assertEquals(PixelFormat.RGBA_8888, image.format)
        val crop = image.cropRect
        val plane = image.planes.single()
        val bytes = plane.buffer
        val offset = bytes.position()
        val pixels = IntArray(FrameWidth * FrameHeight)
        for (y in 0 until FrameHeight) for (x in 0 until FrameWidth) {
            val sourceX = crop.left + (x * crop.width() + crop.width() / 2) / FrameWidth
            val sourceY = crop.top + (y * crop.height() + crop.height() / 2) / FrameHeight
            val pos = offset + sourceY * plane.rowStride + sourceX * plane.pixelStride
            pixels[y * FrameWidth + x] = Color.rgb(bytes.get(pos).toInt() and 0xff,
                bytes.get(pos + 1).toInt() and 0xff, bytes.get(pos + 2).toInt() and 0xff)
        }
        return DecodedFrame(pixels, "RGBA surface, crop=$crop, stride=${plane.rowStride}/${plane.pixelStride}@$offset")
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
        val matrix = if (bt709) "BT.709" else "BT.601"
        val strides = planes.mapIndexed { index, plane -> "${plane.rowStride}/${plane.pixelStride}@${offsets[index]}" }
        val layout = "crop=$crop ${image.width}×${image.height}, planes=$strides, $matrix, fullRange=$fullRange"
        return DecodedFrame(pixels, layout)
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

    private class DecodedFrame(private val pixels: IntArray, val layout: String) {
        fun pixel(x: Int, y: Int) = pixels[y * FrameWidth + x]
    }

    private companion object {
        const val FrameWidth = 180
        const val FrameHeight = 320
    }

    private fun describe(color: Int) = "${Color.red(color)},${Color.green(color)},${Color.blue(color)}"
}
