package com.runmoni.app.domain

internal enum class RunHistoryFilter {
    ALL, GOAL, INTERVAL, INDOOR, OUTDOOR;

    fun apply(records: List<RunRecord>, hasRepeats: (String) -> Boolean = { false }): List<RunRecord> = when (this) {
        ALL -> records
        INDOOR -> records.filter { it.indoor != null }
        OUTDOOR -> records.filter { it.indoor == null }
        GOAL -> records.filter { it.goal != null }
        INTERVAL -> records.filter { it.interval != null || it.id.isNotBlank() && hasRepeats(it.id) }
    }
}
