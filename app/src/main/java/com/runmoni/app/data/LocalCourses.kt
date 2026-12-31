package com.runmoni.app.data

import android.content.Context
import com.runmoni.app.domain.*
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.util.UUID

/** The record database owns recorded tracks. Only sketches and GPX vertices live here.
 * Bounded, app-private, excluded from system backup. No external name is used as a path. */
internal class LocalCourses(context: Context) {
    private val directory = File(context.noBackupFilesDir,"planned_courses")
    data class Entry(val id: String,val name: String,val meters: Int)

    fun entries(): List<Entry> = directory.listFiles().orEmpty().filter { owns(it.name) }
        .sortedByDescending { it.lastModified() }.mapNotNull { file ->
            runCatching {
                DataInputStream(file.inputStream().buffered()).use {
                    Entry(file.name,it.readUTF(),it.readInt())
                }
            }.getOrNull()
        }

    fun save(route: TurnRoute, name: String): String {
        require(route.record.id.isEmpty() && entries().size < LIMIT)
        check(directory.isDirectory || directory.mkdirs())
        val id = "line_${UUID.randomUUID()}"
        val tmp = File(directory,"$id.tmp")
        try {
            DataOutputStream(tmp.outputStream().buffered()).use { data ->
                data.writeUTF(name.trim().take(24).ifBlank { "나의 코스" })
                data.writeInt(kotlin.math.round(route.progress.last()).toInt())
                data.writeInt(route.points.size)
                route.points.forEach {
                    data.writeDouble(it.latitude)
                    data.writeDouble(it.longitude)
                }
            }
            check(tmp.renameTo(File(directory,id)))
            return id
        } finally { tmp.delete() }
    }

    fun load(id: String): TurnRoute? {
        if (!owns(id)) return null
        return runCatching {
            DataInputStream(File(directory,id).inputStream().buffered()).use { data ->
                data.readUTF()
                data.readInt()
                val count = data.readInt()
                require(count in 2..TurnRoute.MAX_VERTICES)
                TurnRoute.planned(id,List(count) {
                    TrackPoint(it,data.readDouble(),data.readDouble(),0f,it.toLong())
                })
            }
        }.getOrNull()
    }

    fun delete(id: String) = owns(id) && File(directory,id).delete()

    companion object {
        const val LIMIT = 40
        private val pattern = Regex("line_[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
        fun owns(id: String) = pattern.matches(id)
    }
}
