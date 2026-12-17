package com.runmoni.app.domain

/** Canvas fractions only. No absolute coordinates, timestamps, map data or endpoints. */
data class RunShareRoutePoint(val x: Float, val y: Float)

class RunShareRoute private constructor(val segments: List<List<RunShareRoutePoint>>) {
    companion object {
        private const val MaxSourcePoints = 100_000
        private const val MaxDrawingPoints = 1_024

        fun from(points: List<TrackPoint>): RunShareRoute? =
            sample(points) { _, fraction -> fraction }.takeIf { it.isNotEmpty() }?.let(::RunShareRoute)

        internal fun outlineOf(segments: List<List<TrackPoint>>): RunShareRoute? {
            // The protected segments are already sampled and split. Normalize
            // those exact lines without reapplying the raw GPS gap heuristic.
            val projected = segments.map { segment -> segment.map { p ->
                RouteMapPoint(p,Mercator.x(p.longitude),Mercator.y(p.latitude))
            } }
            val xs = projected.flatten().map { it.x }.distinct().sorted()
            if (xs.isEmpty()) return null
            val origin = xs.indices.maxBy { i -> (if (i == xs.lastIndex) xs.first()+1 else xs[i+1]) - xs[i] }
            val left = xs[(origin+1)%xs.size]
            val wrapped = projected.map { line -> line.map { if (it.x < left) it.copy(x=it.x+1) else it } }
            return normalize(wrapped) { _,fraction -> fraction }.takeIf { it.isNotEmpty() }?.let(::RunShareRoute)
        }

        /** Only the map video needs geographical samples. Photo shares keep fractions only. */
        internal fun videoSegments(points: List<TrackPoint>): List<List<TrackPoint>> =
            sample(points) { source, _ -> source.point }

        private fun <T> sample(points: List<TrackPoint>, select: (RouteMapPoint, RunShareRoutePoint) -> T): List<List<T>> {
            if (points.size !in 2..MaxSourcePoints) return emptyList()
            val runs = buildList<List<RouteMapPoint>> {
                for (segment in RouteGeometry.from(points).segments) {
                    fun addIfDrawable(start: Int, end: Int) {
                        if (end - start >= 2) {
                            val part = segment.subList(start, end)
                            val first = part.first()
                            if (part.any { it.x != first.x || it.y != first.y }) add(part)
                        }
                    }
                    var start = 0
                    for (index in 1 until segment.size) {
                        if (!canConnect(segment[index - 1].point, segment[index].point)) {
                            addIfDrawable(start, index)
                            start = index
                        }
                    }
                    addIfDrawable(start, segment.size)
                }
            }
            return normalize(runs,select)
        }

        private fun <T> normalize(runs: List<List<RouteMapPoint>>, select: (RouteMapPoint, RunShareRoutePoint) -> T): List<List<T>> {
            val baseCounts = runs.map { minOf(3, it.size) }
            val base = baseCounts.sum()
            if (runs.isEmpty() || base > MaxDrawingPoints) return emptyList()

            var minX = Double.POSITIVE_INFINITY
            var maxX = Double.NEGATIVE_INFINITY
            var minY = Double.POSITIVE_INFINITY
            var maxY = Double.NEGATIVE_INFINITY
            for (segment in runs) for (point in segment) {
                minX = minOf(minX, point.x)
                maxX = maxOf(maxX, point.x)
                minY = minOf(minY, point.y)
                maxY = maxOf(maxY, point.y)
            }
            val span = maxOf(maxX - minX, maxY - minY)
            if (!span.isFinite() || span <= 0.0) return emptyList()
            val centerX = (minX + maxX) / 2
            val centerY = (minY + maxY) / 2
            val extras = runs.sumOf { it.size.toLong() } - base
            val budget = MaxDrawingPoints - base
            fun normalizedPoint(point: RouteMapPoint) = RunShareRoutePoint(
                (.5 + (point.x - centerX) / span).toFloat().coerceIn(0f, 1f),
                (.5 + (point.y - centerY) / span).toFloat().coerceIn(0f, 1f),
            )
            return runs.mapIndexedNotNull { index, segment ->
                val minimum = baseCounts[index]
                val count = if (extras <= budget) segment.size
                    else minimum + (budget.toLong() * (segment.size - minimum) / extras).toInt()
                val samples = MutableList(count) { sample ->
                    segment[(sample.toLong() * segment.lastIndex / (count - 1)).toInt()]
                }
                val start = normalizedPoint(samples.first())
                if (samples.none { normalizedPoint(it) != start }) {
                    // Uniform samples of a closed loop can all land on its start.
                    if (count < 3) return@mapIndexedNotNull null
                    samples[count / 2] = segment.firstOrNull { normalizedPoint(it) != start }
                        ?: return@mapIndexedNotNull null
                }
                samples.map { select(it, normalizedPoint(it)) }
            }
        }

        private fun canConnect(before: TrackPoint, after: TrackPoint): Boolean {
            if (before.recordedAtMillis <= 0 || after.recordedAtMillis <= before.recordedAtMillis) return false
            val elapsed = after.recordedAtMillis - before.recordedAtMillis
            if (elapsed > 60_000L) return false
            val distance = RunEngine.haversineMeters(before.latitude, before.longitude, after.latitude, after.longitude)
            return distance <= 8.0 * elapsed / 1_000
        }
    }
}
