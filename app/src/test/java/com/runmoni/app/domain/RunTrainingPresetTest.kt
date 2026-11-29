package com.runmoni.app.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class RunTrainingPresetTest {
    private val distance = RunTrainingPreset(RunGoal(RunGoalKind.DISTANCE, 5), null)
    private val timed = RunTrainingPreset(RunGoal(RunGoalKind.DURATION, 30), RunIntervalPlan(90, 60, 8, vibration = true))
    private val intervals = RunTrainingPreset(null, RunIntervalPlan(60, 30, 6))

    @Test fun goalsAndCompleteIntervalsSurviveStorageInDisplayOrder() {
        val before = listOf(distance, timed, intervals)
        assertEquals(before, RunTrainingPreset.decode(RunTrainingPreset.encode(before)))
        assertEquals(emptyList<RunTrainingPreset>(), RunTrainingPreset.decode(null))
    }

    @Test fun invalidOrDuplicateRowsDoNotDiscardOtherPresetsOrExceedTheLimit() {
        val valid = RunTrainingPreset.encode(listOf(distance, distance, timed, intervals,
            RunTrainingPreset(RunGoal(RunGoalKind.DISTANCE, 10), null)))
        val corrupt = "MISSING:5:0:0:0:false;DURATION:30:9:60:8:true;:0:0:0:0:false;"
        assertEquals(listOf(distance, timed, intervals), RunTrainingPreset.decode(corrupt + valid))
    }
}
