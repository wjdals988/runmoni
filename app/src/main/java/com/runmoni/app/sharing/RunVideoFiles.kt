package com.runmoni.app.sharing

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import androidx.core.graphics.drawable.toBitmap
import com.runmoni.app.R
import com.runmoni.app.avatar.Stride
import com.runmoni.app.domain.AvatarStyle
import com.runmoni.app.domain.GhostReplay
import com.runmoni.app.domain.RunRecord
import com.runmoni.app.domain.RunShareContent
import com.runmoni.app.domain.TrackPoint
import com.runmoni.app.domain.RunVideoMode
import com.runmoni.app.domain.RunVideoMonth
import com.runmoni.app.avatar.RaceFinish
import com.runmoni.app.ui.strideBitmap
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal class RunVideoFiles(context: Context) {
    private val app = context.applicationContext
    private val directory = File(app.cacheDir, "exports/run-videos")

    suspend fun render(record: RunRecord, avatar: AvatarStyle, mode: RunVideoMode, route: List<List<TrackPoint>>?,
        source: Uri?, startMs: Long, durationMs: Long, overlayRight: Boolean, transparency: Int = 0,
        replay: GhostReplay? = null, audio: Boolean = false, highRate: Boolean = false,
        placement: FootagePlacement? = null, month: RunVideoMonth? = null, gear: RaceFinish = RaceFinish(), onProgress: (Float) -> Unit): File {
        val content = requireNotNull(RunShareContent.from(record))
        require(when (mode) {
            RunVideoMode.MONTH -> month != null && startMs == 0L && durationMs == 10_000L &&
                source == null && route == null && replay == null && !audio
            RunVideoMode.CARD -> startMs == 0L && durationMs == 5_000L && source == null
            RunVideoMode.COURSE -> startMs == 0L && durationMs == 10_000L && source == null && !route.isNullOrEmpty()
            RunVideoMode.FOOTAGE -> startMs >= 0 && durationMs in 1..30_000 && source?.scheme == "content"
        })
        val id = UUID.randomUUID()
        val staging = File(directory, "run-${id}.part")
        val file = File(directory, "run-${id}.mp4")
        var delivered = false
        try {
            withContext(Dispatchers.IO) {
                check(directory.isDirectory || directory.mkdirs() || directory.isDirectory)
                val cutoff = System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000
                directory.listFiles()?.filter { (it.name.matches(generatedName) || it.name.matches(encoderTempName)) &&
                    it.lastModified() in 1L until cutoff }
                    ?.forEach { it.delete() }
                val safeGear = gear.copy(bib = "")
                val frames = List(Stride.COUNT) { index ->
                    currentCoroutineContext().ensureActive()
                    strideBitmap(app, avatar, index, safeGear)
                }
                val mark = app.getDrawable(R.mipmap.ic_launcher_round)?.toBitmap(96, 96)
                val map = if (mode == RunVideoMode.COURSE) RunVideoMapLoader(app).load(requireNotNull(route)) else null
                try {
                    val window = replay?.let { requireNotNull(it.window(requireNotNull(route))) }
                    val oldLook = replay?.previous?.finishLook
                    val previousFrames = if (oldLook == null || (oldLook == avatar && safeGear == RaceFinish(slim = gear.slim))) frames else List(Stride.COUNT) { index ->
                        currentCoroutineContext().ensureActive()
                        strideBitmap(app, oldLook, index, RaceFinish(slim = gear.slim))
                    }
                    val painter = RunVideoPainter(content, map, frames, mark, transparency, window, previousFrames, placement, month)
                    RunVideoEncoder(app).encode(staging, mode, painter, source, startMs, durationMs, overlayRight, audio, highRate, onProgress)
                } finally {
                    map?.bitmap?.recycle()
                }
                currentCoroutineContext().ensureActive()
                check(staging.length() > 0 && staging.renameTo(file)) { "영상을 준비하지 못했어요." }
            }
            currentCoroutineContext().ensureActive()
            delivered = true
            return file
        } finally {
            if (!delivered) withContext(NonCancellable + Dispatchers.IO) { staging.delete(); file.delete() }
        }
    }

    private fun validate(file: File) {
        require(file.canonicalFile.parentFile == directory.canonicalFile && file.name.endsWith(".mp4") &&
            generatedName.matches(file.name) && file.isFile && file.length() > 0)
    }

    suspend fun save(file: File, isCurrent: () -> Boolean): Uri {
        var row: Uri? = null
        var delivered = false
        try {
            val result = withContext(Dispatchers.IO) {
                validate(file)
                check(isCurrent())
                val resolver = app.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, "Runmoni-${UUID.randomUUID()}.mp4")
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Runmoni")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                    ?: throw IOException("영상 저장 공간을 열지 못했어요.")
                row = uri
                val output = resolver.openOutputStream(uri, "w") ?: throw IOException("영상 파일을 열지 못했어요.")
                output.use { out ->
                    file.inputStream().use { input ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            out.write(buffer, 0, read)
                        }
                    }
                }
                currentCoroutineContext().ensureActive()
                check(isCurrent())
                check(resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) },
                    null, null) == 1)
                uri
            }
            currentCoroutineContext().ensureActive()
            check(isCurrent())
            delivered = true
            return result
        } finally {
            if (!delivered) withContext(NonCancellable + Dispatchers.IO) {
                row?.let { app.contentResolver.delete(it, null, null) }
            }
        }
    }

    fun share(file: File): Intent {
        validate(file)
        val uri = FileProvider.getUriForFile(app, "${app.packageName}.files", file)
        return Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri("런모니 러닝 영상", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private companion object {
        val encoderTempName = Regex("\\.run-video-[0-9]+\\.mp4")
        val generatedName = Regex("run-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.(mp4|part)")
    }
}
