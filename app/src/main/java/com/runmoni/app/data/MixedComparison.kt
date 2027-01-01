package com.runmoni.app.data

import com.runmoni.app.domain.CoachConfig

internal fun CoachConfig.matchesMixed(other: CoachConfig) =
    custom && other.custom && work == other.work && rest == other.rest && sets == other.sets && beginner == other.beginner

/** Only paired, measured run/recovery stages count. Never pair across a skipped stage. */
internal fun CoachConfig.completeEfforts(stages: List<CoachStageRecord>): Map<Int, CoachStageRecord> {
    val indexed = stages.groupBy { it.index }
    return buildMap {
        for (i in 0 until sets) {
            val effort = indexed[i * 2]?.singleOrNull() ?: continue
            val recovery = indexed[i * 2 + 1]?.singleOrNull() ?: continue
            if (effort.millis <= 0 || !effort.meters.isFinite() || effort.meters <= 0.0 || recovery.millis <= 0) continue
            if (work.meters && effort.meters !in work.amount.toDouble()..work.amount * 1.05) continue
            if (!work.meters && effort.millis < work.amount * 1000L) continue
            if (rest.meters && recovery.meters < rest.amount || !rest.meters && recovery.millis < rest.amount * 1000L) continue
            put(i, effort)
        }
    }
}

internal data class MixedComparison(val started: Long, val previous: Map<Int, CoachStageRecord>,
    val current: Map<Int, CoachStageRecord>) {
    val common = current.keys.intersect(previous.keys)
    // Same distance target: compare measured time. Timed runs: compare observed m/s.
    fun averageGain(distanceTarget: Boolean): Double = common.map { index ->
        val now = current.getValue(index)
        val before = previous.getValue(index)
        if (distanceTarget) (before.millis - now.millis) / 1000.0
        else now.meters * 1000 / now.millis - before.meters * 1000 / before.millis
    }.average()
}
