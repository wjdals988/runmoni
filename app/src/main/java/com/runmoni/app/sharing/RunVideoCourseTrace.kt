package com.runmoni.app.sharing

import android.graphics.Path
import com.runmoni.app.domain.RunShareRoute
import kotlin.math.hypot

/** Playback weight is illustrative. Only the sampled, recorded segments are painted. */
internal class RunVideoCourseTrace(route: RunShareRoute) {
    data class Position(val x: Float, val y: Float, val facingLeft: Boolean = false, val betweenSegments: Boolean = false)
    private data class Leg(val start: Position, val end: Position, val weight: Float, val gap: Boolean)
    private val segments = route.segments.map { segment ->
        segment.map { point -> courseProjection((point.x - .5f) * 850f, (point.y - .5f) * 850f) }
    }
    private val points = segments.flatten()
    private val left = points.minOf { it.x }
    private val right = points.maxOf { it.x }
    private val top = points.minOf { it.y }
    private val bottom = points.maxOf { it.y }
    val width = right - left
    val height = bottom - top
    val centerX = (left + right) / 2f
    val centerY = (top + bottom) / 2f
    val start = segments.first().first()
    private val legs: List<Leg>
    private val cumulative: FloatArray
    private val path = Path()

    init {
        val geometry = segments.sumOf { segment ->
            segment.zipWithNext().sumOf { (a, b) -> length(a, b).toDouble() }
        }.toFloat()
        val gapWeight = geometry * .08f / (segments.size - 1).coerceAtLeast(1)
        legs = buildList {
            for (index in segments.indices) {
                val segment = segments[index]
                if (index > 0) add(Leg(segments[index - 1].last(), segment.first(), gapWeight, gap = true))
                for ((a, b) in segment.zipWithNext()) {
                    val distance = length(a, b)
                    if (distance > 0f) add(Leg(a, b, distance, gap = false))
                }
            }
        }
        cumulative = FloatArray(legs.size + 1)
        legs.forEachIndexed { index, leg -> cumulative[index + 1] = cumulative[index] + leg.weight }
    }

    fun position(progress: Float): Position {
        val target = progress.coerceIn(0f, 1f) * cumulative.last()
        val index = legIndex(target)
        val leg = legs[index]
        val within = ((target - cumulative[index]) / leg.weight).coerceIn(0f, 1f)
        val t = if (leg.gap) within * within * (3f - 2f * within) else within
        return Position(leg.start.x + (leg.end.x - leg.start.x) * t, leg.start.y + (leg.end.y - leg.start.y) * t,
            facingLeft = leg.end.x < leg.start.x, betweenSegments = leg.gap)
    }

    fun pathThrough(progress: Float): Path {
        val target = progress.coerceIn(0f, 1f) * cumulative.last()
        val end = legIndex(target)
        path.rewind()
        var penUp = true
        for (index in 0..end) {
            val leg = legs[index]
            if (leg.gap) {
                penUp = true
                continue
            }
            if (penUp) path.moveTo(leg.start.x, leg.start.y)
            penUp = false
            if (index == end) {
                val within = ((target - cumulative[index]) / leg.weight).coerceIn(0f, 1f)
                path.lineTo(leg.start.x + (leg.end.x - leg.start.x) * within,
                    leg.start.y + (leg.end.y - leg.start.y) * within)
            } else path.lineTo(leg.end.x, leg.end.y)
        }
        return path
    }

    private fun legIndex(target: Float): Int {
        val index = cumulative.binarySearch(target)
        return (if (index < 0) -index - 2 else index).coerceIn(0, legs.lastIndex)
    }

    private fun length(a: Position, b: Position) = hypot(b.x - a.x, b.y - a.y)
}

internal fun courseProjection(x: Float, y: Float, height: Float = 0f): RunVideoCourseTrace.Position =
    RunVideoCourseTrace.Position(1024f + x * .91f - y * .50f, 1024f + x * .32f + y * .72f - height)
