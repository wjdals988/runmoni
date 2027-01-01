package com.runmoni.app.domain

import java.time.Instant
import java.time.ZoneId
import kotlin.math.*

/** Progress follows the chosen polyline, not the runner's odometer.
 * Two independent tests: proximity to ANY segment, and plausible motion along the route.
 * A crossing, reverse travel or a shortcut must not skip ahead to the finish. */
internal class CourseFollower(private val route: TurnRoute) {
    private var lastTime = Long.MIN_VALUE
    private var lastSegment = -1
    private var streak = 0
    private var since = 0L
    private var reverseSince = 0L
    private var reverseSamples = 0
    private var reverseStart = 0.0
    private var lastProjection = 0.0
    private var along = 0.0
    private var atDistance = 0.0

    data class State(val mode: Int = WAITING, val meters: Int = 0) {
        companion object {
            const val WAITING = 0
            const val FOLLOWING = 1
            const val OUTSIDE = 2
            const val FINISHED = 3
            const val BACKWARD = 4
        }
    }

    fun observe(run: ActiveRun, now: Long, old: State): State {
        if (old.mode == State.FINISHED) return old
        val fix = run.points.lastOrNull()
        if (!usable(run,now) || fix == null) { streak = 0; reverseSamples = 0; return old }
        if (fix.recordedAtMillis <= lastTime) return old
        if (lastTime == Long.MIN_VALUE) {
            along = old.meters.toDouble()
            atDistance = run.distanceMeters
        }
        if (lastSegment != fix.segment || fix.recordedAtMillis - lastTime > 15000L) { streak = 0; reverseSamples = 0 }
        lastTime = fix.recordedAtMillis
        lastSegment = fix.segment
        if (old.mode == State.WAITING) {
            if (TurnRoute.gap(fix,route.points.first()) > 35) return old
            atDistance = run.distanceMeters
            return State(State.FOLLOWING)
        }

        // An equirectangular projection about the fix is accurate at these short distances.
        // Normalize each longitude against the previous vertex at the date line.
        val scale = 111195.0 * cos(Math.toRadians(fix.latitude))
        fun dx(d: Double) = (d - round(d/360)*360) * scale
        var x = dx(route.points.first().longitude - fix.longitude)
        var y = (route.points.first().latitude - fix.latitude) * 111195.0
        var separation = Double.POSITIVE_INFINITY
        var best = Double.POSITIVE_INFINITY
        var candidate = along
        var nearest = along
        var low = Double.POSITIVE_INFINITY
        var high = Double.NEGATIVE_INFINITY
        val reach = max(0.0,run.distanceMeters - atDistance)
        for (i in 1..route.points.lastIndex) {
            val p = route.points[i]
            val vx = dx(p.longitude - route.points[i-1].longitude)
            val nextY = (p.latitude - fix.latitude)*111195.0
            val vy = nextY - y
            val t = (-(x*vx+y*vy) / max(1e-9,vx*vx+vy*vy)).coerceIn(0.0,1.0)
            val a = x + t*vx
            val b = y + t*vy
            val dist = sqrt(a*a+b*b)
            val m = route.progress[i-1] + t * (route.progress[i] - route.progress[i-1])
            if (dist < separation) { separation = dist; nearest = m }
            if (dist < 25) { low=min(low,m); high=max(high,m) }
            if (m in (along-20)..(along+reach*1.35+35)) {
                val score = dist + .12 * abs(m-along)
                if (dist < 26 && score < best) {
                    best = score
                    candidate = m
                }
            }
            x += vx
            y = nextY
        }
        val outside = old.mode == State.OUTSIDE
        val transition = if (outside) separation < 24 else separation > 50
        if (!transition) streak = 0
        else if (streak++ == 0) since = lastTime
        if (streak >= 3 && lastTime-since >= 8000) {
            streak = 0
            return old.copy(mode = if (outside) State.FOLLOWING else State.OUTSIDE)
        }
        // Ambiguous crossings and doubled-back courses can legitimately have two projections.
        val clear = !outside && separation<=15 && high-low<=60 && fix.accuracyMeters<=12f
        if(old.mode==State.BACKWARD && clear && nearest>=along-15)
            return old.copy(mode=State.FOLLOWING)
        if(clear && nearest<along-15 && old.mode==State.FOLLOWING) {
            if(reverseSamples==0 || nearest>lastProjection+8) {
                reverseSince=lastTime
                reverseStart=nearest
                reverseSamples=0
            }
            lastProjection=nearest
            reverseSamples++
            if(reverseSamples>=4 && lastTime-reverseSince>=15000L && reverseStart-nearest>=40 &&
                along-nearest>=65 && reach>=60) {
                reverseSamples=0
                return old.copy(mode=State.BACKWARD)
            }
        } else reverseSamples=0
        if (outside || !best.isFinite()) return old
        if (candidate > along) {
            along = candidate
            atDistance = run.distanceMeters
        }
        val finish = route.progress.last() - along <= 12 && TurnRoute.gap(fix,route.points.last()) <= 18
        return if (finish) State(State.FINISHED, route.progress.last().roundToInt())
            else State(State.FOLLOWING,along.roundToInt())
    }

    companion object {
        fun usable(run: ActiveRun, now: Long) = run.phase == RunPhase.RUNNING &&
            TurnLogic.reliable(run,now) && (run.accuracyMeters ?: Float.MAX_VALUE) <= 20f &&
            run.points.last().let { it.validForMap() && it.accuracyMeters <= 20f }
    }
}

/** Absolute compass bearing from the latest fix, independent of the phone's orientation.
 * This gives no instruction to walk through obstacles or cross a road. */
internal fun homeBearing(run: ActiveRun, now: Long): String? {
    if (!CourseFollower.usable(run,now)) return null
    val home = run.points.firstOrNull()?.takeIf { it.validForMap() && it.accuracyMeters <= 20f } ?: return null
    val here = run.points.last()
    val meters = TurnRoute.gap(here,home)
    if (meters <= max(20f,home.accuracyMeters + here.accuracyMeters)) return "출발점 부근"
    val d = Math.toRadians(home.longitude - here.longitude)
    val lat = Math.toRadians(here.latitude)
    val dest = Math.toRadians(home.latitude)
    val angle = atan2(sin(d)*cos(dest),cos(lat)*sin(dest) - sin(lat)*cos(dest)*cos(d))
    val cardinal = listOf("북","북동","동","남동","남","남서","서","북서")[((angle * 4 / PI).roundToInt()+8)%8]
    return "출발점 $cardinal · 직선 ${TurnPlan.km(meters)}"
}

internal fun returnEstimate(run: ActiveRun, mark: TurnMark, tail: Int, now: Long): String? {
    if (!CourseFollower.usable(run,now) || mark.meters <= 0) return null
    val pace = TurnLogic.pace(run) ?: return null
    val left = mark.meters*2 + tail - run.distanceMeters
    if (left <= 0) return null
    val arrival = Instant.ofEpochMilli(now+(left * pace).toLong()).atZone(ZoneId.systemDefault())
    val next = if (arrival.toLocalDate() != Instant.ofEpochMilli(now).atZone(arrival.zone).toLocalDate()) "다음 날 " else ""
    return "${if (tail>0) "도착" else "복귀"} 예상 $next${arrival.toLocalTime().withSecond(0).withNano(0)} · 최근 페이스 기준"
}
