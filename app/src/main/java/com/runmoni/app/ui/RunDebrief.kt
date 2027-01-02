package com.runmoni.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.runmoni.app.data.TrainingJournal
import com.runmoni.app.data.coach
import com.runmoni.app.domain.*
import java.util.Locale
import kotlin.math.roundToInt

@Composable
internal fun RunDebrief(record: RunRecord, trace: PaceTrace?, geometry: RouteGeometry) {
    if (record.indoor != null || record.watchSource != null) return
    val journal = rememberJournal()
    val coach = journal.prefs.coach(record.id)
    val zone = remember(record, trace, coach, journal) {
        if (journal.lesson(record.id)?.lesson == OutdoorLesson.REPEATS) null
        else trace?.let { ZoneReport.from(record, it, coach) }
    }
    if (zone != null) {
        Column(Modifier.fillMaxWidth().clip(RunmoniShapes.Surface).background(RunmoniColors.Paper)
            .padding(16.dp).testTag("pace_zone_report"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("목표 페이스 유지", style = MaterialTheme.typography.titleMedium)
            Text("거리 ${zone.distancePercent}%   ·   시간 ${zone.timePercent}%", style = MaterialTheme.typography.headlineSmall)
            LinearProgressIndicator(progress = { (zone.matched / zone.meters).toFloat() },
                color = RunCoral, modifier = Modifier.fillMaxWidth())
            Text("${distance(zone.matched)} / ${distance(zone.meters)} km   ·   ${duration(zone.held)} / ${duration(zone.millis)}")
            SmallNote("${if (coach.progressive) "후반 가속" else pace(coach.pace) + " /km"} ±${zone.tolerance}초/km · 주변 100 m 페이스로 추정해요. 연속 이동 지점만 포함해요.")
        }
    }
    val supplies = remember(record, journal) {
        listOf("water" to "물", "food" to "간식").flatMap { (key, name) ->
            SupplyMark.read(journal.prefs.getString("supply.$key.${record.id}", null))
                .filter { it.actual <= record.activeDurationMillis }.map { it.actual to name }
        }.sortedBy { it.first }
    }
    if (supplies.isNotEmpty()) {
        var all by rememberSaveable(record.id) { mutableStateOf(false) }
        Text("보급 완료  ·  ${supplies.size}회", style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.testTag("supply_timeline"))
        SmallNote("운동 중 완료를 누른 시각이에요. 일시정지 시간은 제외해요.")
        (if (all) supplies else supplies.take(3)).forEach { (ms, type) ->
            Text("${duration(ms)}     $type", style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"))
        }
        if (supplies.size > 3) TextButton({ all = !all }) { Text(if (all) "접기" else "모두 보기") }
    }
    if (record.points.size < 2) return
    val gaps = remember(record.points) { SignalBreak.of(record.points) }
    val usable = remember(record.points) { record.points.count { it.validForMap() } }
    var open by rememberSaveable(record.id) { mutableStateOf(false) }
    ValueRow("GPS 기록 품질", if (gaps.isEmpty()) "유효 $usable / ${record.points.size}" else "구간 경계 ${gaps.size}곳", "gps_evidence") { open = !open }
    if (open) {
        SmallNote("유효 위치 $usable / ${record.points.size}개 · 저장된 위치 중 정확도 30 m 이내의 유효한 좌표예요.")
        if (gaps.isNotEmpty()) {
            var index by rememberSaveable(record.id) { mutableIntStateOf(0) }
            val position = index.coerceIn(gaps.indices)
            val gap = gaps[position]
            val label = "${duration(gap.from.recordedAtMillis - record.startedAtMillis)} – ${duration(gap.to.recordedAtMillis - record.startedAtMillis)}"
            LocalTrace(geometry, null, gap, "위치 기록 경계 $label", Modifier.testTag("gps_gap_map"))
            Text("$label  ·  ${position + 1} / ${gaps.size}", style = MaterialTheme.typography.titleMedium)
            if (gaps.size > 1) Slider(position.toFloat(), { index = it.roundToInt() },
                modifier = Modifier.semantics { contentDescription = "위치 기록 경계 선택" },
                valueRange = 0f..gaps.lastIndex.toFloat(), steps = (gaps.size - 2).coerceAtMost(100))
            SmallNote("출발 후 경과 시간 기준 · 흰색은 직전, 주황색은 재개 지점이에요. 일시정지 또는 신호 공백으로 나뉜 경계는 연결하지 않아요.")
        }
    }
}

@Composable
internal fun SelectedLapTrace(route: RouteGeometry, lap: RouteGeometry, number: Int, onOpen: () -> Unit) {
    LocalTrace(route, lap, null, "${number-1}–$number km 선택 구간",
        Modifier.testTag("selected_split_trace").clickable(onClickLabel = "선택 구간 지도", onClick = onOpen))
}

/** Local-only projection. Do not download tiles or join disconnected segments on graph selection. */
@Composable
private fun LocalTrace(route: RouteGeometry, selected: RouteGeometry?, gap: SignalBreak?, description: String, modifier: Modifier) {
    val points = remember(route) { route.points }
    val segments = remember(route) {
        route.segments.flatMap { segment ->
            val sections = mutableListOf<MutableList<RouteMapPoint>>()
            for (p in segment) {
                val last = sections.lastOrNull()?.lastOrNull()
                if (last == null || p.point.recordedAtMillis - last.point.recordedAtMillis >= GpsSignalFreshness.STALE_AFTER_MILLIS)
                    sections.add(mutableListOf())
                sections.last().add(p)
            }
            sections
        }
    }
    Canvas(Modifier.fillMaxWidth().height(132.dp).clip(RunmoniShapes.Action).background(Color(0xff181a1e))
        .then(modifier).semantics { contentDescription = description }) {
        val view = RouteViewport.fit(points, size.width.toDouble(), size.height.toDouble(), 16.dp.toPx().toDouble())
            ?: return@Canvas
        fun at(p: RouteMapPoint): Offset {
            val xy = view.screen(p.x, p.y, size.width.toDouble(), size.height.toDouble())
            return Offset(xy.x.toFloat(), xy.y.toFloat())
        }
        fun trace(segment: List<RouteMapPoint>, color: Color, width: Float) {
            val path = Path()
            segment.forEachIndexed { i, point ->
                val p = at(point)
                if (i == 0) path.moveTo(p.x,p.y) else path.lineTo(p.x,p.y)
            }
            drawPath(path, color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        for (part in segments) trace(part, Color(0xff969ca6), 3.dp.toPx())
        selected?.segments?.forEach { trace(it, RunCoral, 5.dp.toPx()) }
        val first = selected?.points?.firstOrNull() ?: points.firstOrNull { it.point == gap?.from }
        val last = selected?.points?.lastOrNull() ?: points.firstOrNull { it.point == gap?.to }
        first?.let { drawCircle(Color.White, 7.dp.toPx(), at(it)) }
        last?.let { drawCircle(RunCoral, 5.dp.toPx(), at(it)) }
    }
}

@Composable
internal fun ConditionTrend(run: RunRecord, records: List<RunRecord>, condition: RunCondition, journal: TrainingJournal) {
    val prefs = journal.prefs
    fun temperature(id: String) = prefs.getInt("departureC.$id", 999).takeIf { it in -100..65 }
    val temp = temperature(run.id)
    temp?.let { SmallNote("출발 시 확인한 근처 예보  ·  ${it}°C") }
    val current = effortSample(run, condition, temp) ?: return
    val samples = remember(run, records, journal) {
        comparableEfforts(run, records) {
            effortSample(it, RunCondition.decode(prefs.getString("condition.${it.id}", null)), temperature(it.id))
        }
    }
    if (samples.isEmpty()) {
        SmallNote("비슷한 거리에서 강도를 기록하면 지난 러닝과 비교할 수 있어요.")
        return
    }
    Column(Modifier.fillMaxWidth().testTag("effort_review"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("비슷한 거리의 지난 ${samples.size}회", style = MaterialTheme.typography.titleMedium)
        Text("이번   RPE ${current.rpe}   ·   ${pace(current.pace)} /km")
        fun summary(list: List<EffortSample>) = "RPE %.1f   ·   %s /km".format(Locale.KOREA,
            list.map { it.rpe }.average(), pace(list.map { it.pace }.average().roundToInt()))
        Text("평균   ${summary(samples)}")
        if (temp != null) {
            val near = samples.filter { it.degrees != null && kotlin.math.abs(it.degrees - temp) <= 3 }
            if (near.isNotEmpty()) Text("기온 ±3°C  ${near.size}회 평균   ${summary(near)}")
        }
        SmallNote("지난 90일 · 거리 ±10% · 같은 실내외 조건의 체감 강도 기록 최대 30개예요.")
    }
}
