package com.runmoni.app.domain

import org.junit.Assert.*
import org.junit.Test

class FinishPlanTest {
    private val config = CoachConfig(pace = 360)
    private val sample = ActiveRun(phase = RunPhase.RUNNING, distanceMeters = 3000.0,
        activeDurationMillis = 1092000, goal = RunGoal.kilometers(5.0),
        accuracyMeters = 10f, currentPaceSecondsPerKm = 364)

    @Test fun cumulativeTableIncludesPartialLastKm() {
        assertEquals(listOf(360,720,1080,1440,1800), config.passages(5000).map { it.seconds })
        for (meters in listOf(250,5000,21098,42195,100000)) {
            val rows = config.copy(progressive = true).passages(meters)
            assertEquals(meters, rows.last().meters)
            assertEquals(config.passages(meters).last().seconds, rows.last().seconds)
            assertTrue(rows.zipWithNext().all { (a,b) -> a.pace >= b.pace && b.seconds > a.seconds })
        }
    }

    @Test fun remainingPaceRequiresHealthyFixAndRealisticTime() {
        assertEquals(354, config.requiredPace(sample))
        listOf(sample.copy(phase = RunPhase.PAUSED), sample.copy(accuracyMeters = 31f),
            sample.copy(alternativeFix = true), sample.copy(currentPaceSecondsPerKm = null),
            sample.copy(distanceMeters = 5000.0), sample.copy(activeDurationMillis = 1790000),
            sample.copy(activeDurationMillis = 1800001), sample.copy(goal = null)
        ).forEach { assertNull(config.requiredPace(it)) }
    }

    @Test fun onlyJoinedMeetingsInWindow() {
        val p = Party("p", "c", "run", PartyKind.LOCAL, 5000000, joined = true)
        assertFalse(p.nearStart(3199999))
        assertTrue(p.nearStart(3200000))
        assertTrue(p.nearStart(5300000))
        assertFalse(p.nearStart(8600000))
        assertFalse(p.copy(joined = false).nearStart(5000000))
        assertFalse(p.copy(cancelled = true).nearStart(5000000))
    }
}
