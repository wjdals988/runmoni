package com.runmoni.app.domain

import java.time.*
import java.util.Locale
import kotlin.math.*

enum class TurnKind(val label: String) { DISTANCE("거리"), TIME("시간"), DEADLINE("귀가"), POINT("지점"), FOLLOW("정방향"), REVERSE("역방향") }

// Units are metres, active minutes, or minutes since local midnight. A route reference
// points into a local record or a device-only course file. Coordinates never go into intents or preferences.
data class TurnPlan @JvmOverloads constructor(
    val kind: TurnKind, val target: Int, val preview: Boolean = true,
    val source: String = "", val index: Int = -1, val tail: Int = 0,
    val margin: Int = 5, val lead:Int = 1,
    val arrivalMillis: Long = 0L,
) {
    val follows get() = kind == TurnKind.FOLLOW || kind == TurnKind.REVERSE
    val meters get() = (target - tail) / 2.0
    val summary get() = when (kind) {
        TurnKind.TIME -> "${target}분"
        TurnKind.DEADLINE -> "%02d:%02d 귀가".format(Locale.ROOT, target / 60, target % 60)
        TurnKind.POINT -> "${km(target.toDouble())} 지점"
        TurnKind.FOLLOW, TurnKind.REVERSE -> "${kind.label} · ${km(target.toDouble())}"
        else -> km(target.toDouble()) + if (tail > 0) " · 도착지 별도" else ""
    }
    fun valid() = lead in 1..3 && margin in 0..30 && source.length <= 128 && source.none { it == '|' } &&
        (if (follows || kind == TurnKind.POINT || tail != 0) source.isNotBlank() && index > 0
        else source.isEmpty() && index == -1) && (tail == 0 || kind == TurnKind.DISTANCE && tail >= 100) &&
        when (kind) {
            TurnKind.DISTANCE -> target in 500..200000 && target - tail >= 400
            TurnKind.TIME -> target in 4..720
            TurnKind.DEADLINE -> target in 0..1439
            TurnKind.POINT -> target in 200..100000
            TurnKind.FOLLOW, TurnKind.REVERSE -> target in 100..200000
        }
    fun encode() = listOf(kind.name,target,preview,source,index,tail,margin,lead).joinToString("|") +
        if (arrivalMillis != 0L) "|$arrivalMillis" else ""

    // A saved clock without a confirmed date (including older favourites) must be reviewed.
    fun ready(now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): Boolean {
        if (kind != TurnKind.DEADLINE) return kind != TurnKind.POINT || !preview || target >= lead*100 + 40
        if (arrivalMillis <= now || arrivalMillis - now !in (margin+1)*60000L+1..(49*3600000L)) return false
        val arrival = Instant.ofEpochMilli(arrivalMillis).atZone(zone)
        return arrival.toLocalTime().toSecondOfDay()/60 == target
    }
    // Planning preview only. Recording uses the explicitly accepted arrivalMillis.
    fun deadline(start: Long, zone: ZoneId = ZoneId.systemDefault()): Long {
        if (arrivalMillis != 0L) return arrivalMillis
        val now = Instant.ofEpochMilli(start).atZone(zone)
        val end = now.toLocalDate().atTime(target / 60, target % 60).atZone(zone)
        return (if (end > now) end else end.plusDays(1)).toInstant().toEpochMilli()
    }
    companion object {
        fun km(meters: Double) = "%.2f km".format(Locale.ROOT,meters / 1000)
        fun decode(raw: String?): TurnPlan? = runCatching {
            val f = raw!!.split('|')
            require(f.size in 7..9)
            TurnPlan(TurnKind.valueOf(f[0]),f[1].toInt(),f[2].toBooleanStrict(),f[3],f[4].toInt(),
                f[5].toInt(),f[6].toInt(),f.getOrNull(7)?.toInt() ?: 1,f.getOrNull(8)?.toLong() ?: 0L).takeIf { it.valid() }
        }.getOrNull()
    }
}

data class TurnMark(val meters: Double, val millis: Long)
data class TurnStatus(val stage: Int, val compact: String, val detail: String, val fraction: Float)
data class TurnCue(val speech: String, val main: Boolean)

internal class TurnRoute private constructor(val record: RunRecord, val progress: DoubleArray) {
    val points get() = record.points
    val follower by lazy { CourseFollower(this) }
    fun forDirection(reverse: Boolean): TurnRoute {
        if (!reverse) return this
        val reversed = points.asReversed().mapIndexed { i, p ->
            p.copy(sequence = i, recordedAtMillis = i.toLong())
        }
        return TurnRoute(record.copy(points = reversed),
            DoubleArray(progress.size) { progress.last() - progress[progress.lastIndex - it] })
    }
    fun accepts(plan: TurnPlan) = record.id == plan.source &&
        (!plan.follows || plan.index == points.lastIndex) &&
        progress.getOrNull(plan.index)?.roundToInt() == (if (plan.tail > 0) plan.tail else plan.target)

    // Consecutive increasing matches to a small part of the selected track. Reject
    // ambiguous crossings, poor fixes, reverse travel and jumps across segments.
    fun approach(run: ActiveRun, plan: TurnPlan): Double? {
        val recent = run.points.takeLast(24)
        val last = recent.lastOrNull() ?: return null
        val leadMeters = if (plan.preview) plan.lead * 100.0 else 0.0
        val tolerance = max(175.0,plan.target * .08)
        if (run.distanceMeters !in (plan.target-leadMeters-tolerance)..(plan.target+tolerance)) return null
        val left = progress.binarySearch(plan.target - leadMeters - 210.0).let { if (it < 0) -it - 1 else it }
        var closest = Double.POSITIVE_INFINITY
        var count = 0
        for (p in recent.asReversed()) {
            if (p.segment != last.segment || p.accuracyMeters !in 0f..15f || last.recordedAtMillis - p.recordedAtMillis > 35_000L) break
            var match = -1
            var best = 13.0
            for (i in left..min(points.lastIndex,plan.index + 15)) {
                val d = gap(points[i],p)
                if (d < best) { best = d; match = i }
            }
            if (match < 0) return null
            val at = progress[match]
            if (closest.isInfinite()) {
                closest = at
                if (points.indices.any { abs(progress[it] - at) > 45 && gap(points[it], p) < 16 }) return null
            }
            if (at > closest + 4) return null
            if (++count >= 3 && closest - at >= 16) return plan.target - closest
        }
        return null
    }

    companion object {
        // Planned vertices have no GPS sampling clock. Never treat them as recorded fixes.
        fun planned(id: String, vertices: List<TrackPoint>): TurnRoute? {
            if (vertices.size !in 2..MAX_VERTICES || vertices.any {
                    !it.validForMap() || abs(it.latitude) > Mercator.MAX_LATITUDE || it.segment != 0
                }) return null
            val lengths = DoubleArray(vertices.size)
            for (i in 1..vertices.lastIndex) {
                val delta = gap(vertices[i-1], vertices[i])
                if (!delta.isFinite() || delta > 5000.0) return null
                lengths[i] = lengths[i-1] + delta
            }
            if (lengths.last() !in 100.0..200000.0) return null
            val line = vertices.mapIndexed { i,p -> p.copy(sequence = i, recordedAtMillis = i.toLong()) }
            return TurnRoute(RunRecord(id, 0L, distanceMeters = lengths.last(), points = line), lengths)
        }
        const val MAX_VERTICES = 12000
        fun gap(a: TrackPoint,b: TrackPoint) = RunEngine.haversineMeters(a.latitude,a.longitude,b.latitude,b.longitude)
        fun from(record: RunRecord): TurnRoute? {
            if (record.interrupted || record.indoor != null || record.points.size < 3 ||
                record.points.any { it.segment != 0 || it.accuracyMeters !in 0f..30f }) return null
            return CourseDistances.from(record)?.let { TurnRoute(record,it) }
        }
    }
}

internal object TurnLogic {
    fun reliable(run: ActiveRun, now: Long) = !run.alternativeFix &&
        (run.accuracyMeters ?: Float.MAX_VALUE) in 0f..30f &&
        run.points.lastOrNull()?.let { now - it.recordedAtMillis in -1000L..15000L && it.accuracyMeters in 0f..30f } == true

    // Robust moving pace from a recent continuous window. Ignore stationary and sparse tracks.
    fun pace(run: ActiveRun): Double? {
        val last = run.points.lastOrNull() ?: return null
        val samples = mutableListOf<Double>()
        var to = last
        for (p in run.points.asReversed()) {
            if (p.segment != last.segment || last.recordedAtMillis - p.recordedAtMillis > 180000L) break
            val elapsed = to.recordedAtMillis - p.recordedAtMillis
            if (elapsed < 15000L) continue
            val rate = elapsed / TurnRoute.gap(p,to)
            if (rate in 140.0..1050.0 && elapsed <= 30000L) samples.add(rate)
            to = p
        }
        if (samples.size < 3) return null
        val median = samples.sorted()[samples.size/2]
        return median.takeIf { samples.count { abs(it-median) < median*.3 } >= max(3,samples.size*2/3) }
    }

    fun status(plan: TurnPlan, run: ActiveRun, sent: Int, mark: TurnMark?, now: Long, end: Long,
        routeState: Int = 0, approach: Double? = null): TurnStatus {
        val meters = run.distanceMeters
        val km = TurnPlan::km
        if (mark != null) {
            val left = 2 * mark.meters - meters
            val tail = plan.tail.takeIf { routeState == 1 } ?: 0
            val total = km(2*mark.meters+tail)
            val estimate = returnEstimate(run,mark,tail,now)
            val detail = listOfNotNull("같은 길 기준 예상 $total · 직접 종료",estimate).joinToString(" · ")
            return TurnStatus(3,when {
                left > 0 -> "복귀 약 ${km(left)}"
                tail > 0 -> "도착지까지 약 ${km(max(0.0,left+tail))}"
                else -> "왕복 거리 도달"
            },detail,(1-(left+tail)/max(1.0,mark.meters+tail)).toFloat().coerceIn(0f,1f))
        }
        if (sent >= 2) return TurnStatus(2,"반환 시점 도달","안전한 곳에서 돌아가세요",1f)
        fun waitFor(hint: String) = TurnStatus(-1,"반환 안내 대기",hint,0f)
        if (plan.kind != TurnKind.TIME && !reliable(run,now)) return waitFor("위치 신호 확인 중 · 운동 시간은 별도 기록")
        if (plan.source.isNotEmpty() && routeState != 1) return waitFor(when(routeState) {
            -2 -> "저장 코스와 출발점이 달라요"
            -1 -> "저장 경로를 확인할 수 없어요"
            else -> "코스 출발점 확인 중"
        })
        val remaining: Double
        val preview: Int
        val fraction: Double
        val detail: String
        val time = plan.kind == TurnKind.TIME || plan.kind == TurnKind.DEADLINE
        when(plan.kind) {
            TurnKind.TIME -> {
                val half = plan.target * 30.0
                remaining = half - run.activeDurationMillis / 1000.0
                preview = 60*plan.lead
                fraction = 1 - remaining/half
                detail = "운동 ${plan.target}분 · 정지 시간 제외"
            }
            TurnKind.DEADLINE -> {
                val rate = pace(run) ?: return waitFor("최근 페이스 확인 중 · ${plan.summary}")
                val budget = end - now - plan.margin*60000L
                remaining = (budget - meters*rate) / 2000
                preview = 60*plan.lead
                fraction = 1 - remaining / max(1.0,(end-run.startedAtMillis)/2000.0)
                val eta = Instant.ofEpochMilli(now+(meters*rate).toLong()).atZone(ZoneId.systemDefault()).toLocalTime()
                detail = "지금 복귀 시 약 ${eta.withSecond(0).withNano(0)} · 여유 ${plan.margin}분"
            }
            else -> {
                remaining = if (plan.kind == TurnKind.POINT) {
                    (approach ?: return waitFor("저장 경로와 진행 방향을 확인해요")) - 6
                } else plan.meters - meters
                preview = 100*plan.lead
                fraction = 1 - remaining / (if (plan.kind == TurnKind.POINT) plan.target.toDouble() else plan.meters)
                detail = if (plan.kind == TurnKind.POINT) "저장 지점 근처 · 진행 방향 확인" else "${km(plan.meters)}에서 반환 · 총 ${plan.summary}"
            }
        }
        if (remaining <= 0) return status(plan,run,2,null,now,end)
        val label = if (time) "%d:%02d".format(Locale.ROOT,ceil(remaining).toInt()/60,ceil(remaining).toInt()%60)
            else if (remaining < 1000) "${ceil(remaining).toInt()} m" else km(remaining)
        return TurnStatus(if (remaining <= preview && plan.preview) 1 else 0,"반환까지 $label",detail,fraction.toFloat().coerceIn(0f,1f))
    }

    fun cue(status: TurnStatus, sent: Int, running: Boolean): TurnCue? {
        if (!running || status.stage <= sent || status.stage !in 1..2) return null
        return if (status.stage == 2) TurnCue("반환 시점이에요. 안전한 곳에서 돌아가세요.",true)
        else TurnCue("곧 반환 시점이에요.",false)
    }
}
