package com.runmoni.app.sharing

import com.runmoni.app.domain.RunRecord
import com.runmoni.app.domain.RoutePrivacy
import com.runmoni.app.domain.TrackPoint
import java.io.File
import java.time.Instant
import java.util.UUID

internal object GpxCache {
    private const val DAY = 86_400_000L
    private val owned = Regex("""run-([0-9]+)(?:-[a-f0-9-]{36})?\.gpx""")

    private val protectedFile = Regex("""protected-([a-f0-9-]{36})-([a-f0-9-]{36})\.gpx""")
    private fun marker(id: String, nonce: String) = UUID.nameUUIDFromBytes("$id:$nonce".toByteArray()).toString()

    // Keep recent grants readable while a recipient is copying the file.
    fun prune(cache: File, deletedStart: Long? = null, now: Long = System.currentTimeMillis(), deletedId: String? = null) {
        File(cache,"exports").listFiles()?.forEach { file ->
            val parts = protectedFile.matchEntire(file.name)?.groupValues
            if (parts != null) {
                val removed = deletedId != null && marker(deletedId, parts[2]) == parts[1]
                if (file.isFile && (removed || file.lastModified() <= now - DAY)) file.delete()
                return@forEach
            }
            val start = owned.matchEntire(file.name)?.groupValues?.get(1)?.toLongOrNull() ?: return@forEach
            if (file.isFile && (deletedStart == start || file.lastModified() <= now - DAY)) file.delete()
        }
    }

    fun createProtected(cache: File, record: RunRecord, radius: Int, frequent: List<TrackPoint>): File {
        require(radius > 0)
        val segments = RoutePrivacy.checkedSegments(record.points, radius, frequent)
        require(segments.isNotEmpty()) { "보호할 구간을 제외하면 내보낼 경로가 없어요." }
        return write(cache, record, segments, true)
    }

    fun create(cache: File, record: RunRecord): File =
        write(cache, record, record.points.groupBy { it.segment }.values, false)

    private fun write(cache: File, record: RunRecord, segments: Collection<List<TrackPoint>>, protected: Boolean): File {
        require(record.points.isNotEmpty()) { "GPS 지점이 없어 GPX를 내보낼 수 없어요." }
        prune(cache)
        val folder = File(cache,"exports")
        check(folder.isDirectory || folder.mkdirs() || folder.isDirectory)
        val nonce = UUID.randomUUID().toString()
        val prefix = if (protected) "protected-${marker(record.id, nonce)}" else "run-${record.startedAtMillis}"
        val file = File(folder,"$prefix-$nonce.gpx")
        var ready = false
        try {
            file.bufferedWriter().use { out ->
                out.write("""<?xml version="1.0" encoding="UTF-8"?><gpx version="1.1" creator="Runmoni" xmlns="http://www.topografix.com/GPX/1/1"><trk><name>Runmoni run</name>""")
                segments.forEach { points ->
                    out.write("<trkseg>")
                    points.forEach {
                        if (protected) out.write("""<trkpt lat="${it.latitude}" lon="${it.longitude}"/>""")
                        else out.write("""<trkpt lat="${it.latitude}" lon="${it.longitude}"><time>${Instant.ofEpochMilli(it.recordedAtMillis)}</time></trkpt>""")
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
