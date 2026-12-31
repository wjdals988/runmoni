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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.geometry.Size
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
internal fun HomeTrainingCard(state: AppState, onRun: () -> Unit, onPlan: (() -> Unit)?,
    actions: AppActions? = null, today: LocalDate = LocalDate.now()) {
    val timer = state.indoorTimer
    val boot = indoorBoot()
    val running = timer?.since != null && timer.boot == boot
    val interrupted = timer != null && timer.boot != boot
    val indoor = timer != null || state.prepareIndoor
    val journal = rememberJournal()
    val calendar = remember(journal) { journal.calendar() }
    var selection by rememberSaveable(today.toEpochDay()) { mutableLongStateOf(today.toEpochDay()) }
    val day = LocalDate.ofEpochDay(selection)
    val showDates = actions != null && !indoor && state.runPersistence.initialized &&
        (calendar != null || LocalDensity.current.fontScale < 1.5f) &&
        !state.runPersistence.historyUnavailable && !state.runPersistence.finishing
    val slot = if (showDates) calendar?.slots?.singleOrNull { it.date == day } else null
    val completed = remember(journal, slot, state.records) { slot?.let { journal.completed(it, state.records) } }
    val preview = showDates && day != today
    val canSuggest = !indoor && state.trainingDraft == null && state.plannedRunGoal == null && state.plannedRunInterval == null
    val suggested = slot?.plan?.takeIf { canSuggest && completed == null && !preview }
    val plan = if (preview) slot?.plan else state.trainingDraft ?: suggested
    val rest = slot == null && showDates && (preview || canSuggest) && calendar != null &&
        day >= calendar.start && day < calendar.start.plusWeeks(6)
    val goal = when {
        preview -> plan?.goal
        indoor -> state.indoorGoal
        else -> plan?.goal ?: state.plannedRunGoal
    }
    if (showDates) TrainingDates(day, today, calendar, state.records) { selection = it.toEpochDay() }
    val interval = if (preview) null else if (indoor) state.indoorInterval else state.plannedRunInterval
    var clock by remember(timer?.id, timer?.since) { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(timer?.id, running) {
        if (running) while (true) { clock = SystemClock.elapsedRealtime(); delay(500) }
    }
    val phase = when {
        preview -> day.shortDate
        interrupted -> "RECOVERY"
        running -> "●   RECORDING"
        timer != null -> "Ⅱ   PAUSED"
        indoor -> "INDOOR"
        plan != null -> "5K   TRAINING   /   0${plan.week}"
        else -> "OUTDOOR"
    }
    val title = when {
        completed != null && (preview || canSuggest) -> "훈련 완료"
        rest -> "휴식일"
        preview && slot == null -> "예정된 훈련 없음"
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
        completed != null && (preview || canSuggest) -> distance(completed.distanceMeters)
        rest || preview && slot == null -> "REST"
        timer != null -> duration(timer.active(clock, boot))
        !indoor && plan?.lesson == OutdoorLesson.REPEATS -> "400m × ${plan.repeats}"
        goal != null -> if (goal.distanceBased) goal.distanceLabel else "${goal.target}"
        interval != null -> "${interval.repeats}"
        indoor -> "00:00"
        else -> "0.00"
    }
    val unit = when {
        completed != null && (preview || canSuggest) -> "km"
        rest || preview && slot == null -> ""
        plan?.lesson == OutdoorLesson.REPEATS && !indoor -> ""
        timer != null -> ""
        goal != null -> if (goal.distanceBased) "km" else "분"
        interval != null -> "세트"
        indoor -> ""
        else -> "km"
    }
    val subtitle = when {
        completed != null && (preview || canSuggest) -> "${slot?.plan?.lesson?.title} · ${duration(completed.activeDurationMillis)}"
        rest -> "가볍게 쉬어 가세요"
        preview && slot == null -> "주간 일정 보기"
        interrupted -> "마지막 저장 시점"
        timer != null -> timer.goal?.let { "목표 ${it.label}" } ?: "GPS 없이 시간 측정"
        interval != null -> "${interval.runSeconds}초 · 회복 ${interval.recoverySeconds}초"
        indoor -> "타이머 · 사진 · 직접 입력"
        plan?.lesson == OutdoorLesson.EASY -> "편하게 달리기"
        plan?.lesson == OutdoorLesson.PACE -> "목표 ${plan.minutes}분 · ${pace(plan.paceSeconds)}"
        plan != null -> "세트 사이 90초 회복"
        goal != null -> "목표를 정하고 달리기"
        else -> if (onPlan != null) "훈련 플랜 보기  ›" else "내 속도로 달리기"
    }
    BoxWithConstraints(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
        .background(Brush.linearGradient(listOf(Color(0xFF19182D), Color(0xFF4C3045), Color(0xFFED805E))))
        .testTag(if (timer != null) "home_active_indoor" else "home_training")) {
        Canvas(Modifier.matchParentSize()) {
            val w = size.width
            val h = size.height
            drawCircle(Color(0xFFFFDA91), minOf(w, h) * .20f, Offset(.90f * w, .31f * h))
            for (layer in 0..1) {
                val blocks = listOf(.43f, .36f, .39f, .42f, .32f, .36f, .4f, .29f, .42f, .36f, .28f, .37f, .43f, .4f)
                val tint = if (layer == 0) Color(0xFF60364A) else Color(0xFF37283F)
                blocks.forEachIndexed { i, ratio ->
                    val left = i * w / blocks.size - layer * w * .04f
                    val top = ratio * h + .08f * h * layer
                    drawRect(tint, Offset(left, top), Size(w / blocks.size + 1f, h * .65f - top))
                }
            }
            drawRect(Brush.verticalGradient(listOf(Color(0xFF2A2036), Color(0xFF7D4150)), .55f * h, .85f * h),
                Offset(0f, h * .54f), Size(w, h * .46f))
            drawRect(Brush.horizontalGradient(listOf(Color(0xDD1C1B32), Color.Transparent), endX = w * .85f))
            for (i in 0..7) {
                val y = size.height * (.73f + i * .036f)
                drawPath(Path().apply {
                    moveTo(0f, y)
                    quadraticTo(size.width * .69f, y - size.height * .04f, size.width, y - size.height * .29f)
                }, RunCoral.copy(alpha = if (i == 4) .74f else .28f), style = Stroke(1.dp.toPx()))
            }
        }
        val scale = LocalDensity.current.fontScale
        val spriteWidth = if (scale >= 1.3f) 58.dp else (maxWidth * .42f).coerceAtMost(116.dp)
        val numSize = ((maxWidth - spriteWidth - 32.dp).value / ((amount.length + if (unit.isEmpty()) 0 else 1) * .53f * scale)).coerceIn(24f, 64f)
        Column(Modifier.padding(start = 14.dp, top = 10.dp, bottom = 10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(start = 4.dp, bottom = 4.dp)) {
                    if (scale < 1.3f) Text(phase, color = Color(0xFFFFAB93), style = MaterialTheme.typography.labelMedium, letterSpacing = 1.sp)
                    Text(title, color = Color.White, style = if (scale < 1.3f) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 4.dp))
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
        }
    }
    Button(onClick = {
        when {
            preview -> selection = today.toEpochDay()
            suggested != null -> {
                actions?.planOutdoor(suggested)
                onRun()
            }
            else -> onRun()
        }
    }, shape = RoundedCornerShape(17.dp),
        colors = ButtonDefaults.buttonColors(containerColor = RunCoral, contentColor = Color.Black),
        modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp).testTag("home_start_run")) {
        Icon(if (preview) Icons.Outlined.CalendarToday else Icons.Outlined.PlayArrow, null)
        Spacer(Modifier.width(8.dp))
        Text(when {
            preview -> "오늘로 돌아가기"
            suggested != null -> "오늘 훈련 준비"
            state.runPersistence.finishing -> "러닝 저장 상태 보기"
            interrupted -> "중단된 러닝 보기"
            timer != null -> "러닝으로 돌아가기"
            else -> "러닝 준비"
        }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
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
        val next = remember(journal, today, state.records) {
            journal.calendar()?.slots?.firstOrNull { it.date >= today && journal.completed(it, state.records) == null }
        }
        if (next != null) ValueRow(next.plan.lesson.title, "${next.date.shortDate} · 일정 조정", "home_schedule", onOpen)
        val due = remember(journal, state.records) {
            journal.activeShoes().firstOrNull { id ->
                state.records.asSequence().filter { prefs.getInt("shoe.${it.id}", 0) == id }
                    .distinctBy { it.id }.sumOf { it.distanceMeters } >= prefs.getInt("limit.$id", 500) * 1000
            }
        }
        if (due != null) ValueRow(prefs.shoeName(due), "점검 거리 도달", "shoe_inspection", onShoes)
    }
}
