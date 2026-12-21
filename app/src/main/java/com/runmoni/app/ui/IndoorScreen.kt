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
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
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
    var minutes by rememberSaveable { mutableIntStateOf(state.plannedRunGoal?.takeIf { it.kind == RunGoalKind.DURATION }?.target ?: 0) }
    val goal = RunGoal.fromStorage("DURATION",minutes)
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
        IndoorEditor(timer, editor == 1, busy, error, { editor = 0; error = false }) { entry ->
            send(entry) { editor = 0; saved(entry.id) }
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
    val stage = timer?.interval?.progress(elapsed)
    val view = LocalView.current
    var previous by remember(timer) { mutableStateOf(stage?.index) }
    LaunchedEffect(stage?.index) {
        if (running && previous != stage?.index && timer?.interval?.vibration == true)
            view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        previous = stage?.index
    }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) {
            ScreenContent(spacing = 16.dp, topPadding = 16.dp) {
                Text(if (timer == null) "러닝 준비" else "실내 러닝", style = MaterialTheme.typography.headlineLarge)
                if (timer == null) DestinationTabs(listOf("야외","실내"),1,{ if (it == 0 && !busy) outdoor() },"run_env")
                Surface(shape = RunmoniShapes.Surface, color = Color(0xFF151515), contentColor = Color.White) {
                    Column(Modifier.fillMaxWidth().padding(20.dp),verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(8.dp).background(if (running) Color(0xFFFF796D) else Color.LightGray,
                                androidx.compose.foundation.shape.CircleShape))
                            Spacer(Modifier.width(8.dp))
                            Text(when { timer == null -> "러닝머신"; running -> "시간 측정 중"; else -> "일시정지" },
                                style = MaterialTheme.typography.labelLarge)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(if (timer == null) "00:00" else duration(elapsed),
                                Modifier.weight(1f).testTag("indoor_clock"),fontSize = if (elapsed >= 3600000) 32.sp else 46.sp,
                                fontWeight = FontWeight.Bold, style = MaterialTheme.typography.displaySmall.copy(fontFeatureSettings = "tnum"))
                            MiniMi(state.profile.avatar,Modifier.size(78.dp),running)
                        }
                        HorizontalDivider(color = Color(0xFF484848))
                        Text(if (timer == null) "GPS 없이 시간을 재고, 종료 후 거리를 입력해요." else "회복 중에도 시간이 흘러요. 쉬려면 일시정지를 눌러 주세요.",
                            color = Color(0xFFDFDFDF),style = MaterialTheme.typography.bodyMedium)
                    }
                }
                if (timer == null) {
                    Column {
                        ValueRow("시간 목표",goal?.label ?: "설정 안 함","indoor_goal") { goalOpen = true }
                        ValueRow("시간 인터벌",state.plannedRunInterval?.let { "${it.runSeconds}초 / ${it.recoverySeconds}초 × ${it.repeats}회" }
                            ?: "설정 안 함","indoor_interval") { intervalOpen = true }
                    }
                    Text("이미 달리셨나요?",style = MaterialTheme.typography.titleMedium)
                    Column {
                        ValueRow("사진으로 기록 추가","촬영 · 갤러리","indoor_photo") { if (!busy) editor = 1 }
                        ValueRow("직접 입력","시간 · 거리","indoor_manual") { if (!busy) editor = 2 }
                    }
                    RunPersistenceNotice(state.runPersistence, actions::retryRunPersistence)
                } else {
                    timer.goal?.let { ActiveRunGoal(it,0.0,elapsed) }
                    timer.interval?.let { RunIntervalLive(it,elapsed) }
                    if (timer.boot != boot) SmallNote("기기가 재시작됐어요. 마지막으로 저장한 시간부터 이어가거나 종료 후 시간을 수정하세요.")
                    SmallNote("화면을 끄면 시간은 계속 계산돼요. 구간 알림은 이 화면에서만 제공해요.")
                    TextButton({ confirm = true }, enabled = !busy) { Text("러닝 취소",color = MaterialTheme.colorScheme.error) }
                }
                if (error) Text("변경을 저장하지 못했어요. 기기 저장 공간과 진행 중인 러닝을 확인해 주세요.",color = MaterialTheme.colorScheme.error)
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp,vertical = 12.dp),horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (timer == null) Button({ send(IndoorCommand.Start(goal,state.plannedRunInterval)) },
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
    if (intervalOpen) RunIntervalPicker(state.plannedRunInterval, { actions.setRunInterval(it); intervalOpen = false },{ intervalOpen = false })
    if (goalOpen) {
        var draft by rememberSaveable { mutableStateOf((minutes.takeIf { it > 0 } ?: 30).toString()) }
        val valid = draft.toIntOrNull() in 1..600
        TrainingSheet("시간 목표", { goalOpen = false },footer = {
            Button({ minutes = draft.toInt(); goalOpen = false },Modifier.fillMaxWidth(),enabled = valid) { Text("목표 설정") }
        }) {
            NumberEntry("시간 목표",draft,"분",valid,"indoor_minutes") { draft = it }
            SmallNote("1~600분")
            TextButton({ minutes = 0; goalOpen = false }) { Text("목표 없이 달리기") }
        }
    }
}
