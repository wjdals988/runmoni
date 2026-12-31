package com.runmoni.app.data

import com.runmoni.app.domain.*
import java.io.*
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import org.json.JSONArray
import org.json.JSONObject

/** A password protected, versioned archive. No account data, Health Connect data,
 * credits, cloud origin, credentials, private note or avatar ownership is exported. */
internal object TransferCipher {
    private val signature = "RMOVE01".toByteArray()
    private const val limit = 16 * 1024 * 1024

    private fun cipher(mode: Int, pass: CharArray, salt: ByteArray, nonce: ByteArray): Cipher {
        require(pass.size in 12..128)
        val spec = PBEKeySpec(pass, salt, 600_000, 256)
        val key = try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded }
            finally { spec.clearPassword() }
        return try {
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
                updateAAD(signature)
            }
        } finally { key.fill(0) }
    }

    fun write(output: OutputStream, plain: ByteArray, pass: CharArray) {
        require(plain.size in 1..limit)
        val rng = SecureRandom()
        val salt = ByteArray(16).also(rng::nextBytes)
        val nonce = ByteArray(12).also(rng::nextBytes)
        val bytes = cipher(Cipher.ENCRYPT_MODE, pass, salt, nonce).doFinal(plain)
        output.write(signature)
        output.write(salt)
        output.write(nonce)
        output.write(bytes)
    }

    fun read(input: InputStream, pass: CharArray): ByteArray {
        val source = DataInputStream(input)
        require(ByteArray(signature.size).also { source.readFully(it) }.contentEquals(signature))
        val salt = ByteArray(16).also { source.readFully(it) }
        val nonce = ByteArray(12).also { source.readFully(it) }
        val data = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = source.read(buf)
            if (n < 0) break
            require(n > 0 && data.size() + n <= limit + 16)
            data.write(buf, 0, n)
        }
        return cipher(Cipher.DECRYPT_MODE, pass, salt, nonce).doFinal(data.toByteArray())
    }
}

internal data class TransferRow(val run: StoredRun, val points: List<StoredPoint>, val shoe: Int,
    val lesson: String, val steps: String, val lessonDay: Long, val laps: String)
internal data class TransferPreview(val rows: List<TransferRow>, val journal: Map<String,Any>) {
    val routeCount get() = rows.count { it.points.isNotEmpty() }
    val setCount get() = rows.count { it.steps.isNotEmpty() }
    val shoeCount get() = rows.mapNotNull { it.shoe.takeIf { id -> id > 0 } }.distinct().size
    fun missingRoutes(existing: List<RunRecord>): Set<String> {
        val known = existing.associateBy { it.id }
        return rows.mapNotNullTo(linkedSetOf()) { item ->
            val local = known[item.run.id] ?: return@mapNotNullTo null
            item.run.id.takeIf {
                item.points.isNotEmpty() && !local.hasRoute && local.timingEvidence == "transferred" &&
                    local.startedAtMillis == item.run.startedAtMillis && local.finishedAtMillis == item.run.finishedAtMillis &&
                    local.activeDurationMillis == item.run.activeDurationMillis && local.distanceMeters == item.run.distanceMeters &&
                    local.watchSource == null && local.indoor == null && local.interrupted == item.run.interrupted
            }
        }
    }
    fun fresh(existing: Set<String>) = rows.filter {
        it.run.id !in existing && it.run.id.removePrefix("restored-") !in existing
    }
}

internal object RunTransfer {
    private const val maxCount = 5000
    private const val maxPoints = 300_000
    private const val maxShoe = 1000
    private const val maxMillis = 7L * 86400000L

    private fun journalEntry(key: String, value: String): Any? {
        val type = key.substringBefore('.')
        val index = key.substringAfter('.', "").toIntOrNull() ?: -1
        val n = value.toIntOrNull()
        return when {
            key == "defaultShoe" -> n?.takeIf { it in 0..maxShoe }
            key == "lastShoe" -> n?.takeIf { it in 3..maxShoe }
            type == "slot" && index in 1..3 -> n?.takeIf { it in 1..maxShoe }
            type == "name" && index in 1..maxShoe -> value.takeIf { it.length <= 100 }
            type == "limit" && index in 1..maxShoe -> n?.takeIf { it in 1..10000 }
            key == "first" -> value.takeIf { v -> OutdoorLesson.entries.any { it.name == v } }
            key == "start" -> value.toLongOrNull()?.takeIf { it in 1..100000 }
            key == "target" -> n?.takeIf { it in 15..90 }
            key == "weeklyMinutes" -> n?.takeIf { it in 0..3000 }
            key == "weekly" -> n?.takeIf { it in 0..300 }
            type == "offset" && index in 0..17 -> n?.takeIf { it in 0..41 }
            else -> null
        }
    }

    fun encode(records: List<RunRecord>, prefs: Map<String,*>, routes: Boolean): ByteArray {
        val runs = records.filter { it.watchSource == null && it.activeDurationMillis > 0 }
        require(runs.size in 1..maxCount)
        if (routes) require(runs.sumOf { it.points.size.toLong() } <= maxPoints)
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            val meta = prefs.filter { journalEntry(it.key, it.value.toString()) != null }
            out.writeInt(meta.size)
            meta.forEach { (k,v) -> out.writeUTF(k); out.writeUTF(v.toString()) }
            out.writeInt(runs.size)
            for (r in runs) with(out) {
                writeUTF(UUID.fromString(r.id.removePrefix("restored-")).toString())
                writeLong(r.startedAtMillis)
                writeLong(r.finishedAtMillis)
                writeLong(r.activeDurationMillis)
                writeDouble(r.distanceMeters)
                writeBoolean(r.interrupted)
                writeUTF(r.indoor?.source?.name.orEmpty())
                writeUTF(r.goal?.kind?.name.orEmpty())
                writeInt(r.goal?.target ?: 0)
                writeInt(r.interval?.runSeconds ?: 0)
                writeInt(r.interval?.recoverySeconds ?: 0)
                writeInt(r.interval?.repeats ?: 0)
                writeBoolean(r.interval?.vibration ?: false)
                writeInt(prefs["shoe.${r.id}"] as? Int ?: 0)
                writeUTF(prefs["lesson.${r.id}"] as? String ?: "")
                writeUTF(prefs["history.${r.id}"] as? String ?: "")
                writeLong(prefs["lessonDay.${r.id}"] as? Long ?: 0)
                writeUTF(prefs["laps.${r.id}"] as? String ?: "")
                writeInt(r.splits.size)
                for (split in r.splits) { writeInt(split.kilometer); writeLong(split.durationMillis) }
                val points = if (routes && r.indoor == null) r.points else emptyList()
                val anchors = if (points.isEmpty()) emptyList() else r.lapAnchors.filter { it.valid() }
                writeInt(anchors.size)
                for (a in anchors) {
                    writeInt(a.kilometer); writeInt(a.beforeSequence); writeInt(a.afterSequence); writeDouble(a.fraction)
                }
                writeInt(points.size)
                for (p in points) {
                    writeInt(p.sequence)
                    writeDouble(p.latitude); writeDouble(p.longitude)
                    writeFloat(p.accuracyMeters); writeLong(p.recordedAtMillis); writeInt(p.segment)
                }
            }
        }
        return bytes.toByteArray()
    }

    fun decode(data: ByteArray, now: Long): TransferPreview = DataInputStream(ByteArrayInputStream(data)).use { input ->
        with(input) {
            val meta = mutableMapOf<String,Any>()
            repeat(readInt().also { require(it in 0..2050) }) {
                val k = readUTF()
                require(k.length <= 32 && k !in meta)
                meta[k] = requireNotNull(journalEntry(k,readUTF()))
            }
            val lastShoe = meta["lastShoe"] as? Int ?: 3
            val activeShoes = (1..3).map { meta["slot.$it"] as? Int ?: it }
            require(activeShoes.distinct().size == 3 && activeShoes.all { it <= lastShoe })
            val ids = hashSetOf<String>()
            var remaining = maxPoints
            val rows = List(readInt().also { require(it in 1..maxCount) }) {
                val id = "restored-${UUID.fromString(readUTF())}"
                require(ids.add(id))
                val start = readLong()
                val end = readLong()
                val duration = readLong()
                val meters = readDouble()
                require(start > 0 && end in (start+1)..now && end-start <= maxMillis &&
                    duration in 1..maxMillis && meters in 0.0..1_000_000.0)
                val interrupted = readBoolean()
                val indoor = readUTF().ifEmpty { null }
                require(indoor == null || IndoorSource.valueOf(indoor) != IndoorSource.WATCH)
                val kind = readUTF().ifEmpty { null }
                val target = readInt()
                require(kind == null || RunGoal.fromStorage(kind,target) != null)
                val run = readInt()
                val rest = readInt()
                val reps = readInt()
                val buzz = readBoolean()
                require(run == 0 && rest == 0 && reps == 0 || RunIntervalPlan.fromStorage(run,rest,reps,buzz) != null)
                val shoe = readInt()
                require(shoe in 0..lastShoe)
                val plan = readUTF()
                val history = readUTF()
                require(plan.length <= 100 && (plan.isEmpty() || OutdoorTraining.decode(plan) != null))
                if (history.isNotEmpty()) {
                    require(history.length <= 1500)
                    val boundaries = history.split(';')
                    require(boundaries.size <= 15 && boundaries.all { RepBoundary.decode(it) != null })
                }
                val day = readLong()
                require(day in 0..100000)
                val laps = readUTF()
                if (laps.isNotBlank()) {
                    var lastTime = 0L
                    var lastMeters = 0.0
                    val marks = laps.split(';')
                    require(marks.size <= 500)
                    for (mark in marks) {
                        val time = mark.substringBefore(',').toLong()
                        val distance = mark.substringAfter(',').toDouble()
                        require(time in lastTime..duration && distance in lastMeters..meters)
                        lastTime = time
                        lastMeters = distance
                    }
                }
                val splits = JSONArray()
                repeat(readInt().also { require(it in 0..1000) }) {
                    val km = readInt(); val time = readLong()
                    require(km in 1..1000 && time in 1..maxMillis)
                    splits.put(JSONObject().put("km", km).put("duration", time))
                }
                val anchors = JSONArray()
                repeat(readInt().also { require(it in 0..1001) }) {
                    val a = RunLapAnchor(readInt(),readInt(),readInt(),readDouble())
                    require(a.valid() && a.kilometer <= 1000)
                    anchors.put(JSONObject().put("km",a.kilometer).put("from",a.beforeSequence)
                        .put("to",a.afterSequence).put("fraction",a.fraction))
                }
                val count = readInt()
                require(count in 0..remaining && (indoor == null || count == 0))
                remaining -= count
                var previous = -1
                val points = List(count) {
                    val point = StoredPoint(id, readInt(),readDouble(),readDouble(),readFloat(),readLong(),readInt())
                    require(point.sequence > previous && point.latitude in -90.0..90.0 && point.longitude in -180.0..180.0 &&
                        point.accuracyMeters.isFinite() && point.accuracyMeters >= 0f &&
                        point.recordedAtMillis > 0 && point.segment >= 0)
                    previous = point.sequence
                    point
                }
                val stored = StoredRun(id, start, end, meters, duration, end-start,
                    interrupted = interrupted, splitsJson = splits.toString(), indoorSource = indoor,
                    goalKind = kind, goalTarget = target, intervalRunSeconds = run,
                    intervalRecoverySeconds = rest, intervalRepeats = reps, intervalVibration = buzz,
                    lapAnchorsJson = if (points.isEmpty()) "[]" else anchors.toString(), timingEvidence = "transferred")
                TransferRow(stored,points,shoe,plan,history,day,laps)
            }
            require(read() == -1)
            TransferPreview(rows, meta)
        }
    }
}
