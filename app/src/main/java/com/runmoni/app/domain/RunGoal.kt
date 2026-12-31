package com.runmoni.app.domain

import java.util.Locale
import kotlin.math.ceil

enum class RunGoalKind { DISTANCE, DURATION, METERS }

/** Keep the original whole-km and minute encodings. Fractional distances use a distinct metre unit. */
data class RunGoal(val kind: RunGoalKind, val target: Int) {
    init { require(validTarget(kind, target)) }

    val distanceBased: Boolean get() = kind != RunGoalKind.DURATION
    val distanceLabel: String get() = if (kind == RunGoalKind.METERS)
        java.math.BigDecimal.valueOf(target.toLong(), 3).stripTrailingZeros().toPlainString() else target.toString()

    val label: String get() = when (kind) {
        RunGoalKind.DISTANCE, RunGoalKind.METERS -> "$distanceLabel km"
        RunGoalKind.DURATION -> "${target}분"
    }

    fun progress(distanceMeters: Double, activeDurationMillis: Long): RunGoalProgress {
        val end = target * when (kind) {
            RunGoalKind.METERS -> 1.0
            RunGoalKind.DISTANCE -> 1_000.0
            RunGoalKind.DURATION -> 60_000.0
        }
        val current = if (distanceBased) distanceMeters.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
            else activeDurationMillis.coerceAtLeast(0L).toDouble()
        val remaining = (end - current).coerceAtLeast(0.0)
        val label = if (distanceBased) {
            if (remaining < 1_000) "${ceil(remaining).toInt()} m"
            else String.format(Locale.KOREA, "%.2f km", ceil(remaining / 10) / 100)
        } else {
            val seconds = ceil(remaining / 1_000).toLong()
            String.format(Locale.KOREA, "%d:%02d", seconds / 60, seconds % 60)
        }
        return RunGoalProgress(current >= end, (current / end).coerceIn(0.0, 1.0).toFloat(), label)
    }

    companion object {
        fun kilometers(km: Double): RunGoal? {
            if (!km.isFinite() || km !in 0.001..100.0) return null
            val meters = kotlin.math.round(km * 1000).toInt()
            if (kotlin.math.abs(km * 1000 - meters) > 1e-6) return null
            return if (meters % 1000 == 0) RunGoal(RunGoalKind.DISTANCE, meters / 1000)
            else RunGoal(RunGoalKind.METERS, meters)
        }

        fun fromStorage(kind: String?, target: Int): RunGoal? {
            val type = RunGoalKind.entries.firstOrNull { it.name == kind } ?: return null
            return if (validTarget(type, target)) RunGoal(type, target) else null
        }

        private fun validTarget(kind: RunGoalKind, target: Int) = when (kind) {
            RunGoalKind.DISTANCE -> target in 1..100
            RunGoalKind.METERS -> target in 1..100000 && target % 1000 != 0
            RunGoalKind.DURATION -> target in 1..600
        }
    }
}

data class RunGoalProgress(val reached: Boolean, val fraction: Float, val remainingLabel: String)
