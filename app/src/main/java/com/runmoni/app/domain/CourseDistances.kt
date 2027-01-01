package com.runmoni.app.domain

import kotlin.math.abs

/**
 * Rebuild progress from the original measured fixes without storing another copy of the track.
 * Only called on continuous, validated routes. The same distance curve drives course matching
 * and both ghost clocks. A pause or an implausible edge must never be patched by interpolation.
 */
internal object CourseDistances {
    fun from(record: RunRecord, splitSegments: Boolean = false): DoubleArray? {
        val points = record.points
        if (points.size < 2 || !record.distanceMeters.isFinite() || record.distanceMeters <= 0.0) return null
        var engine = RunEngine()
        var offset = 0.0
        val corrected = DoubleArray(points.size)
        val raw = DoubleArray(points.size)
        var origin = 0
        for (i in points.indices) {
            val point = points[i]
            if (splitSegments && i > 0 && point.segment != points[i - 1].segment) {
                engine = RunEngine()
                origin = i
                offset = corrected[i - 1]
                corrected[i] = offset
                raw[i] = raw[i - 1]
            }
            engine.tick(point.recordedAtMillis, true)
            engine.addPoint(point)
            if (engine.segment != 0) return null
            if (i == origin) continue
            raw[i] = raw[i - 1] + distance(points[i - 1], point)
            corrected[i] = offset + engine.distanceMeters
            if (corrected[i] == corrected[origin]) continue
            // Use the same anchor and radial distance as the recorder's split crossing.
            // A backwards wobble must not let the clock count a boundary twice.
            for (j in i - 1 downTo maxOf(origin + 1, i - 20)) {
                corrected[j] = minOf(corrected[j + 1], corrected[origin] + distance(points[origin], points[j]))
            }
            origin = i
        }
        val correctedError = abs(corrected.last() - record.distanceMeters)
        val rawError = abs(raw.last() - record.distanceMeters)
        // Existing pre-filter recordings may follow the original polyline distance.
        // Preserve the old strict agreement threshold rather than scaling arbitrary tracks.
        val tolerance = maxOf(25.0, record.distanceMeters * 0.035)
        return when {
            corrected.last() > 0 && correctedError <= minOf(rawError, tolerance) -> corrected
            raw.last() > 0 && rawError <= tolerance -> raw
            else -> null
        }
    }

    private fun distance(a: TrackPoint, b: TrackPoint) =
        RunEngine.haversineMeters(a.latitude, a.longitude, b.latitude, b.longitude)
}
