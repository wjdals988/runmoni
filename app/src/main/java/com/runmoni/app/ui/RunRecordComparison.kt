package com.runmoni.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.CompareArrows
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.runmoni.app.domain.CoursePaceEntry
import com.runmoni.app.domain.RunRecord
import com.runmoni.app.domain.lacksMeasuredDistance
import com.runmoni.app.domain.RunResultAnalysis
import com.runmoni.app.domain.SameCourseComparison
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

private val comparisonDate = DateTimeFormatter.ofPattern("yyyy.MM.dd HH:mm", Locale.KOREA)
private val comparisonDay = DateTimeFormatter.ofPattern("yyyy.MM.dd", Locale.KOREA)
private val comparisonTime = DateTimeFormatter.ofPattern("HH:mm", Locale.KOREA)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RunRecordComparison(current: RunRecord, records: List<RunRecord>, modifier: Modifier = Modifier) {
    val candidates = remember(current.id, current.startedAtMillis, records) {
        records.filter { it.id.isNotBlank() && it.id != current.id && it.finishedAtMillis > 0 &&
            it.startedAtMillis < current.startedAtMillis }.sortedByDescending { it.startedAtMillis }
    }
    if (candidates.isEmpty()) return

    var sameCourse by remember(current, candidates) { mutableStateOf(emptyList<CoursePaceEntry>()) }
    LaunchedEffect(current, candidates) {
        sameCourse = withContext(Dispatchers.Default) { SameCourseComparison.find(current, candidates, includeBest = true) }
    }

    var selecting by rememberSaveable(current.id) { mutableStateOf(false) }
    var comparisonId by rememberSaveable(current.id) { mutableStateOf<String?>(null) }
    val previous = candidates.firstOrNull { it.id == comparisonId }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        RecordSectionTitle("지난 러닝과 비교", Icons.AutoMirrored.Outlined.CompareArrows)
        if (previous != null) {
            val currentPace = remember(current) { RunResultAnalysis.from(current).averagePaceSeconds }
            val previousPace = remember(previous) { RunResultAnalysis.from(previous).averagePaceSeconds }
            val currentDistance = comparisonDistance(current)
            val previousDistance = comparisonDistance(previous)
            Column(Modifier.fillMaxWidth().testTag("record_comparison"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ComparisonHeading("이번 러닝", current, Modifier.weight(1f))
                    ComparisonHeading("지난 러닝", previous, Modifier.weight(1f))
                }
                ComparisonMetric("거리", currentDistance?.let { "$it km" }, previousDistance?.let { "$it km" },
                    distanceDifference(currentDistance, previousDistance))
                val mixed = (current.watchSource == null) != (previous.watchSource == null)
                if (mixed) SmallNote("워치는 휴식을 포함한 전체 경과 기준이라 시간과 페이스 차이는 표시하지 않아요.")
                ComparisonMetric(when { mixed -> "시간"; current.watchSource != null -> "전체 경과"; else -> "러닝 시간" },
                    current.activeDurationMillis.takeIf { it >= 0 }?.let(::duration),
                    previous.activeDurationMillis.takeIf { it >= 0 }?.let(::duration),
                    if (mixed) null else timeDifference(current, previous))
                ComparisonMetric("평균 페이스", currentPace?.let { "${formatResultPace(it)} /km" },
                    previousPace?.let { "${formatResultPace(it)} /km" },
                    if (mixed) null else paceDifference(currentPace, previousPace))
                if (!mixed && !previous.interrupted && !current.interrupted) OverlayPaces(current, previous)
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { selecting = true }, shape = RunmoniShapes.Action,
                modifier = Modifier.heightIn(min = 48.dp).testTag("record_compare_pick")) {
                Text(if (previous == null) "지난 기록 고르기" else "지난 기록 바꾸기")
            }
            if (previous != null) TextButton(onClick = { comparisonId = null },
                modifier = Modifier.heightIn(min = 48.dp)) { Text("비교 닫기") }
        }
        if (sameCourse.isNotEmpty()) {
            val before = sameCourse.dropLast(1).minBy { it.paceSeconds }
            val difference = sameCourse.last().paceSeconds - before.paceSeconds
            val date = comparisonDay.format(Instant.ofEpochMilli(before.startedAtMillis).atZone(ZoneId.systemDefault()))
            ValueRow("같은 코스 이전 최고", "${formatResultPace(before.paceSeconds)} /km", "course_best") {
                comparisonId = before.recordId
            }
            Text(when {
                difference < 0 -> "이전 최고보다 1 km당 ${-difference}초 빨랐어요"
                difference > 0 -> "이전 최고까지 1 km당 ${difference}초"
                else -> "이전 최고 페이스와 같아요"
            }, style = MaterialTheme.typography.titleMedium, color = RunmoniColors.CoralInk)
            SmallNote("$date  ·  최근 기록 최대 120개 중 같은 방향의 유효 경로 최대 24개를 비교해요.")
            SameCoursePaceTrend(sameCourse.takeLast(5))
        }
    }

    if (selecting) AlertDialog(onDismissRequest = { selecting = false }, title = { Text("지난 기록 고르기") },
        text = {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 280.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(candidates, key = { it.id }) { candidate ->
                    TextButton(onClick = { comparisonId = candidate.id; selecting = false },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("record_compare_${candidate.id}")) {
                        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.Start) {
                            Text(comparisonDate(candidate), style = MaterialTheme.typography.bodyLarge)
                            Text(listOfNotNull(comparisonDistance(candidate)?.let { "$it km" }, duration(candidate.activeDurationMillis))
                                .joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = RunmoniColors.Muted)
                        }
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = { selecting = false }) { Text("닫기") } })
}

@Composable
private fun ComparisonHeading(title: String, record: RunRecord, modifier: Modifier) {
    val time = Instant.ofEpochMilli(record.startedAtMillis).atZone(ZoneId.systemDefault())
    val dateStyle = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum")
    Column(modifier, horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.End)
        if (record.watchSource != null) SmallNote("워치 · 전체 경과")
        Text(comparisonDay.format(time), style = dateStyle, color = RunmoniColors.Muted, textAlign = TextAlign.End)
        Text(comparisonTime.format(time), style = dateStyle, color = RunmoniColors.Muted, textAlign = TextAlign.End)
    }
}

@Composable
private fun SameCoursePaceTrend(entries: List<CoursePaceEntry>) {
    val current = entries.last()
    val previous = entries[entries.lastIndex - 1]
    Surface(Modifier.fillMaxWidth().testTag("record_same_course"),
        shape = RunmoniShapes.Surface, color = RunmoniColors.Paper) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("같은 코스 · 최근 ${entries.size}회", style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() })
            SameCoursePacePlot(entries)
            Text("직전 같은 코스 대비 · ${paceDifference(current.paceSeconds, previous.paceSeconds)}",
                style = MaterialTheme.typography.bodyMedium, color = RunmoniColors.RouteBlue)
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                entries.forEach { entry ->
                    val isCurrent = entry == current
                    val date = comparisonDate.format(Instant.ofEpochMilli(entry.startedAtMillis).atZone(ZoneId.systemDefault()))
                    HorizontalDivider(color = RunmoniColors.Line)
                    Row(Modifier.fillMaxWidth().testTag("record_same_course_run_${entry.recordId}")
                        .semantics(mergeDescendants = true) {},
                        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (isCurrent) "이번 러닝 · $date" else date, Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (isCurrent) RunmoniColors.Navy else RunmoniColors.Muted)
                        Text("${formatResultPace(entry.paceSeconds)} /km",
                            style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum",
                                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal),
                            color = if (isCurrent) RunmoniColors.RouteBlue else RunmoniColors.Navy, textAlign = TextAlign.End)
                    }
                }
            }
        }
    }
}

@Composable
private fun SameCoursePacePlot(entries: List<CoursePaceEntry>) {
    val paces = remember(entries) { entries.map(CoursePaceEntry::paceSeconds) }
    val fastest = paces.min()
    val slowest = paces.max()
    // Leave at least half a minute on the axis so a one-second change doesn't fill the plot.
    val margin = maxOf(5L, (31L - (slowest - fastest)) / 2)
    val top = ((fastest - margin).coerceAtLeast(0L) / 5) * 5
    val bottom = maxOf(top + 30, ((slowest + margin + 4) / 5) * 5)
    val topLabel = formatResultPace(top)
    val bottomLabel = formatResultPace(bottom)
    val axisStyle = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum")
    val measure = rememberTextMeasurer()
    val labelSizes = listOf(topLabel, bottomLabel).map { measure.measure(AnnotatedString(it), axisStyle, maxLines = 1).size }
    val density = LocalDensity.current
    val axisWidth = with(density) { labelSizes.maxOf { it.width }.toDp() }
    val axisHeight = with(density) { labelSizes.maxOf { it.height }.toDp() }
    val line = RunmoniColors.RouteBlue
    val grid = RunmoniColors.Line
    val paper = RunmoniColors.Paper

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth - axisWidth < 134.dp) return@BoxWithConstraints
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("기록순 평균 페이스 · 빠를수록 위", style = axisStyle, color = RunmoniColors.Muted)
            Row(Modifier.fillMaxWidth().height(84.dp + axisHeight), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.width(axisWidth).fillMaxHeight().clearAndSetSemantics { },
                    horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.SpaceBetween) {
                    Text(topLabel, style = axisStyle, color = RunmoniColors.Muted, maxLines = 1)
                    Text(bottomLabel, style = axisStyle, color = RunmoniColors.Muted, maxLines = 1)
                }
                Canvas(Modifier.weight(1f).fillMaxHeight().padding(horizontal = 8.dp, vertical = axisHeight / 2)
                    .testTag("record_same_course_plot").clearAndSetSemantics { }) {
                    val spots = paces.mapIndexed { index, pace ->
                        Offset(size.width * index / paces.lastIndex, size.height * ((pace - top).toFloat() / (bottom - top)))
                    }
                    for (step in 0..2) {
                        val y = size.height * step / 2
                        drawLine(grid, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
                    }
                    val path = Path().apply {
                        moveTo(spots.first().x, spots.first().y)
                        spots.drop(1).forEach { lineTo(it.x, it.y) }
                    }
                    val fill = Path().apply {
                        moveTo(0f, size.height)
                        spots.forEach { lineTo(it.x, it.y) }
                        lineTo(size.width, size.height)
                        close()
                    }
                    drawPath(fill, Brush.verticalGradient(listOf(line.copy(alpha = .19f), line.copy(alpha = .03f))))
                    drawPath(path, line, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                    spots.forEachIndexed { index, point ->
                        val latest = index == spots.lastIndex
                        drawCircle(paper, if (latest) 7.dp.toPx() else 4.5.dp.toPx(), point)
                        drawCircle(line, if (latest) 4.5.dp.toPx() else 2.5.dp.toPx(), point)
                    }
                }
            }
        }
    }
}

@Composable
private fun ComparisonMetric(title: String, current: String?, previous: String?, difference: String?) {
    HorizontalDivider(color = RunmoniColors.Line)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge, color = RunmoniColors.Muted)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum")
            Text(current ?: "기록 없음", Modifier.weight(1f), style = style, textAlign = TextAlign.End)
            Text(previous ?: "기록 없음", Modifier.weight(1f), style = style, textAlign = TextAlign.End)
        }
        difference?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = RunmoniColors.Muted) }
    }
}

private fun comparisonDate(record: RunRecord) =
    comparisonDate.format(Instant.ofEpochMilli(record.startedAtMillis).atZone(ZoneId.systemDefault()))

private fun comparisonDistance(record: RunRecord): String? =
    record.distanceMeters.takeIf { it.isFinite() && it >= 0 && !record.lacksMeasuredDistance() }?.let(::distance)

private fun distanceDifference(current: String?, previous: String?): String? {
    val delta = (current?.toBigDecimalOrNull() ?: return null) - (previous?.toBigDecimalOrNull() ?: return null)
    return when (delta.signum()) {
        0 -> "거리 같음"
        1 -> "${delta.toPlainString()} km 더 달림"
        else -> "${delta.abs().toPlainString()} km 덜 달림"
    }
}

private fun timeDifference(current: RunRecord, previous: RunRecord): String? {
    val latest = current.activeDurationMillis.takeIf { it >= 0 } ?: return null
    val earlier = previous.activeDurationMillis.takeIf { it >= 0 } ?: return null
    val delta = latest / 1_000 - earlier / 1_000
    return when {
        delta == 0L -> "러닝 시간 같음"
        delta > 0 -> "${readableSeconds(delta)} 더 김"
        else -> "${readableSeconds(-delta)} 더 짧음"
    }
}

private fun paceDifference(current: Long?, previous: Long?): String? {
    if (current == null || previous == null) return null
    val delta = current - previous
    return when {
        delta == 0L -> "평균 페이스 같음"
        delta > 0 -> "평균 페이스 ${readableSeconds(delta)} 느림"
        else -> "평균 페이스 ${readableSeconds(abs(delta))} 빠름"
    }
}

private fun readableSeconds(seconds: Long): String = buildList {
    if (seconds >= 3_600) add("${seconds / 3_600}시간")
    if (seconds / 60 % 60 > 0) add("${seconds / 60 % 60}분")
    if (seconds % 60 > 0) add("${seconds % 60}초")
}.joinToString(" ")
