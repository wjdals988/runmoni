package com.runmoni.app.domain

import java.time.LocalDate
import java.time.ZoneId
import java.time.Instant
import java.time.temporal.ChronoUnit

/** The run goal records the distance target. The coaching plan adds pace or 400 m repetitions. */
enum class OutdoorLesson(val title: String) { EASY("회복 러닝"), REPEATS("거리 인터벌"), PACE("페이스 러닝") }

data class OutdoorTraining(val lesson: OutdoorLesson, val week: Int, val minutes: Int, val bookends: Boolean = false, val skipLast: Boolean = false) {
    init { require(week in 1..6 && minutes in 15..90) }
    val repeats get() = listOf(4, 5, 6, 6, 7, 4)[week - 1]
    val paceSeconds get() = minutes * 12
    val goal get() = when (lesson) {
        OutdoorLesson.EASY -> RunGoal(RunGoalKind.DISTANCE, 3)
        OutdoorLesson.PACE -> RunGoal(RunGoalKind.DISTANCE, 5)
        OutdoorLesson.REPEATS -> null
    }
    internal fun encode() = "${lesson.name}:$week:$minutes:$bookends:$skipLast"
    internal companion object {
        fun decode(raw: String?): OutdoorTraining? = raw?.split(':')?.takeIf { it.size == 3 || it.size == 5 }?.let {
            runCatching { OutdoorTraining(OutdoorLesson.valueOf(it[0]), it[1].toInt(), it[2].toInt(),
                it.getOrNull(3)?.toBooleanStrict() ?: false, it.getOrNull(4)?.toBooleanStrict() ?: false) }.getOrNull()
        }
        fun week(start: LocalDate, today: LocalDate) = (ChronoUnit.DAYS.between(start, today) / 7 + 1).coerceIn(1, 7).toInt()
    }
}

/** Recovery walking must not count towards the next fast rep. Recovery uses active, not wall, time. */
internal data class RepBoundary(val index: Int = 0, val meters: Double = 0.0, val millis: Long = 0L) {
    val recovering get() = index % 2 == 1
    fun done(repeats: Int) = index >= repeats * 2
    val number get() = index / 2 + 1
    fun advance(run: ActiveRun, plan: OutdoorTraining): RepBoundary {
        if (run.phase != RunPhase.RUNNING) return this
        if (index == 0 && millis == 0L && plan.bookends) {
            if (run.activeDurationMillis < 300_000L || !run.distanceMeters.isFinite()) return this
            return RepBoundary(0, run.distanceMeters, run.activeDurationMillis)
        }
        val next = next(run,plan.repeats)
        if (plan.skipLast && next.index == plan.repeats * 2 - 1) return next.copy(index = next.index + 1)
        return next
    }
    fun next(run: ActiveRun, repeats: Int): RepBoundary {
        if (run.phase != RunPhase.RUNNING || done(repeats) || !run.distanceMeters.isFinite() ||
            run.distanceMeters < meters || run.activeDurationMillis < millis) return this
        if (recovering && run.activeDurationMillis - millis < 90_000L) return this
        if (!recovering && run.distanceMeters - meters < 400.0) return this
        return RepBoundary(index + 1, run.distanceMeters, run.activeDurationMillis)
    }
    fun encode() = "$index:$meters:$millis"
    companion object {
        fun decode(value: String?): RepBoundary? = value?.split(':')?.takeIf { it.size == 3 }?.let { raw ->
            runCatching { RepBoundary(raw[0].toInt(), raw[1].toDouble(), raw[2].toLong()) }.getOrNull()
                ?.takeIf { it.index in 0..14 && it.meters.isFinite() && it.meters >= 0 && it.millis >= 0 }
        }
    }
}

internal data class TrainingWeek(val monday: LocalDate, val records: List<RunRecord>, val previousMeters: Double) {
    val meters = records.sumOf { it.distanceMeters }
    val timeOnly = records.isNotEmpty() && records.all { it.lacksMeasuredDistance() }
    val duration = records.filter { it.watchSource == null }.sumOf { it.activeDurationMillis }
    val watchElapsed = records.filter { it.watchSource != null }.sumOf {
        it.elapsedDurationMillis.takeIf { elapsed -> elapsed > 0 } ?: it.activeDurationMillis
    }
    val hasActiveTime = duration > 0
    fun dailyDuration(zone: ZoneId): List<Long> {
        val totals = LongArray(7)
        records.filter { it.watchSource == null }.forEach { totals[Instant.ofEpochMilli(it.startedAtMillis).atZone(zone).dayOfWeek.value - 1] += it.activeDurationMillis }
        return totals.toList()
    }
    fun dailyMeters(zone: ZoneId): List<Double> {
        val totals = DoubleArray(7)
        records.forEach { totals[Instant.ofEpochMilli(it.startedAtMillis).atZone(zone).dayOfWeek.value - 1] += it.distanceMeters }
        return totals.toList()
    }
    companion object {
        fun from(records: List<RunRecord>, today: LocalDate, zone: ZoneId): TrainingWeek {
            val start = today.minusDays((today.dayOfWeek.value - 1).toLong())
            val from = start.atStartOfDay(zone).toInstant().toEpochMilli()
            val exclusiveEnd = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val previous = start.minusWeeks(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val previousEnd = today.plusDays(1).minusWeeks(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val valid = records.filter { it.id.isNotBlank() && it.startedAtMillis in previous until exclusiveEnd &&
                it.finishedAtMillis >= it.startedAtMillis && it.distanceMeters.isFinite() && it.distanceMeters >= 0 &&
                it.activeDurationMillis in 0..604_800_000L }.distinctBy { it.id }
            return TrainingWeek(start, valid.filter { it.startedAtMillis >= from }.sortedByDescending { it.startedAtMillis },
                valid.filter { it.startedAtMillis < previousEnd }.sumOf { it.distanceMeters })
        }
    }
}
