package com.runmoni.app.domain

import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sqrt

internal data class PaceSample(val point: TrackPoint, val meters: Double, val secondsPerKm: Int)
internal data class RollingBest(val meters: Int, val start: Double, val millis: Long)

/** Use the same distance curve as ghost replay. No interpolation through unreliable fixes or pauses. */
internal data class PaceTrace(val samples: List<PaceSample>, val best: List<RollingBest>, val movingMillis: Long,
    val observedMillis: Long, val segmented: Boolean = false) {
    companion object {
        fun from(record: RunRecord): PaceTrace? {
            val points = record.points
            if (record.watchSource != null || record.indoor != null || record.interrupted ||
                points.size < 2 || record.distanceMeters < 100 ||
                record.activeDurationMillis <= 0 || record.startedAtMillis <= 0 ||
                points.first().recordedAtMillis < record.startedAtMillis ||
                points.last().recordedAtMillis > record.finishedAtMillis) return null
            val starts = mutableListOf(0)
            for (i in points.indices) {
                val p = points[i]
                if (!p.validForMap()) return null
                if (i == 0) continue
                val a = points[i - 1]
                if (p.sequence != a.sequence + 1 || p.recordedAtMillis <= a.recordedAtMillis) return null
                if (p.segment != a.segment) {
                    if (p.segment != a.segment + 1) return null
                    starts += i
                } else if (p.recordedAtMillis - a.recordedAtMillis >= GpsSignalFreshness.STALE_AFTER_MILLIS) return null
            }
            if (starts.size == 1 && !record.continuousTiming()) return null
            val d = CourseDistances.from(record, splitSegments = true) ?: return null
            if (d.last() < 100 || d.indices.any { it > 0 && d[it] < d[it-1] }) return null
            val parts = starts.mapIndexedNotNull { index, start ->
                val end = starts.getOrNull(index + 1) ?: points.size
                val offset = d[start]
                if (d[end - 1] - offset < 100) return@mapIndexedNotNull null
                val local = DoubleArray(end - start) { d[start + it] - offset }
                val trace = section(record, points.subList(start, end), local)
                if (offset == 0.0) trace else trace.copy(
                    samples = trace.samples.map { it.copy(meters = it.meters + offset) },
                    best = trace.best.map { it.copy(start = it.start + offset) })
            }
            if (parts.isEmpty()) return null
            if (starts.size == 1) return parts.first()
            val best = parts.flatMap { it.best }.groupBy { it.meters }.toSortedMap().values
                .map { group -> group.minBy { it.millis } }
            return PaceTrace(parts.flatMap { it.samples }, best, parts.sumOf { it.movingMillis },
                parts.sumOf { it.observedMillis }, true)
        }

        private fun section(record: RunRecord, points: List<TrackPoint>, d: DoubleArray): PaceTrace {
            val times = LongArray(points.size) { points[it].recordedAtMillis - points.first().recordedAtMillis }
            // For a stationary plateau, leave at its end and arrive at its beginning.
            fun at(meters: Double, leaving: Boolean): Double {
                var low = 0
                var high = d.lastIndex
                while (low < high) {
                    val mid = (low + high) ushr 1
                    if (d[mid] < meters || leaving && d[mid] == meters) low = mid + 1 else high = mid
                }
                if (low == 0 || d[low] == meters) return times[low].toDouble()
                val fraction = (meters - d[low - 1]) / (d[low] - d[low - 1])
                return times[low - 1] + (times[low] - times[low - 1]) * fraction
            }
            fun window(start: Double, span: Int) =
                (at((start + span).coerceAtMost(d.last()), false) - at(start, true)).roundToLong()
            val samples = points.mapIndexed { i, point ->
                val ms = window((d[i] - 50).coerceIn(0.0, d.last() - 100), 100)
                PaceSample(point, d[i], (ms / 100.0).roundToInt().coerceAtLeast(125))
            }
            val best = listOf(400,1000,3000,5000).mapNotNull { span ->
                if (span > record.distanceMeters || span > d.last()) return@mapNotNull null
                var fastest: RollingBest? = null
                // A piecewise linear window reaches a minimum when either endpoint is a fix.
                fun check(start: Double) {
                    if (start < 0 || start > d.last() - span) return
                    val ms = window(start, span)
                    if (ms in (125L * span)..record.activeDurationMillis && ms < (fastest?.millis ?: Long.MAX_VALUE))
                        fastest = RollingBest(span, start, ms)
                }
                for (meters in d) {
                    check(meters)
                    check(meters - span)
                }
                fastest
            }
            // Ten-second blocks damp the recorder's noise gate and isolated stationary jitter.
            var anchor = 0
            var moving = 0L
            for (i in 1..times.lastIndex) {
                val ms = times[i] - times[anchor]
                if (ms < 10_000 && i < times.lastIndex) continue
                if (d[i] - d[anchor] >= ms / 1000.0) moving += ms
                anchor = i
            }
            return PaceTrace(samples, best, moving, times.last())
        }
    }
}

internal data class PaceInsights(
    val trace: PaceTrace?,
    val deviation: Int?,
    val awards: List<String>,
) {
    companion object {
        fun from(run: RunRecord, history: List<RunRecord>): PaceInsights {
            val current = RunResultAnalysis.from(run)
            val prior = history.filter { it.id != run.id && it.startedAtMillis > 0 &&
                it.finishedAtMillis in (it.startedAtMillis + 1)..run.startedAtMillis && !it.interrupted }
            val complete = current.splits.takeIf { !run.interrupted && !current.hasMissingSplits && it.size >= 2 }
            val deviation = complete?.let { splits ->
                val mean = splits.map { it.paceSeconds }.average()
                sqrt(splits.sumOf { val diff = it.paceSeconds - mean; diff * diff } / splits.size).roundToInt()
            }
            val best = RunPersonalRecords.from(listOf(run), run.finishedAtMillis)
            val before = RunPersonalRecords.from(prior, run.startedAtMillis)
            val awards = buildList {
                if (best.longest != null && before.longest != null && run.distanceMeters > before.longest.distanceMeters) add("최장 거리")
                if (best.quickestKilometer != null && before.quickestKilometer != null &&
                    best.quickestKilometer.durationMillis < before.quickestKilometer.durationMillis) add("1 km 구간")
                for ((km, time) in best.races) {
                    val old = before.races[km] ?: continue
                    if (time.durationMillis < old.durationMillis) add("첫 $km km")
                }
            }
            return PaceInsights(PaceTrace.from(run), deviation, awards)
        }
    }
}

/** Optional local journal fields. Zero is meaningful for pain and sleep. */
internal data class RunCondition(val effort: Int? = null, val sleepHalfHours: Int? = null,
    val fatigue: Int? = null, val pain: Int? = null, val mood: Int? = null) {
    fun encode() = listOf(effort, sleepHalfHours, fatigue, pain, mood).joinToString(",") { it?.toString().orEmpty() }
    companion object {
        fun decode(raw: String?): RunCondition {
            val parts = raw?.split(",") ?: return RunCondition()
            if (parts.size != 5) return RunCondition()
            fun read(i: Int, range: IntRange) = parts[i].toIntOrNull()?.takeIf { it in range }
            return RunCondition(read(0,1..10), read(1,0..48), read(2,1..5), read(3,0..10), read(4,1..5))
        }
    }
}
