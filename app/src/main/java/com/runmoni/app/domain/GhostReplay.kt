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
        val from = now.distances.getOrNull(line.first().sequence) ?: return null
        val to = now.distances.getOrNull(line.last().sequence) ?: return null
        return if (to > from) Window(from.toFloat(), to.toFloat()) else null
    }

    inner class Window(private val from: Float, private val to: Float) {
        fun progress(visible: Float) = from + visible * (to - from)
        fun visible(full: Float): Float? = if (full in from..to) (full-from)/(to-from) else null
        fun frameAt(visible: Float) = frame(progress(visible))
        val finish by lazy { frame(1f) }
        fun previousPosition(frame: Frame): Float? = frame.previousFraction.takeIf { it in from..to }?.let {
            (it - from) / (to - from)
        }
    }

    private class Clock(run: RunRecord) {
        private val points = run.points
        val distances = DoubleArray(points.size)
        private val times = DoubleArray(points.size)
        init {
            val start = points.first().recordedAtMillis
            val span = points.last().recordedAtMillis - start
            for (i in 1..points.lastIndex) {
                val a = points[i-1]
                val b = points[i]
                distances[i] = distances[i-1] + RunEngine.haversineMeters(a.latitude, a.longitude, b.latitude, b.longitude)
                times[i] = (b.recordedAtMillis - start).toDouble() / span * run.activeDurationMillis
            }
            val length = distances.last()
            for (i in distances.indices) distances[i] /= length
        }
        fun time(progress: Double) = interpolate(progress, distances, times)
        fun progress(time: Double) = interpolate(time, times, distances)
        private fun interpolate(x: Double, keys: DoubleArray, values: DoubleArray): Double {
            if (x <= keys.first()) return values.first()
            if (x >= keys.last()) return values.last()
            val found = keys.binarySearch(x)
            if (found >= 0) return values[found]
            val i = -found - 1
            return values[i-1] + (values[i]-values[i-1]) * ((x-keys[i-1]) / (keys[i]-keys[i-1]))
        }
    }

    companion object {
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
