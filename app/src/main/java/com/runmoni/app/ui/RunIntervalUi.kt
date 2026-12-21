package com.runmoni.app.ui

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.Canvas
import androidx.compose.material3.Button
import androidx.compose.material3.Slider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import kotlin.math.roundToInt
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.runmoni.app.domain.RunIntervalPlan
import com.runmoni.app.domain.RunIntervalStage

@Composable
internal fun RunIntervalPicker(current: RunIntervalPlan?, onSelect: (RunIntervalPlan?) -> Unit, onDismiss: () -> Unit) {
    val initial = current ?: RunIntervalPlan.Default
    var run by rememberSaveable { mutableStateOf(initial.runSeconds.toString()) }
    var recovery by rememberSaveable { mutableStateOf(initial.recoverySeconds.toString()) }
    var repeats by rememberSaveable { mutableStateOf(initial.repeats.toString()) }
    var vibration by rememberSaveable { mutableStateOf(initial.vibration) }
    val selected = RunIntervalPlan.fromStorage(run.toIntOrNull() ?: 0, recovery.toIntOrNull() ?: 0,
        repeats.toIntOrNull() ?: 0, vibration)
    var editing by rememberSaveable { mutableIntStateOf(-1) }
    val labels = listOf("달리기", "회복", "반복")
    val tags = listOf("run_interval_run","run_interval_recovery","run_interval_repeats")
    var draft by rememberSaveable { mutableStateOf("") }
    val bounds = if (editing == 2) RunIntervalPlan.RepeatCount else RunIntervalPlan.PhaseSeconds
    val valid = draft.toIntOrNull()?.let { it in bounds } == true
    val plan = if (editing < 0) selected else if (!valid) null else when (editing) {
        0 -> selected?.copy(runSeconds = draft.toInt())
        1 -> selected?.copy(recoverySeconds = draft.toInt())
        else -> selected?.copy(repeats = draft.toInt())
    }
    fun dismiss() { if (editing >= 0) editing = -1 else onDismiss() }
    TrainingSheet(labels.getOrNull(editing) ?: "시간 인터벌", ::dismiss, footer = {
        Button(onClick = {
            when (editing) {
                -1 -> selected?.let(onSelect)
                0 -> run = draft
                1 -> recovery = draft
                2 -> repeats = draft
            }
            editing = -1
        }, enabled = plan != null, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
            .testTag(if (editing < 0) "run_interval_confirm" else "interval_done")) {
            Text(if (editing < 0) "${repeats}세트 적용" else "완료")
        }
    }) {
        if (plan != null) IntervalOverview(plan)
        if (editing >= 0) {
            val index = editing
            val unit = if (editing == 2) "회" else "초"
            NumberEntry(labels[index],draft,unit,valid,tags[editing]) { draft = it }
            Text("${bounds.first}~${bounds.last}$unit",color = if(valid) RunmoniColors.Muted else MaterialTheme.colorScheme.error)
            Slider(value = (draft.toIntOrNull() ?: bounds.first).coerceIn(bounds).toFloat(),
                onValueChange = { draft = it.roundToInt().toString() },
                valueRange = bounds.first.toFloat()..bounds.last.toFloat(),
                modifier = Modifier.semantics { contentDescription = labels[index] + " 조정 ($unit)" })
        } else {
            listOf(run,recovery,repeats).forEachIndexed { index, value ->
                ValueRow(labels[index],if(index == 2) "${value}회" else duration(value.toLong()*1000),tags[index]+"_row") {
                    draft = value
                    editing = index
                }
            }
            ToggleRow("단계 전환 진동","달리기와 회복이 바뀔 때 알려줘요",vibration,{ vibration = it },tag = "run_interval_vibration")
            SmallNote("회복 중 멈춰도 시간은 흘러요. 시간을 멈추려면 러닝을 일시정지하세요.")
            if(current != null) TextButton({ onSelect(null) }, Modifier.testTag("run_interval_clear")) { Text("인터벌 해제") }
        }
    }
}

@Composable
private fun IntervalOverview(plan: RunIntervalPlan) {
    val total = (plan.runSeconds+plan.recoverySeconds)*plan.repeats*1000L
    Text("총 훈련 시간",color = RunmoniColors.Muted,style = MaterialTheme.typography.labelLarge)
    Text(duration(total),style = MaterialTheme.typography.displaySmall,modifier = Modifier.testTag("interval_total"))
    val runColor = RunmoniColors.Coral
    val rest = RunmoniColors.Muted
    Canvas(Modifier.fillMaxWidth().height(60.dp).padding(vertical = 8.dp)) {
        val pitch = size.width / plan.repeats
        val gap = minOf(pitch*.1f,4.dp.toPx())
        val width = pitch - gap*2
        val active = (width*plan.runSeconds/(plan.runSeconds+plan.recoverySeconds)).coerceIn(width*.08f,width*.92f)
        repeat(plan.repeats) { i ->
            val left = pitch*i
            drawRect(runColor, Offset(left,0f), Size(active,size.height))
            drawRect(rest, Offset(left+active+gap,size.height*.58f), Size(width-active,size.height*.42f))
        }
    }
    Text("달리기 ${plan.runSeconds}초 · 회복 ${plan.recoverySeconds}초 × ${plan.repeats}회",
        style = MaterialTheme.typography.labelMedium, color = RunmoniColors.Muted, modifier = Modifier.padding(bottom = 8.dp))
}

internal fun runIntervalDescription(plan: RunIntervalPlan): String =
    "달리기 ${duration(plan.runSeconds * 1_000L)} · 회복 ${duration(plan.recoverySeconds * 1_000L)} · ${plan.repeats}회"

@Composable
internal fun RunIntervalLive(plan: RunIntervalPlan, activeMillis: Long) {
    val progress = plan.progress(activeMillis)
    Column(Modifier.fillMaxWidth().testTag("active_run_interval"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val stage = if (progress.stage == RunIntervalStage.COMPLETE) progress.stage.label
            else "${progress.stage.label} · ${progress.repeat}/${plan.repeats}회"
        Text(stage, style = MaterialTheme.typography.titleSmall, color = RunmoniTrack.Highlight,
            modifier = Modifier.testTag("active_run_interval_stage").semantics { liveRegion = LiveRegionMode.Polite })
        if (progress.stage == RunIntervalStage.COMPLETE) {
            Text("러닝 기록은 계속돼요", style = MaterialTheme.typography.bodySmall, color = RunmoniTrack.Detail)
        } else {
            val leftSeconds = (progress.stageRemainingMillis + 999) / 1_000
            Text("남은 시간 ${duration(leftSeconds * 1_000)}",
                style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"), color = RunmoniTrack.Detail,
                modifier = Modifier.testTag("active_run_interval_remaining"))
        }
    }
}

@Composable
internal fun RunIntervalResult(plan: RunIntervalPlan?, activeMillis: Long, modifier: Modifier = Modifier) {
    if (plan == null) return
    var expanded by rememberSaveable { mutableStateOf(false) }
    val progress = plan.progress(activeMillis)
    Surface(modifier.fillMaxWidth().testTag("run_interval_result"), shape = RunmoniShapes.Action, color = RunmoniColors.Paper) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("시간 인터벌", style = MaterialTheme.typography.titleMedium)
            Text(runIntervalDescription(plan), style = MaterialTheme.typography.bodySmall, color = RunmoniColors.Muted)
            Text("완료한 구간 · 달리기 ${progress.completedRuns}/${plan.repeats} · 회복 ${progress.completedRecoveries}/${plan.repeats}",
                style = MaterialTheme.typography.bodyMedium)
            if (progress.stage != RunIntervalStage.COMPLETE && progress.stageElapsedMillis > 0) {
                Text("${progress.repeat}번째 ${progress.stage.label}에서 종료 · ${intervalResultTime(progress.stageElapsedMillis)}",
                    style = MaterialTheme.typography.bodySmall, color = RunmoniColors.Muted)
            }
            if (activeMillis > 0) {
                TextButton(onClick = { expanded = !expanded },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("run_interval_result_expand")) {
                    Text(if (expanded) "단계별 기록 접기" else "단계별 기록 보기")
                }
                if (expanded) Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    plan.setResults(activeMillis).forEach { set ->
                        Column(Modifier.fillMaxWidth().testTag("run_interval_result_set_${set.repeat}"),
                            verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("${set.repeat}회차", style = MaterialTheme.typography.titleSmall)
                            Text(resultStageLabel("달리기", set.runMillis, plan.runSeconds), style = MaterialTheme.typography.bodyMedium)
                            Text(resultStageLabel("회복", set.recoveryMillis, plan.recoverySeconds), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }
}

private fun intervalResultTime(millis: Long): String = if (millis < 1_000) "1초 미만" else duration(millis)

private fun resultStageLabel(label: String, millis: Long, targetSeconds: Int): String {
    if (millis == 0L) return "$label · 시작 전"
    val elapsed = intervalResultTime(millis)
    return if (millis < targetSeconds * 1_000L) "$label $elapsed · 미완료" else "$label $elapsed"
}
