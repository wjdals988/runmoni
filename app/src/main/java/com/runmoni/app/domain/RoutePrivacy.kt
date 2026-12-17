package com.runmoni.app.domain

/** No location index is persisted or sent to a server. Count a loop run once. */
internal object RoutePrivacy {
    const val DEFAULT = 200

    fun frequentPlaces(ends: List<Pair<String, TrackPoint>>): List<TrackPoint> {
        val usable = ends.filter { it.second.validForMap() }
        return usable.map { it.second }.filter { center ->
            usable.filter { distance(center, it.second) <= 100 }.map { it.first }.distinct().size >= 3
        }.distinctBy { it.latitude to it.longitude }
    }

    private fun distance(a: TrackPoint, b: TrackPoint) =
        RunEngine.haversineMeters(a.latitude, a.longitude, b.latitude, b.longitude)

    // Downsampling may replace a bend with a chord. Never draw the
    // simplified route if a chord could cut back through a private area.
    fun checkedSegments(points: List<TrackPoint>, radius: Int, frequent: List<TrackPoint>): List<List<TrackPoint>> {
        val safe = protect(points, radius, frequent)
        val sampled = RunShareRoute.videoSegments(safe)
        if (radius == 0 || safe.size <= 1024 || sampled.isEmpty()) return sampled
        val valid = points.filter { it.validForMap() }
        val centers = listOf(valid.minBy { it.sequence }, valid.maxBy { it.sequence }) + frequent
        return sampled.filter { segment ->
            segment.zipWithNext().none { (a,b) ->
                val length = distance(a,b)
                centers.any { distance(a,it) + distance(b,it) <= length + 2 * radius }
            }
        }
    }

    fun protect(points: List<TrackPoint>, radius: Int, frequent: List<TrackPoint>): List<TrackPoint> {
        require(radius in listOf(0, DEFAULT, 500, 1000))
        if (radius == 0 || points.isEmpty()) return points
        if (points.size > 100_000) return emptyList()
        val valid = points.filter { it.validForMap() }.sortedBy { it.sequence }
        if (valid.size < 2 || valid.zipWithNext().any { (a,b) -> a.sequence == b.sequence }) return emptyList()
        val centers = listOf(valid.first(), valid.last()) + frequent
        // Preserve gaps. Also break long chords crossing a protected circle
        // even if both recorded ends are outside it (triangle inequality).
        val result = ArrayList<TrackPoint>()
        var previous: TrackPoint? = null
        var segment = 0
        for (p in valid) {
            if (centers.any { distance(p,it) <= radius }) {
                previous = null
                continue
            }
            val last = previous
            val length = if (last == null) 0.0 else distance(last,p)
            if (last == null || last.segment != p.segment || p.sequence != last.sequence + 1 ||
                centers.any { distance(p,it) + distance(last,it) <= length + 2 * radius }) segment++
            result += p.copy(segment = segment)
            previous = p
        }
        return result
    }
}
