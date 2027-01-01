package com.runmoni.app.domain

import kotlin.math.roundToInt

internal data class Passage(val meters: Int, val pace: Int, val seconds: Int)

internal fun RunGoal?.finishMeters(): Int? = when (this?.kind) {
    RunGoalKind.DISTANCE -> target * 1000
    RunGoalKind.METERS -> target
    else -> null
}

// Integrate CoachConfig.target's linear +10 to -10 seconds/km progression.
// Round only at the boundary, including fractional final kilometres.
internal fun CoachConfig.passages(meters: Int): List<Passage> {
    if (meters !in 1..100000 || pace <= 0) return emptyList()
    var start = 0
    return buildList {
        while (start < meters) {
            val end = minOf(start + 1000, meters)
            val offset = if (progressive) 10.0 else 0.0
            val split = pace + offset * (1 - (start + end).toDouble() / meters)
            val average = pace + offset * (1 - end.toDouble() / meters)
            add(Passage(end, split.roundToInt(), (average * end / 1000).roundToInt()))
            start = end
        }
    }
}

internal fun CoachConfig.requiredPace(run: ActiveRun): Int? {
    val meters = run.goal.finishMeters() ?: return null
    if (pace <= 0 || custom || run.interval != null || run.phase != RunPhase.RUNNING ||
        run.alternativeFix || (run.accuracyMeters ?: 999f) !in 0f..30f || run.currentPaceSecondsPerKm == null ||
        !run.distanceMeters.isFinite() || run.distanceMeters < 0 || run.activeDurationMillis < 0) return null
    val left = meters - run.distanceMeters
    if (left < 10) return null
    val required = ((pace * meters / 1000.0).roundToInt() * 1000L - run.activeDurationMillis) / left
    return required.takeIf { it in 150.0..900.0 }?.roundToInt()
}

internal fun Party.nearStart(now: Long) =
    joined && canPrepare(now) && startsAtMillis <= now + 30 * 60_000L
