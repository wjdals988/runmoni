package com.runmoni.app.sharing

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.media.ImageReader
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.SystemClock
import android.util.Size
import android.view.Surface
import com.runmoni.app.domain.RunVideoMode
import java.io.Closeable
import java.io.File
import java.nio.ByteBuffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Call on an IO worker. Only inputs with a readable video track and duration are offered for editing. */
fun videoDurationMs(context: Context, uri: Uri): Long = readVideoMetadata(context, uri).durationMs

internal data class RunVideoInput(val durationMs: Long, val outputAspect: Float, val hasAudio: Boolean, val supports30: Boolean)

internal fun inspectRunVideoInput(context: Context, uri: Uri): RunVideoInput {
    val metadata = readVideoMetadata(context, uri)
    val source = MediaExtractor()
    return try {
        source.setDataSource(context, uri, null)
        val video = source.getTrackFormat(source.videoTrack())
        val sourceRate = runCatching { video.getInteger(MediaFormat.KEY_FRAME_RATE).toFloat() }
            .getOrElse { runCatching { video.getFloat(MediaFormat.KEY_FRAME_RATE) }.getOrDefault(0f) }
        val supports30 = sourceRate >= 29.5f && runCatching {
            val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            try {
                val caps = requireNotNull(codec.codecInfo.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC).videoCapabilities)
                val size = footageOutputSize(metadata.displayAspect, caps.widthAlignment, caps.heightAlignment)
                caps.areSizeAndRateSupported(size.width, size.height, 30.0)
            } finally { codec.release() }
        }.getOrDefault(false)
        RunVideoInput(metadata.durationMs, boundedFootageAspect(metadata.displayAspect), source.aacTrack() != null, supports30)
    } finally { source.release() }
}

private data class VideoMetadata(val durationMs: Long, val rotation: Int, val displayAspect: Float)

private fun readVideoMetadata(context: Context, uri: Uri): VideoMetadata {
    val extractor = MediaExtractor()
    val format = try {
        extractor.setDataSource(context, uri, null)
        extractor.getTrackFormat(extractor.videoTrack())
    } finally {
        extractor.release()
    }
    // Container duration can include a longer audio track or AAC priming.
    // Floor the video track's microseconds to a wholly available millisecond.
    val trackDurationUs = format.getLong(MediaFormat.KEY_DURATION, 0L)
    val trackDurationMs = trackDurationUs.takeIf { it > 0 }?.div(1_000)
    val trackRotation = if (format.containsKey(MediaFormat.KEY_ROTATION)) format.getInteger(MediaFormat.KEY_ROTATION) else null
    if (trackDurationMs != null && trackRotation != null) return videoMetadata(format, trackDurationMs, trackRotation)

    val reader = MediaMetadataRetriever()
    try {
        reader.setDataSource(context, uri)
        val durationMs = trackDurationMs ?: reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
        val rotation = trackRotation ?: reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
        return videoMetadata(format, durationMs, rotation)
    } finally {
        runCatching { reader.release() }
    }
}

private fun videoMetadata(format: MediaFormat, durationMs: Long?, rotation: Int): VideoMetadata {
    require(durationMs != null && durationMs > 0) { "영상의 길이를 확인할 수 없어요." }
    val rightAngle = Math.floorMod(rotation, 360)
    require(rightAngle in listOf(0, 90, 180, 270)) { "영상의 방향을 지원하지 않아요." }
    return VideoMetadata(durationMs, rightAngle, videoDisplayAspect(format, rightAngle))
}

private fun boundedFootageAspect(aspect: Float) = aspect.coerceIn(.25f, 4f)

internal fun footageOutputSize(aspect: Float, widthAlignment: Int, heightAlignment: Int): Size {
    val ratio = boundedFootageAspect(aspect).toDouble()
    val maxWidth = if (ratio >= 1) 1_280 else 720
    val maxHeight = if (ratio >= 1) 720 else 1_280
    val height = minOf(maxHeight.toDouble(), maxWidth / ratio)
    fun aligned(value: Double, maximum: Int, alignment: Int): Int =
        (value / alignment).roundToInt().coerceIn(1, maximum / alignment) * alignment
    return Size(aligned(height * ratio, maxWidth, widthAlignment), aligned(height, maxHeight, heightAlignment))
}

private fun MediaExtractor.videoTrack(): Int = (0 until trackCount).firstOrNull {
    getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
} ?: throw IllegalArgumentException("동영상을 선택해 주세요.")

private fun MediaExtractor.aacTrack(): Int? = (0 until trackCount).firstOrNull {
    getTrackFormat(it).getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_AUDIO_AAC
}

/** Opt-in passthrough of complete in-window AAC packets. Never copy container tags or a second track. */
private class TrimmedAudio(context: Context, uri: Uri, private val startUs: Long) : Closeable {
    private val source = MediaExtractor()
    private var track = -1
    init {
        try {
            source.setDataSource(context, uri, null)
            val index = requireNotNull(source.aacTrack())
            source.selectTrack(index)
            source.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        } catch (failure: Throwable) {
            source.release()
            throw failure
        }
    }
    fun attach(out: MediaMuxer) {
        track = out.addTrack(source.getTrackFormat(requireNotNull(source.aacTrack())))
    }
    fun copy(out: MediaMuxer, durationUs: Long, checkActive: () -> Unit) {
        val buffer = ByteBuffer.allocateDirect(256 * 1024)
        val info = MediaCodec.BufferInfo()
        var last = -1L
        while (source.sampleTime >= 0) {
            checkActive()
            val pts = source.sampleTime - startUs
            if (pts >= durationUs) break
            if (pts < 0) { if (!source.advance()) break; continue }
            require(source.sampleFlags and MediaExtractor.SAMPLE_FLAG_ENCRYPTED == 0 &&
                source.sampleSize in 1..buffer.capacity().toLong())
            buffer.clear()
            val bytes = source.readSampleData(buffer, 0)
            // The next timestamp supplies a conservative upper boundary for each packet.
            if (!source.advance() || source.sampleTime - startUs > durationUs) break
            require(bytes > 0 && pts > last && source.sampleTime - startUs > pts)
            info.set(0, bytes, pts, MediaCodec.BUFFER_FLAG_KEY_FRAME)
            out.writeSampleData(track, buffer, info)
            last = pts
        }
        check(last >= 0) { "선택 구간에 복사할 소리가 없어요. 소리 포함을 꺼 주세요." }
    }
    override fun close() = source.release()
}

internal class RunVideoEncoder(context: Context) {
    private val context = context.applicationContext

    suspend fun encode(output: File, mode: RunVideoMode, painter: RunVideoPainter, source: Uri?, startMs: Long,
        durationMs: Long, overlayRight: Boolean, audio: Boolean = false, highRate: Boolean = false, onProgress: (Float) -> Unit) {
        require(durationMs in 1..30_000 && startMs >= 0) { "내보낼 영상은 30초 이하여야 해요." }
        var staging: File? = null
        try {
            withContext(Dispatchers.IO) {
                val cancellation = currentCoroutineContext()
                val parent = requireNotNull(output.absoluteFile.parentFile)
                require(parent.isDirectory) { "영상을 저장할 수 없어요." }
                val clip = if (mode == RunVideoMode.FOOTAGE) requireNotNull(source) { "배경 영상을 선택해 주세요." } else null
                val metadata = clip?.let { readVideoMetadata(context, it) }
                if (metadata != null) require(startMs <= metadata.durationMs && durationMs <= metadata.durationMs - startMs &&
                    startMs <= Long.MAX_VALUE / 1_000 - durationMs) { "원본 영상 안에서 구간을 선택해 주세요." }
                cancellation.ensureActive()
                val file = File.createTempFile(".run-video-", ".mp4", parent).also { staging = it }
                val durationUs = durationMs * 1_000
                onProgress(0f)
                val frameRate = when (mode) {
                    RunVideoMode.COURSE -> 60
                    RunVideoMode.CARD, RunVideoMode.MONTH -> 30
                    RunVideoMode.FOOTAGE -> if (highRate) 30 else 24
                }
                val audioTrack = if (audio) TrimmedAudio(context, requireNotNull(clip), startMs * 1000) else null
                audioTrack.use {
                    AvcVideoWriter(file, frameRate, metadata?.displayAspect, audioTrack).use { writer ->
                        VideoRenderSurface(writer.surface, writer.size.width, writer.size.height).use { renderer ->
                            var frameIndex = 0
                            fun nextTimeUs() = frameIndex * 1_000_000L / frameRate
                            fun frame(background: ClipSurface?) {
                                cancellation.ensureActive()
                                val timeUs = nextTimeUs()
                                writer.drain(cancellation::ensureActive)
                                renderer.frame(timeUs, background) { canvas ->
                                    painter.draw(canvas, mode, timeUs / 1_000, durationMs, overlayRight)
                                }
                                writer.drain(cancellation::ensureActive)
                                frameIndex++
                                onProgress((nextTimeUs().toFloat() / durationUs).coerceAtMost(.99f))
                            }
                            if (clip == null) {
                                while (nextTimeUs() < durationUs) frame(null)
                            } else {
                                val startUs = startMs * 1_000
                                renderer.openClip(requireNotNull(metadata).rotation).use { background ->
                                    var hasFrame = false
                                    decodeClip(context, clip, startUs, background, cancellation::ensureActive) { decodedUs ->
                                        val relativeUs = decodedUs - startUs
                                        while (hasFrame && nextTimeUs() < minOf(relativeUs, durationUs)) frame(background)
                                        if (relativeUs >= durationUs || nextTimeUs() >= durationUs) false else {
                                            // If the clip's first frame starts inside the trimmed window,
                                            // use it from zero and keep all later timing relative to the cut.
                                            hasFrame = true
                                            true
                                        }
                                    }
                                    require(hasFrame) { "선택한 영상의 화면을 읽지 못했어요." }
                                    while (nextTimeUs() < durationUs) frame(background)
                                }
                            }
                        }
                        writer.finish(durationUs, cancellation::ensureActive)
                    }
                }
            }
            currentCoroutineContext().ensureActive()
            // Publish only the completed video, on the caller side of the
            // dispatcher handoff so pending cancellation cannot expose it.
            check(requireNotNull(staging).renameTo(output.absoluteFile)) { "영상을 저장할 수 없어요." }
            onProgress(1f)
        } finally {
            staging?.delete()
        }
    }
}

/** Decode the same frame and crop used at the start of a trimmed MP4. Runs on one IO/EGL thread. */
internal suspend fun footageStartFrame(context: Context, uri: Uri, startMs: Long, width: Int, height: Int,
                                       subMillisUs: Long = 0L): Bitmap =
    withContext(Dispatchers.IO) {
        val job = currentCoroutineContext()
        val metadata = readVideoMetadata(context, uri)
        require(startMs in 0 until metadata.durationMs && startMs <= Long.MAX_VALUE / 1_000)
        require(subMillisUs in 0..999L)
        val startUs = Math.addExact(startMs * 1_000, subMillisUs)
        ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2).use { reader ->
            VideoRenderSurface(reader.surface, width, height).use { renderer ->
                renderer.openClip(metadata.rotation).use { clip ->
                    var available = false
                    decodeClip(context, uri, startUs, clip, job::ensureActive) { decodedUs ->
                        if (available && decodedUs > startUs) false else {
                            available = true
                            true
                        }
                    }
                    check(available)
                    renderer.frame(0, clip) { }
                    val deadline = SystemClock.elapsedRealtime() + 5_000
                    var image = reader.acquireNextImage()
                    while (image == null && SystemClock.elapsedRealtime() < deadline) {
                        job.ensureActive()
                        SystemClock.sleep(10)
                        image = reader.acquireNextImage()
                    }
                    requireNotNull(image).use { frame ->
                        val plane = frame.planes.single()
                        check(plane.pixelStride == 4)
                        val pixels = plane.buffer
                        val stride = plane.rowStride
                        val packed = if (stride == width * 4) pixels else {
                            val rows = ByteBuffer.allocateDirect(width * height * 4)
                            val source = pixels.duplicate()
                            val offset = source.position()
                            for (row in 0 until height) {
                                val pos = offset + row * stride
                                source.limit(pos + width * 4).position(pos)
                                rows.put(source)
                            }
                            rows.apply { rewind() }
                        }
                        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { copyPixelsFromBuffer(packed) }
                    }
                }
            }
        }
    }

private class AvcVideoWriter(path: File, frameRate: Int, footageAspect: Float?, private val audio: TrimmedAudio?) : Closeable {
    private val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
    private val info = MediaCodec.BufferInfo()
    private var muxer: MediaMuxer? = null
    private var inputSurface: Surface? = null
    private var started = false
    private var track = -1
    private var muxing = false
    private var lastTimeUs = -1L
    val size: Size
    val surface: Surface get() = requireNotNull(inputSurface)

    init {
        try {
            size = if (footageAspect == null) Size(720, 1280) else {
                val video = codec.codecInfo.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC).videoCapabilities
                footageOutputSize(footageAspect, video?.widthAlignment ?: 2, video?.heightAlignment ?: 2)
            }
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, size.width, size.height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, if (frameRate == 60) 8_000_000 else 4_000_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, frameRate)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
            }
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            inputSurface = codec.createInputSurface()
            muxer = MediaMuxer(path.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            codec.start()
            started = true
        } catch (failure: Throwable) {
            close()
            throw failure
        }
    }

    fun drain(checkActive: () -> Unit, ending: Boolean = false) {
        var lastActivity = SystemClock.elapsedRealtime()
        val output = requireNotNull(muxer)
        while (true) {
            checkActive()
            when (val index = codec.dequeueOutputBuffer(info, if (ending) 10_000 else 0)) {
                MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!ending) return
                    check(SystemClock.elapsedRealtime() - lastActivity < 5_000) { "영상 인코딩이 지연됐어요." }
                }
                MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    check(!muxing)
                    track = output.addTrack(codec.outputFormat)
                    audio?.attach(output)
                    output.start()
                    muxing = true
                    lastActivity = SystemClock.elapsedRealtime()
                }
                else -> if (index >= 0) {
                    try {
                        if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                            check(muxing && info.presentationTimeUs > lastTimeUs) { "영상 프레임 순서를 확인할 수 없어요." }
                            val bytes = requireNotNull(codec.getOutputBuffer(index))
                            bytes.position(info.offset)
                            bytes.limit(info.offset + info.size)
                            output.writeSampleData(track, bytes, info)
                            lastTimeUs = info.presentationTimeUs
                        }
                    } finally { codec.releaseOutputBuffer(index, false) }
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                    lastActivity = SystemClock.elapsedRealtime()
                }
            }
        }
    }

    fun finish(durationUs: Long, checkActive: () -> Unit) {
        codec.signalEndOfInputStream()
        drain(checkActive, ending = true)
        check(muxing && lastTimeUs >= 0 && lastTimeUs < durationUs) { "완성된 영상을 확인할 수 없어요." }
        // For MP4 an empty terminal sample defines the last real frame's duration.
        val end = MediaCodec.BufferInfo().apply { set(0, 0, durationUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM) }
        requireNotNull(muxer).writeSampleData(track, ByteBuffer.allocateDirect(0), end)
        audio?.copy(requireNotNull(muxer), durationUs, checkActive)
        requireNotNull(muxer).stop()
        muxing = false
    }

    override fun close() {
        if (muxing) runCatching { muxer?.stop() }
        runCatching { muxer?.release() }
        if (started) runCatching { codec.stop() }
        runCatching { codec.release() }
        inputSurface?.release()
    }
}

/** Called on the EGL thread. Before each new texture is acquired, emit samples using the previous image. */
private fun decodeClip(context: Context, uri: Uri, startUs: Long, target: ClipSurface, checkActive: () -> Unit,
    beforeImage: (Long) -> Boolean) {
    val extractor = MediaExtractor()
    var decoder: MediaCodec? = null
    var started = false
    try {
        extractor.setDataSource(context, uri, null)
        val track = extractor.videoTrack()
        extractor.selectTrack(track)
        extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        val format = extractor.getTrackFormat(track)
        target.configure(format)
        // Rotate explicitly during composition. A Surface decoder otherwise
        // applies the container rotation before the texture is sampled.
        format.setInteger(MediaFormat.KEY_ROTATION, 0)
        val codec = MediaCodec.createDecoderByType(requireNotNull(format.getString(MediaFormat.KEY_MIME)))
        decoder = codec
        codec.configure(format, target.surface, null, 0)
        codec.start()
        started = true
        val info = MediaCodec.BufferInfo()
        var inputEnded = false
        var lastActivity = SystemClock.elapsedRealtime()
        while (true) {
            checkActive()
            if (!inputEnded) {
                val inputIndex = codec.dequeueInputBuffer(0)
                if (inputIndex >= 0) {
                    val buffer = requireNotNull(codec.getInputBuffer(inputIndex))
                    buffer.clear()
                    val size = extractor.readSampleData(buffer, 0)
                    if (size < 0) {
                        codec.queueInputBuffer(inputIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputEnded = true
                    } else {
                        val flags = extractor.sampleFlags
                        require(flags and MediaExtractor.SAMPLE_FLAG_ENCRYPTED == 0) { "보호된 영상은 사용할 수 없어요." }
                        val partial = if (flags and MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME != 0) MediaCodec.BUFFER_FLAG_PARTIAL_FRAME else 0
                        codec.queueInputBuffer(inputIndex, 0, size, extractor.sampleTime, partial)
                        extractor.advance()
                    }
                    lastActivity = SystemClock.elapsedRealtime()
                }
            }
            when (val outputIndex = codec.dequeueOutputBuffer(info, 10_000)) {
                MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> target.configure(codec.outputFormat)
                MediaCodec.INFO_TRY_AGAIN_LATER -> check(SystemClock.elapsedRealtime() - lastActivity < 5_000) { "영상 읽기가 지연됐어요." }
                else -> if (outputIndex >= 0) {
                    val draw = info.size > 0
                    val accept = try { draw && beforeImage(info.presentationTimeUs) }
                    catch (failure: Throwable) { codec.releaseOutputBuffer(outputIndex, false); throw failure }
                    codec.releaseOutputBuffer(outputIndex, accept)
                    if (accept) target.acquire(checkActive)
                    if (draw && !accept || info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                    lastActivity = SystemClock.elapsedRealtime()
                }
            }
        }
    } finally {
        if (started) runCatching { decoder?.stop() }
        runCatching { decoder?.release() }
        extractor.release()
    }
}
