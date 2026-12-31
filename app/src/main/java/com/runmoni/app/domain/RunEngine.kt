package com.runmoni.app.domain

import kotlin.math.*

/** Deterministic distance/time kernel. Network and audio cannot alter this state. */
class RunEngine {
    var distanceMeters: Double = 0.0; private set
    var activeDurationMillis: Long = 0; private set
    var segment: Int = 0; private set
    private var lastPoint: TrackPoint? = null
    private var lastClockMillis: Long? = null
    private val recent = ArrayDeque<Pair<Double, Long>>()
    // A stationary fix can wander several metres. Keep raw consecutive edges
    // for validation and lap anchors, but only count net progress out of a small
    // accuracy-bounded neighbourhood. Never bridge a pause or signal break.
    private var distanceAnchor: TrackPoint? = null
    private val pendingEdges = ArrayDeque<TrackPoint>()
    val splits = mutableListOf<KmSplit>()
    internal val lapAnchors = mutableListOf<RunLapAnchor>()
    private var previousSplitTime = 0L

    fun restore(distance: Double, active: Long, lastSegment: Int, restoredSplits: List<KmSplit>,
        restoredAnchors: List<RunLapAnchor> = emptyList()) {
        distanceMeters = distance
        activeDurationMillis = active
        segment = lastSegment + 1
        splits.clear(); splits.addAll(restoredSplits)
        lapAnchors.clear(); lapAnchors.addAll(restoredAnchors)
        previousSplitTime = splits.sumOf { it.durationMillis }
        lastPoint = null; distanceAnchor = null; pendingEdges.clear(); lastClockMillis = null; recent.clear()
    }

    fun tick(monotonicMillis: Long, running: Boolean) {
        lastClockMillis?.let { before ->
            // This clock belongs to one live session. Screen-off scheduling delays
            // still count; restore() clears the clock to exclude process downtime.
            val delta = monotonicMillis - before
            if (running && delta > 0) activeDurationMillis += delta
        }
        lastClockMillis = monotonicMillis
    }

    fun breakSegment() { segment++; lastPoint = null; distanceAnchor = null; pendingEdges.clear(); recent.clear() }

    fun addPoint(raw: TrackPoint): TrackPoint {
        val point = raw.copy(segment = segment)
        val before = lastPoint
        val accurate = point.accuracyMeters.isFinite() && point.accuracyMeters in 0f..30f &&
            point.latitude.isFinite() && point.longitude.isFinite() &&
            point.latitude in -90.0..90.0 && point.longitude in -180.0..180.0
        if (!accurate) { breakSegment(); return point }
        if (lapAnchors.isEmpty() && distanceMeters == 0.0 && splits.isEmpty())
            lapAnchors += RunLapAnchor(0, point.sequence, point.sequence, 0.0)
        if (before != null) {
            val deltaMillis = point.recordedAtMillis - before.recordedAtMillis
            if (deltaMillis <= 0 || deltaMillis > 60_000) {
                breakSegment(); lastPoint = point.copy(segment = segment)
                return lastPoint!!
            }
            val edge = haversineMeters(before.latitude, before.longitude, point.latitude, point.longitude)
            if (edge / (deltaMillis / 1000.0) > 8.0) {
                breakSegment(); lastPoint = point.copy(segment = segment); return lastPoint!!
            }
            val origin = distanceAnchor ?: before
            pendingEdges.addLast(before)
            if (pendingEdges.size > 20) pendingEdges.removeFirst()
            val movement = haversineMeters(origin.latitude, origin.longitude, point.latitude, point.longitude)
            val radius = (min(origin.accuracyMeters, point.accuracyMeters) * .52).coerceIn(2.0, 4.1)
            val delta = if (movement > radius) movement else 0.0
            val beforeDistance = distanceMeters
            distanceMeters += delta
            // Distribute a confirmed displacement over its actual sample times.
            // Otherwise walking pace oscillates at the confirmation threshold.
            recent.addLast(0.0 to deltaMillis)
            if (delta > 0.0) {
                val first = (recent.size - pendingEdges.size).coerceAtLeast(0)
                val millis = (first until recent.size).sumOf { recent[it].second }
                for (i in first until recent.size) {
                    val span = recent[i].second
                    recent[i] = delta * span / millis to span
                }
            }
            while (recent.size > 10) recent.removeFirst()
            while ((splits.size + 1) * 1000.0 <= distanceMeters) {
                val boundary = (splits.size + 1) * 1000.0
                val fraction = if (delta > 0) ((boundary - beforeDistance) / delta).coerceIn(0.0, 1.0) else 1.0
                // Locate the edge which crossed this boundary. If a long
                // stationary spell evicted older samples, use the oldest retained edge.
                val crossing = boundary - beforeDistance
                fun fromStart(p: TrackPoint) = haversineMeters(origin.latitude, origin.longitude, p.latitude, p.longitude)
                val start = pendingEdges.lastOrNull { fromStart(it) < crossing } ?: pendingEdges.first()
                val end = pendingEdges.getOrNull(pendingEdges.indexOf(start) + 1) ?: point
                val span = fromStart(end) - fromStart(start)
                val position = if (span > 0) ((crossing - fromStart(start)) / span).coerceIn(0.0, 1.0) else fraction
                val since = (point.recordedAtMillis - end.recordedAtMillis) +
                    (end.recordedAtMillis - start.recordedAtMillis) * (1.0 - position)
                val atTime = (activeDurationMillis - since).toLong().coerceAtLeast(previousSplitTime)
                splits += KmSplit(splits.size + 1, atTime - previousSplitTime)
                val anchor = RunLapAnchor(splits.size, start.sequence, end.sequence, position)
                if (anchor.valid()) lapAnchors += anchor
                previousSplitTime = atTime
            }
            if (delta > 0) { distanceAnchor = point; pendingEdges.clear() }
        }
        if (distanceAnchor == null) distanceAnchor = before ?: point
        lastPoint = point
        return point
    }

    fun currentPaceSecondsPerKm(): Int? {
        val distance = recent.sumOf { it.first }
        val millis = recent.sumOf { it.second }
        return if (distance >= 5 && millis > 0) ((millis / 1000.0) / distance * 1000).roundToInt().coerceIn(60, 3600) else null
    }

    /** Recent accepted route distance / fix time, not the GPS provider's raw speed. */
    fun currentSpeedMetersPerSecond(): Double? {
        val millis = recent.sumOf { it.second }
        val distance = recent.sumOf { it.first }
        return if (millis > 0) (distance / (millis / 1000.0)).takeIf { it.isFinite() && it >= 0 } else null
    }

    companion object {
        fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val radians = Math.PI / 180.0
            val a = sin((lat2-lat1)*radians/2).pow(2) + cos(lat1*radians)*cos(lat2*radians)*sin((lon2-lon1)*radians/2).pow(2)
            return 6_371_000.0 * 2 * atan2(sqrt(a.coerceIn(0.0, 1.0)), sqrt((1-a).coerceIn(0.0, 1.0)))
        }
        fun averagePaceSecondsPerKm(distanceMeters: Double, activeMillis: Long): Int? =
            if (distanceMeters > 0) (activeMillis / distanceMeters).roundToInt() else null
    }
}
