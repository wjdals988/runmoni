package com.runmoni.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.runmoni.app.domain.*
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
internal fun TrainingReview(record: RunRecord, records: List<RunRecord>, prepareAgain: (() -> Unit)?) {
    val journal = rememberJournal()
    val plan = journal.lesson(record.id) ?: return
    val review = remember(record, journal) { journal.review(record, plan) }
    val previous = remember(records, record, journal) {
        records.asSequence().filter { it.id != record.id &&
            it.startedAtMillis < record.startedAtMillis && !it.interrupted && it.activeDurationMillis > 0 }
            .sortedByDescending { it.startedAtMillis }.firstNotNullOfOrNull { priorRecord ->
                val prior = journal.lesson(priorRecord.id) ?: return@firstNotNullOfOrNull null
                if (prior.lesson != plan.lesson) return@firstNotNullOfOrNull null
                TrainingComparison.between(record, plan, review, priorRecord, prior, journal.review(priorRecord, prior))
                    ?.let { priorRecord to it }
            }
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp).testTag("training_review"),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        HorizontalDivider(color = RunmoniColors.Line)
        if (plan.lesson == OutdoorLesson.REPEATS) {
            Text("400m × ${plan.repeats}  ·  " + when {
                review.completed -> "완료"
                review.sets.isEmpty() && journal.boundary(record.id).index > 0 -> "세트별 시간 없음"
                else -> "${review.sets.size}세트 기록 · 미완료"
            }, style = MaterialTheme.typography.titleLarge)
            if (review.sets.isNotEmpty()) SetChart(review)
            review.warmup?.let { warm ->
                SmallNote("준비 운동 ${duration(warm.millis)}" +
                    (review.cooldown?.let { "   ·   정리 운동 ${duration(it.millis)}" } ?: ""))
            }
        } else {
            Text(plan.lesson.title, style = MaterialTheme.typography.titleLarge)
            SmallNote(plan.summary())
        }
        if (previous != null) {
            val (prior, times) = previous
            Text(times.fastSets?.let { "공통 첫 ${it}세트 · 빠른 구간 합계" } ?: "지난 같은 훈련과 비교",
                style = MaterialTheme.typography.titleMedium)
            SmallNote("${dateTime(prior.startedAtMillis)}  ·  ${duration(times.previousMillis)}")
            SmallNote("이번 훈련  ·  ${duration(times.currentMillis)}")
            if (prior.reflection?.effort != null || record.reflection?.effort != null)
                SmallNote("전체 운동 강도  ·  지난번 ${prior.reflection?.effort?.label ?: "미입력"}  ·  이번 ${record.reflection?.effort?.label ?: "미입력"}")
        }
        if (prepareAgain != null) Button(onClick = prepareAgain, shape = RunmoniShapes.Action,
            colors = ButtonDefaults.buttonColors(containerColor = RunCoral, contentColor = Color.Black),
            modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp).testTag("record_prepare_again")
                .recordActionSnapshot(prepareAgain)) {
            Icon(Icons.Outlined.Repeat, null, Modifier.size(19.dp))
            Spacer(Modifier.width(8.dp))
            Text("이 훈련 다시 준비", fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun SetChart(review: TrainingReviewData) {
    val sets = review.sets
    val fastest = review.fastest ?: return
    val quickest = fastest.run.millis
    val slowest = sets.maxOf { it.run.millis }
    var selected by rememberSaveable(sets.size) { mutableIntStateOf(fastest.run.number) }
    val selectedSet = sets.firstOrNull { it.run.number == selected } ?: fastest
    SmallNote("세트별 시간  ·  높을수록 빠름")
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val widest = sets.maxOf { duration(it.run.millis).length }
        val width = maxOf(maxWidth / sets.size, (maxOf(48f, widest * 8.3f + 7) * LocalDensity.current.fontScale).dp)
        Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.Bottom) {
            sets.forEach { set ->
                val chosen = selectedSet == set
                val fraction = (slowest - set.run.millis).toFloat() / (slowest - quickest).coerceAtLeast(4000L)
                val ink = if (chosen) RunmoniColors.Coral else RunmoniColors.Ink
                Column(Modifier.width(width).selectable(chosen, role = Role.RadioButton, onClick = { selected = set.run.number })
                    .testTag("training_set_${set.run.number}").padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(duration(set.run.millis), color = ink, fontFamily = RunNumberFont, fontSize = 15.sp)
                    Spacer(Modifier.padding(horizontal = 5.dp, vertical = 6.dp).fillMaxWidth().height((48 + fraction * 60).dp)
                        .background(if (chosen) RunCoral else RunmoniColors.Muted.copy(alpha = .30f), RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp)))
                    Text("${set.run.number}세트", color = ink, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
    val segment = selectedSet.run
    Column(Modifier.fillMaxWidth().background(RunmoniColors.PrimarySoft, RoundedCornerShape(17.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("${segment.number}세트" + (if (segment.millis == quickest) " · 가장 빠름" else ""),
            style = MaterialTheme.typography.titleMedium)
        Text("${duration(segment.millis)}  ·  ${segment.meters.roundToInt()} m  ·  ${pace((segment.millis / segment.meters).roundToInt())} /km",
            style = MaterialTheme.typography.bodyMedium)
        selectedSet.recovery?.let { SmallNote("이후 회복 ${duration(it.millis)}  ·  ${it.meters.roundToInt()} m") }
    }
    review.halfDifferenceSeconds?.let { diff ->
        val amount = String.format(Locale.KOREA, "%.1f", abs(diff))
        val n = sets.size / 2
        Text(if (abs(diff) < .05) "처음과 마지막 ${n}세트 평균이 같아요"
            else "마지막 ${n}세트는 처음 ${n}세트보다 평균 ${amount}초 ${if (diff > 0) "느렸어요" else "빨랐어요"}",
            style = MaterialTheme.typography.titleSmall)
    }
}
