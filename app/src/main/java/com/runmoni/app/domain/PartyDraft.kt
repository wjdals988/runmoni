package com.runmoni.app.domain

// Parties have no end timestamp. Allow late starts for one hour without guessing a finish time.
const val PARTY_MEETING_WINDOW = 3_600_000L
fun Party.canPrepare(now: Long) = !cancelled && (joined || isOrganizer) && startsAtMillis > now - PARTY_MEETING_WINDOW

/** Indoor draft fields stay untouched. Only the active mode and the outdoor draft need restoring. */
data class PartyDraft(val indoor: Boolean, val goal: RunGoal?, val interval: RunIntervalPlan?,
                      val plan: OutdoorTraining?, val turn: TurnPlan? = null, val partyId: String? = null) {
    companion object {
        private fun editable(state: AppState) = state.activeRun.phase == RunPhase.IDLE &&
            state.indoorTimer == null && !state.runPersistence.finishing

        fun mayStart(state: AppState, now: Long = System.currentTimeMillis()): Boolean {
            val draft = state.preParty ?: return true
            if (state.prepareIndoor || state.trainingDraft != null || state.plannedRunInterval != null ||
                state.turnPlan != null || state.plannedRunGoal?.distanceBased != true) return false
            val id = draft.partyId ?: return true
            val party = state.parties.firstOrNull { it.id == id } ?: return false
            return party.canPrepare(now) && state.crews.any { it.id == party.crewId && it.joined } &&
                RunGoal.kilometers(party.distanceKm) == state.plannedRunGoal
        }

        fun prepare(state: AppState, goal: RunGoal, partyId: String? = null): AppState {
            if (!editable(state) || !goal.distanceBased) return state
            val original = state.preParty ?: PartyDraft(state.prepareIndoor, state.plannedRunGoal,
                state.plannedRunInterval, state.trainingDraft, state.turnPlan)
            return state.copy(prepareIndoor = false, plannedRunGoal = goal, plannedRunInterval = null,
                trainingDraft = null, turnPlan = null, preParty = original.copy(partyId = partyId))
        }

        fun restore(state: AppState): AppState {
            val original = state.preParty ?: return state
            if (!editable(state)) return state
            return state.copy(prepareIndoor = original.indoor, plannedRunGoal = original.goal,
                plannedRunInterval = original.interval, trainingDraft = original.plan, turnPlan = original.turn, preParty = null)
        }
    }
}
