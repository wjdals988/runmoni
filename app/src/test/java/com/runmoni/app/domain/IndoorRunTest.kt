package com.runmoni.app.domain

import org.junit.Assert.*
import org.junit.Test

class IndoorRunTest {
    @Test fun consoleReadingDoesNotConfuseSpeedPaceAndTotals() {
        val result = Treadmill.read(listOf("Time: 30:24","DISTANCE 5,12 km","Calories 342","SPEED 10.1 KM/H","PACE 05:56","AVG HR 142","INCLINE 1.5%"))
        assertEquals(Treadmill.Reading("00:30:24","5.12",false,"342","142","1.5"),result)
        assertEquals("5.12",Treadmill.read(listOf("TIME 30:24 DISTANCE 5.12 KM")).distance)
        assertNull(Treadmill.read(listOf("SPEED 7 KM/H","120 RPM")).distance)
    }
    @Test fun recognizeAlignedRowsAndRejectAmbiguity() {
        val reading = Treadmill.read(listOf("TIME   DISTANCE   CALORIES","1:02:03    4.5    417","MILES"))
        assertEquals(Treadmill.Reading("01:02:03","4.5",true,"417"),reading)
        assertNull(Treadmill.read(listOf("DIST 3.21","DIST 5.23")).distance)
        assertNull(Treadmill.read(listOf("12:34","03:20")).time)
        assertNull(Treadmill.read(listOf("09:60","0.00 km")).time)
        assertNull(Treadmill.read(listOf("DISTANCE 2 km","1 MI")).distance)
    }
    @Test fun timerSurvivesPauseButNeverCountsRebootAsExercise() {
        val clock = IndoorTimer("a",1000,12000,999L,3,null,null)
        assertEquals(15000L,clock.active(3999L,3))
        assertEquals(12000L,clock.active(3999L,4))
        assertEquals(12000L,clock.copy(since = null).active(3999L,3))
    }
    @Test fun validateAndKeepManualDistanceOutOfOutdoorBests() {
        val metrics = IndoorMetrics(IndoorSource.MANUAL)
        val save = IndoorCommand.Save("a",null,1900000,1800000,5000.0,metrics)
        assertTrue(save.valid())
        assertTrue(save.copy(meters = 0.0).valid())
        assertFalse(save.copy(meters = 50000.0).valid())
        assertFalse(save.copy(metrics = metrics.copy(heartRate = 999)).valid())
        val run = RunRecord("a",100000,1900000,5000.0,1800000,1800000,indoor = metrics)
        assertNull(RunPersonalRecords.from(listOf(run),2000000).longest)
        assertEquals(listOf(run),RunHistoryFilter.INDOOR.apply(listOf(run,run.copy(indoor = null))))
    }
}
