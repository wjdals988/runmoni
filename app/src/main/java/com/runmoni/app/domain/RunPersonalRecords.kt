package com.runmoni.app.domain

internal data class PersonalKilometer(val record: RunRecord, val kilometer: Int, val durationMillis: Long) {
    val paceSeconds: Long get() = durationMillis / 1_000
}

internal data class RunPersonalRecords(val longest: RunRecord?, val quickestKilometer: PersonalKilometer?) {
    companion object {
        // The recorder's maximum accepted GPS speed is 8 m/s.
        private const val MIN_KILOMETER_MILLIS = 125_000L
        private val newest = compareBy(RunRecord::startedAtMillis, RunRecord::finishedAtMillis, RunRecord::id)

        fun from(records: List<RunRecord>, throughMillis: Long): RunPersonalRecords {
            val counts = records.groupingBy(RunRecord::id).eachCount()
            val completed = records.filter {
                it.indoor == null && it.id.isNotBlank() && counts[it.id] == 1 && !it.interrupted && it.startedAtMillis > 0 &&
                    it.finishedAtMillis > it.startedAtMillis && it.finishedAtMillis <= throughMillis &&
                    it.activeDurationMillis in 1..(it.finishedAtMillis - it.startedAtMillis) &&
                    it.distanceMeters.isFinite() && it.distanceMeters >= 10 &&
                    it.distanceMeters <= 8.0 * (it.activeDurationMillis / 1_000.0)
            }
            val longest = completed.maxWithOrNull(compareBy(RunRecord::distanceMeters).then(newest))
            val quickest = completed.asSequence().flatMap { record ->
                val measured = RunResultAnalysis.from(record).splits.mapTo(mutableSetOf(), RunResultSplit::kilometer)
                record.splits.asSequence()
                    .filter { it.kilometer in measured && it.durationMillis >= MIN_KILOMETER_MILLIS }
                    .map { PersonalKilometer(record, it.kilometer, it.durationMillis) }
            }.minWithOrNull(compareBy(PersonalKilometer::durationMillis)
                .thenByDescending { it.record.startedAtMillis }
                .thenByDescending { it.record.finishedAtMillis }
                .thenBy { it.record.id }.thenBy(PersonalKilometer::kilometer))
            return RunPersonalRecords(longest, quickest)
        }
    }
}
