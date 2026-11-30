package com.runmoni.app.domain

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

internal data class RunResultSplit(val kilometer: Int, val paceSeconds: Long, val cumulativeActiveMillis: Long?)

internal data class RunLapPaceSpread(
    val fastest: List<RunResultSplit>,
    val slowest: List<RunResultSplit>,
) {
    val differenceSeconds: Long get() = slowest.first().paceSeconds - fastest.first().paceSeconds
}

internal data class RunHalfPace(
    val kilometersPerHalf: Int,
    val completedKilometers: Int,
    val frontPaceSeconds: Long,
    val backPaceSeconds: Long,
    val excludedTailMeters: Double,
) {
    val excludesMiddleKilometer: Boolean get() = completedKilometers % 2 != 0
}

internal data class RunPaceScale(val ticksSeconds: List<Long>) {
    val fastestSeconds: Long get() = ticksSeconds.first()
    val slowestSeconds: Long get() = ticksSeconds.last()
}

internal data class RunResultAnalysis(
    val splits: List<RunResultSplit>,
    val fastestSplits: List<RunResultSplit>,
    val averagePaceSeconds: Long?,
    val paceScale: RunPaceScale?,
    val elapsedMillis: Long?,
    val completedKilometers: Int,
    val halfPace: RunHalfPace?,
    val lapPaceSpread: RunLapPaceSpread?,
) {
    val hasMissingSplits: Boolean get() = completedKilometers > splits.size

    companion object {
        fun from(record: RunRecord): RunResultAnalysis {
            val distance = record.distanceMeters.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
            val activeMillis = record.activeDurationMillis.coerceAtLeast(0)
            val wholeKilometers = (distance / 1_000.0).toInt()
            val candidates = record.splits.groupBy(KmSplit::kilometer)
                .mapNotNull { (kilometer, entries) ->
                    entries.singleOrNull()?.takeIf { kilometer in 1..wholeKilometers && it.durationMillis in 1_000L..activeMillis }
                }
                .sortedBy(KmSplit::kilometer)

            // The durations of disjoint completed kilometers fit inside the active timer.
            // Subtraction also handles malformed historical values without an overflow.
            var timeRemaining = activeMillis
            val durationsFit = candidates.all { split ->
                if (split.durationMillis > timeRemaining) false
                else {
                    timeRemaining -= split.durationMillis
                    true
                }
            }
            var cumulativeMillis = 0L
            val splits = if (durationsFit) candidates.mapIndexed { index, split ->
                // A missing or ambiguous kilometer makes all later passage times unknown.
                val passage = if (split.kilometer == index + 1) {
                    cumulativeMillis += split.durationMillis
                    cumulativeMillis
                } else null
                RunResultSplit(split.kilometer, split.durationMillis / 1_000, passage)
            } else emptyList()

            val fastestPace = splits.minOfOrNull { it.paceSeconds }
            val fastest = if (splits.size >= 2 && !record.interrupted) splits.filter { it.paceSeconds == fastestPace }
                else emptyList()
            val average = if (distance >= 10 && activeMillis > 0) (activeMillis / distance).toLong().takeIf { it > 0 }
                else null
            val finished = record.startedAtMillis > 0 && record.finishedAtMillis > record.startedAtMillis
            val lapPaceSpread = if (finished && fastest.isNotEmpty()) {
                val slowestPace = splits.maxOf { it.paceSeconds }
                // Ranking and spread use the same whole seconds shown in the plot and table.
                RunLapPaceSpread(fastest, splits.filter { it.paceSeconds == slowestPace })
            } else null
            val elapsed = record.elapsedDurationMillis.takeIf {
                finished && activeMillis > 0 && it in activeMillis..(record.finishedAtMillis - record.startedAtMillis)
            }
            val halfPace = if (!record.interrupted && finished &&
                wholeKilometers >= 2 &&
                splits.size == wholeKilometers && candidates.size == record.splits.size) {
                val half = wholeKilometers / 2
                // Average exact stored durations before rounding to the displayed pace.
                // The time budget above bounds each sum. An unmatched middle
                // kilometer and the partial tail are outside the comparison.
                val front = candidates.take(half).sumOf(KmSplit::durationMillis)
                val back = candidates.takeLast(half).sumOf(KmSplit::durationMillis)
                RunHalfPace(half, wholeKilometers, front / half / 1_000, back / half / 1_000,
                    distance - wholeKilometers * 1_000.0)
            } else null
            val scale = if (splits.size >= 2) scaleFor(splits.map { it.paceSeconds } + listOfNotNull(average)) else null
            return RunResultAnalysis(splits, fastest, average, scale, elapsed, wholeKilometers, halfPace, lapPaceSpread)
        }

        private fun scaleFor(paces: List<Long>): RunPaceScale {
            val minimum = paces.min().toDouble()
            val maximum = paces.max().toDouble()
            val wantedStep = ((maximum - minimum) / 3).coerceAtLeast(10.0)
            val magnitude = 10.0.pow(floor(log10(wantedStep)))
            val step = listOf(1, 2, 3, 5, 10).first { it * magnitude >= wantedStep } * magnitude
            val first = (floor(minimum / step).toLong() - 1).coerceAtLeast(0)
            val last = ceil(maximum / step).toLong().coerceAtLeast(first + 2)
            return RunPaceScale((first..last).map { (it * step).toLong() })
        }
    }
}
