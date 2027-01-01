package com.runmoni.app.domain

import org.junit.Assert.*
import org.junit.Test

class PartyDraftTest {
    private val fiveHalf = requireNotNull(RunGoal.kilometers(5.5))

    @Test fun kilometersHaveAnUnambiguousOnDiskUnit() {
        assertEquals("5.5 km", fiveHalf.label)
        assertEquals("5.005 km", RunGoal.kilometers(5.005)?.label)
        assertEquals(RunGoal(RunGoalKind.DISTANCE, 5), RunGoal.kilometers(5.0))
        assertEquals(fiveHalf, RunGoal.fromStorage(fiveHalf.kind.name, fiveHalf.target))
        assertFalse(fiveHalf.progress(5499.9, 0L).reached)
        assertTrue(fiveHalf.progress(5500.0, 0L).reached)
        val saved = listOf(RunTrainingPreset(fiveHalf, null))
        assertEquals(saved, RunTrainingPreset.decode(RunTrainingPreset.encode(saved)))
        for (km in listOf(0.0, -1.0, 100.001, 0.0009, 4.3211, Double.NaN, Double.POSITIVE_INFINITY))
            assertNull(RunGoal.kilometers(km))
    }

    @Test fun partySwitchPreservesBothOriginalDraftsUntilStart() {
        val before = AppState(prepareIndoor = true, indoorGoal = RunGoal(RunGoalKind.DURATION, 30),
            plannedRunInterval = RunIntervalPlan(60, 60, 6), publicLocation = false)
        val prepared = PartyDraft.prepare(before, fiveHalf)
        assertFalse(prepared.prepareIndoor)
        assertFalse(prepared.publicLocation)
        assertNull(prepared.plannedRunInterval)
        assertEquals(fiveHalf, prepared.plannedRunGoal)
        val second = PartyDraft.prepare(prepared, requireNotNull(RunGoal.kilometers(3.5)))
        assertEquals(before, PartyDraft.restore(second))
        val active = before.copy(activeRun = ActiveRun(phase = RunPhase.RUNNING))
        assertSame(active, PartyDraft.prepare(active, fiveHalf))
        val finishing = prepared.copy(runPersistence = RunPersistenceState(finishing = true))
        assertSame(finishing, PartyDraft.restore(finishing))
        assertSame(before, PartyDraft.prepare(before, RunGoal(RunGoalKind.DURATION, 30)))
    }

    @Test fun partyStartRechecksMembershipGoalAndClockAndRestoresBothRouteModes() {
        val start = 1_800_000_000_000L
        val crew = Crew("c", "크루", "", joined = true)
        val party = Party("p", "c", "파티", PartyKind.LOCAL, start, joined = true, distanceKm = 5.5)
        for (turn in listOf(TurnPlan(TurnKind.DISTANCE, 5000), TurnPlan(TurnKind.FOLLOW, 5000, source = "route"))) {
            val before = AppState(parties = listOf(party), crews = listOf(crew), turnPlan = turn,
                trainingDraft = OutdoorTraining(OutdoorLesson.EASY, 1, 30), sharingPreferenceEnabled = true,
                singleRunSharing = true)
            val ready = PartyDraft.prepare(before, fiveHalf, party.id)
            assertNull(ready.trainingDraft)
            assertNull(ready.turnPlan)
            assertTrue(ready.singleRunSharing)
            assertTrue(PartyDraft.mayStart(ready, start + PARTY_MEETING_WINDOW - 1))
            assertFalse(PartyDraft.mayStart(ready, start + PARTY_MEETING_WINDOW))
            assertFalse(PartyDraft.mayStart(ready.copy(crews = emptyList()), start))
            assertFalse(PartyDraft.mayStart(ready.copy(turnPlan = turn), start))
            assertFalse(PartyDraft.mayStart(ready.copy(plannedRunInterval = RunIntervalPlan(60, 60, 6)), start))
            for (changed in listOf(party.copy(cancelled = true), party.copy(joined = false), party.copy(distanceKm = 3.0)))
                assertFalse(PartyDraft.mayStart(ready.copy(parties = listOf(changed)), start))
            assertEquals(before, PartyDraft.restore(ready))
        }
    }

    @Test fun messageIdentitiesRespectTheDeployedRoomContract() {
        val ids = List(100) { newMessageId() }
        assertEquals(100, ids.toSet().size)
        assertTrue(ids.all { it.matches(Regex("[a-zA-Z0-9]{20}")) })
    }

    @Test fun ordinaryChatAndReplayedPostsDoNotChangeTheMonthlyTotal() {
        val room = "crew:weekly"
        val zone = java.time.ZoneId.of("UTC")
        val proof = ChatMessage("1", room, "러너", "러닝 인증 · 5500m · 1800초 · #123456789abc",
            1_700_000_000_000L, mine = true, senderId = "owner")
        val month = CrewMileage.month(proof.createdAtMillis, zone)
        val retract = proof.copy(id = "2", createdAtMillis = proof.createdAtMillis + 1000,
            body = requireNotNull(CrewMileage.withdraw(proof)))
        val chat = List(51) { proof.copy(id = "m$it", body = "도착") }
        val active = chat + proof + proof.copy(id = "retry")
        fun meters(messages: List<ChatMessage>) = CrewMileage.total(messages, room, month, zone)
        assertEquals(5500L, meters(active))
        assertEquals(5500L, meters(active + retract.copy(senderId = "other")))
        assertEquals(5500L, meters(active + retract.copy(senderId = null)))
        assertEquals(5500L, meters(active + retract.copy(roomId = "crew:elsewhere")))
        assertEquals(0L, meters(listOf(retract) + active))
        assertEquals(5500L, meters(active + retract + proof.copy(id = "3", createdAtMillis = retract.createdAtMillis + 1000)))
        assertNull(CrewMileage.withdraw(proof.copy(mine = false)))
    }
}
