package com.runmoni.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import kotlin.math.roundToInt
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material3.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.runmoni.app.domain.RunGoal
import com.runmoni.app.domain.RunGoalKind

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RunGoalPicker(current: RunGoal?, onSelect: (RunGoal?) -> Unit, onDismiss: () -> Unit) {
    var mode by rememberSaveable { mutableIntStateOf(if (current?.kind == RunGoalKind.DURATION) 1 else 0) }
    var distance by rememberSaveable { mutableStateOf(current?.takeIf { it.distanceBased }?.distanceLabel ?: "5") }
    var minutes by rememberSaveable { mutableStateOf(current?.takeIf { it.kind == RunGoalKind.DURATION }?.target?.toString() ?: "30") }
    val timed = mode == 1
    val kind = if (timed) RunGoalKind.DURATION else RunGoalKind.DISTANCE
    val raw = if (timed) minutes else distance
    val goal = if (timed) RunGoal.fromStorage(kind.name, raw.toIntOrNull() ?: 0)
        else raw.toDoubleOrNull()?.let { RunGoal.kilometers(it) }
    val limit = if (timed) 600 else 100
    val unit = if (timed) "분" else "km"
    val change: (String) -> Unit = { if (timed) minutes = it else distance = it }
    TrainingSheet("오늘의 러닝 목표", onDismiss, footer = {
        Button(onClick = { onSelect(if (mode == 2) null else goal) }, enabled = mode == 2 || goal != null,
            modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp).testTag(if (mode == 2) "run_goal_none" else "run_goal_apply")) {
            Text(if (mode == 2) "목표 없이 달리기" else goal?.let { "${it.label} 목표 설정" } ?: if (timed) "1~600분 입력" else "0.001~100 km 입력")
        }
    }) {
        val focus = LocalFocusManager.current
        DestinationTabs(listOf("거리","시간","목표 없음"), mode, { focus.clearFocus(); mode = it }, "goal_mode")
        if (mode == 2) {
            Text("목표 없이도 거리와 시간은 기록돼요.", Modifier.padding(vertical = 32.dp))
        } else key(mode) {
            NumberEntry(if (timed) "목표 시간 (분)" else "목표 거리 (km)",raw,unit,goal != null,"goal_value",change)
            if (goal?.kind != RunGoalKind.METERS) GoalScale((raw.toDoubleOrNull()?.roundToInt() ?: 1).coerceIn(1,limit), limit, if (timed) 5 else 1, unit) { focus.clearFocus(); change(it.toString()) }
            HorizontalDivider(color = RunmoniColors.Line)
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.Center) {
                Text("바로 설정",Modifier.padding(vertical = 15.dp), style = MaterialTheme.typography.labelMedium, color = RunmoniColors.Muted)
                (if (timed) listOf(10,20,30,60) else listOf(1,3,5,10)).forEach { target ->
                    val preset = RunGoal(kind,target)
                    TextButton({ onSelect(preset) }, Modifier.sizeIn(minWidth = 48.dp,minHeight = 48.dp)
                        .testTag("run_goal_${kind.name}_$target"), contentPadding = PaddingValues(horizontal = 4.dp)) { Text(preset.label) }
                }
            }
        }
    }
}

@Composable
private fun GoalScale(value: Int, maximum: Int, step: Int, unit: String, select: (Int) -> Unit) {
    val ink = RunmoniColors.Ink
    val accent = RunmoniColors.Coral
    val density = LocalDensity.current
    val view = androidx.compose.ui.platform.LocalView.current
    val spacing = with(density) { 54.dp.toPx() }
    val latest by rememberUpdatedState(value)
    val choose by rememberUpdatedState(select)
    val ticks = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = android.graphics.Paint.Align.CENTER
    } }
    fun move(target: Int) = choose(target.coerceIn(1,maximum))
    Canvas(Modifier.fillMaxWidth().height(86.dp).testTag("goal_scale")
        .semantics {
            stateDescription = "$value $unit"
            progressBarRangeInfo = ProgressBarRangeInfo(value.toFloat(), 1f..maximum.toFloat(), maximum-2)
            setProgress { move(it.roundToInt()); true }
        }
        .pointerInput(step,spacing) {
            detectTapGestures { move(latest + ((it.x-size.width/2f)/spacing*step).roundToInt()) }
        }
        .pointerInput(step,spacing) {
            var position = 0f
            detectHorizontalDragGestures(onDragStart = { position = latest.toFloat() }) { _,delta ->
                position = (position - delta/spacing*step).coerceIn(1f,maximum.toFloat())
                if (position.roundToInt() != latest) {
                    view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                    move(position.roundToInt())
                }
            }
        }) {
        val count = (size.width / spacing * 2.5f).toInt()
        for (i in -count..count) {
            val n = value + i*step/5f
            if (n !in 1f..maximum.toFloat()) continue
            val x = center.x + i * spacing / 5f
            val major = if (step == 1) i % 5 == 0 else n.toInt() % step == 0
            val color = if (i == 0) accent else ink.copy(alpha = if (major) .8f else .42f)
            drawLine(color, Offset(x,10.dp.toPx()),Offset(x,(if (i==0) 49 else if (major) 38 else 25).dp.toPx()),
                (if(i==0) 3 else 1).dp.toPx())
            if (major && x > 14.dp.toPx() && x < size.width-14.dp.toPx()) {
                ticks.color = color.toArgb()
                ticks.textSize = 15.dp.toPx()
                drawContext.canvas.nativeCanvas.drawText(n.toInt().toString(), x,68.dp.toPx(),ticks)
            }
        }
    }
}

@Composable
internal fun ActiveRunGoal(goal: RunGoal, distanceMeters: Double, activeDurationMillis: Long, compact: Boolean = false) {
    val progress = goal.progress(distanceMeters, activeDurationMillis)
    val label = if (progress.reached) "목표 달성"
        else "남은 ${if (goal.distanceBased) "거리" else "시간"} ${progress.remainingLabel}"
    if (compact) Text(label, style = MaterialTheme.typography.labelSmall, color = RunmoniTrack.Highlight,
        modifier = Modifier.testTag("active_run_goal_progress"))
    else Surface(Modifier.fillMaxWidth().testTag("active_run_goal"), shape = RunmoniShapes.Action, color = RunmoniColors.Paper) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Flag, null, Modifier.size(18.dp), tint = RunmoniColors.Primary)
                Text("목표 ${goal.label}", style = MaterialTheme.typography.titleSmall)
            }
            Text(label,
                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("active_run_goal_progress"))
            LinearProgressIndicator(progress = { progress.fraction }, modifier = Modifier.fillMaxWidth())
        }
    }
}
