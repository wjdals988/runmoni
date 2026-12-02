package com.runmoni.app.sharing

import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class RunVideoFilesTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val files = RunVideoFiles(context)

    @Test fun chooserAndGalleryReadTheSameCompletedFileAndRejectUnownedFiles() = runBlocking {
        val folder = File(context.cacheDir, "exports/run-videos").apply { mkdirs() }
        val source = File(folder, "run-${UUID.randomUUID()}.mp4")
        val bytes = "video export transport fixture".toByteArray()
        var saved: Uri? = null
        try {
            source.writeBytes(bytes)
            val send = files.share(source)
            assertEquals(Intent.ACTION_SEND, send.action)
            assertEquals("video/mp4", send.type)
            val grant = requireNotNull(send.clipData).getItemAt(0).uri
            assertEquals("content", grant.scheme)
            assertTrue(send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
            assertArrayEquals(bytes, context.contentResolver.openInputStream(grant)!!.use { it.readBytes() })
            val uri = files.save(source) { true }
            saved = uri
            assertArrayEquals(bytes, context.contentResolver.openInputStream(uri)!!.use { it.readBytes() })
            context.contentResolver.query(uri, arrayOf(MediaStore.Video.Media.IS_PENDING,
                MediaStore.Video.Media.MIME_TYPE, MediaStore.Video.Media.RELATIVE_PATH), null, null, null)!!.use {
                assertTrue(it.moveToFirst())
                assertEquals(0, it.getInt(0))
                assertEquals("video/mp4", it.getString(1))
                assertEquals("Movies/Runmoni", it.getString(2).trimEnd('/'))
            }
            assertTrue(runCatching { files.share(File(context.filesDir, source.name)) }.isFailure)
            assertTrue(runCatching { files.save(source) { false } }.isFailure)
        } finally {
            saved?.let { context.contentResolver.delete(it, null, null) }
            source.delete()
        }
        Unit
    }
}
