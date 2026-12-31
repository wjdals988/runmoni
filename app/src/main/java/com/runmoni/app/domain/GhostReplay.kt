package com.runmoni.app.domain

import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Both clocks use the SAME fraction of course length. Only the current course is drawn.
 * The older runner is projected onto it, never drawn from their original coordinates.
 */
internal class GhostReplay private constructor(
    val previous: RunRecord,
    private val now: Clock,
    private val past: Clock,
) {
    data class Frame(val currentMillis: Long, val previousMillis: Long, val previousFraction: Float) {
        val gapSeconds get() = ((previousMillis - currentMillis) / 1000.0).roundToLong()
        val leadLabel get() = when {
            gapSeconds > 0 -> "${gapSeconds}초 앞섬"
            gapSeconds < 0 -> "${-gapSeconds}초 뒤짐"
            else -> "나란히"
        }
    }

    fun frame(fraction: Float): Frame {
        val at = fraction.toDouble().coerceIn(0.0, 1.0)
        val clock = now.time(at)
        return Frame(clock.roundToLong(), past.time(at).roundToLong(), past.progress(clock).toFloat())
    }

    // Only use continuous visible tracks for map animation. Never animate through hidden locations.
    fun window(segments: List<List<TrackPoint>>): Window? {
        val line = segments.singleOrNull()?.takeIf { it.size >= 2 } ?: return null
        val measured = DoubleArray(line.size)
        val drawable = DoubleArray(line.size)
        for (i in line.indices) {
            val p = line[i]
            measured[i] = now.distances.getOrNull(p.sequence) ?: return null
            if (i == 0) continue
            val before = line[i-1]
            if (p.sequence <= before.sequence || p.segment != before.segment) return null
            drawable[i] = drawable[i-1] + RunEngine.haversineMeters(before.latitude,before.longitude,p.latitude,p.longitude)
        }
        val span = drawable.last()
        if (span <= 0 || !span.isFinite() || measured.last() <= measured.first()) return null
        for (i in drawable.indices) drawable[i] /= span
        return Window(measured, drawable)
    }

    /** The map follows the visible polyline, which can be longer than filtered distance.
     * Convert through the retained samples rather than stretching the entire course. */
    inner class Window(private val measured: DoubleArray, private val drawable: DoubleArray) {
        fun progress(visible: Float) = interpolate(visible.toDouble(), drawable, measured).toFloat()
        fun visible(full: Float): Float? = if (full in measured.first().toFloat()..measured.last().toFloat())
            interpolate(full.toDouble(), measured, drawable).toFloat() else null
        fun frameAt(visible: Float) = frame(progress(visible))
        val finish by lazy { frame(1f) }
        fun previousPosition(frame: Frame): Float? = visible(frame.previousFraction)
    }

    private class Clock(run: RunRecord) {
        private val points = run.points
        val distances = requireNotNull(CourseDistances.from(run))
        private val times = DoubleArray(points.size)
        init {
            val start = points.first().recordedAtMillis
            val span = points.last().recordedAtMillis - start
            for (i in 1..points.lastIndex) {
                times[i] = (points[i].recordedAtMillis - start).toDouble() / span * run.activeDurationMillis
            }
            val length = distances.last()
            for (i in distances.indices) distances[i] /= length
        }
        fun time(progress: Double) = interpolate(progress, distances, times)
        fun progress(time: Double) = interpolate(time, times, distances)
    }

    companion object {
        private fun interpolate(x: Double, keys: DoubleArray, values: DoubleArray): Double {
            if (x <= keys.first()) return values.first()
            if (x >= keys.last()) return values.last()
            val found = keys.binarySearch(x)
            if (found >= 0) return values[found]
            val i = -found - 1
            return values[i-1] + (values[i]-values[i-1]) * ((x-keys[i-1]) / (keys[i]-keys[i-1]))
        }

        suspend fun find(current: RunRecord, history: List<RunRecord>): GhostReplay? =
            candidates(current, history).firstOrNull()

        suspend fun candidates(current: RunRecord, history: List<RunRecord>): List<GhostReplay> {
            // No guessed clocks for paused, missing or interrupted runs.
            fun hasClock(run: RunRecord): Boolean {
                if (run.indoor != null || run.points.size < 2) return false
                val measured = run.points.last().recordedAtMillis - run.points.first().recordedAtMillis
                return abs(measured - run.activeDurationMillis) <= 15_000 &&
                    abs(run.finishedAtMillis - run.startedAtMillis - run.activeDurationMillis) <= 15_000
            }
            if (!hasClock(current)) return emptyList()
            val choices = SameCourseComparison.find(current, history.sortedByDescending { it.startedAtMillis }).dropLast(1).asReversed()
            val now by lazy { Clock(current) }
            return choices.mapNotNull { entry ->
                val prior = history.singleOrNull { it.id == entry.recordId }?.takeIf(::hasClock) ?: return@mapNotNull null
                GhostReplay(prior, now, Clock(prior))
            }
        }
    }
}
