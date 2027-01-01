package com.runmoni.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.runmoni.app.data.TrainingJournal
import com.runmoni.app.domain.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

internal val LocalDate.shortDate: String get() = "${monthValue}월 ${dayOfMonth}일 ${"월화수목금토일"[dayOfWeek.value - 1]}"

@Composable
internal fun TrainingDates(
    selected: LocalDate, today: LocalDate, calendar: TrainingCalendar?, records: List<RunRecord>, choose: (LocalDate) -> Unit,
) {
    val monday = today.minusDays(today.dayOfWeek.value - 1L)
    val zone = ZoneId.systemDefault()
    val days = remember(records, today, zone) {
        records.filter { it.finishedAtMillis >= it.startedAtMillis && it.startedAtMillis > 0 }.map {
            Instant.ofEpochMilli(it.startedAtMillis).atZone(zone).toLocalDate()
        }.toSet()
    }
    Row(Modifier.fillMaxWidth().testTag("home_days")) {
        repeat(7) { i ->
            val date = monday.plusDays(i.toLong())
            val slot = calendar?.slots?.firstOrNull { it.date == date }
            val highlight = date == selected
            val hasRun = date in days
            val status = listOfNotNull(slot?.plan?.lesson?.title, if (hasRun) "러닝 기록 있음" else null).joinToString(" ")
            Column(Modifier.weight(1f).selectable(highlight, role = Role.Tab) { choose(date) }
                .testTag("home_weekday_$i").semantics { contentDescription = "${date.shortDate} $status" }
                .padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("월화수목금토일"[i].toString(), color = RunmoniColors.Muted, style = MaterialTheme.typography.labelMedium)
                Box(Modifier.size(34.dp).background(when {
                    highlight -> RunmoniColors.Ink
                    hasRun -> RunmoniColors.EnvironmentGoodWash
                    else -> androidx.compose.ui.graphics.Color.Transparent
                }, CircleShape), contentAlignment = Alignment.Center) {
                    Text(date.dayOfMonth.toString(), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
                        color = when {
                            highlight -> RunmoniColors.Chalk
                            hasRun -> RunmoniColors.EnvironmentGood
                            else -> RunmoniColors.Ink
                        })
                }
                Spacer(Modifier.size(5.dp).background(when {
                    hasRun -> RunmoniColors.EnvironmentGood
                    slot != null -> RunCoral
                    else -> androidx.compose.ui.graphics.Color.Transparent
                }, CircleShape))
            }
        }
    }
}

@Composable
internal fun UpcomingTraining(today: LocalDate, journal: TrainingJournal, records: List<RunRecord>, avatar: AvatarStyle, canEdit: Boolean, onMoved: (TrainingSlot) -> Unit) {
    val schedule = remember(journal) { journal.calendar() }
    if (canEdit) WeeklyEditor(today, schedule, journal, onMoved)
    val calendar = schedule ?: return
    val slots = remember(calendar, today, records) {
        calendar.slots.filter { journal.completed(it, records) == null &&
            (it.date >= today || calendar.destinations(it,today).isNotEmpty()) }
    }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var editKey by rememberSaveable { mutableIntStateOf(-1) }
    var target by rememberSaveable { mutableLongStateOf(-1L) }
    var undo by remember(calendar.start, calendar.weekly) { mutableStateOf<Pair<TrainingSlot, LocalDate>?>(null) }
    var feedback by remember { mutableStateOf<String?>(null) }
    fun move(slot: TrainingSlot, date: LocalDate) {
        if (journal.move(slot, date, records)) {
            editKey = -1
            undo = slot to date
            feedback = null
            onMoved(slot)
        } else {
            editKey = -1
            feedback = "일정이 바뀌었어요. 원하는 날짜를 다시 선택해 주세요."
        }
    }
    feedback?.let { SmallNote(it) }
    if (canEdit) undo?.let { (before, after) ->
        ValueRow("${after.shortDate}로 이동 완료", "이동 취소", "schedule_undo") {
            if (journal.undoMove(before, after, records)) onMoved(before.copy(date = after))
            else feedback = "이미 진행한 훈련이 있거나 일정이 바뀌어 되돌릴 수 없어요."
            undo = null
        }
    }
    if (slots.isEmpty()) return
    val missed = slots.filter { it.date < today }.asReversed()
    val next = slots.filter { it.date >= today }
    val visible = if (expanded) missed + next else missed.take(1) + next.take(1)
    visible.forEach { slot ->
        if (slot == missed.firstOrNull() || slot == next.firstOrNull())
            Text(if (slot.date < today) "놓친 훈련" else "다음 훈련", Modifier.padding(top = 12.dp, bottom = 6.dp),
                style = MaterialTheme.typography.titleMedium)
        Column(Modifier.fillMaxWidth().background(RunmoniColors.PrimarySoft, RunmoniShapes.Surface).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${slot.date.shortDate}  ·  " + if (slot.recurring) "주간 반복" else "${slot.plan.week}주차", style = MaterialTheme.typography.labelLarge, color = RunmoniColors.Coral)
                    Text(slot.plan.lesson.title, style = MaterialTheme.typography.titleMedium)
                    SmallNote(slot.plan.summary())
                }
                if (slot == missed.firstOrNull()) AvatarMini(avatar, Modifier.size(66.dp,99.dp), decorative = true)
            }
            if (canEdit && slot.recurring) TextButton(onClick = {
                if (journal.skip(slot, records)) {
                    undo = null
                    onMoved(slot)
                    feedback = "${slot.date.shortDate} 훈련만 건너뛰었어요."
                }
            }, modifier = Modifier.testTag("skip_${slot.key}")) { Text("이번 훈련만 건너뛰기") }
            val firstFree = calendar.destinations(slot, today).firstOrNull()
            if (canEdit && firstFree != null) {
                if (slot == missed.firstOrNull()) ValueRow("가장 빠른 빈 일정", "${firstFree.shortDate}로 이동",
                    "move_next_${slot.key}") { move(slot, firstFree) }
                TextButton(onClick = { editKey = slot.key; target = -1L }, modifier = Modifier.testTag("move_session_${slot.key}"),
                    contentPadding = PaddingValues(0.dp)) { Text("다른 날로 옮기기  ›") }
            }
        }
        Spacer(Modifier.height(6.dp))
    }
    if (expanded || slots.size > visible.size) TextButton(onClick = { expanded = !expanded }) {
        Text(if (expanded) "일정 접기" else "남은 일정 ${slots.size}건 보기")
    }
    val editing = slots.singleOrNull { it.key == editKey } ?: return
    if (!canEdit) return
    val options = calendar.destinations(editing, today)
    val date = options.singleOrNull { it.toEpochDay() == target }
    TrainingSheet("훈련 날짜 변경", { editKey = -1 }, footer = {
        Button(onClick = {
            if (date != null) move(editing, date)
        }, enabled = date != null, modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp).testTag("move_confirm")) {
            Text(date?.let { "${it.shortDate}로 이동" } ?: "날짜를 선택하세요")
        }
    }) {
        Text("${editing.date.shortDate}  ·  ${editing.plan.lesson.title}", style = MaterialTheme.typography.titleMedium)
        SmallNote("6주 플랜 안에서 다른 훈련이 없는 날만 보여요.")
        options.forEach { option ->
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(option == date, role = Role.RadioButton,
                onClick = { target = option.toEpochDay() }), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = option == date, onClick = null)
                Text(option.shortDate, Modifier.padding(start = 12.dp))
            }
        }
    }
}

@Composable
private fun WeeklyEditor(today: LocalDate, calendar: TrainingCalendar?, journal: TrainingJournal, onMoved: (TrainingSlot) -> Unit) {
    val rule = calendar?.weekly
    val weekdays = "월화수목금토일"
    fun label(mask: Int) = weekdays.filterIndexed { i, _ -> mask and (1 shl i) != 0 }.toList().joinToString(" · ")
    var show by rememberSaveable { mutableStateOf(false) }
    ValueRow("주간 반복", when {
        rule == null -> "요일 선택"
        today >= rule.start.plusWeeks(6) -> "기간 연장"
        else -> label(rule.mask)
    }, "weekly_repeat") { show = true }
    if (!show) return
    var days by rememberSaveable { mutableIntStateOf(rule?.mask ?: 10) }
    var lesson by rememberSaveable { mutableStateOf(rule?.plan?.lesson ?: OutdoorLesson.PACE) }
    val plan = OutdoorTraining(lesson, 3, journal.prefs.getInt("target",26).coerceIn(15,90))
    val next = WeeklyRepeat(today, days, plan)
    val occupied = calendar?.slots.orEmpty().filterNot { it.recurring }.map { it.date }.toSet()
    val offered = next.slots(emptyMap()).filterNot { it.date in occupied }
    fun save(value: WeeklyRepeat?) {
        journal.setRepeat(value)
        calendar?.slots?.firstOrNull { it.recurring && it.date == today }?.let(onMoved)
        show = false
    }
    TrainingSheet("주간 반복", { show = false }, footer = {
        Button(onClick = { save(next) }, enabled = offered.isNotEmpty(),
            modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp).testTag("weekly_save")) {
            Text(if (days == 0) "요일을 선택하세요" else if (offered.isEmpty()) "다른 요일을 선택하세요" else "6주간 ${offered.size}회 예약")
        }
    }) {
        Text(plan.summary(), style = MaterialTheme.typography.headlineSmall)
        DestinationTabs(OutdoorLesson.entries.map { it.title },lesson.ordinal,{ lesson = OutdoorLesson.entries[it] },"weekly_kind")
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth()) {
            weekdays.forEachIndexed { i, c ->
                val flag = 1 shl i
                val on = days and flag != 0
                Box(Modifier.weight(1f).heightIn(min = 52.dp)
                    .toggleable(on,role = Role.Checkbox) { days = days xor flag }
                    .testTag("weekly_day_$i"),contentAlignment = Alignment.Center) {
                    Box(Modifier.size(34.dp).background(if (on) RunmoniColors.Ink else RunmoniColors.PrimarySoft, CircleShape),
                        contentAlignment = Alignment.Center) {
                        Text(c.toString(),color = if (on) RunmoniColors.Chalk else RunmoniColors.Ink)
                    }
                }
            }
        }
        offered.firstOrNull()?.let { SmallNote("첫 훈련  ${it.date.shortDate}  ·  ${today.plusDays(41).shortDate}까지") }
        SmallNote("기존 6주 플랜과 겹치면 플랜을 우선해요. 주간 리포트에서 한 번만 건너뛰거나 옮길 수 있어요.")
        if (rule != null) {
            SmallNote("다시 예약하면 이전 반복과 예외를 새 일정으로 교체해요. 운동 기록은 유지돼요.")
            TextButton(onClick = { save(null) }) { Text("반복 종료") }
        }
    }
}
