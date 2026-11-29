package com.runmoni.app.domain

data class RunTrainingPreset(val goal: RunGoal?, val interval: RunIntervalPlan?) {
    init { require(goal != null || interval != null) }

    companion object {
        internal const val StorageKey = "savedRunTraining.v1"
        internal const val Limit = 3

        internal fun fromDraft(state: AppState): RunTrainingPreset? =
            if (state.plannedRunGoal != null || state.plannedRunInterval != null)
                RunTrainingPreset(state.plannedRunGoal, state.plannedRunInterval)
            else null

        internal fun encode(presets: List<RunTrainingPreset>): String = presets.joinToString(";") { preset ->
            val goal = preset.goal
            val interval = preset.interval
            listOf(goal?.kind?.name.orEmpty(), goal?.target ?: 0, interval?.runSeconds ?: 0,
                interval?.recoverySeconds ?: 0, interval?.repeats ?: 0, interval?.vibration ?: false)
                .joinToString(":")
        }

        internal fun decode(value: String?): List<RunTrainingPreset> =
            value.orEmpty().split(';').asSequence().mapNotNull(::decodePreset).distinct().take(Limit).toList()

        private fun decodePreset(value: String): RunTrainingPreset? {
            val fields = value.split(':')
            if (fields.size != 6) return null
            val target = fields[1].toIntOrNull() ?: return null
            val run = fields[2].toIntOrNull() ?: return null
            val recovery = fields[3].toIntOrNull() ?: return null
            val repeats = fields[4].toIntOrNull() ?: return null
            val vibration = fields[5].toBooleanStrictOrNull() ?: return null
            val goal = if (fields[0].isEmpty() && target == 0) null
                else RunGoal.fromStorage(fields[0], target) ?: return null
            val interval = if (run == 0 && recovery == 0 && repeats == 0 && !vibration) null
                else RunIntervalPlan.fromStorage(run, recovery, repeats, vibration) ?: return null
            return if (goal == null && interval == null) null else RunTrainingPreset(goal, interval)
        }
    }
}
