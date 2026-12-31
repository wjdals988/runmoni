package com.runmoni.app.ui

import android.content.SharedPreferences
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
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
import com.runmoni.app.data.TrainingJournal
import com.runmoni.app.domain.*
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.ceil

/** Reads only local training preferences. No account, GPS, or notification permission. */
@Composable
internal fun rememberJournal(): TrainingJournal {
    val context = LocalContext.current.applicationContext
    val prefs = remember(context) { TrainingJournal(context).prefs }
    var revision by remember { mutableIntStateOf(0) }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> revision++ }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return remember(context, revision) { TrainingJournal(context) }
}

internal fun OutdoorTraining.summary() = when (lesson) {
    OutdoorLesson.EASY -> "3 km · 편하게 달리기"
    OutdoorLesson.REPEATS -> "400 m × ${repeats}회 · 회복 90초"
    OutdoorLesson.PACE -> "5 km · ${pace(paceSeconds)} /km"
}

@Composable
internal fun OutdoorCoaching(run: ActiveRun) {
    val journal = rememberJournal()
    val plan = remember(journal, run.id) { journal.lesson(run.id) } ?: return
    val text = when (plan.lesson) {
        OutdoorLesson.PACE -> {
            val difference = run.activeDurationMillis / 1000.0 - run.distanceMeters / 1000.0 * plan.paceSeconds
            val label = when {
                run.distanceMeters < 50 -> "목표 ${plan.minutes}분"
                run.distanceMeters >= 5000 -> "5 km 도달"
                difference.toInt() == 0 -> "목표 페이스 유지"
                difference > 0 -> "${duration((difference * 1000).toLong())} 뒤처짐"
                else -> "${duration((-difference * 1000).toLong())} 앞섬"
            }
            "${pace(plan.paceSeconds)} /km · $label"
        }
        OutdoorLesson.EASY -> "회복 러닝 · 대화할 수 있는 속도로"
        OutdoorLesson.REPEATS -> {
            val rep = journal.boundary(run.id)
            when {
                plan.bookends && rep.index == 0 && rep.millis == 0L -> "준비 운동 · ${duration(300000L - run.activeDurationMillis)}"
                plan.bookends && rep.done(plan.repeats) && run.activeDurationMillis - rep.millis < 300000L ->
                    "정리 운동 · ${duration(rep.millis + 300000L - run.activeDurationMillis)}"
                rep.done(plan.repeats) -> "거리 인터벌 완료 · ${plan.repeats}세트"
                rep.recovering -> "${rep.number}/${plan.repeats} 회복 · ${duration(rep.millis + 90_000L - run.activeDurationMillis)}"
                else -> "${rep.number}/${plan.repeats} 달리기 · ${ceil((rep.meters + 400 - run.distanceMeters).coerceAtLeast(0.0)).toInt()} m 남음"
            }
        }
    }
    Text(text, style = MaterialTheme.typography.titleMedium, color = RunCoral, modifier = Modifier.testTag("plan_live"))
}

@Composable
internal fun WeekChart(week: TrainingWeek, today: LocalDate, expanded: Boolean = false) {
    val km = week.dailyMeters(ZoneId.systemDefault())
    val max = km.maxOrNull()?.coerceAtLeast(1.0) ?: 1.0
    val gap = if (LocalDensity.current.fontScale > 1.4f) 1.dp else 5.dp
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.Bottom) {
        km.forEachIndexed { i, distance ->
            val day = week.monday.plusDays(i.toLong())
            val active = week.records.any { java.time.Instant.ofEpochMilli(it.startedAtMillis).atZone(ZoneId.systemDefault()).toLocalDate() == day }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().height(if (expanded) 82.dp else 6.dp), contentAlignment = Alignment.BottomCenter) {
                    Spacer(Modifier.fillMaxWidth().height(if (expanded) (6 + distance / max * 76).dp else 6.dp)
                        .background(if (active) RunCoral else RunmoniColors.Line, RoundedCornerShape(4.dp)))
                }
                Text("월화수목금토일"[i].toString(), Modifier.padding(top = 4.dp),
                    color = if (today == day) RunmoniColors.Coral else RunmoniColors.Muted, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
internal fun TrainingPlanRow(state: AppState, actions: AppActions) {
    var show by rememberSaveable { mutableStateOf(false) }
    ValueRow("훈련 플랜", state.trainingDraft?.lesson?.title ?: "5 km 도전", "training_plan") { show = true }
    if (show) TrainingHub("plan", state, actions, onDismiss = { show = false }, onRun = {})
}

@Composable
internal fun TrainingHub(initial: String, state: AppState, actions: AppActions, onDismiss: () -> Unit, onRun: () -> Unit,
    onRecord: ((RunRecord) -> Unit)? = null) {
    var page by rememberSaveable(initial) { mutableStateOf(initial) }
    val today = LocalDate.now()
    val journal = rememberJournal()
    val prefs = journal.prefs
    val week = remember(state.records, today) { TrainingWeek.from(state.records, today, ZoneId.systemDefault()) }
    val timeGoal = prefs.getInt("weeklyMinutes",0)
    val milestone = prefs.getInt("weekly", 0)
    val current = OutdoorTraining.week(LocalDate.ofEpochDay(prefs.getLong("start", today.toEpochDay())), today)
    var target by rememberSaveable { mutableStateOf(prefs.getInt("target", 26).toString()) }
    var choice by rememberSaveable { mutableStateOf(state.trainingDraft?.lesson ?: OutdoorLesson.EASY) }
    val minutes = target.toIntOrNull()?.takeIf { it in 15..90 }
    val busy = state.activeRun.phase != RunPhase.IDLE || state.indoorTimer != null || state.runPersistence.finishing
    val designWeek = if (current > 6) 1 else current
    var bookends by rememberSaveable { mutableStateOf(state.trainingDraft?.bookends ?: true) }
    var skipLast by rememberSaveable { mutableStateOf(state.trainingDraft?.skipLast ?: true) }
    val draft = OutdoorTraining(choice, designWeek, minutes ?: 26, choice == OutdoorLesson.REPEATS && bookends,
        choice == OutdoorLesson.REPEATS && skipLast)
    fun back() { if (page != initial) page = initial else onDismiss() }
    val title = when (page) {
        "weekly" -> "주간 리포트"
        "shoes" -> "러닝화 관리"
        "target" -> "목표 완주 시간"
        "weeklyTarget" -> "주간 거리와 시간 목표"
        else -> "훈련 플랜"
    }
    var weeklyTarget by rememberSaveable { mutableStateOf((milestone.takeIf { it > 0 } ?: 20).toString()) }
    var weeklyMinutes by rememberSaveable { mutableStateOf(timeGoal.takeIf { it > 0 }?.toString().orEmpty()) }
    val minuteGoal = if (weeklyMinutes.isBlank()) 0 else weeklyMinutes.toIntOrNull()?.takeIf { it in 1..3000 }
    val newTarget = if (weeklyTarget.isBlank()) 0 else weeklyTarget.toIntOrNull()?.takeIf { it in 1..300 }
    TrainingSheet(title, ::back, footer = {
        if (page != "shoes") Button(enabled = when (page) {
            "target" -> minutes != null
            "weeklyTarget" -> newTarget != null && minuteGoal != null
            "plan" -> !busy && minutes != null
            else -> true
        }, modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
            colors = ButtonDefaults.buttonColors(containerColor = RunCoral, contentColor = Color.Black),
            onClick = {
                when (page) {
                    "weekly" -> page = "plan"
                    "weeklyTarget" -> {
                        prefs.edit().putInt("weekly", newTarget ?: return@Button).putInt("weeklyMinutes",minuteGoal ?: return@Button).apply()
                        page = "weekly"
                    }
                    "target" -> {
                        prefs.edit().putInt("target", minutes ?: return@Button).apply()
                        page = "plan"
                    }
                    else -> {
                        if (!prefs.contains("start") || current > 6)
                            prefs.edit().putLong("start", today.toEpochDay()).apply()
                        actions.planOutdoor(draft)
                        onDismiss()
                        onRun()
                    }
                }
            }) {
            Text(when (page) {
                "weekly" -> "이번 주 훈련 보기"
                "weeklyTarget", "target" -> "목표 저장"
                else -> if (busy) "러닝이 끝나면 준비할 수 있어요" else "${choice.title} 준비하기"
            })
        }
    }) {
        Spacer(Modifier.height(18.dp))
        when (page) {
            "shoes" -> ShoeManager(state.records, journal, onRecord?.let { callback -> { record -> onDismiss(); callback(record) } })
            "weeklyTarget" -> {
                NumberEntry("주간 거리 목표", weeklyTarget, "km", newTarget != null, "weekly_input") { weeklyTarget = it }
                NumberEntry("주간 시간 목표", weeklyMinutes, "분", minuteGoal != null, "weekly_minutes") { weeklyMinutes = it }
                SmallNote("거리 1~300 km · 시간 1~3000분 · 사용하지 않는 목표는 비워 두세요.")
                if (milestone > 0) TextButton(onClick = {
                    prefs.edit().remove("weekly").apply()
                    page = "weekly"
                }) { Text("거리 목표 해제") }
            }
            "target" -> {
                NumberEntry("5km 완주 시간", target, "분", minutes != null, "target_input") { target = it }
                SmallNote(minutes?.let { "목표 페이스 ${pace(it * 12 - 5)}–${pace(it * 12 + 5)} /km" } ?: "15~90분 사이로 입력해 주세요.")
            }
            "weekly" -> {
                Text("${week.monday.monthValue}월 ${week.monday.dayOfMonth}일 ~ 오늘", color = RunmoniColors.Muted)
                if (!state.runPersistence.initialized || state.runPersistence.historyUnavailable) {
                    SmallNote("기록을 모두 불러오면 주간 거리를 확인할 수 있어요.")
                } else {
                    Text(if (week.timeOnly) duration(week.duration) else "${distance(week.meters)} km", fontFamily = RunNumberFont, fontSize = 56.sp, lineHeight = 60.sp)
                    Text(if (week.timeOnly) "러닝 ${week.records.size}회 · 시간만 기록" else "러닝 ${week.records.size}회 · ${duration(week.duration)}", style = MaterialTheme.typography.titleMedium)
                    if (week.previousMeters > 0 && !week.timeOnly) {
                        val delta = week.meters - week.previousMeters
                        SmallNote("지난주 같은 요일까지보다 ${if (delta > 0) "+" else ""}${distance(delta)} km")
                    }
                    Spacer(Modifier.height(12.dp))
                    WeekChart(week, today, expanded = true)
                    if (milestone > 0 && !week.timeOnly) {
                        Spacer(Modifier.height(14.dp))
                        LinearProgressIndicator(progress = { (week.meters / (milestone * 1000)).toFloat().coerceIn(0f, 1f) },
                            color = RunCoral, modifier = Modifier.fillMaxWidth())
                        SmallNote(if (week.meters >= milestone * 1000) "이번 주 목표를 달성했어요." else "목표까지 ${distance(milestone * 1000 - week.meters)} km")
                    }
                    if (timeGoal > 0) {
                        Text("시간 목표 · ${week.duration / 60000} / ${timeGoal}분")
                        LinearProgressIndicator(progress = { (week.duration / (timeGoal * 60000f)).coerceIn(0f,1f) },
                            color = RunmoniColors.Coral,modifier = Modifier.fillMaxWidth())
                    }
                    val ratings = week.records.mapNotNull { it.reflection?.effort }
                    if (ratings.isNotEmpty()) SmallNote(RunEffort.entries.joinToString(" · ") { rating ->
                        "${rating.label} ${ratings.count { it == rating }}회"
                    })
                    val hard = week.records.count { it.reflection?.effort == RunEffort.HARD }
                    val focus = if (hard >= 2) "힘든 러닝이 ${hard}회 있었어요. 다음 훈련은 편한 강도로 시작해 보세요."
                        else if (week.records.isEmpty()) "첫 훈련을 고르고 이번 주 리듬을 만들어 보세요."
                        else "이번 주에 ${week.records.mapNotNull { it.reflection?.effort }.size}회 운동 강도를 남겼어요."
                    Text(focus, Modifier.padding(vertical = 12.dp), style = MaterialTheme.typography.bodyMedium)
                }
                ValueRow("주간 목표", listOfNotNull("$milestone km".takeIf { milestone > 0 }, "${timeGoal}분".takeIf { timeGoal > 0 }).joinToString(" · ").ifBlank { "설정하기" }, "weekly_goal") { page = "weeklyTarget" }
                ValueRow("러닝화 관리", "누적 거리", "weekly_shoes") { page = "shoes" }
                if (onRecord != null) week.records.take(7).forEach { record ->
                    ValueRow(dateTime(record.startedAtMillis), if (record.distanceMeters > 0) "${distance(record.distanceMeters)} km"
                        else duration(record.activeDurationMillis), "weekly_record_${record.id}") { onDismiss(); onRecord(record) }
                }
            }
            else -> {
                Text("5K   /   WEEK  0$designWeek   /   06", style = MaterialTheme.typography.labelLarge, color = RunmoniColors.Coral)
                Text("5 km, ${prefs.getInt("target", 26)}분 도전", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                SmallNote(if (current > 6) "6주가 끝났어요. 훈련을 선택하면 새 플랜이 시작돼요."
                    else "주 3회 예시 플랜 · 휴식일을 두고 내 컨디션에 맞춰 선택하세요.")
                val trained = week.records.mapNotNull { journal.lesson(it.id)?.lesson }.toSet()
                if (!state.runPersistence.historyUnavailable && state.runPersistence.initialized) {
                    Spacer(Modifier.height(12.dp))
                    Text("이번 주 훈련 ${trained.size} / 3종 기록", style = MaterialTheme.typography.titleMedium)
                    WeekChart(week, today)
                }
                Spacer(Modifier.height(8.dp))
                OutdoorLesson.entries.forEach { lesson ->
                    val selected = choice == lesson
                    Row(Modifier.fillMaxWidth().clickable(role = Role.RadioButton) { choice = lesson }.heightIn(min = 68.dp)
                        .testTag("training_${lesson.name}"), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(when (lesson) {
                            OutdoorLesson.EASY -> Icons.Outlined.DirectionsRun
                            OutdoorLesson.REPEATS -> Icons.Outlined.Bolt
                            OutdoorLesson.PACE -> Icons.Outlined.Timer
                        }, null)
                        Column(Modifier.weight(1f)) {
                            Text(lesson.title, style = MaterialTheme.typography.titleMedium)
                            SmallNote(draft.copy(lesson = lesson).summary())
                        }
                        Icon(if (selected) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                            if (selected) "선택됨" else "선택 안 됨", tint = if (selected) RunmoniColors.Coral else RunmoniColors.Muted)
                    }
                    HorizontalDivider(color = RunmoniColors.Line)
                }
                if (choice == OutdoorLesson.REPEATS) {
                    Row(Modifier.fillMaxWidth().height(44.dp), horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.Bottom) {
                        repeat(draft.repeats) {
                            Spacer(Modifier.weight(1f).height(30.dp).background(RunCoral, RoundedCornerShape(4.dp)))
                            if (!skipLast || it < draft.repeats-1) Spacer(Modifier.weight(1f).height(12.dp).background(RunmoniColors.Muted, RoundedCornerShape(4.dp)))
                        }
                    }
                    SmallNote("400 m마다 90초 회복해요. 자동 일시정지는 꺼지고 구간 알림 설정을 따라요.")
                    ToggleRow("준비 운동과 정리 운동", "각 5분 · 빠른 구간과 별도로 기록해요", bookends, { bookends = it })
                    ToggleRow("마지막 회복 생략", "마지막 400 m를 마치면 반복을 끝내요", skipLast, { skipLast = it })
                }
                ValueRow("목표 완주 시간", "${prefs.getInt("target", 26)}분", "plan_target") { page = "target" }
                ValueRow("러닝화 관리", "누적 거리", "plan_shoes") { page = "shoes" }
                if (state.trainingDraft != null && !busy) TextButton(onClick = { actions.planOutdoor(null); onDismiss() }) {
                    Text("훈련 해제")
                }
            }
        }
    }
}

private fun SharedPreferences.shoeName(id: Int) = getString("name.$id", null)
    ?: listOf("지정 안 함", "데일리 러너", "레이싱화", "트레일화")[id.coerceIn(0, 3)]

@Composable
internal fun TrainingShoeRow(record: RunRecord) {
    val journal = rememberJournal()
    val prefs = journal.prefs
    val key = "shoe.${record.id}"
    val assigned = prefs.getInt(key, 0)
    var select by rememberSaveable(record.id) { mutableStateOf(false) }
    val lesson = journal.lesson(record.id)
    if (lesson != null) {
        Text("${lesson.lesson.title} · ${lesson.summary()}", style = MaterialTheme.typography.titleSmall)
        if (lesson.lesson == OutdoorLesson.REPEATS) {
            val rep = journal.boundary(record.id)
            SmallNote("400 m 구간 ${(rep.index + 1) / 2}회 · 90초 회복 ${rep.index / 2 - if (lesson.skipLast && rep.done(lesson.repeats)) 1 else 0}회 완료")
        }
    }
    if (record.distanceMeters <= 0.0) return
    DestinationRow("착용 러닝화", prefs.shoeName(assigned), Icons.Outlined.DirectionsRun, { select = true },
        Modifier.testTag("record_shoe"))
    if (select) TrainingSheet("착용 러닝화", { select = false }, footer = {}) {
        (0..3).forEach { id ->
            DestinationRow(prefs.shoeName(id), "", if (id == assigned) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked, {
                if (id == 0) prefs.edit().remove(key).apply() else prefs.edit().putInt(key, id).apply()
                select = false
            })
        }
    }
}

@Composable
private fun ShoeManager(records: List<RunRecord>, journal: TrainingJournal, openRecord: ((RunRecord) -> Unit)?) {
    val prefs = journal.prefs
    var id by rememberSaveable { mutableIntStateOf(prefs.getInt("defaultShoe", 1).coerceIn(1, 3)) }
    DestinationTabs(listOf("01", "02", "03"), id - 1, { id = it + 1 }, "shoe_slot")
    val history = remember(records, journal, id) {
        records.filter { it.distanceMeters > 0.0 && it.distanceMeters.isFinite() && prefs.getInt("shoe.${it.id}", 0) == id }
            .distinctBy { it.id }.sortedByDescending { it.startedAtMillis }
    }
    val meters = history.sumOf { it.distanceMeters }
    val threshold = prefs.getInt("limit.$id", 500)
    val selected = prefs.getInt("defaultShoe", 0) == id
    var editName by rememberSaveable(id) { mutableStateOf(false) }
    var name by rememberSaveable(id) { mutableStateOf(prefs.shoeName(id)) }
    var editLimit by rememberSaveable(id) { mutableStateOf(false) }
    var limit by rememberSaveable(id) { mutableStateOf(threshold.toString()) }
    val newLimit = limit.toIntOrNull()?.takeIf { it in 1..999 }
    val swatch = listOf(RunCoral, Color(0xFFA6A0FF), Color(0xFFB2E6A9))[id - 1]
    Canvas(Modifier.fillMaxWidth().padding(vertical = 12.dp).height(142.dp)
        .background(Color(0xFF222225), RoundedCornerShape(18.dp))) {
        val scale = minOf(size.width / 318, size.height / 165)
        val left = (size.width - 300 * scale) / 2
        fun x(v: Int) = left + v * scale
        fun y(v: Int) = v * scale
        val upper = Path().apply {
            moveTo(x(17), y(110)); lineTo(x(24), y(45))
            quadraticTo(x(63), y(79), x(117), y(24)); lineTo(x(193), y(74))
            cubicTo(x(222), y(84), x(276), y(61), x(286), y(90))
            quadraticTo(x(168), y(145), x(17), y(110)); close()
        }
        drawPath(upper, Color(0xFFE7E4DD))
        val sole = Path().apply {
            moveTo(x(12), y(103)); quadraticTo(x(177), y(144), x(287), y(85))
            lineTo(x(278), y(106)); quadraticTo(x(199), y(156), x(15), y(124)); close()
        }
        drawPath(sole, Color.White)
        drawPath(sole, swatch, style = Stroke(3 * scale))
        drawLine(Color(0xFF343338), Offset(x(26), y(78)), Offset(x(101), y(111)), scale * 14)
        drawLine(swatch, Offset(x(87), y(104)), Offset(x(150), y(63)), scale * 17)
        drawLine(swatch, Offset(x(123), y(100)), Offset(x(170), y(70)), scale * 10)
        repeat(4) {
            drawLine(Color(0xFF56555A), Offset(x(118 + it * 14), y(26 + it * 9)),
                Offset(x(94 + it * 14), y(48 + it * 8)), scale * 3)
        }
    }
    DestinationRow(prefs.shoeName(id), "${history.size}회 착용", Icons.Outlined.Edit, { editName = !editName })
    if (editName) {
        OutlinedTextField(name, { if (it.length <= 24) name = it }, singleLine = true,
            modifier = Modifier.fillMaxWidth(), label = { Text("러닝화 이름") })
        TextButton(onClick = { prefs.edit().putString("name.$id", name.trim()).apply(); editName = false }, enabled = name.isNotBlank()) {
            Text("이름 저장")
        }
    }
    Text("${distance(meters)} km", fontFamily = RunNumberFont, fontSize = 48.sp, lineHeight = 54.sp)
    LinearProgressIndicator(progress = { (meters / (threshold * 1000.0)).toFloat().coerceIn(0f, 1f) },
        color = RunCoral, modifier = Modifier.fillMaxWidth())
    SmallNote(if (meters >= threshold * 1000) "설정한 거리에 도달했어요. 밑창과 쿠션 상태를 확인해 보세요."
        else "점검까지 ${distance(threshold * 1000 - meters)} km")
    ValueRow("점검 기준 거리", "$threshold km", "shoe_alert") { editLimit = !editLimit }
    if (editLimit) {
        NumberEntry("점검 기준 거리", limit, "km", newLimit != null, "shoe_limit") { limit = it }
        TextButton(onClick = { prefs.edit().putInt("limit.$id", newLimit ?: return@TextButton).apply(); editLimit = false },
            enabled = newLimit != null) { Text("점검 기준 저장") }
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("야외 러닝 기본 신발", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Switch(selected, { prefs.edit().putInt("defaultShoe", if (it) id else 0).apply() })
    }
    SmallNote("다음 야외 러닝부터 자동으로 연결돼요. 지난 기록은 결과 화면에서 신발을 선택하세요. 이 기기에서만 관리해요.")
    if (openRecord != null) history.take(5).forEach { record ->
        ValueRow(dateTime(record.startedAtMillis), "${distance(record.distanceMeters)} km", "shoe_history_${record.id}") { openRecord(record) }
    }
}
