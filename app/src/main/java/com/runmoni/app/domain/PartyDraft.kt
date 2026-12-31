package com.runmoni.app.domain

/** Indoor draft fields stay untouched. Only the active mode and the outdoor draft need restoring. */
data class PartyDraft(val indoor: Boolean, val goal: RunGoal?, val interval: RunIntervalPlan?,
                      val plan: OutdoorTraining?) {
    companion object {
        private fun editable(state: AppState) = state.activeRun.phase == RunPhase.IDLE &&
            state.indoorTimer == null && !state.runPersistence.finishing

        fun prepare(state: AppState, goal: RunGoal): AppState {
            if (!editable(state) || !goal.distanceBased) return state
            val original = state.preParty ?: PartyDraft(state.prepareIndoor, state.plannedRunGoal,
                state.plannedRunInterval, state.trainingDraft)
            return state.copy(prepareIndoor = false, plannedRunGoal = goal, plannedRunInterval = null,
                trainingDraft = null, preParty = original)
        }

        fun restore(state: AppState): AppState {
            val original = state.preParty ?: return state
            if (!editable(state)) return state
            return state.copy(prepareIndoor = original.indoor, plannedRunGoal = original.goal,
                plannedRunInterval = original.interval, trainingDraft = original.plan, preParty = null)
        }
    }
}
