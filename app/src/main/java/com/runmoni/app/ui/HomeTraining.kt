@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package com.runmoni.app.ui

import android.os.SystemClock
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.runmoni.app.domain.*
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.delay

@Composable
internal fun indoorBoot(): Int {
    val context = LocalContext.current
    return remember(context) { Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1) }
}

@Composable
internal fun HomeTrainingCard(state: AppState, onRun: () -> Unit, onPlan: (() -> Unit)?) {
    val timer = state.indoorTimer
    val boot = indoorBoot()
    val running = timer?.since != null && timer.boot == boot
    val interrupted = timer != null && timer.boot != boot
    val plan = state.trainingDraft
    val indoor = timer != null || state.prepareIndoor
    val goal = if (indoor) state.indoorGoal else state.plannedRunGoal
    val interval = if (indoor) state.indoorInterval else state.plannedRunInterval
    var clock by remember(timer?.id, timer?.since) { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(timer?.id, running) {
        if (running) while (true) { clock = SystemClock.elapsedRealtime(); delay(500) }
    }
    val phase = when {
        interrupted -> "RECOVERY"
        running -> "●   RECORDING"
        timer != null -> "Ⅱ   PAUSED"
        indoor -> "INDOOR"
        plan != null -> "5K   TRAINING   /   0${plan.week}"
        else -> "OUTDOOR"
    }
    val title = when {
        interrupted -> "실내 러닝 복구"
        running -> "실내 러닝 중"
        timer != null -> "실내 일시정지"
        indoor -> "실내 러닝"
        plan != null -> plan.lesson.title
        interval != null -> "시간 인터벌"
        goal != null -> "목표 러닝"
        else -> "자유 러닝"
    }
    val amount = when {
        timer != null -> duration(timer.active(clock, boot))
        !indoor && plan?.lesson == OutdoorLesson.REPEATS -> "${plan.repeats}"
        goal != null -> if (goal.kind == RunGoalKind.DISTANCE) "${goal.target}.0" else "${goal.target}"
        interval != null -> "${interval.repeats}"
        indoor -> "00:00"
        else -> "0.00"
    }
    val unit = when {
        timer != null -> ""
        goal != null -> if (goal.kind == RunGoalKind.DISTANCE) "km" else "분"
        interval != null || !indoor && plan?.lesson == OutdoorLesson.REPEATS -> "세트"
        indoor -> ""
        else -> "km"
    }
    val subtitle = when {
        interrupted -> "마지막 저장 시점"
        timer != null -> timer.goal?.let { "목표 ${it.label}" } ?: "GPS 없이 시간 측정"
        interval != null -> "${interval.runSeconds}초 · 회복 ${interval.recoverySeconds}초"
        indoor -> "타이머 · 사진 · 직접 입력"
        plan?.lesson == OutdoorLesson.EASY -> "편하게 달리기"
        plan?.lesson == OutdoorLesson.PACE -> "목표 ${plan.minutes}분 · ${pace(plan.paceSeconds)}"
        plan != null -> "400 m · 회복 90초"
        goal != null -> "목표를 정하고 달리기"
        else -> if (onPlan != null) "훈련 플랜 보기  ›" else "내 속도로 달리기"
    }
    BoxWithConstraints(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
        .background(Brush.linearGradient(listOf(Color(0xFF1D1D20), Color(0xFF282125), Color(0xFF56322E))))
        .testTag(if (timer != null) "home_active_indoor" else "home_training")) {
        Canvas(Modifier.matchParentSize()) {
            for (i in 0..7) {
                val y = size.height * (.76f + i * .032f)
                drawPath(Path().apply {
                    moveTo(0f, y)
                    quadraticTo(size.width * .69f, y - size.height * .04f, size.width, y - size.height * .44f)
                }, RunCoral.copy(alpha = if (i == 4) .95f else .33f), style = Stroke(1.dp.toPx()))
            }
        }
        val scale = LocalDensity.current.fontScale
        val spriteWidth = if (scale >= 1.3f) 58.dp else (maxWidth * .42f).coerceAtMost(116.dp)
        val numSize = ((maxWidth - spriteWidth - 32.dp).value / ((amount.length + if (unit.isEmpty()) 0 else 1) * .53f * scale)).coerceIn(24f, 64f)
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(start = 4.dp, bottom = 4.dp)) {
                    if (scale < 1.3f) Text(phase, color = Color(0xFFFFAB93), style = MaterialTheme.typography.labelMedium, letterSpacing = 1.sp)
                    Text(title, color = Color.White, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 4.dp))
                    FlowRow(verticalArrangement = Arrangement.Center, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(amount, fontFamily = RunNumberFont, fontSize = numSize.sp, lineHeight = (numSize * 1.1f).sp,
                            color = Color.White, modifier = Modifier.alignByBaseline().testTag("home_plan_value"))
                        if (unit.isNotBlank()) Text(unit, Modifier.alignByBaseline(), style = MaterialTheme.typography.titleMedium, color = Color.White)
                    }
                    val openPlan = onPlan != null && timer == null && !indoor && interval == null && scale < 1.3f
                    if (scale < 1.3f || timer != null) Text(subtitle, color = Color(0xFFE3DADB), style = MaterialTheme.typography.bodySmall,
                        modifier = if (openPlan) Modifier.clickable(role = Role.Button, onClick = { onPlan?.invoke() }).heightIn(min = 48.dp)
                            .padding(vertical = 12.dp) else Modifier.padding(vertical = 8.dp))
                }
                AvatarMini(state.profile.avatar, Modifier.width(spriteWidth).height(spriteWidth * 1.5f).testTag("home_avatar"),
                    running = timer == null || running, decorative = true)
            }
            Button(onClick = onRun, shape = RoundedCornerShape(17.dp),
                colors = ButtonDefaults.buttonColors(containerColor = RunCoral, contentColor = Color.Black),
                modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp).testTag("home_start_run")) {
                Icon(Icons.Outlined.PlayArrow, null)
                Spacer(Modifier.width(8.dp))
                Text(when {
                    state.runPersistence.finishing -> "러닝 저장 상태 보기"
                    interrupted -> "중단된 러닝 보기"
                    timer != null -> "러닝으로 돌아가기"
                    else -> "러닝 준비"
                }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
internal fun WeeklyOverview(state: AppState, today: LocalDate, onOpen: () -> Unit, onShoes: () -> Unit) {
    val journal = rememberJournal()
    val prefs = journal.prefs
    val week = remember(state.records, today) { TrainingWeek.from(state.records, today, ZoneId.systemDefault()) }
    val target = prefs.getInt("weekly", 0)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.Center) {
            Text("이번 주", Modifier.align(Alignment.CenterVertically), style = MaterialTheme.typography.titleLarge)
            TextButton(onClick = onOpen, modifier = Modifier.testTag("weekly_report")) {
                Text("주간 리포트", color = RunmoniColors.Coral)
                Icon(Icons.Outlined.ChevronRight, null, tint = RunmoniColors.Coral)
            }
        }
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            FlowRow {
                Text(if (week.timeOnly) duration(week.duration) else distance(week.meters), Modifier.alignByBaseline(),
                    fontFamily = RunNumberFont, fontSize = 42.sp, lineHeight = 48.sp)
                if (!week.timeOnly) Text(if (target > 0) " / $target km" else " km", Modifier.alignByBaseline(), color = RunmoniColors.Muted)
            }
            Text(if (week.timeOnly) "${week.records.size}회 · 시간만 기록" else "${week.records.size}회 · ${duration(week.duration)}", style = MaterialTheme.typography.bodyMedium,
                color = RunmoniColors.Muted, modifier = Modifier.padding(vertical = 12.dp))
        }
        WeekChart(week, today)
        val due = remember(journal, state.records) {
            (1..3).firstOrNull { id ->
                state.records.asSequence().filter { prefs.getInt("shoe.${it.id}", 0) == id }
                    .distinctBy { it.id }.sumOf { it.distanceMeters } >= prefs.getInt("limit.$id", 500) * 1000
            }
        }
        if (due != null) ValueRow("러닝화 0$due", "점검 거리 도달", "shoe_inspection", onShoes)
    }
}
