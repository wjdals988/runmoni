package com.runmoni.app.ui

import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.runmoni.app.domain.*
import kotlinx.coroutines.*

@Composable
internal fun IndoorScreen(state: AppState, actions: AppActions, outdoor: () -> Unit, saved: (String) -> Unit) {
    val timer = state.indoorTimer
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    var editor by rememberSaveable { mutableStateOf(0) }
    var confirm by remember { mutableStateOf(false) }
    var goalOpen by remember { mutableStateOf(false) }
    var intervalOpen by remember { mutableStateOf(false) }
    val goal = state.indoorGoal
    val interval = state.indoorInterval
    val minutes = goal?.target ?: 0
    fun send(command: IndoorCommand, done: () -> Unit = {}) {
        if (busy) return
        busy = true
        error = false
        scope.launch {
            try {
                if (actions.indoor(command)) done() else error = true
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = true }
            finally { busy = false }
        }
    }

    if (editor != 0) {
        var pending by remember { mutableStateOf<IndoorCommand.Save?>(null) }
        fun submit(entry: IndoorCommand.Save) {
            pending = null
            send(entry) {
                editor = 0
                saved(entry.decision?.takeIf { it.choice == OverlapChoice.KEEP_EXISTING }?.peer ?: entry.id)
            }
        }
        fun overlaps(entry: IndoorCommand.Save) = state.records.filter {
            it.watchSource != null && sessionsOverlap(minOf(entry.timer?.started ?: entry.finished, entry.finished - entry.millis),
                entry.finished, it.startedAtMillis, it.finishedAtMillis)
        }
        IndoorEditor(timer, editor == 1, busy, error, { editor = 0; error = false }) { entry ->
            if (overlaps(entry).isEmpty()) submit(entry) else pending = entry
        }
        pending?.let { entry ->
            val matches = overlaps(entry)
            if (matches.isEmpty()) LaunchedEffect(entry) { pending = null }
            else OverlapReview(matches, entry.metrics.source.label, entry.meters, entry.millis, false,
                { pending = null }) { submit(entry.copy(decision = it)) }
        }
        return
    }
    BackHandler(timer == null && !busy, outdoor)
    val context = LocalContext.current
    val boot = remember { Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1) }
    val running = timer?.since != null && boot == timer.boot
    var now by remember(timer) { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(timer) {
        while (running) {
            now = SystemClock.elapsedRealtime()
            delay(250)
        }
    }
    val elapsed = timer?.active(now, boot) ?: 0
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) {
            ScreenContent(spacing = 16.dp, topPadding = 16.dp) {
                Text(if (timer == null) "러닝 준비" else "실내 러닝", style = MaterialTheme.typography.headlineLarge)
                if (timer == null) DestinationTabs(listOf("야외","실내"),1,{ if (it == 0 && !busy) outdoor() },"run_env")
                Surface(shape = RunmoniShapes.Surface, color = Color(0xFF151515), contentColor = Color.White) {
                    Column(Modifier.fillMaxWidth().padding(20.dp),verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(8.dp).background(if (running) RunCoral else Color.LightGray,
                                androidx.compose.foundation.shape.CircleShape))
                            Spacer(Modifier.width(8.dp))
                            Text(when { timer == null -> "러닝머신"; running -> "시간 측정 중"; else -> "일시정지" },
                                style = MaterialTheme.typography.labelLarge)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            BoxWithConstraints(Modifier.weight(1f)) {
                                val available = maxWidth.value / androidx.compose.ui.platform.LocalDensity.current.fontScale
                                val size = (available / (if (elapsed >= 3_600_000) 3.7f else 2.4f)).coerceIn(22f, 66f)
                                Text(if (timer == null) "00:00" else duration(elapsed), Modifier.testTag("indoor_clock"),
                                    fontFamily = RunNumberFont, fontSize = size.sp, lineHeight = (size + 6).sp,
                                    style = MaterialTheme.typography.displaySmall.copy(fontFeatureSettings = "tnum"))
                            }
                            MiniMi(state.profile.avatar,Modifier.size(78.dp),running)
                        }
                        HorizontalDivider(color = Color(0xFF484848))
                        Text(when {
                            timer == null -> "GPS 없이 시간을 재고, 종료 후 거리를 입력해요."
                            !running -> "시간 측정을 멈췄어요. 종료 후에도 기록을 수정할 수 있어요."
                            timer.interval == null -> "GPS 없이 시간을 재고 있어요."
                            else -> "회복 중에도 시간이 흘러요. 쉬려면 일시정지를 눌러 주세요."
                        },
                            color = Color(0xFFDFDFDF),style = MaterialTheme.typography.bodyMedium)
                    }
                }
                if (timer == null) {
                    Column {
                        ValueRow("시간 목표",goal?.label ?: "설정 안 함","indoor_goal") { goalOpen = true }
                        ValueRow("시간 인터벌",interval?.let { "${it.runSeconds}초 / ${it.recoverySeconds}초 × ${it.repeats}회" }
                            ?: "설정 안 함","indoor_interval") { intervalOpen = true }
                    }
                    IndoorPlans(goal, interval, actions)
                    Text("이미 달리셨나요?",style = MaterialTheme.typography.titleMedium)
                    Column {
                        ValueRow("사진으로 기록 추가","촬영 · 갤러리","indoor_photo") { if (!busy) editor = 1 }
                        ValueRow("직접 입력","시간 · 거리","indoor_manual") { if (!busy) editor = 2 }
                    }
                    RunPersistenceNotice(state.runPersistence, actions::retryRunPersistence)
                } else {
                    timer.goal?.let { ActiveRunGoal(it,0.0,elapsed) }
                    timer.interval?.let { RunIntervalLive(it,elapsed) }
                    if (timer.boot != boot) SmallNote("기기 재시작 전 마지막 저장 시간은 ${duration(timer.accumulated)}이에요. 이어서 달리거나 종료 후 러닝머신에 표시된 시간으로 수정하세요.")
                    else SmallNote("같은 기기 부팅 중에는 화면을 꺼도 시간을 계산해요. 재부팅 시에는 마지막 저장 시간부터 복구해요.")
                    if (timer.interval?.vibration == true)
                        SmallNote("탭을 옮겨도 단계가 바뀌면 진동해요. 무음, 화면 잠금, 절전 상태에서는 진동하지 않을 수 있어요.")
                    TextButton({ confirm = true }, enabled = !busy) { Text("러닝 취소",color = MaterialTheme.colorScheme.error) }
                }
                if (error) Text("변경을 저장하지 못했어요. 기기 저장 공간과 진행 중인 러닝을 확인해 주세요.",color = MaterialTheme.colorScheme.error)
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp,vertical = 12.dp),horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (timer == null) Button({ send(IndoorCommand.Start(goal,interval)) },
                enabled = !busy && !state.runPersistence.blocksNewRun,
                modifier = Modifier.weight(1f).heightIn(min = 60.dp).testTag("indoor_start"), shape = RunmoniShapes.Action) {
                Icon(Icons.Outlined.PlayArrow,null)
                Text("실내 러닝 시작")
            } else {
                Button({ send(IndoorCommand.Toggle(timer)) },enabled = !busy,
                    modifier = Modifier.weight(1f).heightIn(min = 60.dp).testTag("indoor_toggle"),shape = RunmoniShapes.Action) {
                    Text(if (timer.since != null) "일시정지" else "재개")
                }
                FilledTonalButton({
                    if (timer.since != null) send(IndoorCommand.Toggle(timer)) { editor = 1 } else editor = 1
                },enabled = !busy,modifier = Modifier.weight(1f).heightIn(min = 60.dp).testTag("indoor_finish"),shape = RunmoniShapes.Action) {
                    Text("종료 및 기록")
                }
            }
        }
    }
    if (confirm && timer != null) DismissibleAlertDialog({ confirm = false },
        confirmButton = { TextButton({ confirm = false; send(IndoorCommand.Discard(timer)) }) { Text("기록 버리기") } },
        title = { Text("실내 러닝을 취소할까요?") }, text = { Text("측정한 시간이 삭제돼요.") },
        dismissButton = { TextButton({ confirm = false }) { Text("돌아가기") } })
    if (intervalOpen) RunIntervalPicker(interval, { actions.planIndoor(goal, it); intervalOpen = false },{ intervalOpen = false })
    if (goalOpen) {
        var draft by rememberSaveable { mutableStateOf((minutes.takeIf { it > 0 } ?: 30).toString()) }
        val valid = draft.toIntOrNull() in 1..600
        TrainingSheet("시간 목표", { goalOpen = false },footer = {
            Button({ actions.planIndoor(RunGoal(RunGoalKind.DURATION, draft.toInt()), interval); goalOpen = false },Modifier.fillMaxWidth(),enabled = valid) { Text("목표 설정") }
        }) {
            NumberEntry("시간 목표",draft,"분",valid,"indoor_minutes") { draft = it }
            SmallNote("1~600분")
            TextButton({ actions.planIndoor(null, interval); goalOpen = false }) { Text("목표 없이 달리기") }
        }
    }
}

@Composable
private fun IndoorPlans(goal: RunGoal?, interval: RunIntervalPlan?, actions: AppActions) {
    val context = LocalContext.current
    val store = remember(context) { context.getSharedPreferences("runmoni", android.content.Context.MODE_PRIVATE) }
    val key = "indoorTraining.v1"
    var plans by remember(store) { mutableStateOf(RunTrainingPreset.decode(store.getString(key, null))) }
    var remove by remember { mutableStateOf<RunTrainingPreset?>(null) }
    val draft = if (goal == null && interval == null) null else RunTrainingPreset(goal,interval)
    fun update(list: List<RunTrainingPreset>) {
        store.edit().putString(key, RunTrainingPreset.encode(list)).apply()
        plans = list
    }
    if (plans.isNotEmpty()) Column {
        Text("저장한 실내 훈련",style = MaterialTheme.typography.titleMedium)
        plans.forEachIndexed { index, plan ->
            val stage = plan.interval
            val label = stage?.let { "${it.runSeconds}초 달리기 · ${it.recoverySeconds}초 회복 × ${it.repeats}" } ?: "시간 목표 러닝"
            val total = stage?.let { duration((it.runSeconds + it.recoverySeconds) * 1000L * it.repeats) }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).clickable { actions.planIndoor(plan.goal, stage) }
                    .heightIn(min = 56.dp).padding(vertical = 8.dp)) {
                    Text(label, style = MaterialTheme.typography.titleSmall)
                    Text(listOfNotNull("실내", plan.goal?.let { "목표 ${it.label}" }, total?.let { "세트 $it" },
                        if (plan == draft) "선택됨" else null).joinToString(" · "), color = RunmoniColors.Muted,
                        style = MaterialTheme.typography.bodySmall)
                }
                IconButton({ remove = plan }) { Icon(Icons.Outlined.Close, "실내 훈련 ${index+1} 삭제") }
            }
        }
    }
    remove?.let { selected ->
        DismissibleAlertDialog({ remove = null }, title = { Text("저장한 실내 훈련을 삭제할까요?") },
            text = { Text("이미 완료한 실내 기록에는 영향이 없어요.") },
            confirmButton = { TextButton({ update(plans - selected); remove = null }) { Text("삭제") } },
            dismissButton = { TextButton({ remove = null }) { Text("취소") } })
    }
    if (draft != null && draft !in plans) {
        if (plans.size < RunTrainingPreset.Limit)
            ValueRow("이 실내 훈련 저장", "${plans.size} / ${RunTrainingPreset.Limit}", "indoor_plan_save") { update(plans + draft) }
        else SmallNote("실내 훈련을 추가하려면 저장한 훈련을 하나 삭제하세요.")
    }
}
