package com.runmoni.app.domain

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.math.abs
import kotlin.math.ceil

internal data class CoursePaceEntry(val recordId: String, val startedAtMillis: Long, val paceSeconds: Long)

/** Matches completed routes from the device's recorded GPS history. */
internal object SameCourseComparison {
    private const val MIN_DISTANCE_METERS = 400.0
    private const val MIN_POINTS = 18
    private const val MAX_POINTS = 20_000
    private const val MAX_HISTORY_ROWS = 120
    private const val MAX_TRACKS_CHECKED = 24
    private const val MAX_PAST_MATCHES = 4
    private const val MAX_ENDPOINT_OFFSET_METERS = 35.0
    private const val MAX_POINT_STEP_METERS = 80.0
    private const val MAX_AVERAGE_POINT_STEP_METERS = 30.0
    private const val MAX_PROGRESS_DRIFT_METERS = 28.0
    private const val MAX_ROUTE_OFFSET_METERS = 38.0
    // A persistent lateral shift can indicate an adjacent trail even with nearby endpoints.
    private const val MAX_AVERAGE_OFFSET_METERS = 7.5
    private const val NEAR_ROUTE_METERS = 22.0

    suspend fun find(current: RunRecord, priorRecordsNewestFirst: List<RunRecord>,
        includeBest: Boolean = false,
        resolve: suspend (RunRecord) -> RunRecord = { it }): List<CoursePaceEntry> {
        val reference = validatedTrack(current) ?: return emptyList()
        val seenIds = mutableSetOf(current.id)
        val matches = mutableListOf<CoursePaceEntry>()
        var tracksChecked = 0
        for (summary in priorRecordsNewestFirst.asSequence().take(MAX_HISTORY_ROWS)) {
            currentCoroutineContext().ensureActive()
            if (!seenIds.add(summary.id) || summary.finishedAtMillis > current.startedAtMillis || !summary.hasRoute) continue
            val maxLengthDifference = (maxOf(current.distanceMeters, summary.distanceMeters) * 0.04).coerceIn(30.0, 125.0)
            if (abs(summary.distanceMeters - current.distanceMeters) > maxLengthDifference) continue
            val candidate = resolve(summary)
            if (!eligible(candidate) ||
                !nearEndpoint(reference.points.first(), candidate.points.first()) ||
                !nearEndpoint(reference.points.last(), candidate.points.last())) continue

            tracksChecked++
            val track = validatedTrack(candidate)
            if (track != null && matchingShape(reference, track)) matches.add(candidate.paceEntry())
            if ((!includeBest && matches.size >= MAX_PAST_MATCHES) || tracksChecked >= MAX_TRACKS_CHECKED) break
        }
        if (matches.isEmpty()) return emptyList()
        // Keep the graph at four predecessors. The optional fifth record is a separate benchmark.
        val selected = matches.take(MAX_PAST_MATCHES).toMutableList()
        if (includeBest) matches.minBy { it.paceSeconds }.takeUnless { it in selected }?.let(selected::add)
        return selected.asReversed() + current.paceEntry()
    }

    private fun eligible(record: RunRecord): Boolean = record.id.isNotBlank() && !record.interrupted &&
        record.timingEvidence !in setOf("gap", "paused") &&
        record.startedAtMillis > 0 && record.finishedAtMillis > record.startedAtMillis &&
        record.distanceMeters.isFinite() && record.distanceMeters >= MIN_DISTANCE_METERS &&
        record.activeDurationMillis >= record.distanceMeters && record.points.size in MIN_POINTS..MAX_POINTS

    private fun nearEndpoint(reference: TrackPoint, candidate: TrackPoint): Boolean = candidate.validForMap() &&
        distance(reference.latitude, reference.longitude, candidate.latitude, candidate.longitude) <= MAX_ENDPOINT_OFFSET_METERS

    private fun validatedTrack(record: RunRecord): Track? {
        if (!eligible(record)) return null
        val points = record.points
        val first = points.first()
        val last = points.last()
        val edgeWindow = GpsSignalFreshness.STALE_AFTER_MILLIS * 3
        if (first.sequence != 0 || first.recordedAtMillis < record.startedAtMillis || last.recordedAtMillis > record.finishedAtMillis ||
            first.recordedAtMillis - record.startedAtMillis > edgeWindow || record.finishedAtMillis - last.recordedAtMillis > edgeWindow ||
            last.recordedAtMillis - first.recordedAtMillis < record.activeDurationMillis * 0.7) return null

        var totalRaw = 0.0
        var accurateCount = 0
        for ((index, point) in points.withIndex()) {
            if (!point.validForMap() || point.segment != first.segment || point.sequence != index) return null
            if (point.accuracyMeters <= 20f) accurateCount++
            if (index == 0) continue

            val before = points[index - 1]
            val gap = point.recordedAtMillis - before.recordedAtMillis
            if (gap <= 0 || gap >= GpsSignalFreshness.STALE_AFTER_MILLIS) return null
            val step = distance(before.latitude, before.longitude, point.latitude, point.longitude)
            if (step > MAX_POINT_STEP_METERS || step > 8.0 * gap / 1_000.0) return null
            totalRaw += step
        }
        if (accurateCount * 10 < points.size * 9 || totalRaw / (points.size - 1) > MAX_AVERAGE_POINT_STEP_METERS) return null
        return Track(points, CourseDistances.from(record) ?: return null)
    }

    private fun matchingShape(reference: Track, candidate: Track): Boolean {
        val samples = ceil(maxOf(reference.length, candidate.length) / 18.0).toInt().coerceIn(24, 480)
        // Both routes must cover each other's shape at the same course progress.
        // A small search window admits ordinary GPS jitter and slightly different starts.
        return follows(reference, candidate, samples) && follows(candidate, reference, samples)
    }

    private fun follows(route: Track, comparison: Track, samples: Int): Boolean {
        var totalOffset = 0.0
        var distantSamples = 0
        for (index in 0..samples) {
            val progress = index.toDouble() / samples
            val position = route.at(route.length * progress)
            val expected = comparison.length * progress
            var offset = position.distanceTo(comparison.at(expected))
            if (offset > 4.0) {
                for (step in -2..2) {
                    if (step == 0) continue
                    val adjusted = expected + step * MAX_PROGRESS_DRIFT_METERS / 2
                    offset = minOf(offset, position.distanceTo(comparison.at(adjusted)))
                }
            }
            if (offset > MAX_ROUTE_OFFSET_METERS) return false
            if (offset > NEAR_ROUTE_METERS) distantSamples++
            if (distantSamples * 10 > samples + 1) return false
            totalOffset += offset
        }
        return totalOffset / (samples + 1) <= MAX_AVERAGE_OFFSET_METERS
    }

    private fun RunRecord.paceEntry() = CoursePaceEntry(id, startedAtMillis, (activeDurationMillis / distanceMeters).toLong())

    private class Track(val points: List<TrackPoint>, private val cumulative: DoubleArray) {
        val length: Double get() = cumulative.last()

        fun at(distance: Double): Position {
            val target = distance.coerceIn(0.0, length)
            val index = cumulative.binarySearch(target)
            if (index >= 0) return Position(points[index].latitude, points[index].longitude)

            val after = -index - 1
            val before = after - 1
            val fraction = (target - cumulative[before]) / (cumulative[after] - cumulative[before])
            val start = points[before]
            val end = points[after]
            val longitudeStep = (end.longitude - start.longitude + 540) % 360 - 180
            return Position(start.latitude + (end.latitude - start.latitude) * fraction, start.longitude + longitudeStep * fraction)
        }
    }

    private data class Position(val latitude: Double, val longitude: Double) {
        fun distanceTo(other: Position): Double = distance(latitude, longitude, other.latitude, other.longitude)
    }

    private fun distance(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double =
        RunEngine.haversineMeters(lat1, lon1, lat2, lon2)
}
