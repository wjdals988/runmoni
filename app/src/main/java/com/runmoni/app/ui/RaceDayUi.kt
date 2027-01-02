package com.runmoni.app.ui

import android.app.DatePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.runmoni.app.domain.*
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
internal fun RaceDayRow(today: LocalDate, hideEmpty: Boolean = false) {
    val prefs = rememberJournal().prefs
    val race = RaceDay.decode(prefs.getString("raceDay", null))
    if (hideEmpty && (race == null || race.date < today)) return
    var open by remember { mutableStateOf(false) }
    ValueRow(race?.let { "${it.label(today)}  ·  ${it.goal.label}" } ?: "대회 D-Day",
        race?.let { duration(it.minutes * 60000L) } ?: "날짜와 목표", "race_day") { open = true }
    if (!open) return
    var day by remember { mutableStateOf(race?.date ?: today.plusWeeks(4)) }
    var meters by remember { mutableIntStateOf(race?.meters ?: 10000) }
    var minutes by remember { mutableStateOf((race?.minutes ?: 60).toString()) }
    val context = LocalContext.current
    val plan = RaceDay(day, meters, minutes.toIntOrNull() ?: 0)
    TrainingSheet("대회 D-Day", { open = false }, footer = {
        Button({
            prefs.edit().putString("raceDay", plan.encode()).apply()
            open = false
        }, Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("race_save"),
            enabled = plan.valid && day >= today, shape = RunmoniShapes.Action) { Text("대회 목표 저장") }
    }) {
        Text(plan.label(today), style = MaterialTheme.typography.displayMedium, color = RunmoniColors.CoralInk)
        ValueRow("대회 날짜", day.toString(), "race_date") {
            DatePickerDialog(context, { _, y, m, d -> day = LocalDate.of(y, m + 1, d) },
                day.year, day.monthValue - 1, day.dayOfMonth).apply {
                datePicker.minDate = today.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
            }.show()
        }
        DestinationTabs(listOf("5 km","10 km","하프","풀"), RaceDay.distances.indexOf(meters), {
            val next = RaceDay.distances[it]
            minutes = (next * (if (plan.valid) plan.pace else 360) / 60000.0).roundToInt().toString()
            meters = next
        }, "race_length")
        NumberEntry("목표 기록", minutes, "분", plan.valid, "race_minutes") { minutes = it }
        if (plan.valid) Text("${duration(plan.minutes * 60000L)}   ·   ${pace(plan.pace)} /km",
            style = MaterialTheme.typography.headlineSmall)
        else SmallNote("1 km당 2분 30초부터 15분 사이의 기록을 입력하세요.")
        SmallNote("이 기기 홈에 표시해요. 오늘의 훈련과 위치 공개 설정은 그대로 유지해요.")
        if (race != null) TextButton({
            prefs.edit().remove("raceDay").apply()
            open = false
        }) { Text("대회 목표 삭제") }
    }
}

@Composable
internal fun PersonalChallenge(records: List<RunRecord>, goal: RunGoal?, enabled: Boolean, change: (Boolean) -> Unit) {
    val km = goal.finishMeters()?.takeIf { it == 5000 || it == 10000 }?.div(1000)
    val bests by produceState<Map<Int, PersonalKilometer>?>(null, records) {
        value = withContext(Dispatchers.Default) { RunPersonalRecords.from(records, System.currentTimeMillis()).races }
    }
    val note = when {
        bests == null -> "기록 확인 중"
        bests.isNullOrEmpty() -> "쉬지 않고 달린 5 km 또는 10 km 기록이 필요해요."
        else -> bests.orEmpty().entries.joinToString("   ·   ") { "${it.key} km  ${duration(it.value.durationMillis)}" }
    }
    ToggleRow("내 최고 기록과 달리기", note, enabled, change)
    if (enabled) SmallNote(if (km == null) "5 km 또는 10 km 거리 목표를 설정하면 야외 집중 화면에 표시돼요."
        else "집중 화면에서 1 km 구간별 추정 위치를 비교해요. 중간에 쉬거나 신호가 끊기면 비교를 멈춰요.")
}

@Composable
internal fun RaceLane(run: ActiveRun, records: List<RunRecord>, avatar: AvatarStyle) {
    val km = when (run.goal.finishMeters()) { 5000 -> 5; 10000 -> 10; else -> return }
    if (!rememberJournal().prefs.getBoolean("raceGhost", false)) return
    val best by produceState<PersonalKilometer?>(null, records, run.id, km) {
        value = withContext(Dispatchers.Default) { RunPersonalRecords.from(records, run.startedAtMillis).races[km] }
    }
    val opponent = best ?: return
    val gap = opponent.gap(run)
    if (gap == null) {
        Text("최고 기록 비교 대기 · 연속 GPS 기록 필요", color = RunmoniTrack.Detail)
        return
    }
    val seconds = abs(gap.leadMillis) / 1000
    val label = when {
        seconds == 0L -> "같은 속도권"
        gap.leadMillis > 0 -> "${seconds}초 앞서요"
        else -> "${seconds}초 뒤예요"
    }
    Row(Modifier.fillMaxWidth().testTag("race_gap"), verticalAlignment = Alignment.CenterVertically) {
        Text("최고 ${duration(opponent.durationMillis)}", Modifier.weight(1f), color = RunmoniTrack.Detail)
        Text(label, style = MaterialTheme.typography.titleMedium, color = RunCoral)
    }
    BoxWithConstraints(Modifier.fillMaxWidth().height(82.dp)) {
        val width = (maxWidth - 42.dp).coerceAtLeast(0.dp)
        for (ghost in listOf(true, false)) {
            val progress = if (ghost) gap.ghostFraction else gap.ownFraction
            val top = if (ghost) 0.dp else 34.dp
            val color = if (ghost) Color.White.copy(.48f) else RunCoral
            Box(Modifier.offset(y = top + 44.dp).fillMaxWidth().height(2.dp).background(Color.White.copy(.16f)))
            Box(Modifier.offset(y = top + 44.dp).fillMaxWidth(progress).height(2.dp).background(color))
            PersonalRunner(avatar, Modifier.offset(width * progress, top).size(42.dp, 46.dp)
                .alpha(if (ghost) .54f else 1f), moving = true)
        }
    }
    Text("위 · 최고 기록 추정 위치     아래 · 현재", color = RunmoniTrack.Detail, style = MaterialTheme.typography.labelSmall)
}

@Composable
internal fun SessionPreview(c: CoachConfig) {
    val work = c.work
    val rest = c.rest
    val totalMeters = listOf(work, rest).filter { it.meters }.sumOf { it.amount } * c.sets
    val totalSec = listOf(work, rest).filterNot { it.meters }.sumOf { it.amount } * c.sets + if (c.beginner) 600 else 0
    val total = listOfNotNull(if (totalMeters > 0) "$totalMeters m" else null,
        if (totalSec > 0) duration(totalSec * 1000L) else null).joinToString(" + ")
    Column(Modifier.fillMaxWidth().padding(vertical = 14.dp).background(Color(0xff19191c), RoundedCornerShape(18.dp))
        .padding(16.dp).testTag("mixed_overview"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("전체 ${c.sets}세트", color = RunCoral, style = MaterialTheme.typography.labelLarge)
        Text(total, color = Color.White, style = MaterialTheme.typography.headlineMedium)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            repeat(c.sets) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Box(Modifier.fillMaxWidth().height(12.dp).background(RunCoral, RoundedCornerShape(2.dp)))
                    Box(Modifier.fillMaxWidth().height(5.dp).background(Color.White.copy(.6f), RoundedCornerShape(2.dp)))
                }
            }
        }
        val line = "달리기 ${work.label}  →  ${if (c.beginner) "걷기" else "회복"} ${rest.label}"
        Text(if (c.beginner) "준비 5분  →  ($line) × 6  →  정리 5분" else "$line  ×  ${c.sets}", color = Color.White)
    }
}
