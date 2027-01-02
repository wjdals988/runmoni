package com.runmoni.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.runmoni.app.domain.RunCondition
import com.runmoni.app.domain.RunRecord
import kotlin.math.roundToInt

private fun sleepTime(units: Int): String =
    if (units % 2 == 0) "${units / 2}시간" else "${units / 2}시간 30분"

private val moods = listOf("아주 나쁨", "나쁨", "보통", "좋음", "아주 좋음")

@Composable
internal fun RunConditionEntry(record: RunRecord, history: List<RunRecord> = emptyList()) {
    if (record.finishedAtMillis <= 0) return
    val journal = rememberJournal()
    val key = "condition.${record.id}"
    val saved = remember(journal, key) { RunCondition.decode(journal.prefs.getString(key, null)) }
    var editing by rememberSaveable(key) { mutableStateOf(false) }
    val empty = RunCondition()
    ValueRow("러닝 컨디션", if (saved == empty) "강도·수면 기록" else "수정", "condition_open") { editing = true }
    if (saved != empty) {
        SmallNote(listOfNotNull(
            saved.effort?.let { "RPE $it/10" },
            saved.sleepHalfHours?.let { "수면 ${sleepTime(it)}" },
            saved.fatigue?.let { "피로 $it/5" },
            saved.pain?.let { "통증 $it/10" },
            saved.mood?.let { "기분 ${moods[it - 1]}" }
        ).joinToString("  ·  "))
    }
    ConditionTrend(record, history, saved, journal)
    if (!editing) return
    var raw by rememberSaveable(key) { mutableStateOf(saved.encode()) }
    val draft = RunCondition.decode(raw)
    TrainingSheet("러닝 컨디션", { editing = false }, footer = {
        Button(onClick = {
            val edit = journal.prefs.edit()
            if (draft == empty) edit.remove(key) else edit.putString(key, draft.encode())
            edit.apply()
            editing = false
        }, enabled = draft != saved, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("condition_save")) {
            Text(if (draft == empty && saved != empty) "컨디션 삭제" else "저장")
        }
    }) {
        SmallNote("원하는 항목만 이 기기에 저장해요. 맨 왼쪽으로 밀면 그 항목을 비워요.")
        ConditionScale("체감 운동 강도 · RPE", "1 아주 가벼움  —  10 최대 노력", "rpe", draft.effort, 1..10) {
            raw = draft.copy(effort = it).encode()
        }
        ConditionScale("전날 수면", "30분 단위", "sleep", draft.sleepHalfHours, 0..48, ::sleepTime) {
            raw = draft.copy(sleepHalfHours = it).encode()
        }
        ConditionScale("피로", "1 개운함  —  5 매우 피곤함", "fatigue", draft.fatigue, 1..5) {
            raw = draft.copy(fatigue = it).encode()
        }
        ConditionScale("통증", "0 없음  —  10 매우 심함", "pain", draft.pain, 0..10) {
            raw = draft.copy(pain = it).encode()
        }
        ConditionScale("기분", "1 아주 나쁨  —  5 아주 좋음", "mood", draft.mood, 1..5, { moods[it - 1] }) {
            raw = draft.copy(mood = it).encode()
        }
        if (draft != empty) TextButton(onClick = { raw = empty.encode() }) { Text("입력 비우기") }
    }
}

@Composable
private fun ConditionScale(label: String, guide: String, tag: String, value: Int?, range: IntRange,
    format: (Int) -> String = { "$it / ${range.last}" }, change: (Int?) -> Unit) {
    val display = value?.let(format) ?: "미기록"
    val blank = range.first - 1
    Row(Modifier.fillMaxWidth().padding(top = 18.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Text(display, color = RunmoniColors.Coral, style = MaterialTheme.typography.titleMedium)
    }
    Slider((value ?: blank).toFloat(), { change(it.roundToInt().takeIf { number -> number in range }) },
        valueRange = blank.toFloat()..range.last.toFloat(), steps = range.last - range.first,
        modifier = Modifier.fillMaxWidth().testTag("condition_$tag").semantics {
            contentDescription = label
            stateDescription = display
        })
    SmallNote(guide)
}
