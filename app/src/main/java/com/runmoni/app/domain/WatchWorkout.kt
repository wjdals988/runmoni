package com.runmoni.app.domain

/** Only a summary is retained. The external exercise identifier never leaves this device. */
internal data class WatchWorkout(val id: String, val start: Long, val finish: Long, val meters: Double?, val treadmill: Boolean) {
    val elapsed get() = finish - start
    fun valid(now: Long) = id.startsWith("hc-") && id.length in 4..100 && start > 0 && finish in (start + 1000)..now &&
        elapsed in 1000..86_400_000 && (meters == null || meters.isFinite() && meters > 0 && meters <= elapsed * .008)
    fun overlaps(otherStart: Long, otherEnd: Long): Boolean {
        return sessionsOverlap(start, finish, otherStart, otherEnd)
    }
}

internal fun sessionsOverlap(start: Long, finish: Long, otherStart: Long, otherEnd: Long): Boolean {
    val window = minOf(finish, otherEnd) - maxOf(start, otherStart)
    val shorter = minOf(finish - start, otherEnd - otherStart)
    return shorter > 0 && window > 0 && window.toDouble() / shorter >= .8
}

enum class OverlapChoice { KEEP_EXISTING, KEEP_INCOMING, SEPARATE }
data class OverlapDecision(val peer: String, val start: Long, val end: Long, val duration: Long, val meters: Double,
    val choice: OverlapChoice, val additional: Set<String> = emptySet()) {
    fun matches(id: String, from: Long, to: Long, millis: Long, distance: Double) =
        peer == id && start == from && end == to && duration == millis && meters == distance
}
