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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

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
    val stage = TrainingStage.from(run, plan, journal.boundary(run.id))
    val text = when (plan.lesson) {
        OutdoorLesson.PACE -> stage?.let { "${it.title} /km\n${it.next}" } ?: return
        OutdoorLesson.EASY -> "회복 러닝 · 대화할 수 있는 속도로"
        OutdoorLesson.REPEATS -> stage?.let { "${it.title}  ${it.value} ${it.unit}\n${it.next}" } ?: return
    }
    Text(text, style = MaterialTheme.typography.titleMedium, color = RunCoral, modifier = Modifier.testTag("plan_live"))
}

internal fun TrainingWeek.timeRemaining(goalMinutes: Int): String {
    val left = goalMinutes * 60_000L - duration
    return if (left <= 0) "시간 목표 달성" else "${(left + 59999) / 60000}분 남았어요"
}

@Composable
internal fun WeekChart(week: TrainingWeek, today: LocalDate, expanded: Boolean = false, time: Boolean = false) {
    val zone = ZoneId.systemDefault()
    val values = if (time) week.dailyDuration(zone).map { it.toDouble() } else week.dailyMeters(zone)
    val max = values.maxOrNull()?.coerceAtLeast(1.0) ?: 1.0
    val gap = if (LocalDensity.current.fontScale > 1.4f) 1.dp else 5.dp
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.Bottom) {
        values.forEachIndexed { i, value ->
            val day = week.monday.plusDays(i.toLong())
            val active = week.records.any { java.time.Instant.ofEpochMilli(it.startedAtMillis).atZone(ZoneId.systemDefault()).toLocalDate() == day }
            val label = when {
                !active -> ""
                time && value == 0.0 -> "—"
                time -> duration(value.toLong()).removePrefix("0")
                value == 0.0 -> "—"
                else -> "%.1f".format(java.util.Locale.KOREA, value / 1000.0)
            }
            Column(Modifier.weight(1f).semantics {
                contentDescription = "${day.shortDate} " + when {
                    !active -> "기록 없음"
                    time && value == 0.0 -> "운동 시간 미측정"
                    time -> duration(value.toLong())
                    value == 0.0 -> "거리 미측정"
                    else -> "${distance(value)} km"
                }
            }, horizontalAlignment = Alignment.CenterHorizontally) {
                if (expanded && active) Text(label, color = RunmoniColors.Ink, fontFamily = RunNumberFont,
                    fontSize = 13.sp, modifier = Modifier.padding(bottom = 6.dp))
                Box(Modifier.fillMaxWidth().height(if (expanded) (5 + value / max * 82).dp else 6.dp), contentAlignment = Alignment.BottomCenter) {
                    Spacer(Modifier.fillMaxSize()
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
    onRecord: ((RunRecord) -> Unit)? = null, initialShoe: Int? = null) {
    var page by rememberSaveable(initial) { mutableStateOf(initial) }
    val today = LocalDate.now()
    val journal = rememberJournal()
    val prefs = journal.prefs
    val week = remember(state.records, today) { TrainingWeek.from(state.records, today, ZoneId.systemDefault()) }
    val timeGoal = prefs.getInt("weeklyMinutes",0)
    val milestone = prefs.getInt("weekly", 0)
    val current = OutdoorTraining.week(LocalDate.ofEpochDay(prefs.getLong("start", today.toEpochDay())), today)
    var target by rememberSaveable { mutableStateOf(prefs.getInt("target", 26).toString()) }
    val scheduled = remember(journal, today, state.records) { journal.todayPlan(today, state.records) }
    var choice by rememberSaveable { mutableStateOf(state.trainingDraft?.lesson ?: scheduled?.lesson ?: OutdoorLesson.EASY) }
    val minutes = target.toIntOrNull()?.takeIf { it in 15..90 }
    val busy = state.activeRun.phase != RunPhase.IDLE || state.indoorTimer != null || state.runPersistence.finishing
    fun planWeek(lesson: OutdoorLesson) = when {
        current > 6 -> 1
        scheduled != null && scheduled.lesson == lesson -> scheduled.week
        else -> current
    }
    val designWeek = planWeek(choice)
    var bookends by rememberSaveable { mutableStateOf(state.trainingDraft?.bookends ?: true) }
    var skipLast by rememberSaveable { mutableStateOf(state.trainingDraft?.skipLast ?: true) }
    val draft = OutdoorTraining(choice, designWeek, minutes ?: 26, choice == OutdoorLesson.REPEATS && bookends,
        choice == OutdoorLesson.REPEATS && skipLast)

    val title = when (page) {
        "weekly" -> "주간 리포트"
        "shoes" -> "러닝화 관리"
        "target" -> "목표 완주 시간"
        "weeklyTarget" -> "주간 거리와 시간 목표"
        else -> "훈련 플랜"
    }
    var weeklyTarget by rememberSaveable { mutableStateOf(milestone.takeIf { it > 0 }?.toString().orEmpty()) }
    var weeklyMinutes by rememberSaveable { mutableStateOf(timeGoal.takeIf { it > 0 }?.toString().orEmpty()) }
    val minuteGoal = if (weeklyMinutes.isBlank()) 0 else weeklyMinutes.toIntOrNull()?.takeIf { it in 1..3000 }
    val newTarget = if (weeklyTarget.isBlank()) 0 else weeklyTarget.toIntOrNull()?.takeIf { it in 1..300 }
    fun back() {
        when (page) {
            "target" -> {
                target = prefs.getInt("target", 26).toString()
                page = "plan"
            }
            "weeklyTarget" -> {
                weeklyTarget = milestone.takeIf { it > 0 }?.toString().orEmpty()
                weeklyMinutes = timeGoal.takeIf { it > 0 }?.toString().orEmpty()
                page = "weekly"
            }
            else -> if (page != initial) page = initial else onDismiss()
        }
    }
    var time by rememberSaveable { mutableStateOf(week.timeOnly || timeGoal > 0 && milestone == 0) }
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
                        time = week.timeOnly || newTarget == 0 && minuteGoal != 0
                        page = "weekly"
                    }
                    "target" -> {
                        prefs.edit().putInt("target", minutes ?: return@Button).apply()
                        page = "plan"
                    }
                    else -> {
                        if (!prefs.contains("start") || current > 6)
                            journal.beginPlan(today, choice)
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
        Spacer(Modifier.height(12.dp))
        when (page) {
            "shoes" -> ShoeManager(state.records, journal, initialShoe, onRecord?.let { callback -> { record -> onDismiss(); callback(record) } })
            "weeklyTarget" -> {
                NumberEntry("주간 거리 목표", weeklyTarget, "km", newTarget != null, "weekly_input") { weeklyTarget = it }
                NumberEntry("주간 시간 목표", weeklyMinutes, "분", minuteGoal != null, "weekly_minutes") { weeklyMinutes = it }
                SmallNote("거리 1~300 km · 시간 1~3000분 · 사용하지 않는 목표는 비워 두세요.")
                if (milestone > 0) TextButton(onClick = {
                    weeklyTarget = ""
                    weeklyMinutes = timeGoal.takeIf { it > 0 }?.toString().orEmpty()
                    prefs.edit().remove("weekly").apply()
                    time = week.timeOnly || timeGoal > 0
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
                    DestinationTabs(listOf("시간", "거리"), if (time) 0 else 1, { time = it == 0 }, "weekly_mode")
                    Text(when {
                        time && timeGoal > 0 -> "${week.duration / 60_000} / ${timeGoal}분"
                        time && !week.hasActiveTime && week.watchElapsed > 0 -> "—"
                        time -> duration(week.duration)
                        week.timeOnly -> "— km"
                        else -> "${distance(week.meters)} km"
                    }, fontFamily = RunNumberFont, fontSize = if (time && timeGoal > 0) 38.sp else 56.sp, lineHeight = 60.sp)
                    if (time && timeGoal > 0) Text("이번 주 ${week.timeRemaining(timeGoal)}", style = MaterialTheme.typography.titleLarge)
                    if (week.watchElapsed > 0) SmallNote("워치 경과 ${duration(week.watchElapsed)}은 휴식이 포함될 수 있어 운동 시간과 따로 표시해요.")
                    Text(if (week.timeOnly) "러닝 ${week.records.size}회 · 시간만 기록" else if (time) "러닝 ${week.records.size}회 · ${distance(week.meters)} km"
                        else if (week.watchElapsed > 0 && !week.hasActiveTime) "러닝 ${week.records.size}회 · 운동 시간 미측정"
                        else "러닝 ${week.records.size}회 · ${duration(week.duration)}", style = MaterialTheme.typography.titleMedium)
                    if (week.previousMeters > 0 && !time && !week.timeOnly) {
                        val delta = week.meters - week.previousMeters
                        SmallNote("지난주 같은 요일까지보다 ${if (delta > 0) "+" else ""}${distance(delta)} km")
                    }
                    Spacer(Modifier.height(12.dp))
                    WeekChart(week, today, expanded = true, time = time)
                    if (!time && week.records.any { it.lacksMeasuredDistance() }) {
                        SmallNote("시간만 기록한 운동은 거리에 더하지 않아요. — 표시는 거리 미측정이에요.")
                    }
                    if (milestone > 0 && !week.timeOnly) {
                        Spacer(Modifier.height(14.dp))
                        LinearProgressIndicator(progress = { (week.meters / (milestone * 1000)).toFloat().coerceIn(0f, 1f) },
                            color = RunCoral, modifier = Modifier.fillMaxWidth())
                        SmallNote(if (week.meters >= milestone * 1000) "이번 주 목표를 달성했어요." else "목표까지 ${distance(milestone * 1000 - week.meters)} km")
                    }
                    if (timeGoal > 0) {
                        if (!time) Text("시간 목표 · ${week.duration / 60000} / ${timeGoal}분")
                        LinearProgressIndicator(progress = { (week.duration / (timeGoal * 60000f)).coerceIn(0f,1f) },
                            color = RunmoniColors.Coral,modifier = Modifier.fillMaxWidth())
                    }
                    UpcomingTraining(today, journal, state.records, state.profile.avatar, canEdit = !busy) { moved ->
                        if (moved.date == today && !state.prepareIndoor && moved.plan == state.trainingDraft)
                            actions.planOutdoor(null)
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
                        else if (record.watchSource != null) "경과 ${duration(record.elapsedDurationMillis)}" else duration(record.activeDurationMillis), "weekly_record_${record.id}") { onDismiss(); onRecord(record) }
                }
            }
            else -> {
                Text("5K   /   WEEK  0$designWeek   /   06", style = MaterialTheme.typography.labelLarge, color = RunmoniColors.Coral)
                Text("5 km, ${prefs.getInt("target", 26)}분 도전", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                SmallNote(if (current > 6) "6주가 끝났어요. 훈련을 선택하면 새 플랜이 시작돼요."
                    else if (!prefs.contains("start")) "선택한 훈련부터 주 3회 일정이 시작돼요. 주간 리포트에서 날짜를 바꿀 수 있어요."
                    else "6주 훈련 · 주간 리포트에서 날짜를 바꿀 수 있어요.")
                RaceDayRow(today)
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
                            SmallNote(draft.copy(lesson = lesson, week = planWeek(lesson)).summary())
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

internal fun SharedPreferences.shoeName(id: Int) = getString("name.$id", null)
    ?: listOf("지정 안 함", "데일리 러너", "레이싱화", "트레일화").getOrNull(id) ?: "러닝화 $id"

@Composable
internal fun NextRunShoeRow(records: List<RunRecord>) {
    val journal = rememberJournal()
    val prefs = journal.prefs
    val current = journal.nextShoe()
    val default = prefs.getInt("defaultShoe", 0)
    var open by rememberSaveable { mutableStateOf(false) }
    val totals = remember(records, journal) {
        records.distinctBy { it.id }.filter { it.distanceMeters.isFinite() && it.distanceMeters > 0 }
            .groupBy { prefs.getInt("shoe.${it.id}", 0) }.mapValues { (_, runs) -> runs.sumOf { it.distanceMeters } }
    }
    fun summary(id: Int) = if (id == 0) prefs.shoeName(id) else
        "${prefs.shoeName(id)} · ${distance(totals[id] ?: 0.0)} km"
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { open = true }
        .heightIn(min = 48.dp).testTag("next_run_shoe"),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(if (default == current) "러닝화" else "이번만", style = MaterialTheme.typography.titleSmall)
        Text(summary(current), Modifier.weight(1f), maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            textAlign = androidx.compose.ui.text.style.TextAlign.End, style = MaterialTheme.typography.titleSmall, color = RunmoniColors.Muted)
        Icon(Icons.Outlined.ChevronRight, null, Modifier.size(18.dp), tint = RunmoniColors.Muted)
    }
    HorizontalDivider(color = RunmoniColors.Line)
    if (open) TrainingSheet("이번 러닝화", { open = false }, footer = {}) {
        SmallNote("오늘 시작하는 첫 야외 러닝에만 적용해요. 그다음은 기본 설정으로 돌아가요.")
        (journal.activeShoes() + 0).forEach { id ->
            DestinationRow(summary(id), if (id == default) "기본" else "",
                if (id == current) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked, {
                    journal.chooseNextShoe(id)
                    open = false
                }, Modifier.testTag("next_shoe_$id"))
        }
    }
}

@Composable
internal fun TrainingShoeRow(record: RunRecord, history: List<RunRecord>) {
    if (record.distanceMeters <= 0.0 || !record.distanceMeters.isFinite()) return
    val journal = rememberJournal()
    val prefs = journal.prefs
    val key = "shoe.${record.id}"
    val assigned = prefs.getInt(key, 0)
    var select by rememberSaveable(record.id) { mutableStateOf(false) }
    var prior by rememberSaveable(record.id) { mutableIntStateOf(-1) }
    var changedTo by rememberSaveable(record.id) { mutableIntStateOf(-1) }
    fun assign(id: Int) {
        if (id == 0) prefs.edit().remove(key).apply() else prefs.edit().putInt(key, id).apply()
    }
    DestinationRow("착용 러닝화", prefs.shoeName(assigned), Icons.Outlined.DirectionsRun, { select = true },
        Modifier.testTag("record_shoe"))
    if (prior >= 0 && changedTo == assigned) {
        TextButton(onClick = {
            if (prefs.getInt(key, 0) == changedTo) assign(prior)
            prior = -1
        }, modifier = Modifier.testTag("record_shoe_undo")) { Text("변경 취소  ·  ${prefs.shoeName(prior)}") }
    }
    if (!select) return
    val active = journal.activeShoes()
    val totals = remember(record, history, journal) {
        (listOf(record) + history).distinctBy { it.id }.filter { it.distanceMeters.isFinite() && it.distanceMeters > 0 }
            .groupBy { prefs.getInt("shoe.${it.id}", 0) }.mapValues { (_, runs) -> runs.sumOf { it.distanceMeters } }
    }
    var candidate by rememberSaveable(record.id, assigned) { mutableIntStateOf(assigned) }
    TrainingSheet("착용 러닝화", { select = false }, footer = {
        if (candidate != assigned) {
            HorizontalDivider(color = RunmoniColors.Line)
            shoeMileageChanges(totals, record.distanceMeters, assigned, candidate).forEach { change ->
                Text(prefs.shoeName(change.shoe), style = MaterialTheme.typography.labelMedium,
                    color = RunmoniColors.Muted, modifier = Modifier.padding(top = 8.dp))
                Text("${distance(change.before)}  →  ${distance(change.after)} km",
                    style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"))
            }
            Button(onClick = {
                if (prefs.getInt(key, 0) == assigned) {
                    prior = assigned
                    changedTo = candidate
                    assign(candidate)
                }
                select = false
            }, shape = RunmoniShapes.Action, colors = ButtonDefaults.buttonColors(containerColor = RunCoral,
                contentColor = Color.Black), modifier = Modifier.padding(top = 10.dp).fillMaxWidth()
                .heightIn(min = 52.dp).testTag("record_shoe_apply")) { Text("이번 기록에 적용") }
        }
    }) {
        (listOf(0) + active + journal.archivedShoes()).forEach { id ->
            DestinationRow(prefs.shoeName(id), if (id > 0 && id !in active) "보관한 신발" else "",
                if (id == candidate) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                { candidate = id }, Modifier.testTag("record_shoe_$id"))
        }
    }
}

@Composable
private fun ShoeManager(records: List<RunRecord>, journal: TrainingJournal, initialShoe: Int?, openRecord: ((RunRecord) -> Unit)?) {
    val prefs = journal.prefs
    val activeShoes = journal.activeShoes()
    var slot by rememberSaveable { mutableIntStateOf(activeShoes.indexOf(initialShoe ?: prefs.getInt("defaultShoe", 1)).coerceAtLeast(0)) }
    val id = activeShoes[slot]
    DestinationTabs(listOf("01", "02", "03"), slot, { slot = it }, "shoe_slot")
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
    val swatch = listOf(RunCoral, Color(0xFFA6A0FF), Color(0xFFB2E6A9))[slot]
    ShoeIllustration(swatch)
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
    ShoeSnooze(prefs, ShoeAlert(id, meters, threshold))
    ValueRow("점검 기준 거리", "$threshold km", "shoe_alert") { editLimit = !editLimit }
    if (editLimit) {
        NumberEntry("점검 기준 거리", limit, "km", newLimit != null, "shoe_limit") { limit = it }
        TextButton(onClick = { prefs.edit().remove("inspectAfter.$id").putInt("limit.$id", newLimit ?: return@TextButton).apply(); editLimit = false },
            enabled = newLimit != null) { Text("점검 기준 저장") }
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("야외 러닝 기본 신발", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Switch(selected, { prefs.edit().putInt("defaultShoe", if (it) id else 0).apply() })
    }
    SmallNote(if (selected) "다음 야외 러닝에 자동으로 연결돼요." else "지난 기록은 결과 화면에서 신발을 바꿀 수 있어요.")
    var replace by rememberSaveable(id) { mutableStateOf(false) }
    var archive by rememberSaveable { mutableStateOf(false) }
    val retired = remember(journal) { journal.archivedShoes() }
    ValueRow("보관한 신발", "${retired.size}켤레", "shoe_archive") { archive = true }
    Button(onClick = { replace = true }, enabled = prefs.getInt("lastShoe", 3) < TrainingJournal.MAX_SHOES, colors = ButtonDefaults.buttonColors(containerColor = RunCoral, contentColor = Color.Black),
        shape = RunmoniShapes.Action, modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp).testTag("shoe_replace")) {
        Text("새 신발로 교체", fontWeight = FontWeight.Bold)
    }
    if (replace) {
        var nextName by rememberSaveable { mutableStateOf("") }
        TrainingSheet("새 신발로 교체", { replace = false }, footer = {
            Button(onClick = {
                journal.replaceShoe(slot + 1, id, nextName)
                replace = false
            }, enabled = nextName.isNotBlank(), modifier = Modifier.fillMaxWidth().testTag("shoe_confirm")) {
                Text("기존 신발 보관하고 교체")
            }
        }) {
            Text("${prefs.shoeName(id)}  ·  ${distance(meters)} km", style = MaterialTheme.typography.titleMedium)
            SmallNote("지난 ${history.size}회 착용은 보관함에 남고 새 신발은 0 km부터 시작해요.")
            if (selected) SmallNote("다음 야외 러닝부터 새 신발이 자동으로 연결돼요.")
            OutlinedTextField(nextName, { if (it.length <= 24) nextName = it }, singleLine = true,
                label = { Text("새 신발 이름") }, modifier = Modifier.fillMaxWidth().testTag("shoe_new_name"))
        }
    }
    if (archive) TrainingSheet("보관한 신발", { archive = false }, footer = {}) {
        if (retired.isEmpty()) SmallNote("교체한 신발과 그동안의 착용 기록이 여기에 남아요.")
        val grouped = remember(records, journal) {
            records.filter { it.distanceMeters > 0 && it.distanceMeters.isFinite() }.distinctBy { it.id }
                .groupBy { prefs.getInt("shoe.${it.id}", 0) }
        }
        retired.forEach { old ->
            val runs = grouped[old].orEmpty()
            Text(prefs.shoeName(old), style = MaterialTheme.typography.titleMedium)
            SmallNote("${runs.size}회 착용  ·  ${distance(runs.sumOf { it.distanceMeters })} km")
            if (openRecord != null) runs.sortedByDescending { it.startedAtMillis }.take(5).forEach { run ->
                ValueRow(dateTime(run.startedAtMillis), "${distance(run.distanceMeters)} km", "archived_${run.id}") { openRecord(run) }
            }
            HorizontalDivider(Modifier.padding(vertical = 10.dp))
        }
    }
    if (openRecord != null) history.take(5).forEach { record ->
        ValueRow(dateTime(record.startedAtMillis), "${distance(record.distanceMeters)} km", "shoe_history_${record.id}") { openRecord(record) }
    }
}

/** Native vector paths from the approved running-shoe study. */
@Composable
private fun ShoeIllustration(swatch: Color) {
    val paths = remember {
        listOf(
            "M39 100L29 43 40 36 60 67 119 73 124 30 139 28 201 80 286 101 273 116 56 116Z",
            "M32 100L42 46Q46 34 57 42L81 59Q102 73 128 40L199 80Q219 91 262 92Q295 93 301 108Q264 132 157 110L39 115Z",
            "M49 96L54 52 103 78 129 55 199 84 284 101 246 111Z",
            "M64 78L124 90 153 63M94 105L143 88 170 74",
            "M37 79L72 93 93 111 42 109Z",
            "M131 52l18 -4m-6 12 19 -5m-6 11 20 -3m-7 10 19 -5m-6 12 18 -5",
            "M30 98Q85 99 165 108T306 101Q302 132 181 131L124 121 35 130Q26 122 30 98",
            "M27 103L122 112 42 123 28 118Z",
            "M34 126L113 118 126 122 97 130H42ZM158 127Q268 137 306 104L296 120Q259 143 176 134Z"
        ).map { PathParser().parsePathString(it).toPath() }
    }
    Canvas(Modifier.fillMaxWidth().padding(vertical = 12.dp).height(148.dp)
        .background(Color(0xFFEDECEA), RoundedCornerShape(18.dp))) {
        val factor = minOf(size.width / 340, size.height / 164)
        withTransform({
            translate((size.width - 340 * factor) / 2, (size.height - 164 * factor) / 2)
            scale(factor, factor, Offset.Zero)
        }) {
            drawOval(Color(0xFFD1D0CA), Offset(45f, 133f), Size(246f, 10f))
            withTransform({ rotate(-7f, Offset(165f, 82f)) }) {
                drawPath(paths[0], Color(0xFF323439))
                drawPath(paths[1], Brush.verticalGradient(listOf(Color.White, Color(0xFFCECECD)), 36f, 116f))
                drawPath(paths[1], Color(0xFFA3A4A6), style = Stroke(1f))
                clipPath(paths[2]) {
                    for (i in 49..284 step 5) for (j in 52..111 step 4)
                        drawCircle(Color(0xFF939397), .8f, Offset(i.toFloat(), j.toFloat()))
                }
                drawPath(paths[3], swatch, style = Stroke(12f))
                drawPath(paths[4], Color(0xFF42454D))
                drawPath(paths[5], Color(0xFF555663), style = Stroke(4f))
                drawPath(paths[6], Color.White)
                drawPath(paths[6], Color(0xFFB6B7B6), style = Stroke(1f))
                drawPath(paths[7], swatch)
                drawPath(paths[8], Color(0xFF292B30))
            }
        }
    }
}
