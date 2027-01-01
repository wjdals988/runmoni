@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.runmoni.app.ui

import android.content.SharedPreferences
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import com.runmoni.app.data.coach
import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DirectionsRun
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.runmoni.app.data.TrainingJournal
import com.runmoni.app.domain.*
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

@Composable
internal fun RunnerDashboard(
    state: AppState, today: LocalDate, activity: RecentRunActivity,
    onRecord: (RunRecord) -> Unit, openWeekly: () -> Unit, openShoe: (Int) -> Unit,
    todaySummary: @Composable () -> Unit, shortcuts: @Composable () -> Unit, actions: AppActions? = null, onRun: () -> Unit = {},
) {
    val journal = rememberJournal()
    val prefs = journal.prefs
    val zone = ZoneId.systemDefault()
    val diary = remember(state.records, today, zone) { RunnerDiary.from(state.records, today, zone) }
    val order = remember(journal) { HomeBlock.order(prefs.getString("dashboard.order", null)) }
    val hidden = remember(journal) { prefs.getStringSet("dashboard.hidden", null).orEmpty().toSet() }
    var editing by rememberSaveable { mutableStateOf(false) }
    if (editing) DashboardEditor(order, hidden, prefs) { editing = false }
    ShoeReminders(journal, state.records, openShoe)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("나의 러닝", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        TextButton(onClick = { editing = true }, modifier = Modifier.testTag("dashboard_edit")) {
            Icon(Icons.Outlined.Tune, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("홈 편집")
        }
    }
    if (actions != null && state.activeRun.phase == RunPhase.IDLE && state.indoorTimer == null) {
        val latest by rememberUpdatedState(state)
        val scope = rememberCoroutineScope()
        var pending by remember { mutableStateOf(false) }
        var confirm by remember { mutableStateOf<String?>(null) }
        val record = remember(state.records, journal) {
            state.records.sortedByDescending { it.startedAtMillis }.firstOrNull {
                it.watchSource == null && !it.interrupted && (it.goal != null || it.interval != null ||
                    it.indoor != null || prefs.coach(it.id).custom || journal.lesson(it.id) != null)
            }
        }
        if (record != null) {
            val coach = prefs.coach(record.id)
            val plan = journal.lesson(record.id)
            val account = state.cloud.uid
            fun valid() = latest.cloud.uid == account && RunTrainingPreparation.available(latest, record, plan, coach.custom)
            fun prepare() {
                if (pending || !valid()) return
                pending = true
                scope.launch {
                    try {
                        if (actions.prepareTrainingAgain(record, ::valid) && valid()) onRun()
                    } finally { pending = false }
                }
            }
            if (valid()) {
                val label = when {
                    coach.custom -> "${coach.work.label} × ${coach.sets}회 · 회복 ${coach.rest.label}"
                    record.indoor != null -> "실내 러닝"
                    record.interval != null -> "시간 인터벌"
                    else -> "야외 훈련"
                }
                DestinationRow("지난 훈련 다시 준비", label, Icons.Outlined.Repeat, {
                    if (state.turnPlan != null || state.trainingDraft != null || state.plannedRunGoal != null || state.plannedRunInterval != null ||
                        state.indoorInterval != null || state.indoorGoal != null || prefs.coach().custom)
                        confirm = record.id else prepare()
                }, Modifier.testTag("home_repeat"))
                if (confirm == record.id) DismissibleAlertDialog(onDismissRequest = { confirm = null },
                    title = { Text("준비한 훈련을 바꿀까요?") }, text = { Text("$label 설정을 불러와요. 바로 기록을 시작하지 않아요.") },
                    confirmButton = { TextButton({ confirm = null; prepare() }) { Text("불러오기") } },
                    dismissButton = { TextButton({ confirm = null }) { Text("취소") } })
            }
        }
    }
    for (block in order) key(block) {
        if (block.name !in hidden) when (block) {
            HomeBlock.WEEKLY -> WeeklyOverview(state, today, openWeekly)
            HomeBlock.TODAY -> todaySummary()
            HomeBlock.RECENT -> RecentRunActivitySection(activity, onRecord, Modifier.testTag("home_recent_activity"), shortcuts)
            HomeBlock.RECOVERY -> RecoveryPanel(diary, journal)
            HomeBlock.MONTH -> MonthPanel(diary, prefs, onRecord)
            HomeBlock.GOALS -> DistanceGoals(diary, journal)
            HomeBlock.WRAP -> WeekRecap(diary.lastWeek, state.profile.avatar, onRecord)
        }
    }
    // Managing shoes, the closet and the plan must stay reachable when cards are hidden.
    if (HomeBlock.RECENT.name in hidden) shortcuts()
    if (HomeBlock.WEEKLY.name in hidden) ValueRow("주간 리포트", "목표·일정", "weekly_report", openWeekly)
}

@Composable
private fun DashboardEditor(order: List<HomeBlock>, hidden: Set<String>, prefs: SharedPreferences, close: () -> Unit) {
    var names by rememberSaveable { mutableStateOf(order.map { it.name }.toTypedArray()) }
    var off by rememberSaveable { mutableStateOf(hidden.toTypedArray()) }
    var previous by remember { mutableStateOf<Array<String>?>(null) }
    var dragging by remember { mutableStateOf<String?>(null) }
    val step = with(LocalDensity.current) { 65.dp.toPx() }
    fun move(index: Int, delta: Int) {
        val to = index + delta
        if (to !in names.indices) return
        if (dragging == null) previous = names
        names = names.toMutableList().apply { add(to, removeAt(index)) }.toTypedArray()
    }
    TrainingSheet("홈 편집", close, footer = {
        Button(onClick = {
            prefs.edit().putString("dashboard.order", names.joinToString(","))
                .putStringSet("dashboard.hidden", off.toSet()).apply()
            close()
        }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("dashboard_save")) { Text("적용") }
    }) {
        SmallNote("위아래로 순서를 바꾸고 필요한 카드만 켜세요. 러닝 시작과 주요 바로가기는 항상 보여요.")
        if (previous != null && dragging == null) TextButton({ names = previous!!; previous = null }) { Text("순서 변경 취소") }
        names.forEachIndexed { index, name ->
            val block = HomeBlock.entries.firstOrNull { it.name == name } ?: return@forEachIndexed
            key(name) {
                Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.DragHandle, "순서 변경", tint = if (dragging == name) RunmoniColors.Ink else RunmoniColors.Muted,
                        modifier = Modifier.size(48.dp).testTag("dashboard_drag_$name")
                            .semantics {
                                contentDescription = "${block.title} ${index+1}번째"
                                customActions = buildList {
                                    if (index > 0) add(CustomAccessibilityAction("위로 이동") { move(index,-1); true })
                                    if (index < names.lastIndex) add(CustomAccessibilityAction("아래로 이동") { move(index,1); true })
                                }
                            }.pointerInput(name, step) {
                                var offset = 0f
                                detectDragGestures(onDragStart = { previous = names; dragging = name; offset = 0f },
                                    onDragEnd = { dragging = null }, onDragCancel = { dragging = null }) { change, amount ->
                                    change.consume()
                                    offset += amount.y
                                    while (kotlin.math.abs(offset) >= step * 0.65f) {
                                        val direction = if (offset > 0) 1 else -1
                                        val from = names.indexOf(name)
                                        if (from + direction !in names.indices) { offset = 0f; break }
                                        move(from, direction)
                                        offset -= direction * step
                                    }
                                }
                            }.padding(12.dp))
                    Text(block.title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    Switch(name !in off, { visible ->
                        off = if (visible) off.filterNot { it == name }.toTypedArray() else off + name
                    }, modifier = Modifier.testTag("dashboard_toggle_$name").semantics { contentDescription = "${block.title} 표시" })
                }
                HorizontalDivider(color = RunmoniColors.Line)
            }
        }
        TextButton(onClick = {
            names = HomeBlock.entries.map { it.name }.toTypedArray()
            off = emptyArray()
        }) { Text("기본 구성으로 복원") }
    }
}

@Composable
private fun ShoeReminders(journal: TrainingJournal, records: List<RunRecord>, openShoe: (Int) -> Unit) {
    val prefs = journal.prefs
    val alerts = remember(journal, records) {
        val totals = records.asSequence().filter { it.distanceMeters.isFinite() && it.distanceMeters > 0.0 }
            .distinctBy { it.id }.groupBy { prefs.getInt("shoe.${it.id}", 0) }
        journal.activeShoes().map { id ->
            ShoeAlert(id, totals[id].orEmpty().sumOf { it.distanceMeters }, prefs.getInt("limit.$id", 500))
        }.filter { it.visible(prefs.getLong("inspectAfter.${it.shoeId}", 0L)) }
            .sortedBy { it.remaining }
    }
    alerts.forEachIndexed { index, alert ->
        val id = alert.shoeId
        val message = if (alert.due) "점검 거리 도달 · 밑창과 쿠션을 확인하고 필요하면 교체하세요."
            else "점검까지 ${distance(alert.remaining)} km · 교체 시기를 확인해 보세요."
        DestinationRow("${prefs.shoeName(id)}  ·  ${distance(alert.meters)} km", message, Icons.AutoMirrored.Outlined.DirectionsRun,
            { openShoe(id) }, Modifier.testTag(if (index == 0) "shoe_inspection" else "shoe_inspection_$id"),
            iconTint = RunmoniColors.Coral)
    }
}

@Composable
internal fun ShoeSnooze(prefs: SharedPreferences, alert: ShoeAlert) {
    val key = "inspectAfter.${alert.shoeId}"
    val until = prefs.getLong(key, 0L)
    if (until > alert.meters) {
        ValueRow("홈 점검 알림", "${distance(until.toDouble())} km까지 미룸", "shoe_undo_snooze") {
            prefs.edit().remove(key).apply()
        }
        SmallNote("위 항목을 누르면 알림을 다시 켜요.")
    } else if (alert.visible(0L)) {
        ValueRow("홈 점검 알림 미루기", if (alert.due) "25 km 후" else "기준 거리까지", "shoe_snooze") {
            prefs.edit().putLong(key, alert.remindAt()).apply()
        }
    }
}

@Composable
private fun RecoveryPanel(diary: RunnerDiary, journal: TrainingJournal) {
    val advice = remember(diary, journal) {
        diary.recovery { id -> RunCondition.decode(journal.prefs.getString("condition.$id", null)) }
    } ?: return
    val note = when (advice.reason) {
        RecoveryReason.PAIN -> "통증을 기록했어요. 통증이 남아 있으면 운동을 쉬고, 계속되면 전문가와 상의하세요."
        RecoveryReason.FATIGUE -> "피로 ${advice.condition?.fatigue}/5를 기록했어요. 오늘은 휴식이나 가벼운 산책을 고려해 보세요."
        RecoveryReason.EFFORT -> "최근 체감 강도가 ${advice.condition?.effort}/10이었어요. 다음 훈련 전 충분히 회복했는지 확인해 보세요."
        RecoveryReason.SLEEP -> "6시간 미만의 수면을 기록했어요. 피곤하다면 강도를 낮추고 쉬어 가세요."
        RecoveryReason.VOLUME -> "이전 7일(${distance(advice.previousMeters)} km)보다 거리가 30% 이상 늘었어요. 다음 훈련 사이에 쉬는 날을 두는 건 어때요?"
        RecoveryReason.STREAK -> "${diary.streak}일 연속 운동했어요. 다리가 무겁다면 하루 쉬어도 좋아요."
        RecoveryReason.CHECK -> "최근 피로와 통증을 살펴보고 다음 훈련 강도를 정하세요."
    }
    Column(Modifier.fillMaxWidth().clip(RunmoniShapes.Surface).background(RunmoniColors.Paper)
        .padding(16.dp).testTag("recovery_advice"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("회복 참고", style = MaterialTheme.typography.titleMedium)
        Text(note, style = MaterialTheme.typography.bodyMedium)
        val basis = if (advice.condition != null) "어제·오늘 러닝의 컨디션" else "러닝 결과에서 컨디션 기록 가능"
        val amount = if (advice.meters == 0.0) "거리 미측정" else "${distance(advice.meters)} km"
        SmallNote("최근 7일 $amount · $basis")
    }
}

@Composable
private fun MonthPanel(diary: RunnerDiary, prefs: SharedPreferences, onRecord: (RunRecord) -> Unit) {
    val current = YearMonth.from(diary.today)
    var offset by rememberSaveable(current.toString()) { mutableIntStateOf(0) }
    val month = current.plusMonths(offset.toLong())
    val first = month.atDay(1)
    val blanks = first.dayOfWeek.value - 1
    val goal = prefs.getInt("weekly",0)
    val minutes = prefs.getInt("weeklyMinutes",0)
    var selected by rememberSaveable(month.toString()) { mutableStateOf<Long?>(null) }
    val count = remember(month, diary) { diary.days.keys.count { YearMonth.from(it) == month } }
    val earliest = remember(diary) { diary.days.keys.minOrNull()?.let { YearMonth.from(it) } ?: current }
    Column(Modifier.fillMaxWidth().testTag("home_month"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { offset-- }, enabled = month > earliest) { Icon(Icons.Outlined.ChevronLeft,"이전 달") }
            Text("${month.year}년 ${month.monthValue}월", Modifier.weight(1f), textAlign = TextAlign.Center,
                style = MaterialTheme.typography.titleMedium)
            IconButton(onClick = { offset++ }, enabled = month < current) { Icon(Icons.Outlined.ChevronRight,"다음 달") }
        }
        Row(Modifier.fillMaxWidth()) {
            "월화수목금토일".forEach { Text(it.toString(), Modifier.weight(1f), textAlign = TextAlign.Center,
                color = RunmoniColors.Muted, style = MaterialTheme.typography.labelMedium) }
        }
        repeat((blanks + month.lengthOfMonth() + 6) / 7) { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                repeat(7) { col ->
                    val day = row * 7 + col + 1 - blanks
                    if (day !in 1..month.lengthOfMonth()) Spacer(Modifier.weight(1f)) else {
                        val date = month.atDay(day)
                        val runs = diary.days[date].orEmpty()
                        val meters = runs.sumOf { it.distanceMeters }
                        val shape = RoundedCornerShape(10.dp)
                        val color = when {
                            runs.isEmpty() -> RunmoniColors.Paper
                            meters >= 10000 -> RunCoral
                            meters >= 5000 -> Color(0xFFFFA387)
                            else -> Color(0xFFFFD6C9)
                        }
                        val summary = when {
                            runs.isEmpty() -> ""
                            runs.all { it.lacksMeasuredDistance() } -> " · ${runs.size}회 · 시간만 기록"
                            else -> " · ${runs.size}회 · ${distance(meters)} km"
                        }
                        Box(Modifier.weight(1f).heightIn(min = 44.dp).clip(shape).background(color)
                            .then(if (date == diary.today) Modifier.border(2.dp,RunmoniColors.Ink,shape) else Modifier)
                            .then(if (runs.isNotEmpty()) Modifier.clickable(role = Role.Button) { selected = date.toEpochDay() }
                                .testTag("month_day_$day") else Modifier)
                            .semantics { contentDescription = "${month.monthValue}월 ${day}일$summary" },
                            contentAlignment = Alignment.Center) {
                            Text(day.toString(), color = when {
                                runs.isNotEmpty() -> Color.Black
                                date > diary.today -> RunmoniColors.Muted.copy(alpha = .55f)
                                else -> RunmoniColors.Ink
                            }, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
        SmallNote("${month.monthValue}월 운동 ${count}일 · 거리에 따라 5 km, 10 km부터 진해져요.")
        Text(if (diary.streak == 0) "최근 이틀은 운동 기록이 없어요" else
            "${if (diary.streakEnd == diary.today) "오늘" else "어제"}까지 ${diary.streak}일 연속 운동", style = MaterialTheme.typography.titleMedium)
        val progress = listOfNotNull(
            if (goal > 0) "거리 " + if (diary.week.meters >= goal * 1000) "달성" else "${distance(diary.week.meters)} / $goal km" else null,
            if (minutes > 0) "운동 시간 " + if (diary.week.duration >= minutes * 60_000L) "달성" else "${diary.week.duration / 60000} / ${minutes}분" else null
        )
        if (diary.week.watchElapsed > 0) SmallNote("워치 경과 ${duration(diary.week.watchElapsed)} · 운동 시간 목표에서 제외")
        if (progress.isNotEmpty()) SmallNote("이번 주  ·  " + progress.joinToString("  ·  "))
    }
    selected?.let { value ->
        val date = LocalDate.ofEpochDay(value)
        TrainingSheet("${date.monthValue}월 ${date.dayOfMonth}일 러닝", { selected = null }, footer = {}) {
            diary.days[date].orEmpty().sortedBy { it.startedAtMillis }.forEach { run ->
                val time = if (run.watchSource != null) "워치 경과 ${duration(run.elapsedDurationMillis)}" else duration(run.activeDurationMillis)
                val amount = if (run.lacksMeasuredDistance()) time else "${distance(run.distanceMeters)} km  ·  $time"
                DestinationRow(amount, dateTime(run.startedAtMillis), Icons.Outlined.History, {
                    selected = null
                    onRecord(run)
                })
            }
        }
    }
}

@Composable
private fun DistanceGoals(diary: RunnerDiary, journal: TrainingJournal) {
    val prefs = journal.prefs
    val month = remember(diary, journal) { diary.goal(false, prefs.getInt("monthGoalKm", 0)) }
    val year = remember(diary, journal) { diary.goal(true, prefs.getInt("yearGoalKm", 0)) }
    var editing by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().testTag("distance_goals"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeading("누적 거리", if (month.targetKm == 0 && year.targetKm == 0) "목표 설정" else "목표 변경") {
            editing = true
        }
        GoalLine("이번 달", month)
        GoalLine("올해", year)
        if (month.forecast != null || year.forecast != null || month.beyondPeriod || year.beyondPeriod)
            SmallNote("월초·연초부터 오늘까지 쉬는 날을 포함한 하루 평균 거리로 예상해요.")
    }
    if (editing) {
        var monthly by rememberSaveable { mutableStateOf(month.targetKm.takeIf { it > 0 }?.toString().orEmpty()) }
        var annual by rememberSaveable { mutableStateOf(year.targetKm.takeIf { it > 0 }?.toString().orEmpty()) }
        val monthOk = monthly.isEmpty() || monthly.toIntOrNull() in 1..999
        val yearOk = annual.isEmpty() || annual.toIntOrNull() in 1..9999
        TrainingSheet("거리 목표", { editing = false }, footer = {
            Button(onClick = {
                prefs.edit().putInt("monthGoalKm", monthly.toIntOrNull() ?: 0)
                    .putInt("yearGoalKm", annual.toIntOrNull() ?: 0).apply()
                editing = false
            }, enabled = monthOk && yearOk,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("distance_goal_save")) {
                Text("목표 저장")
            }
        }) {
            SmallNote("매월, 매년 같은 목표로 새로 시작해요. 목표를 해제하려면 숫자를 지워 주세요.")
            Text("월간  ·  1–999 km", Modifier.padding(top = 18.dp), style = MaterialTheme.typography.titleMedium)
            NumberEntry("월간 거리", monthly, "km", monthOk, "monthly_goal") { monthly = it }
            Text("연간  ·  1–9,999 km", Modifier.padding(top = 18.dp), style = MaterialTheme.typography.titleMedium)
            NumberEntry("연간 거리", annual, "km", yearOk, "annual_goal") { annual = it }
        }
    }
}

@Composable
private fun GoalLine(label: String, goal: GoalOutlook) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.titleMedium)
            val unit = if (goal.targetKm > 0) " / ${goal.targetKm} km" else " km"
            Text(distance(goal.meters) + unit, style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"))
        }
        if (goal.targetKm > 0) {
            LinearProgressIndicator(progress = { (goal.meters / (goal.targetKm * 1000)).toFloat().coerceIn(0f, 1f) },
                color = RunCoral, modifier = Modifier.fillMaxWidth())
            SmallNote(when {
                goal.achieved != null -> "${goal.achieved.monthValue}월 ${goal.achieved.dayOfMonth}일 달성"
                goal.forecast != null -> "${goal.forecast.monthValue}월 ${goal.forecast.dayOfMonth}일 달성 예상"
                goal.beyondPeriod -> "현재 추세로는 기간 안에 달성이 어려워요. 목표를 조정해도 좋아요."
                else -> "거리 기록이 있는 날이 이틀 이상이면 달성일을 예상해요."
            })
        }
    }
}

@Composable
private fun WeekRecap(week: TrainingWeek, avatar: AvatarStyle, onRecord: (RunRecord) -> Unit) {
    if (week.records.isEmpty()) return
    val end = week.monday.plusDays(6)
    val range = "${week.monday.monthValue}.${week.monday.dayOfMonth} – ${end.monthValue}.${end.dayOfMonth}"
    val longest = week.records.maxByOrNull { it.distanceMeters }?.takeIf { it.distanceMeters > 0 }
    val time = listOfNotNull(
        if (week.hasActiveTime) "운동 ${duration(week.duration)}" else null,
        if (week.watchElapsed > 0) "워치 경과 ${duration(week.watchElapsed)}" else null
    ).joinToString("  ·  ")
    RunningMetricPanel(PaddingValues(16.dp), 8.dp, Modifier.testTag("weekly_recap")) {
        Text("지난주 결산   /   $range", color = RunmoniTrack.Detail, style = MaterialTheme.typography.titleSmall)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (week.timeOnly) Text("시간만 기록", style = MaterialTheme.typography.titleMedium)
                else FlowRow(verticalArrangement = Arrangement.Center) {
                    Text(distance(week.meters), Modifier.alignByBaseline(), fontFamily = RunNumberFont, fontSize = 36.sp,
                        lineHeight = 40.sp)
                    Text(" km", Modifier.alignByBaseline(), style = MaterialTheme.typography.titleLarge)
                }
                Text("러닝 ${week.records.size}회", style = MaterialTheme.typography.titleMedium)
                Text(time, style = MaterialTheme.typography.bodyMedium, color = RunmoniTrack.Detail)
            }
            AvatarMini(avatar, Modifier.width(76.dp).height(114.dp), decorative = true)
        }
        if (week.previousMeters > 0 && !week.timeOnly) {
            val diff = week.meters - week.previousMeters
            Text("그 전 주보다 ${if (diff > 0) "+" else ""}${distance(diff)} km",
                style = MaterialTheme.typography.bodyMedium, color = RunmoniTrack.Detail)
        }
        if (longest != null) {
            HorizontalDivider(color = RunmoniTrack.Detail.copy(alpha = .32f))
            Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { onRecord(longest) }
                .heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("가장 긴 러닝  ·  ${distance(longest.distanceMeters)} km", Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium)
                Icon(Icons.Outlined.ChevronRight,null)
            }
        }
    }
}
