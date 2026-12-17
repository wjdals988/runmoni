package com.runmoni.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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
internal fun protectedCourse(record: RunRecord, radius: Int): ProtectedCourse? {
    val app = LocalContext.current.applicationContext as RunmoniApplication
    // Clear the old preview synchronously on a radius change.
    return key(record.id, record.points, radius) {
        produceState<ProtectedCourse?>(null) {
            value = try {
                withContext(Dispatchers.Default) {
                    val points = record.points
                    if (RunShareRoute.videoSegments(points).isEmpty()) return@withContext ProtectedCourse(false,null,emptyList())
                    val places = if (radius == 0) emptyList() else RoutePrivacy.frequentPlaces(
                        app.runDatabase.runs().recentEndpoints().map {
                            it.runId to TrackPoint(it.sequence,it.latitude,it.longitude,it.accuracyMeters,it.recordedAtMillis,it.segment)
                        })
                    val safe = RoutePrivacy.checkedSegments(points,radius,places)
                    ProtectedCourse(true,RunShareRoute.outlineOf(safe),safe)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                ProtectedCourse(true,null,emptyList(),failed = true)
            }
        }.value
    }
}

@Composable
internal fun RoutePrivacyControl(radius: Int, course: ProtectedCourse?, enabled: Boolean, choose: (Int) -> Unit) {
    val ink = RunmoniColors.Ink
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("위치 보호 반경", style = MaterialTheme.typography.titleSmall)
        Row(Modifier.horizontalScroll(rememberScrollState()).selectableGroup()) {
            for ((meters,label) in listOf(200 to "200m", 500 to "500m", 1000 to "1km", 0 to "해제")) {
                Text(label, color = if (radius == meters) RunmoniColors.OnPrimarySoft else RunmoniColors.Muted,
                    style = if (radius == meters) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.clip(RoundedCornerShape(12.dp))
                        .background(if (radius == meters) RunmoniColors.PrimarySoft else androidx.compose.ui.graphics.Color.Transparent)
                        .heightIn(min = 48.dp).testTag("privacy_$meters").selectable(selected = radius == meters, enabled = enabled, role = Role.RadioButton) {
                        if (meters != radius) choose(meters)
                    }.padding(horizontal = 12.dp, vertical = 14.dp))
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
