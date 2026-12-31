package com.runmoni.app.domain

internal data class RouteSignal(val excluded: Int, val longGaps: Int) {
    companion object {
        fun of(points: List<TrackPoint>): RouteSignal {
            var previous: TrackPoint? = null
            var gaps = 0
            val excluded = points.count { sample ->
                val invalid = !sample.validForMap()
                if (!invalid) {
                    val last = previous
                    if (last != null && sample.recordedAtMillis - last.recordedAtMillis > 60_000) gaps++
                    previous = sample
                }
                invalid
            }
            return RouteSignal(excluded,gaps)
        }
    }
}
