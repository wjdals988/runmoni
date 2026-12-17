package com.runmoni.app.sharing

import com.runmoni.app.domain.RunRecord
import java.io.File
import java.time.Instant
import java.util.UUID

internal object GpxCache {
    private const val DAY = 86_400_000L
    private val owned = Regex("""run-([0-9]+)(?:-[a-f0-9-]{36})?\.gpx""")

    // Keep recent grants readable while a recipient is copying the file.
    fun prune(cache: File, deletedStart: Long? = null, now: Long = System.currentTimeMillis()) {
        File(cache,"exports").listFiles()?.forEach { file ->
            val start = owned.matchEntire(file.name)?.groupValues?.get(1)?.toLongOrNull() ?: return@forEach
            if (file.isFile && (deletedStart == start || file.lastModified() <= now - DAY)) file.delete()
        }
    }

    fun create(cache: File, record: RunRecord): File {
        require(record.points.isNotEmpty()) { "GPS 지점이 없어 GPX를 내보낼 수 없어요." }
        prune(cache)
        val folder = File(cache,"exports")
        check(folder.isDirectory || folder.mkdirs() || folder.isDirectory)
        val file = File(folder,"run-${record.startedAtMillis}-${UUID.randomUUID()}.gpx")
        var ready = false
        try {
            file.bufferedWriter().use { out ->
                out.write("""<?xml version="1.0" encoding="UTF-8"?><gpx version="1.1" creator="Runmoni" xmlns="http://www.topografix.com/GPX/1/1"><trk><name>Runmoni run</name>""")
                record.points.groupBy { it.segment }.values.forEach { points ->
                    out.write("<trkseg>")
                    points.forEach {
                        out.write("""<trkpt lat="${it.latitude}" lon="${it.longitude}"><time>${Instant.ofEpochMilli(it.recordedAtMillis)}</time></trkpt>""")
                    }
                    out.write("</trkseg>")
                }
                out.write("</trk></gpx>")
            }
            ready = true
            return file
        } finally {
            if (!ready) file.delete()
        }
    }
}
