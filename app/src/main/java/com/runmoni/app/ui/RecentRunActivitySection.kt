@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package com.runmoni.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.runmoni.app.domain.RecentRunActivity
import com.runmoni.app.domain.RecentRunAvailability
import com.runmoni.app.domain.RecentRunDay
import com.runmoni.app.domain.RunRecord
import com.runmoni.app.domain.selectedDay
import com.runmoni.app.domain.lacksMeasuredDistance
import java.time.format.DateTimeFormatter
import java.util.Locale

private val RecentDayLabel = DateTimeFormatter.ofPattern("M/d", Locale.KOREAN)
private val RecentDayHeading = DateTimeFormatter.ofPattern("M월 d일 E요일", Locale.KOREAN)
private val RecentDayDescription = DateTimeFormatter.ofPattern("yyyy년 M월 d일 E요일", Locale.KOREAN)

@Composable
internal fun RecentRunActivitySection(activity: RecentRunActivity, onRecord: (RunRecord) -> Unit, modifier: Modifier = Modifier,
    shortcuts: @Composable () -> Unit = {}) {
    var requestedEpochDay by rememberSaveable { mutableStateOf<Long?>(null) }
    val cached = activity.availability == RecentRunAvailability.CACHED
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(RunmoniLayout.ContentGap)) {
        if (cached) Text("마지막으로 불러온 기록 기준",
            style = MaterialTheme.typography.bodyMedium, color = RunmoniColors.Muted,
            modifier = Modifier.testTag("recent_run_activity_cached"))
        activity.latestCompleted?.let { latest ->
            val metric = if (latest.lacksMeasuredDistance() && latest.watchSource != null) "워치 경과 ${duration(latest.elapsedDurationMillis)}"
                else if (latest.lacksMeasuredDistance()) duration(latest.activeDurationMillis)
                else "${distance(latest.distanceMeters)} km"
            DestinationRow("최근 러닝 보기", "${dateTime(latest.startedAtMillis)} · $metric",
                Icons.Outlined.History, { onRecord(latest) }, Modifier.testTag("record_${latest.id}"))
        }
        shortcuts()
        ScreenSection("최근 7일", Modifier.testTag("recent_run_activity")) {
            val totals = activity.totals
            when {
                activity.availability == RecentRunAvailability.LOADING -> Column {
                    LoadingTrack()
                    Text("저장된 기록을 불러오는 중이에요.",
                    style = MaterialTheme.typography.bodyMedium, color = RunmoniColors.Muted,
                    modifier = Modifier.testTag("recent_run_activity_loading"))
                }
                totals == null -> Text("최근 7일의 합계를 표시할 수 없어요. 기록 목록을 다시 확인해 주세요.",
                    style = MaterialTheme.typography.bodyMedium, color = RunmoniColors.Muted,
                    modifier = Modifier.testTag("recent_run_activity_unavailable"))
                totals.runCount == 0 -> Text(
                    if (cached) "불러온 기록에 최근 7일 러닝이 없어요." else "최근 7일에 저장된 러닝이 없어요.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = RunmoniColors.Muted, modifier = Modifier.testTag("recent_run_activity_empty"))
                else -> {
                    val dateFormat = DateTimeFormatter.ofPattern("M월 d일", Locale.KOREAN)
                    val days = activity.days
                    Text("${days.first().date.format(dateFormat)}–${days.last().date.format(dateFormat)}",
                        style = MaterialTheme.typography.bodySmall, color = RunmoniColors.Muted)
                    RecentRunMetrics(listOf(
                        UiMetric("거리", if (days.all { it.runCount == 0 || it.timeOnly }) "시간만 기록"
                            else "${distance(totals.distanceMeters)} km", tag = "recent_run_total_distance"),
                        UiMetric("러닝", "${totals.runCount}회", tag = "recent_run_total_count"),
                        UiMetric("활동 시간", if (totals.watchElapsed > 0 && totals.activeDurationMillis == 0L) "—" else duration(totals.activeDurationMillis), tag = "recent_run_total_time"),
                    ), Modifier.testTag("recent_run_totals"))
                    if (totals.watchElapsed > 0) SmallNote("워치 경과 ${duration(totals.watchElapsed)} · 활동 시간과 별도")
                    activity.selectedDay(requestedEpochDay)?.let { selected ->
                        RecentRunDays(days, selected, cached, animateSelection = requestedEpochDay == selected.date.toEpochDay(),
                            onSelect = { requestedEpochDay = it.date.toEpochDay() })
                        RecentRunSelectedDay(selected, cached)
                    }
                }
            }
        }
    }
}

@Composable
private fun RecentRunMetrics(metrics: List<UiMetric>, modifier: Modifier = Modifier) {
    val labelStyle = MaterialTheme.typography.labelMedium
    val valueStyle = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum")
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val gap = RunmoniLayout.ContentGap
    @Composable fun Total(metric: UiMetric, modifier: Modifier) {
        Column(modifier.testTag(metric.tag).semantics(mergeDescendants = true) {},
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(metric.label, style = labelStyle, color = RunmoniColors.Muted)
            Text(metric.value, style = valueStyle, color = RunmoniColors.Ink)
        }
    }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val columnWidth = with(density) { ((maxWidth - gap * (metrics.size - 1)) / metrics.size.toFloat()).roundToPx() }
        val fits = metrics.all { metric ->
            measurer.measure(AnnotatedString(metric.label), labelStyle, softWrap = false).size.width <= columnWidth &&
                measurer.measure(AnnotatedString(metric.value), valueStyle, softWrap = false).size.width <= columnWidth
        }
        if (fits) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
            metrics.forEach { Total(it, Modifier.weight(1f)) }
        } else Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            metrics.forEach { Total(it, Modifier.fillMaxWidth()) }
        }
    }
}

@Composable
private fun RecentRunDays(days: List<RecentRunDay>, selected: RecentRunDay, cached: Boolean,
    animateSelection: Boolean, onSelect: (RecentRunDay) -> Unit) {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val dateStyle = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum")
    val valueStyle = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum")
    val animate = animateSelection && rememberPageAnimationsEnabled() && LocalInputModeManager.current.inputMode == InputMode.Touch
    val peak = days.maxOf { it.distanceMeters }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val availableWidth = maxWidth
        val dateWidth = with(density) {
            days.maxOf { day ->
                measurer.measure(AnnotatedString(day.date.format(RecentDayLabel)),
                    style = dateStyle.copy(fontWeight = FontWeight.Bold), softWrap = false).size.width
            }.toDp()
        }
        val valueWidth = with(density) {
            days.maxOf { measurer.measure(AnnotatedString(it.distanceLabel()), style = valueStyle, softWrap = false).size.width }.toDp()
        }
        val plotFits = density.fontScale < 1.3f && availableWidth / days.size.toFloat() >= maxOf(48.dp, maxOf(dateWidth, valueWidth) + 8.dp)
        Column(verticalArrangement = Arrangement.spacedBy(RunmoniLayout.TightGap)) {
            Text(if (plotFits) "하루 거리 (km)" else "날짜 선택",
                style = MaterialTheme.typography.labelMedium, color = RunmoniColors.Muted)
            if (plotFits) {
                Row(Modifier.fillMaxWidth().selectableGroup().background(RunmoniColors.Paper, RunmoniShapes.Surface)
                    .testTag("recent_run_activity_plot")) {
                    days.forEach { day ->
                        // The tallest bar is the actual week's maximum. All bars share zero.
                        val height = if (peak > 0.0) 60.dp * (day.distanceMeters / peak).toFloat() else 0.dp
                        RecentRunDayOption(day, day.date == selected.date, cached, animate, dateStyle, valueStyle,
                            height, onClick = { onSelect(day) }, modifier = Modifier.weight(1f))
                    }
                }
            } else {
                val cellWidth = minOf(availableWidth, maxOf(64.dp, dateWidth + 8.dp))
                FlowRow(Modifier.fillMaxWidth().selectableGroup().testTag("recent_run_activity_rows"),
                    horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    days.forEach { day ->
                        RecentRunDayOption(day, day.date == selected.date, cached, animate, dateStyle, valueStyle,
                            barHeight = null, onClick = { onSelect(day) }, modifier = Modifier.width(cellWidth))
                    }
                }
            }
        }
    }
}

private fun RecentRunDay.distanceLabel(): String = if (runCount == 0 || timeOnly) "—" else distance(distanceMeters)

@Composable
private fun RecentRunDayOption(day: RecentRunDay, selected: Boolean, cached: Boolean, animate: Boolean,
    dateStyle: TextStyle, valueStyle: TextStyle, barHeight: Dp?, onClick: () -> Unit, modifier: Modifier) {
    val fill by animateColorAsState(if (selected) RunmoniColors.BlueWash else RunmoniColors.Paper,
        animationSpec = if (animate) tween(120) else snap(), label = "주간 기록 날짜 선택")
    val spokenData = if (day.runCount == 0) {
        if (cached) "불러온 러닝 없음" else "저장된 러닝 없음"
    } else {
        val summary = if (day.timeOnly) "시간만 기록" else "거리 ${day.distanceLabel()}킬로미터"
        "$summary, 러닝 ${day.runCount}회, 활동 시간 ${duration(day.activeDurationMillis)}" +
            if (day.watchElapsed > 0) ", 워치 경과 ${duration(day.watchElapsed)}" else ""
    }
    Column(modifier.heightIn(min = 48.dp).clip(RunmoniShapes.Action).background(fill)
        .then(if (selected) Modifier.background(RunmoniColors.PrimarySoft, RunmoniShapes.Action) else Modifier)
        .selectable(selected, role = Role.RadioButton, onClick = onClick)
        .semantics { contentDescription = "${day.date.format(RecentDayDescription)}, $spokenData" }
        .testTag("recent_run_day_${day.date}").padding(vertical = if (barHeight == null) 4.dp else 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (barHeight != null) Box(Modifier.fillMaxWidth().height(61.dp), contentAlignment = Alignment.BottomCenter) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(RunmoniColors.Line))
            if (barHeight > 0.dp) Box(Modifier.width(16.dp).height(barHeight).background(RunmoniColors.RouteBlue)
                .testTag("recent_run_bar_${day.date}"))
        }
        Text(day.date.format(RecentDayLabel), modifier = Modifier.padding(horizontal = 4.dp).clearAndSetSemantics {},
            style = dateStyle.copy(fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium),
            color = if (selected) RunmoniColors.Ink else RunmoniColors.Muted, textAlign = TextAlign.Center)
        if (barHeight != null) Text(day.distanceLabel(), modifier = Modifier.padding(horizontal = 4.dp).clearAndSetSemantics {},
            style = valueStyle, color = if (day.runCount > 0) RunmoniColors.Ink else RunmoniColors.Muted, textAlign = TextAlign.Center)
    }
}

@Composable
private fun RecentRunSelectedDay(day: RecentRunDay, cached: Boolean) {
    Column(Modifier.fillMaxWidth().testTag("recent_run_selected_day"),
        verticalArrangement = Arrangement.spacedBy(RunmoniLayout.TightGap)) {
        Text(day.date.format(RecentDayHeading), style = MaterialTheme.typography.titleSmall, color = RunmoniColors.Ink,
            modifier = Modifier.testTag("recent_run_selected_date"))
        if (day.runCount == 0) {
            Text(if (cached) "이날 불러온 러닝 기록이 없어요." else "이날 저장된 러닝이 없어요.",
                color = RunmoniColors.Muted, style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.testTag("recent_run_selected_empty"))
        } else {
            RecentRunMetrics(listOf(
                UiMetric("거리", if (day.timeOnly) "시간만 기록" else "${day.distanceLabel()} km", tag = "recent_run_selected_distance"),
                UiMetric("러닝", "${day.runCount}회", tag = "recent_run_selected_count"),
                UiMetric("활동 시간", if (day.watchElapsed > 0 && day.activeDurationMillis == 0L) "—" else duration(day.activeDurationMillis), tag = "recent_run_selected_time"),
            ))
            if (day.watchElapsed > 0) SmallNote("워치 경과 ${duration(day.watchElapsed)} · 활동 시간과 별도")
        }
    }
}
