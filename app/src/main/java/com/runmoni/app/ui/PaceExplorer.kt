@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.runmoni.app.ui

import com.runmoni.app.data.coach

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.runmoni.app.domain.*
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
internal fun RunAwards(record: RunRecord, awards: List<String>, newlySaved: Boolean) {
    val avatar = record.finishLook ?: AvatarStyle()
    if (awards.isNotEmpty()) {
        Column(Modifier.fillMaxWidth().testTag("personal_best_notice"),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            BestRunCelebration(avatar, newlySaved)
            Text("이날 세운 개인 신기록  ·  " + awards.joinToString(" · "),
                style = MaterialTheme.typography.titleMedium, color = RunmoniColors.Coral)
        }
    } else if (newlySaved && !record.interrupted && record.finishedAtMillis > record.startedAtMillis) {
        FinishCelebration(avatar)
    }
}

@Composable
internal fun PaceExplorer(run: RunRecord, analysis: RunResultAnalysis, data: PaceInsights) {
    if (run.watchSource != null || run.interrupted) return
    val trace = data.trace
    val elapsed = analysis.elapsedMillis?.takeIf { run.indoor == null }
    val half = analysis.halfPace
    val journal = rememberJournal()
    val feedback = when {
        run.interval != null || journal.prefs.coach(run.id).custom ||
            journal.lesson(run.id)?.lesson == OutdoorLesson.REPEATS -> null
        half != null && half.frontPaceSeconds - half.backPaceSeconds >= 10 ->
            "후반에 속도를 올렸어요. 전반보다 1 km당 ${half.frontPaceSeconds - half.backPaceSeconds}초 빨랐어요."
        half != null && half.backPaceSeconds - half.frontPaceSeconds >= 10 ->
            "후반에 1 km당 ${half.backPaceSeconds - half.frontPaceSeconds}초 느려졌어요. 일정한 페이스가 목표라면 첫 구간을 조금 더 여유롭게 시작해 보세요."
        data.deviation != null && data.deviation <= 5 -> "1 km마다 비슷한 리듬을 유지했어요."
        else -> null
    }
    if (trace == null && elapsed == null && data.deviation == null) return
    Column(Modifier.fillMaxWidth().clip(RunmoniShapes.Surface).background(RunmoniColors.Paper)
        .padding(16.dp).testTag("pace_explorer"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("러닝 리듬", style = MaterialTheme.typography.titleLarge)
        if (feedback != null) Text(feedback, style = MaterialTheme.typography.bodyMedium)
        data.deviation?.let { deviation ->
            Text("페이스 표준편차  ${deviation}초 /km", style = MaterialTheme.typography.titleMedium)
            SmallNote("완료한 ${analysis.splits.size}개 1 km 구간 기준 · 작을수록 일정해요.")
        }
        if (elapsed != null) {
            val stopped = elapsed - run.activeDurationMillis
            val percent = (run.activeDurationMillis * 100.0 / elapsed).roundToInt()
            val label = if (run.timingEvidence == "paused") "일시정지" else "타이머 제외"
            LinearProgressIndicator(progress = { (run.activeDurationMillis.toFloat() / elapsed).coerceIn(0f,1f) },
                color = RunCoral, modifier = Modifier.fillMaxWidth())
            Text("운동 $percent%   ·   $label ${duration(stopped)}", style = MaterialTheme.typography.titleSmall)
        }
        if (trace != null) {
            val span = trace.observedMillis
            if (trace.segmented) SmallNote("중단 전후를 분리해 분석했어요. 끊긴 구간은 최속 기록에 합치지 않아요.")
            SmallNote("GPS 이동 ${duration(trace.movingMillis)} · 저속·정지 ${duration(span - trace.movingMillis)}\n연속 구간을 약 10초씩 나눠 초속 1 m 이상을 이동으로 추정해요.")
            var show by rememberSaveable(run.id) { mutableStateOf(false) }
            ValueRow("페이스 지도", "그래프 탐색", "open_pace_map") { show = true }
            if (show) TrainingSheet("페이스 지도", { show = false }, footer = {}) {
                PaceHeatMap(run, trace)
            }
            if (trace.best.isNotEmpty()) {
                Text("가장 빠른 연속 구간", style = MaterialTheme.typography.titleMedium)
                for (window in trace.best) {
                    FlowRow(Modifier.fillMaxWidth().testTag("rolling_best_${window.meters}"),
                        horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(if (window.meters == 400) "400 m" else "${window.meters / 1000} km",
                            style = MaterialTheme.typography.titleSmall)
                        Text("${distance(window.start)}–${distance(window.start + window.meters)} km",
                            color = RunmoniColors.Muted, style = MaterialTheme.typography.bodyMedium)
                        Text(duration(window.millis), fontFamily = RunNumberFont)
                    }
                }
                SmallNote("GPS 경로에서 출발점을 옮겨 찾은 추정치예요. 정규 1 km 구간 기록과 다를 수 있어요.")
            }
        } else if (run.points.isNotEmpty()) {
            SmallNote("페이스 지도와 최속 구간은 믿을 수 있는 연속 GPS 경로가 100 m 이상일 때 표시해요.")
        }
    }
}

private val cool = Color(0xFF409FFF)
private val steady = Color(0xFFFFCE5A)
private val fast = Color(0xFFFF6147)

@Composable
private fun PaceHeatMap(run: RunRecord, trace: PaceTrace) {
    val samples = trace.samples
    val total = samples.last().meters
    val middle = remember(trace) { samples.map { it.secondsPerKm }.sorted()[samples.size / 2] }
    val tolerance = maxOf(5, middle / 20)
    val colors = remember(trace) {
        samples.associate { sample -> sample.point to when {
            sample.secondsPerKm < middle - tolerance -> fast
            sample.secondsPerKm > middle + tolerance -> cool
            else -> steady
        } }
    }
    var progress by rememberSaveable(run.id) { mutableFloatStateOf(.5f) }
    val found = samples.binarySearchBy(total * progress) { it.meters }
    val position = if (found >= 0) found else {
        val next = found.inv().coerceIn(1, samples.lastIndex)
        if (total * progress - samples[next-1].meters < samples[next].meters - total * progress) next - 1 else next
    }
    val selected = samples[position]
    Box(Modifier.fillMaxWidth().height(258.dp).clip(RunmoniShapes.Surface).testTag("pace_heat_map")) {
        RouteTileMap(run.points, emptyList(), Modifier.fillMaxSize(), fitRoute = true,
            coursePin = selected.point, paceColors = colors)
    }
    FlowRow(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        listOf(cool to "느림", steady to "중앙값 ${pace(middle)}", fast to "빠름").forEach { (color, title) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).background(color, RunmoniShapes.Surface))
                Text(title, Modifier.padding(start = 4.dp), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
    val clock = duration(selected.point.recordedAtMillis - run.startedAtMillis)
    val info = "${distance(selected.meters)} km  ·  $clock  ·  ${pace(selected.secondsPerKm)} /km"
    Text(info, style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
        modifier = Modifier.testTag("pace_cursor_value"))
    val fastest = remember(trace) { samples.minOf { it.secondsPerKm } }
    val slowest = remember(trace) { samples.maxOf { it.secondsPerKm } }
    val line = RunmoniColors.Line
    val ink = RunmoniColors.Ink
    Canvas(Modifier.fillMaxWidth().height(104.dp).testTag("pace_cursor")
        .scrub(progress, info) { progress = it }) {
        val range = maxOf(1.0, slowest.toDouble() - fastest)
        fun xy(sample: PaceSample): Offset {
            val unit = if (slowest == fastest) .5f else ((sample.secondsPerKm - fastest) / range).toFloat()
            return Offset((sample.meters / total * size.width).toFloat(), size.height * (.1f + .8f * unit))
        }
        for (i in 1..3) drawLine(line, Offset(0f, size.height * i / 4), Offset(size.width, size.height * i / 4))
        for (i in 1..samples.lastIndex) {
            if (samples[i].point.segment != samples[i-1].point.segment) {
                val x = xy(samples[i]).x
                drawLine(RunCoral, Offset(x,0f), Offset(x,size.height), 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f,6f)))
            } else drawLine(colors.getValue(samples[i].point), xy(samples[i-1]), xy(samples[i]),
                3.dp.toPx(), cap = StrokeCap.Round)
        }
        val cursor = xy(selected)
        drawLine(ink, Offset(cursor.x, 0f), Offset(cursor.x, size.height), 1.dp.toPx())
        drawCircle(ink, 6.dp.toPx(), cursor)
        drawCircle(colors.getValue(selected.point), 4.dp.toPx(), cursor)
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        SmallNote("0 km")
        SmallNote("${distance(total)} km")
    }
    if (trace.segmented) SmallNote("점선은 기록이 끊긴 경계예요. 전후 페이스를 따로 계산했어요.")
    SmallNote("그래프를 좌우로 밀면 지도에서 위치를 볼 수 있어요. 각 지점 주변 100 m 페이스가 중앙값에서 ${tolerance}초 이내면 노란색이에요.")
}

private fun Modifier.scrub(fraction: Float, description: String, onChange: (Float) -> Unit): Modifier =
    pointerInput(Unit) {
        detectTapGestures { onChange((it.x / size.width).coerceIn(0f,1f)) }
    }.pointerInput(Unit) {
        detectHorizontalDragGestures { change, _ ->
            change.consume()
            onChange((change.position.x / size.width).coerceIn(0f,1f))
        }
    }.semantics {
        contentDescription = "구간 탐색"
        stateDescription = description
        progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
        setProgress { onChange(it.coerceIn(0f,1f)); true }
    }

/** Compare matching, completed kilometers only. Blank spans represent missing splits. */
@Composable
internal fun OverlayPaces(current: RunRecord, previous: RunRecord) {
    val common = remember(current, previous) {
        val prior = RunResultAnalysis.from(previous).splits.associateBy { it.kilometer }
        RunResultAnalysis.from(current).splits.mapNotNull { split ->
            prior[split.kilometer]?.let { Triple(split.kilometer, split.paceSeconds, it.paceSeconds) }
        }
    }
    if (common.isEmpty()) return
    var progress by rememberSaveable(current.id, previous.id) { mutableFloatStateOf(0f) }
    val end = common.last().first - common.first().first
    val selected = common.minBy { abs(it.first - common.first().first - progress * end) }
    val (km, now, past) = selected
    val details = "${km-1}–$km km  ·  이번 ${formatResultPace(now)}  ·  지난번 ${formatResultPace(past)}"
    Text(details, style = MaterialTheme.typography.titleSmall)
    if (end == 0) return
    val color = RunmoniColors.Coral
    val ink = RunmoniColors.Ink
    val update by rememberUpdatedState<(Float) -> Unit> { progress = it }
    Canvas(Modifier.fillMaxWidth().height(100.dp).testTag("comparison_overlay")
        .scrub(progress, details) { update(it) }) {
        val low = common.minOf { minOf(it.second, it.third) }
        val high = common.maxOf { maxOf(it.second, it.third) }
        fun x(k: Int) = 8.dp.toPx() + (size.width - 16.dp.toPx()) * (k - common.first().first) / end
        fun y(sec: Long) = if (low == high) size.height / 2 else size.height * (.1f + .8f * (sec-low) / (high-low))
        drawLine(ink.copy(alpha = .45f),Offset(x(km),0f),Offset(x(km),size.height))
        val dash = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(),4.dp.toPx()))
        common.forEachIndexed { i, (k, a, b) ->
            val prev = common.getOrNull(i - 1)
            if (prev != null && prev.first == k - 1) {
                drawLine(ink, Offset(x(k-1), y(prev.third)), Offset(x(k),y(b)), 2.dp.toPx(), pathEffect = dash)
                drawLine(color, Offset(x(k-1),y(prev.second)), Offset(x(k),y(a)), 3.dp.toPx())
            }
            drawCircle(ink, 5.dp.toPx(), Offset(x(k),y(b)))
            drawCircle(color, 3.5.dp.toPx(), Offset(x(k),y(a)))
        }
    }
    SmallNote("실선은 이번 러닝, 점선은 지난 러닝이에요. 좌우로 밀어 같은 거리의 페이스를 비교해 보세요.")
}
