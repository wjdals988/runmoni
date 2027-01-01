package com.runmoni.app.domain

/** Authorizes a preparation draft from the exact saved training the runner selected. */
internal object RunTrainingPreparation {
    fun available(state: AppState, expected: RunRecord, plan: OutdoorTraining? = null, mixed: Boolean = false): Boolean {
        if (state.preParty != null || state.indoorTimer != null || state.busy || !recorderReady(state.activeRun, state.runPersistence)) return false
        val current = state.records.singleOrNull { it.id == expected.id } ?: return false
        return matches(expected, current, plan, mixed)
    }

    fun recorderReady(run: ActiveRun, storage: RunPersistenceState): Boolean =
        run.phase == RunPhase.IDLE && !storage.blocksNewRun && !storage.historyUnavailable &&
            storage.issue !in setOf(RunPersistenceIssue.RECOVERY, RunPersistenceIssue.CHECKPOINT, RunPersistenceIssue.FINISH) &&
            !(storage.saving && storage.issue != null)

    fun matches(expected: RunRecord, saved: RunRecord, plan: OutdoorTraining? = null, mixed: Boolean = false): Boolean =
        expected.id.isNotBlank() && expected.id == saved.id && expected.startedAtMillis > 0 &&
            expected.startedAtMillis == saved.startedAtMillis && expected.finishedAtMillis >= expected.startedAtMillis &&
            expected.finishedAtMillis == saved.finishedAtMillis && expected.indoor == saved.indoor &&
            (plan == null || saved.indoor == null && saved.watchSource == null && saved.interval == null && saved.goal == plan.goal) &&
            (!mixed || plan == null && saved.interval == null && saved.indoor == null && saved.watchSource == null) &&
            (mixed || plan != null || saved.goal != null || saved.interval != null || saved.indoor != null && saved.activeDurationMillis in 60_000L..36_000_000L) &&
            (saved.indoor == null || expected.activeDurationMillis == saved.activeDurationMillis) &&
            expected.goal == saved.goal && expected.interval == saved.interval

    fun repeatCoach(current: CoachConfig, saved: CoachConfig): CoachConfig =
        if (saved.custom) current.copy(custom = true, work = saved.work, rest = saved.rest,
            sets = saved.sets, beginner = saved.beginner)
        else current.copy(custom = false, beginner = false)

    fun applyTo(state: AppState, saved: RunRecord, plan: OutdoorTraining? = null): AppState = if (saved.indoor != null) state.copy(
        prepareIndoor = true,
        indoorGoal = saved.goal?.takeIf { it.kind == RunGoalKind.DURATION }
            ?: RunGoal.fromStorage("DURATION", ((saved.activeDurationMillis + 30_000) / 60_000).toInt())
                ?.takeIf { saved.interval == null },
        indoorInterval = saved.interval?.copy(vibration = state.indoorInterval?.vibration ?: false),
    ) else state.copy(
        prepareIndoor = false,
        turnPlan = null,
        trainingDraft = plan,
        plannedRunGoal = saved.goal,
        plannedRunInterval = saved.interval?.copy(vibration = state.plannedRunInterval?.vibration ?: false),
    )
}
