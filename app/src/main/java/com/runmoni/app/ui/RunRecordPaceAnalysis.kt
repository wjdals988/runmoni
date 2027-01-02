package com.runmoni.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.runmoni.app.domain.RunLapPaceSpread
import com.runmoni.app.domain.RunPaceScale
import com.runmoni.app.domain.RunResultAnalysis
import com.runmoni.app.domain.RunResultSplit
import kotlin.math.abs
import kotlin.math.roundToInt

private const val SplitsPerPage = 6

internal fun formatResultPace(seconds: Long): String = "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"

@Composable
@OptIn(ExperimentalFoundationApi::class)
internal fun RunRecordPaceAnalysis(analysis: RunResultAnalysis, selectedKilometer: Int, onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier, onOpenSelectedRoute: (() -> Unit)? = null, selectedLapModifier: Modifier = Modifier,
    routePreview: (@Composable () -> Unit)? = null) {
    val lapDetails = remember { BringIntoViewRequester() }
    var requestedLap by remember { mutableIntStateOf(0) }
    LaunchedEffect(requestedLap, selectedKilometer, analysis.splits) {
        val target = requestedLap
        if (target > 0) {
            if (target == selectedKilometer && analysis.splits.any { it.kilometer == target }) {
                withFrameNanos { }
                lapDetails.bringIntoView()
            }
            requestedLap = 0
        }
    }
    Column(modifier.fillMaxWidth().testTag("record_pace_analysis"),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        RecordSectionTitle("페이스와 1km 구간", Icons.Outlined.Speed)
        if (analysis.splits.isEmpty()) {
            Text("저장된 완료 1km 구간이 없어요.", style = MaterialTheme.typography.bodyMedium, color = RunmoniColors.Muted,
                modifier = Modifier.testTag("record_no_splits"))
        } else {
            val spread = analysis.lapPaceSpread
            if (spread == null) {
                Text(if (analysis.hasMissingSplits) "페이스가 저장된 완료 1km만 표시해요."
                    else "1km를 채운 구간만 비교해요.", style = MaterialTheme.typography.bodyMedium, color = RunmoniColors.Muted)
            } else {
                LapPaceSpread(spread, analysis.splits.size, analysis.completedKilometers, selectedKilometer, onSelect = {
                    requestedLap = it
                    onSelect(it)
                })
            }
            val selected = analysis.splits.firstOrNull { it.kilometer == selectedKilometer }
            val scale = analysis.paceScale
            if (scale != null) {
                RunPaceChart(analysis.splits, analysis.completedKilometers, scale, analysis.averagePaceSeconds,
                    selected?.kilometer ?: 0, onSelect)
            }
            if (selected != null) {
                val averageComparison = analysis.averagePaceSeconds?.let {
                    paceComparison("전체 평균", selected.paceSeconds - it)
                }
                val previousComparison = analysis.splits.firstOrNull { it.kilometer == selected.kilometer - 1 }?.let {
                    paceComparison("직전 구간", selected.paceSeconds - it.paceSeconds)
                }
                Column(selectedLapModifier.fillMaxWidth()) {
                    routePreview?.invoke()
                    Column(Modifier.fillMaxWidth().background(RunmoniColors.BlueWash, RunmoniShapes.Action)
                        .padding(12.dp).bringIntoViewRequester(lapDetails).testTag("record_selected_split")
                        .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                        verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("${splitRange(selected)} · ${formatResultPace(selected.paceSeconds)} /km",
                            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"), color = RunmoniColors.Ink)
                        selected.cumulativeActiveMillis?.let {
                            Text("${selected.kilometer}km까지 누적 러닝 시간 ${duration(it)}",
                                style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                                color = RunmoniColors.RouteBlue)
                        }
                        listOfNotNull(averageComparison, previousComparison).forEach { comparison ->
                            Text(comparison, style = MaterialTheme.typography.bodySmall, color = RunmoniColors.Muted)
                        }
                    }
                    if (onOpenSelectedRoute != null) TextButton(onClick = onOpenSelectedRoute,
                        shape = RunmoniShapes.Action, colors = ButtonDefaults.textButtonColors(contentColor = RunmoniColors.RouteBlue),
                        modifier = Modifier.heightIn(min = 48.dp).testTag("record_view_lap_on_map")) {
                        Text("이 구간 지도에서 보기")
                    }
                }
            }
            RunSplitTable(analysis.splits, selectedKilometer, onSelect)
        }
    }
}

@Composable
private fun LapPaceSpread(spread: RunLapPaceSpread, measuredKilometers: Int, completedKilometers: Int,
    selectedKilometer: Int, onSelect: (Int) -> Unit) {
    val difference = spread.differenceSeconds
    Surface(Modifier.fillMaxWidth().testTag("record_lap_pace_spread"), color = RunmoniColors.Paper,
        shape = RunmoniShapes.Surface) {
        Column(Modifier.padding(RunmoniLayout.ContentGap), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("1km 구간 페이스 범위", style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() })
            Text(if (difference == 0L) "모두 ${formatResultPace(spread.fastest.first().paceSeconds)} /km"
                else "${readablePaceDifference(difference)} 차이",
                style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                color = RunmoniColors.Ink, modifier = Modifier.testTag("record_lap_pace_spread_value"))
            Text(if (measuredKilometers < completedKilometers) "완료 ${completedKilometers}개 중 기록된 ${measuredKilometers}개 기준"
                else "완료한 1km 구간 ${measuredKilometers}개 기준",
                style = MaterialTheme.typography.bodySmall, color = RunmoniColors.Muted,
                modifier = Modifier.testTag("record_lap_pace_spread_coverage"))
            if (difference > 0) AdaptiveActions(
                first = { modifier -> PaceSpreadEdge("가장 빠른 구간", spread.fastest, "record_pace_spread_fastest",
                    selectedKilometer, onSelect, modifier) },
                second = { modifier -> PaceSpreadEdge("가장 느린 구간", spread.slowest, "record_pace_spread_slowest",
                    selectedKilometer, onSelect, modifier) },
            )
        }
    }
}

@Composable
private fun PaceSpreadEdge(label: String, splits: List<RunResultSplit>, tag: String, selectedKilometer: Int,
    onSelect: (Int) -> Unit, modifier: Modifier) {
    val first = splits.first()
    val selected = first.kilometer == selectedKilometer
    TextButton(onClick = { onSelect(first.kilometer) }, shape = RunmoniShapes.Action,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = if (selected) RunmoniColors.BlueWash else Color.Transparent),
        modifier = modifier.heightIn(min = 48.dp).testTag(tag).semantics {
            if (selected) stateDescription = "선택한 구간"
        }) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                if (selected) Icon(Icons.Outlined.Check, null, Modifier.size(16.dp), tint = RunmoniColors.RouteBlue)
            }
            Text("${formatResultPace(first.paceSeconds)} /km", style = MaterialTheme.typography.titleMedium
                .copy(fontFeatureSettings = "tnum"), color = RunmoniColors.RouteBlue)
            Text(splitRange(first) + if (splits.size > 1) " · 공동 ${splits.size}개" else "",
                style = MaterialTheme.typography.bodySmall, color = RunmoniColors.Muted)
        }
    }
}

@Composable
private fun RunPaceChart(splits: List<RunResultSplit>, completedKilometers: Int, scale: RunPaceScale,
    average: Long?, selectedKilometer: Int, onSelect: (Int) -> Unit) {
    val axisStyle = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum")
    val muted = RunmoniColors.Muted
    val ink = RunmoniColors.Ink
    val dataColor = RunmoniColors.RouteBlue
    val line = RunmoniColors.Line
    val paper = RunmoniColors.Paper
    val lastSelection by rememberUpdatedState(onSelect)
    val density = LocalDensity.current
    val measure = rememberTextMeasurer()
    val tickSizes = scale.ticksSeconds.map { seconds ->
        measure.measure(AnnotatedString(formatResultPace(seconds)), axisStyle, maxLines = 1).size
    }
    val tickWidth = with(density) { tickSizes.maxOf { it.width }.toDp() }
    val tickHeight = with(density) { tickSizes.maxOf { it.height }.toDp() }
    val chartHeight = maxOf(136.dp, tickHeight * tickSizes.size)

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth - tickWidth >= 120.dp) Column(Modifier.fillMaxWidth().clip(RunmoniShapes.Surface)
            .background(paper).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("페이스 (분:초/km) · 빠를수록 위", style = MaterialTheme.typography.labelSmall, color = muted)
            Row(Modifier.fillMaxWidth().height(chartHeight), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.fillMaxHeight().width(tickWidth), verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.End) {
                    scale.ticksSeconds.forEach { Text(formatResultPace(it), style = axisStyle, color = muted, maxLines = 1) }
                }
                Canvas(Modifier.weight(1f).fillMaxHeight().padding(start = 5.dp, end = 5.dp, top = tickHeight / 2,
                    bottom = tickHeight / 2).testTag("record_pace_plot")
                    .semantics {
                        contentDescription = "1km 구간 페이스 차트. 구간 표에서도 값을 선택할 수 있어요."
                        stateDescription = if (selectedKilometer > 0) "${selectedKilometer}번 구간 선택" else "선택한 구간 없음"
                    }
                    .pointerInput(splits, completedKilometers) {
                        detectTapGestures { touch ->
                            if (size.width > 0) {
                                val step = size.width.toDouble() / (completedKilometers - 1)
                                val kilometer = (touch.x / step).roundToInt() + 1
                                val offset = abs(touch.x - (kilometer - 1) * step)
                                if (offset <= 24.dp.toPx() && splits.binarySearchBy(kilometer) { it.kilometer } >= 0) {
                                    lastSelection(kilometer)
                                }
                            }
                        }
                    }) {
                    val paceRange = (scale.slowestSeconds - scale.fastestSeconds).toDouble()
                    fun y(seconds: Long): Float = (((seconds - scale.fastestSeconds) / paceRange) * size.height).toFloat()
                    fun x(kilometer: Int): Float = ((kilometer - 1).toDouble() /
                        (completedKilometers - 1) * size.width).toFloat()
                    scale.ticksSeconds.forEach { seconds ->
                        val y = y(seconds)
                        drawLine(line, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
                    }
                    average?.let {
                        val y = y(it)
                        drawLine(muted, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())))
                    }
                    splits.forEach { split ->
                        val center = Offset(x(split.kilometer), y(split.paceSeconds))
                        drawCircle(dataColor, radius = 3.dp.toPx(), center = center)
                        if (split.kilometer == selectedKilometer) {
                            drawCircle(ink, radius = 6.dp.toPx(), center = center, style = Stroke(1.5.dp.toPx()))
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(start = tickWidth + 13.dp, end = 5.dp),
                horizontalArrangement = Arrangement.SpaceBetween) {
                Text("1", style = axisStyle, color = muted)
                Text(completedKilometers.toString(), style = axisStyle, color = muted)
            }
            Text("구간 순서 (km)", style = axisStyle, color = muted)
            if (average != null) Text("점선 · 전체 평균 ${formatResultPace(average)} /km", style = axisStyle, color = muted)
        }
    }
}

@Composable
private fun RunSplitTable(splits: List<RunResultSplit>, selectedKilometer: Int, onSelect: (Int) -> Unit) {
    var page by rememberSaveable { mutableIntStateOf(0) }
    val lastPage = splits.lastIndex / SplitsPerPage
    val currentPage = page.coerceIn(0, lastPage)
    val firstIndex = currentPage * SplitsPerPage
    val lastIndex = minOf(firstIndex + SplitsPerPage, splits.size)
    LaunchedEffect(splits, selectedKilometer) {
        val selectedIndex = splits.indexOfFirst { it.kilometer == selectedKilometer }
        if (selectedIndex >= 0) page = selectedIndex / SplitsPerPage
    }
    val animate = rememberPageAnimationsEnabled()
    BoxWithConstraints(Modifier.fillMaxWidth().testTag("record_checkpoint_table")) {
        val compact = maxWidth / LocalDensity.current.fontScale < 264.dp
        Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("1km 통과 기록", style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() })
            Text("누적은 출발부터 해당 지점까지의 러닝 시간이에요. 일시정지는 제외해요.",
                style = MaterialTheme.typography.bodySmall, color = RunmoniColors.Muted)
            if (splits.any { it.cumulativeActiveMillis == null }) {
                Text("앞선 구간 기록이 빠진 지점은 누적 시간을 표시할 수 없어요.",
                    style = MaterialTheme.typography.bodySmall, color = RunmoniColors.Muted)
            }
            if (!compact) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("구간", "페이스 /km", "누적 시간").forEachIndexed { index, title ->
                        Text(title, Modifier.weight(1f), color = RunmoniColors.Muted,
                            textAlign = if (index == 0) TextAlign.Start else TextAlign.End,
                            style = MaterialTheme.typography.labelMedium)
                    }
                    Spacer(Modifier.size(16.dp))
                }
            }
            for (index in firstIndex until lastIndex) key(splits[index].kilometer) {
                val split = splits[index]
                val selected = split.kilometer == selectedKilometer
                val fill by animateColorAsState(if (selected) RunmoniColors.BlueWash else RunmoniColors.Paper,
                    animationSpec = if (animate) tween(150) else snap(), label = "선택 구간")
                val pace = formatResultPace(split.paceSeconds)
                val passage = split.cumulativeActiveMillis?.let(::duration)
                val numbers = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum",
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RunmoniShapes.Action).background(fill)
                    .selectable(selected, role = Role.RadioButton) { onSelect(split.kilometer) }
                    .testTag("record_split_${split.kilometer}").semantics {
                        contentDescription = "${splitRange(split)}, 페이스 $pace /km, 누적 러닝 시간 ${passage ?: "확인 불가"}"
                    }.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (compact) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(splitRange(split), style = MaterialTheme.typography.titleSmall)
                            Text("페이스 $pace /km", style = numbers)
                            Text("누적 ${passage ?: "확인 불가"}", style = numbers, color = RunmoniColors.RouteBlue)
                        }
                    } else {
                        Text(splitRange(split), Modifier.weight(1f), style = numbers)
                        Text(pace, Modifier.weight(1f),
                            textAlign = TextAlign.End, style = numbers)
                        Text(passage ?: "—", Modifier.weight(1f), textAlign = TextAlign.End, style = numbers, color = RunmoniColors.RouteBlue)
                    }
                    if (selected) Icon(Icons.Outlined.Check, null, Modifier.size(16.dp), tint = RunmoniColors.RouteBlue)
                    else Spacer(Modifier.size(16.dp))
                }
            }
        }
    }
    if (lastPage > 0) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        TextButton(onClick = { page = currentPage - 1 }, enabled = currentPage > 0,
            modifier = Modifier.heightIn(min = 48.dp).testTag("record_splits_previous")) { Text("이전") }
        Text("${firstIndex + 1}–$lastIndex / ${splits.size}", color = RunmoniColors.Muted,
            modifier = Modifier.align(Alignment.CenterVertically), style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = { page = currentPage + 1 }, enabled = currentPage < lastPage,
            modifier = Modifier.heightIn(min = 48.dp).testTag("record_splits_next")) { Text("다음") }
    }
}

private fun splitRange(split: RunResultSplit): String = "${split.kilometer - 1}–${split.kilometer} km"

private fun paceComparison(reference: String, delta: Long): String = when {
    delta == 0L -> "${reference}과 같아요."
    delta < 0L -> "${reference}보다 ${readablePaceDifference(-delta)} 빨라요."
    else -> "${reference}보다 ${readablePaceDifference(delta)} 느려요."
}

private fun readablePaceDifference(seconds: Long): String = if (seconds < 60) "${seconds}초"
    else "${seconds / 60}분 ${seconds % 60}초"
