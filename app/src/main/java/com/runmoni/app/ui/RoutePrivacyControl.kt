@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.runmoni.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.runmoni.app.RunmoniApplication
import com.runmoni.app.domain.*
import kotlinx.coroutines.*

internal data class ProtectedCourse(
    val originalAvailable: Boolean,
    val outline: RunShareRoute?,
    val segments: List<List<TrackPoint>>,
    val failed: Boolean = false,
)

@Composable
internal fun protectedCourse(record: RunRecord, radius: Int, prior: RunRecord? = null): ProtectedCourse? {
    val app = LocalContext.current.applicationContext as RunmoniApplication
    val history by app.runs.records.collectAsState()
    return key(record.id, record.points, radius, prior, history) {
        produceState<ProtectedCourse?>(null) {
            value = computeProtection(app, record, radius, prior)
        }.value
    }
}

// Requery the database on export. The Room history stream can lag the latest commit.
internal suspend fun computeProtection(app: RunmoniApplication, record: RunRecord, radius: Int,
                                       prior: RunRecord? = null): ProtectedCourse = try {
    withContext(Dispatchers.IO) {
        val points = record.points
        if (RunShareRoute.videoSegments(points).isEmpty()) return@withContext ProtectedCourse(false, null, emptyList())
        val places = if (radius == 0) emptyList() else RoutePrivacy.frequentPlaces(
            app.runDatabase.runs().recentEndpoints().map {
                it.runId to TrackPoint(it.sequence,it.latitude,it.longitude,it.accuracyMeters,it.recordedAtMillis,it.segment)
            })
        val previousEnds = prior?.points?.let { listOfNotNull(it.firstOrNull(), it.lastOrNull()) }.orEmpty()
        val safe = RoutePrivacy.checkedSegments(points,radius,places + previousEnds)
        ProtectedCourse(true,RunShareRoute.outlineOf(safe),safe)
    }
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Exception) {
    ProtectedCourse(true,null,emptyList(),failed = true)
}

@Composable
internal fun RoutePrivacyControl(radius: Int, course: ProtectedCourse?, enabled: Boolean, canDisable: Boolean = true, choose: (Int) -> Unit) {
    val ink = RunmoniColors.Ink
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("위치 보호 반경", style = MaterialTheme.typography.titleSmall)
        FlowRow(Modifier.fillMaxWidth().selectableGroup()) {
            for ((meters,label) in listOf(200 to "200m", 500 to "500m", 1000 to "1km", 0 to "해제")) {
                if (!canDisable && meters == 0) continue
                InlineChoice(label, radius == meters, "privacy_$meters", enabled) {
                    if (meters != radius) choose(meters)
                }
            }
        }
        Text(when {
            course == null -> "코스 확인 중…"
            course.failed -> "보호 구간을 확인할 수 없어 코스를 숨겼어요. 잠시 후 다시 열어 주세요."
            radius == 0 -> "출발·도착과 자주 가는 장소가 그대로 보여요."
            course.outline == null -> "보호 구간을 빼면 표시할 경로가 없어요. 반경을 줄이거나 카드로 공유해 주세요."
            else -> "출발·도착과 최근 30회 중 3회 이상 출발하거나 도착한 장소 주변을 숨겨요. 남은 경로로도 위치를 유추할 수 있어요."
        },style = MaterialTheme.typography.bodySmall, color = RunmoniColors.Muted)
        course?.outline?.let { route ->
            Text("공유될 코스 윤곽", style = MaterialTheme.typography.labelMedium)
            Canvas(Modifier.fillMaxWidth().height(84.dp)) {
                fun position(p: RunShareRoutePoint) = center + Offset(p.x-.5f,p.y-.5f) * (size.minDimension - 8.dp.toPx())
                for (segment in route.segments) segment.zipWithNext { a,b ->
                    drawLine(ink,position(a),position(b),3.dp.toPx(),StrokeCap.Round)
                }
            }
        }
    }
}

internal class ShareSession(val radius: MutableIntState, val original: MutableState<Boolean>)

@Composable
internal fun rememberShareSession(record: RunRecord): ShareSession {
    // Only protected values survive editor switches. Disabling is local to each editor instance.
    val radius = androidx.compose.runtime.saveable.rememberSaveable(record.id) { mutableIntStateOf(RoutePrivacy.DEFAULT) }
    val original = androidx.compose.runtime.saveable.rememberSaveable(record.id) { mutableStateOf(record.finishLook != null) }
    return remember(radius, original) { ShareSession(radius, original) }
}

@Composable
internal fun LookPicker(record: RunRecord, session: ShareSession, enabled: Boolean) {
    if (record.finishLook == null) {
        Text("저장된 코디가 없어 현재 코디를 사용해요.", style = MaterialTheme.typography.bodySmall,
            color = RunmoniColors.Muted)
    } else {
        FlowRow(Modifier.fillMaxWidth().selectableGroup(),
            horizontalArrangement = Arrangement.SpaceEvenly) {
            InlineChoice("당시 코디", session.original.value, "finish_look", enabled) { session.original.value = true }
            InlineChoice("현재 코디", !session.original.value, "current_look", enabled) { session.original.value = false }
        }
    }
}

@Composable
internal fun ProtectedGpxControl(record: RunRecord, enabled: Boolean, export: (Int, List<List<TrackPoint>>) -> Unit) {
    var expanded by remember(record.id) { mutableStateOf(false) }
    val excluded = remember(record.points) { record.points.count { !it.validForMap() } }
    TextButton(enabled = enabled, onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth()) {
        Text(if (expanded) "보호 범위 접기" else "GPX 보호 사본 준비")
    }
    if (expanded) {
        var radius by androidx.compose.runtime.saveable.rememberSaveable(record.id) { mutableIntStateOf(RoutePrivacy.DEFAULT) }
        val course = protectedCourse(record, radius)
        RoutePrivacyControl(radius, course, enabled, canDisable = false) { radius = it }
        val count = course?.segments?.sumOf { it.size } ?: 0
        Text("좌표·정확도 기준 미달 ${excluded}개 제외 · 시각 제거 · 공개 지점 ${count}개",
            style = MaterialTheme.typography.bodySmall, color = RunmoniColors.Muted)
        Button(enabled = enabled && count > 0, onClick = { course?.let { export(radius, it.segments) } },
            modifier = Modifier.fillMaxWidth().testTag("protected_gpx")) { Text("보호 사본 내보내기") }
    }
}
