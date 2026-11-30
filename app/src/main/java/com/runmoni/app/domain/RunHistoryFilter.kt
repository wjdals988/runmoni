package com.runmoni.app.domain

internal enum class RunHistoryFilter {
    ALL, GOAL, INTERVAL;

    fun apply(records: List<RunRecord>): List<RunRecord> = when (this) {
        ALL -> records
        GOAL -> records.filter { it.goal != null }
        INTERVAL -> records.filter { it.interval != null }
    }
}
