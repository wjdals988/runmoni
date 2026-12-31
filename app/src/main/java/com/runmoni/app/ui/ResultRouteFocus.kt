package com.runmoni.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.runmoni.app.domain.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

@Composable
internal fun ResultRouteFocus(record: RunRecord, history: List<RunRecord>, route: RouteGeometry,
    selected: RouteGeometry?, onReplay: (() -> Unit)?, openMap: (Int) -> Unit, selectedKilometer: Int = 0) {
    var prior by remember(record,history) { mutableStateOf<RunRecord?>(null) }
    LaunchedEffect(record,history) {
        prior = withContext(Dispatchers.Default) {
            val candidates = history.sortedByDescending { it.startedAtMillis }
            val id = SameCourseComparison.find(record,candidates).dropLast(1).lastOrNull()?.recordId
            candidates.firstOrNull { it.id == id }
        }
    }
    val change = remember(record,prior) {
        prior?.let { before ->
            val past = RunResultAnalysis.from(before).splits.associateBy { it.kilometer }
            RunResultAnalysis.from(record).splits.mapNotNull { split ->
                past[split.kilometer]?.let { split.kilometer to split.paceSeconds - it.paceSeconds }
            }.filter { it.second != 0L }.maxByOrNull { abs(it.second) }
        }
    }
    val marked = remember(change,route,record.lapAnchors) { change?.let { route.lapRoute(it.first,record.lapAnchors) } }
    // Keep the compact preview entirely local. The full interactive map is opened explicitly.
    val ink = RunCoral
    val points = remember(route) { route.points }
    val emphasis = selected ?: marked
    Box(Modifier.fillMaxWidth().height(182.dp).clip(RunmoniShapes.Surface).background(Color(0xFF1A1D22))
        .clickable(onClickLabel = "지도 보기") { openMap(if (selected != null) selectedKilometer else if (marked != null) change?.first ?: 0 else 0) }) {
        Canvas(Modifier.fillMaxSize()) {
            val view = RouteViewport.fit(points,size.width.toDouble(),size.height.toDouble(),24.dp.toPx().toDouble()) ?: return@Canvas
            fun point(p: RouteMapPoint): Offset {
                val center = view.screen(p.x,p.y,size.width.toDouble(),size.height.toDouble())
                return Offset(center.x.toFloat(),center.y.toFloat())
            }
            fun paint(line: RouteGeometry, color: Color, width: Float) {
                for (segment in line.segments) {
                    if (segment.size < 2) continue
                    val path = Path()
                    segment.forEachIndexed { i, p ->
                        val xy = point(p)
                        if (i == 0) path.moveTo(xy.x,xy.y) else path.lineTo(xy.x,xy.y)
                    }
                    drawPath(path,color,style = Stroke(width,cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
            paint(route,Color.Black,8.dp.toPx())
            paint(route,ink,5.dp.toPx())
            if (emphasis != null) paint(emphasis,Color.White,6.dp.toPx())
            val start = point(points.first())
            drawCircle(Color.White,6.dp.toPx(),start)
            drawCircle(Color.Black,3.dp.toPx(),start)
        }
        Text(if (selected != null) "이 구간 지도  ›" else "지도 보기  ›",Modifier.align(Alignment.BottomEnd).padding(10.dp)
            .background(Color.Black.copy(alpha=.72f),RunmoniShapes.Action).padding(horizontal=12.dp,vertical=7.dp),
            style = MaterialTheme.typography.labelMedium,color=Color.White)
    }
    val prefs = rememberJournal().prefs
    val key = "savedCourse.${record.id}"
    val saved = prefs.getBoolean(key,false)
    TextButton(onClick={prefs.edit().putBoolean(key,!saved).apply()}) {
        Text(if (saved) "★  자주 뛰는 코스에서 제거" else "☆  자주 뛰는 코스에 저장")
    }
    val signal = remember(record.points) { RouteSignal.of(record.points) }
    if (signal.excluded > 0 || signal.longGaps > 0) {
        Text("정확도가 낮은 지점 ${signal.excluded}개 · 1분 넘는 기록 공백 ${signal.longGaps}회\n${when (record.timingEvidence) {
                "paused" -> "이 운동에는 일시정지 이력이 있어요."
                "gap" -> "수신이 끊기거나 위치가 급변한 구간이 있어요."
                else -> "정확하지 않은 위치는 거리에서 제외했어요."
            }}",
            style = MaterialTheme.typography.bodySmall, color = RunmoniColors.Muted)
    }
    change?.let { (km, delta) ->
        val summary = "${km-1}–$km km · 지난번보다 ${abs(delta)}초 " + if (delta < 0) "빨랐어요" else "느렸어요"
        if (marked != null) TextButton({ openMap(km) },Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text("$summary  ›",color = RunmoniColors.Coral,style = MaterialTheme.typography.titleMedium)
        } else Text(summary,style = MaterialTheme.typography.titleMedium)
    }
    if (onReplay != null && prior != null) Button(onReplay, Modifier.fillMaxWidth().heightIn(min = 54.dp)
        .testTag("record_ghost_replay"), shape = RunmoniShapes.Action,
        colors = ButtonDefaults.buttonColors(containerColor = RunCoral, contentColor = Color.Black)) {
        Text("지난 나와 비교하기",style = MaterialTheme.typography.titleMedium)
    }
}
