package com.runmoni.app.domain

import org.junit.Assert.*
import org.junit.Test

class RunnerCoachTest {
    private val c=CoachConfig(360,true,3,400,true,metrics=listOf(CoachMetric.HALF,CoachMetric.AVG),speakTurn=false)
    private val run=ActiveRun("a",RunPhase.RUNNING,distanceMeters=400.0,activeDurationMillis=144000,accuracyMeters=5f)
    @Test fun settingsRoundTripAndInvalidInput() {
        assertEquals(c,CoachConfig.decode(c.encode()))
        assertEquals(CoachConfig(),CoachConfig.decode(c.copy(lap=0).encode()))
        assertEquals(CoachConfig(),CoachConfig.decode(null))
    }
    @Test fun totalProjectionHasWarmupAndEndsAtFinish() {
        assertNull(run.copy(distanceMeters=199.0).finishEstimate(5.0))
        assertEquals(1800000L,run.finishEstimate(5.0))
        assertNull(run.copy(distanceMeters=5001.0).finishEstimate(5.0))
    }
    @Test fun targetsRespectBothGoalKinds() {
        assertEquals(370,c.target(ActiveRun()))
        assertEquals(360,c.target(run.copy(goal=RunGoal(RunGoalKind.METERS,800))))
        assertEquals(350,c.target(run.copy(goal=RunGoal(RunGoalKind.DURATION,2))))
        assertNull(CoachConfig().target(run))
    }
    @Test fun distanceStageRequiresReliableTrackingAndRestUsesActiveClock() {
        val step=MixedStage()
        for (r in listOf(run.copy(accuracyMeters=null),run.copy(alternativeFix=true),run.copy(phase=RunPhase.PAUSED)))
            assertEquals(step,step.next(c,r))
        val rest=step.next(c,run)
        assertEquals(1,rest.index)
        assertEquals(rest,rest.next(c,run.copy(elapsedDurationMillis=600000)))
        assertEquals(2,rest.next(c,run.copy(activeDurationMillis=204000)).index)
        val done=MixedStage(12)
        assertEquals(done,done.next(c,run))
    }
}
