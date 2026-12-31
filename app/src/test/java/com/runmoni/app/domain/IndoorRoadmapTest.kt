package com.runmoni.app.domain

import org.junit.Assert.*
import org.junit.Test

class IndoorRoadmapTest {
    @Test fun correctionPreviewAndSavedRecordUseTheSameWholeSecond() {
        val record = RunRecord("indoor", 1, 1_824_001, distanceMeters = 5100.0,
            activeDurationMillis = 1_824_000, indoor = IndoorMetrics(IndoorSource.TIMER))
        val preview = com.runmoni.app.ui.averagePace(record.distanceMeters, record.activeDurationMillis)
        assertEquals(com.runmoni.app.ui.pace(357), preview)
        assertEquals(357L, RunResultAnalysis.from(record).averagePaceSeconds)
        assertEquals("5′57″", RunShareContent.from(record)?.pace)
        assertEquals("—", com.runmoni.app.ui.averagePace(0.0, record.activeDurationMillis))
    }

    private fun read(vararg lines: String) = Treadmill.read(lines.toList())

    @Test fun eachValueIsUsedOnceEvenWithMissingLeadingColumns() {
        assertEquals(Treadmill.Reading(incline = "5.0"), read("DISTANCE INCLINE 5.0"))
        assertEquals(Treadmill.Reading(calories = "125"), read("DISTANCE CALORIES 125"))
        assertEquals(Treadmill.Reading(heart = "135"), read("DISTANCE AVG HR 135"))
        assertEquals(Treadmill.Reading(), read("CALORIES HR 160"))
        assertNull(read("DISTANCE INCLINE","5.0").distance)
        assertNull(read("SPEED 9.6 KM H").distance)
        assertNull(read("INCLINE 5.0 KM").distance)
        assertNull(read("AVG SPEED 10.0 KM/H").distance)
        assertNull(read("TIME 30:24","DISTANCE", "AVG HR 120").distance)
        assertEquals("5.12", read("DISTANCE 5.12 CALORIES").distance)
    }

    @Test fun distanceAndCaloriesKeepTheirOwnSuffixes() {
        val expected = Treadmill.Reading(time = "00:30:24",distance = "5.12",calories = "345")
        assertEquals(expected, read("시간 30분 24초", "거리 5.12km", "칼로리 345 kcal"))
        assertEquals(expected, read("TIME 30:24", "DISTANCE 5.12 KM 345 KCAL"))
        assertEquals(expected, read("30:24 TIME 5.12KM 345 CAL"))
        assertEquals(expected, read("TIME 30:24 DIST 5.12 KM CALORIES 345"))
        assertEquals("00:30:04", read("운동시간 30분4초").time)
        assertNull(read("시간 30분 74초").time)
    }

    @Test fun noWinningPassWhenFieldsDisagree() {
        val first = Treadmill.Reading(time = "00:30:00", distance = "5", calories = "234")
        val second = Treadmill.Reading(time = "00:30:00", distance = "3")
        assertEquals(first.copy(distance = null), Treadmill.reconcile(first, second))
        assertNull(Treadmill.reconcile(first, first.copy(miles = true)).distance)
        assertEquals(first, Treadmill.reconcile(first.copy(confirmUnit = true), first))
        assertEquals(Treadmill.Reading(), Treadmill.reconcile(
            Treadmill.Reading(distance = "5"), Treadmill.Reading(incline = "5.0")))
    }

    @Test fun repeatKeepsOutdoorPlanIndependentAndNeverStartsAClock() {
        val interval = RunIntervalPlan(60,30,8,true)
        val indoor = RunRecord("indoor",1,1_800_001,activeDurationMillis = 1_800_000,
            indoor = IndoorMetrics(IndoorSource.TIMER),interval = interval)
        val state = AppState(records = listOf(indoor),plannedRunGoal = RunGoal(RunGoalKind.DISTANCE,5),
            plannedRunInterval = RunIntervalPlan.Default)
        assertTrue(RunTrainingPreparation.available(state,indoor))
        assertFalse(RunTrainingPreparation.available(state,indoor.copy(indoor = null)))
        val next = RunTrainingPreparation.applyTo(state,indoor)
        assertTrue(next.prepareIndoor)
        assertEquals(interval.copy(vibration = false),next.indoorInterval)
        assertEquals(state.plannedRunInterval,next.plannedRunInterval)
        assertEquals(state.plannedRunGoal,next.plannedRunGoal)
        assertNull(next.indoorTimer)
        val timed = RunTrainingPreparation.applyTo(state,indoor.copy(interval = null))
        assertEquals(RunGoal(RunGoalKind.DURATION,30), timed.indoorGoal)
    }
}
