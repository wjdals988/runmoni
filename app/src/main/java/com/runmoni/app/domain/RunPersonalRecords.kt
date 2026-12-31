package com.runmoni.app.domain

internal data class PersonalKilometer(val record: RunRecord, val kilometer: Int, val durationMillis: Long) {
    val paceSeconds: Long get() = durationMillis / 1_000
}

internal data class RunPersonalRecords(val longest: RunRecord?, val quickestKilometer: PersonalKilometer?,
    val races: Map<Int, PersonalKilometer> = emptyMap()) {
    companion object {
        // The recorder's maximum accepted GPS speed is 8 m/s.
        private const val MIN_KILOMETER_MILLIS = 125_000L
        private val newest = compareBy(RunRecord::startedAtMillis, RunRecord::finishedAtMillis, RunRecord::id)

        fun from(records: List<RunRecord>, throughMillis: Long): RunPersonalRecords {
            val counts = records.groupingBy(RunRecord::id).eachCount()
            val completed = records.filter {
                !it.id.startsWith("restored-") && it.indoor == null && it.watchSource == null && it.id.isNotBlank() && counts[it.id] == 1 && !it.interrupted && it.startedAtMillis > 0 &&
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
            // A pause cannot be allocated to a split from older runs. Use only
            // unbroken sessions with continuous measured splits for timed PRs.
            val races = listOf(5, 10).mapNotNull { km ->
                completed.asSequence().filter { record ->
                    record.distanceMeters >= km * 1000 && record.continuousTiming() &&
                        record.splits.size >= km && (0 until km).all { i ->
                            val split = record.splits[i]
                            split.kilometer == i + 1 && split.durationMillis in MIN_KILOMETER_MILLIS..record.activeDurationMillis
                        }
                }.map { PersonalKilometer(it, km, it.splits.take(km).sumOf(KmSplit::durationMillis)) }
                    .filter { it.durationMillis in 1..it.record.activeDurationMillis }
                    .minByOrNull { it.durationMillis }?.let { km to it }
            }.toMap()
            return RunPersonalRecords(longest, quickest, races)
        }
    }
}

/** Legacy sessions have no reliable stop log. Keep their stricter eligibility. */
internal fun RunRecord.continuousTiming() = when (timingEvidence) {
    "continuous" -> elapsedDurationMillis >= activeDurationMillis
    null -> elapsedDurationMillis == activeDurationMillis
    else -> false
}
