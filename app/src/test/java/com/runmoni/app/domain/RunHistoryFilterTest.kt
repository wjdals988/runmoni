package com.runmoni.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class RunHistoryFilterTest {
    @Test fun filterUsesSavedTrainingAndKeepsCombinedAndLegacyRecordsDiscoverable() {
        val legacy = RunRecord("legacy", 100L, finishedAtMillis = 0L)
        val goal = RunGoal(RunGoalKind.DURATION, 20)
        val interval = RunIntervalPlan(runSeconds = 60, recoverySeconds = 90, repeats = 5)
        val basic = RunRecord("basic", 200L, 240L)
        val target = RunRecord("target", 300L, 340L, goal = goal)
        val repeats = RunRecord("repeats", 400L, 440L, interrupted = true, interval = interval)
        val both = RunRecord("both", 500L, 540L, goal = goal, interval = interval)
        val history = listOf(both, repeats, target, basic, legacy)

        assertSame(history, RunHistoryFilter.ALL.apply(history))
        assertEquals(listOf(both, target), RunHistoryFilter.GOAL.apply(history))
        assertEquals(listOf(both, repeats), RunHistoryFilter.INTERVAL.apply(history))
    }
}
