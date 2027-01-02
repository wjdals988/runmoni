package com.runmoni.app.domain

import java.time.LocalDate
import kotlin.math.roundToLong

internal data class RaceDay(val date: LocalDate, val meters: Int, val minutes: Int) {
    val goal get() = requireNotNull(RunGoal.kilometers(meters / 1000.0))
    val pace get() = (minutes * 60000.0 / meters).roundToLong().toInt()
    val valid get() = meters in distances && minutes in 1..720 && pace in 150..900
    fun label(today: LocalDate): String {
        val days = date.toEpochDay() - today.toEpochDay()
        return when {
            days == 0L -> "D-Day"
            days > 0 -> "D-$days"
            else -> "D+${-days}"
        }
    }
    fun encode() = "$date|$meters|$minutes"
    companion object {
        val distances = listOf(5000, 10000, 21098, 42195)
        fun decode(raw: String?) = runCatching {
            val cells = requireNotNull(raw).split('|')
            require(cells.size == 3)
            RaceDay(LocalDate.parse(cells[0]), cells[1].toInt(), cells[2].toInt()).takeIf { it.valid }
        }.getOrNull()
    }
}

internal data class RaceGap(val leadMillis: Long, val ghostFraction: Float, val ownFraction: Float)

// Only interpolate inside one measured kilometre. Do not infer a route from a personal best.
internal fun PersonalKilometer.gap(run: ActiveRun): RaceGap? {
    val end = kilometer * 1000
    if (run.goal.finishMeters() != end || kilometer !in listOf(5,10) ||
        run.phase != RunPhase.RUNNING || run.alternativeFix || (run.accuracyMeters ?: 999f) !in 0f..30f ||
        run.currentPaceSecondsPerKm == null || kotlin.math.abs(run.elapsedDurationMillis - run.activeDurationMillis) > 1000L || run.interval != null ||
        run.distanceMeters !in 0.0..end.toDouble() || run.activeDurationMillis < 0 ||
        record.splits.size < kilometer || run.points.lastOrNull()?.segment?.let { it > 0 } == true) return null
    val elapsed = run.activeDurationMillis
    var through = 0L
    var ghost = 0.0
    var clock = 0.0
    repeat(kilometer) { i ->
        val ms = record.splits[i].durationMillis
        if (ms <= 0) return null
        ghost += ((elapsed - through).toDouble() / ms).coerceIn(0.0, 1.0)
        clock += (run.distanceMeters / 1000 - i).coerceIn(0.0, 1.0) * ms
        through += ms
    }
    return RaceGap(clock.roundToLong() - elapsed, (ghost / kilometer).toFloat(), (run.distanceMeters / end).toFloat())
}

internal fun ActiveRun.widgetGoal(): String? {
    val target = goal ?: return null
    if (phase != RunPhase.RUNNING || (target.distanceBased && (alternativeFix ||
            (accuracyMeters ?: 999f) !in 0f..30f || !distanceMeters.isFinite()))) return null
    val p = target.progress(distanceMeters, activeDurationMillis)
    return if (p.reached) "목표 달성" else "${(p.fraction * 100).toInt().coerceIn(0,99)}% · ${p.remainingLabel} 남음"
}
