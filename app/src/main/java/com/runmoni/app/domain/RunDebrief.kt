package com.runmoni.app.domain

import kotlin.math.abs
import kotlin.math.roundToInt

/** The button can be tapped early, or five minutes after the alert. Record exercise time at that tap. */
internal data class SupplyMark(val scheduled: Long, val actual: Long) {
    companion object {
        fun read(raw: String?) = raw.orEmpty().split(';').mapNotNull {
            val parts = it.split(':')
            val due = parts.firstOrNull()?.toLongOrNull() ?: return@mapNotNull null
            val time = parts.getOrNull(1)?.toLongOrNull() ?: return@mapNotNull null
            if (parts.size == 2 && due > 0 && time >= 0) SupplyMark(due, time) else null
        }
        fun changed(raw: String?, due: Long, actual: Long?): String {
            val next = read(raw).filterNot { it.scheduled == due }.toMutableList()
            if (actual != null && actual >= 0 && due > 0) next.add(SupplyMark(due, actual))
            return next.joinToString(";") { "${it.scheduled}:${it.actual}" }
        }
    }
}

internal data class ZoneReport(val meters: Double, val matched: Double, val millis: Long, val held: Long,
                               val tolerance: Int) {
    val distancePercent get() = (matched * 100 / meters).roundToInt()
    val timePercent get() = (held * 100.0 / millis).roundToInt()

    companion object {
        // Use the center of each observed edge. Do not interpolate through missing samples or segment breaks.
        fun from(run: RunRecord, trace: PaceTrace, coach: CoachConfig): ZoneReport? {
            if (coach.pace <= 0 || coach.custom || run.interval != null || run.interrupted ||
                run.watchSource != null || run.indoor != null) return null
            val tolerance = coach.tolerance.takeIf { it > 0 } ?: 3
            var meters = 0.0
            var matched = 0.0
            var millis = 0L
            var held = 0L
            var observed = 0L
            for (i in 1..trace.samples.lastIndex) {
                val a = trace.samples[i - 1]
                val b = trace.samples[i]
                if (a.point.segment != b.point.segment || b.point.sequence != a.point.sequence + 1) continue
                val dt = b.point.recordedAtMillis - a.point.recordedAtMillis
                val dm = b.meters - a.meters
                if (dt !in 1 until GpsSignalFreshness.STALE_AFTER_MILLIS || !dm.isFinite() || dm < 0) continue
                val fraction = if (!coach.progressive) .5f else run.goal?.progress(a.meters + dm/2, observed + dt/2)?.fraction
                    ?: ((a.meters + dm/2) / 5000).coerceIn(0.0,1.0).toFloat()
                observed += dt
                if (dm == 0.0) continue
                val target = coach.pace + (10 - 20 * fraction).roundToInt()
                meters += dm
                millis += dt
                if (abs((a.secondsPerKm + b.secondsPerKm) / 2.0 - target) <= tolerance) {
                    matched += dm
                    held += dt
                }
            }
            return if (meters < 100 || millis <= 0) null else ZoneReport(meters, matched, millis, held, tolerance)
        }
    }
}

/** Adjacent valid track points, one on each side of a break. The path between them is unknown. */
internal data class SignalBreak(val from: TrackPoint, val to: TrackPoint) {
    companion object {
        fun of(points: List<TrackPoint>): List<SignalBreak> = buildList {
            var prev: TrackPoint? = null
            for (p in points) {
                if (!p.validForMap()) continue
                val before = prev
                if (before != null && p.recordedAtMillis > before.recordedAtMillis &&
                    (before.segment != p.segment || before.sequence + 1 != p.sequence ||
                     p.recordedAtMillis - before.recordedAtMillis >= GpsSignalFreshness.STALE_AFTER_MILLIS)) {
                    add(SignalBreak(before, p))
                }
                prev = p
            }
        }
    }
}

internal data class EffortSample(val pace: Int, val rpe: Int, val degrees: Int?)
internal fun effortSample(record: RunRecord, condition: RunCondition, degrees: Int?): EffortSample? {
    if (record.interrupted || record.watchSource != null || record.distanceMeters < 400 ||
        !record.distanceMeters.isFinite() || record.activeDurationMillis <= 0) return null
    val seconds = (record.activeDurationMillis / record.distanceMeters).roundToInt()
    if (seconds !in 125..3600) return null
    return EffortSample(seconds, condition.effort ?: return null, degrees?.takeIf { it in -100..65 })
}

internal fun comparableEfforts(run: RunRecord, previous: List<RunRecord>,
                               sample: (RunRecord) -> EffortSample?): List<EffortSample> =
    previous.asSequence().filter {
        it.id != run.id && (it.indoor == null) == (run.indoor == null) &&
            it.finishedAtMillis in (run.startedAtMillis - 90 * 86_400_000L)..run.startedAtMillis &&
            it.startedAtMillis in 1 until it.finishedAtMillis &&
            abs(it.distanceMeters - run.distanceMeters) <= run.distanceMeters * .1
    }.distinctBy { it.id }.sortedByDescending { it.startedAtMillis }.mapNotNull(sample).take(30).toList()
