package com.runmoni.app.domain

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.ceil

internal enum class HomeBlock(val title: String) {
    WEEKLY("주간 훈련"),
    TODAY("오늘 운동"),
    RECENT("최근 7일"),
    RECOVERY("회복 참고"),
    MONTH("월간 활동과 연속 운동일"),
    GOALS("월간·연간 목표"),
    WRAP("지난주 결산");

    companion object {
        /** Append new sections after an upgrade without changing anyone's existing order. */
        fun order(raw: String?): List<HomeBlock> = (raw.orEmpty().split(",")
            .mapNotNull { name -> entries.find { it.name == name } } + entries).distinct()
    }
}

internal data class GoalOutlook(
    val meters: Double,
    val targetKm: Int,
    val achieved: LocalDate?,
    val forecast: LocalDate?,
    val beyondPeriod: Boolean
)

internal data class RunnerDiary(
    val today: LocalDate,
    val days: Map<LocalDate, List<RunRecord>>,
    val week: TrainingWeek,
    val lastWeek: TrainingWeek
) {
    val streakEnd = if (today in days) today else today.minusDays(1)
    val streak = generateSequence(streakEnd) { it.minusDays(1) }.takeWhile { it in days }.count()

    fun goal(annual: Boolean, kilometers: Int): GoalOutlook {
        val start = if (annual) today.withDayOfYear(1) else today.withDayOfMonth(1)
        val end = if (annual) today.withDayOfYear(today.lengthOfYear()) else YearMonth.from(today).atEndOfMonth()
        val target = kilometers.coerceIn(0, 9999)
        val total = target * 1000.0
        var accumulated = 0.0
        var achieved: LocalDate? = null
        var measuredDays = 0
        for ((date, runs) in days.toSortedMap().tailMap(start)) {
            val added = runs.sumOf { it.distanceMeters }
            if (added > 0) measuredDays++
            accumulated += added
            if (target > 0 && achieved == null && accumulated >= total) achieved = date
        }
        if (target == 0 || achieved != null || measuredDays < 2)
            return GoalOutlook(accumulated, target, achieved, null, false)
        // Include rest days. Two distinct measured days are required for even a tentative forecast.
        val elapsedDays = ChronoUnit.DAYS.between(start, today) + 1
        val daysToGo = ceil((total - accumulated) * elapsedDays / accumulated).toLong().coerceAtLeast(1)
        val late = daysToGo > ChronoUnit.DAYS.between(today, end)
        return GoalOutlook(accumulated, target, null, if (late) null else today.plusDays(daysToGo), late)
    }

    fun recovery(condition: (String) -> RunCondition): RecoveryAdvice? {
        val recent = days.filterKeys { it >= today.minusDays(6) }.values.flatten()
        if (recent.isEmpty()) return null
        val prior = days.filterKeys { it in today.minusDays(13)..today.minusDays(7) }.values.flatten()
        val meters = recent.sumOf { it.distanceMeters }
        val previous = prior.sumOf { it.distanceMeters }
        val latest = (days[today].orEmpty() + days[today.minusDays(1)].orEmpty())
            .sortedByDescending { it.startedAtMillis }.asSequence()
            .map { condition(it.id) }.firstOrNull { it != RunCondition() }
        val reason = when {
            (latest?.pain ?: 0) > 0 -> RecoveryReason.PAIN
            (latest?.fatigue ?: 0) >= 4 -> RecoveryReason.FATIGUE
            (latest?.effort ?: 0) >= 8 -> RecoveryReason.EFFORT
            (latest?.sleepHalfHours ?: 48) < 12 -> RecoveryReason.SLEEP
            previous >= 5000 && meters >= previous * 1.3 -> RecoveryReason.VOLUME
            streak >= 3 -> RecoveryReason.STREAK
            else -> RecoveryReason.CHECK
        }
        return RecoveryAdvice(reason, meters, previous, latest)
    }

    companion object {
        fun from(records: List<RunRecord>, today: LocalDate, zone: ZoneId): RunnerDiary {
            val end = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val valid = records.filter { it.id.isNotBlank() && it.startedAtMillis in 1L until end &&
                it.finishedAtMillis >= it.startedAtMillis && it.activeDurationMillis in 0L..604_800_000L &&
                it.distanceMeters.isFinite() && it.distanceMeters in 0.0..5_000_000.0 &&
                (it.distanceMeters > 0 || it.activeDurationMillis > 0 || it.watchSource != null && it.elapsedDurationMillis > 0)
            }.distinctBy { it.id }
            val days = valid.groupBy { Instant.ofEpochMilli(it.startedAtMillis).atZone(zone).toLocalDate() }
            val week = TrainingWeek.from(valid, today, zone)
            return RunnerDiary(today, days, week, TrainingWeek.from(valid, week.monday.minusDays(1), zone))
        }
    }
}

internal enum class RecoveryReason { PAIN, FATIGUE, EFFORT, SLEEP, VOLUME, STREAK, CHECK }
internal data class RecoveryAdvice(val reason: RecoveryReason, val meters: Double,
    val previousMeters: Double, val condition: RunCondition?)

internal data class ShoeAlert(val shoeId: Int, val meters: Double, val limitKm: Int) {
    val remaining get() = limitKm * 1000.0 - meters
    val due get() = remaining <= 0
    fun visible(snoozedUntilMeters: Long) =
        meters > 0 && meters >= limitKm * 900.0 && meters >= snoozedUntilMeters
    // An early reminder can be deferred up to the threshold, never past it.
    fun remindAt() = if (due) ceil(meters + 25_000).toLong() else limitKm * 1000L
}
