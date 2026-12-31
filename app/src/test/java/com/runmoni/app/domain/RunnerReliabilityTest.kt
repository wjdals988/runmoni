package com.runmoni.app.domain

import org.junit.Assert.*
import org.junit.Test

class RunnerReliabilityTest {
    @Test fun twoAxisNoiseAndMixedProviders() {
        val r = java.util.Random(27)
        val still = RunEngine()
        val road = RunEngine()
        val pause = AutoPauseController()
        var auto = false
        repeat(601) { i ->
            val now = i*1000L
            val fix = TrackPoint(i*2,37+i*3/111194.9266,127.0,5f,now)
            road.tick(now,true)
            road.addPoint(fix)
            still.addPoint(fix.copy(latitude=37+(r.nextDouble()*4-2)/111194.9266,longitude=127+(r.nextDouble()*4-2)/88804))
            if (pause.onLocation(now,true,RunPhase.RUNNING,null,0f,5f)==AutoPauseController.Decision.PAUSE && i==10) auto=true
            if (i>0 && i<600 && i%3==0) {
                road.addPoint(fix.copy(sequence=i*2+1,accuracyMeters=35f,recordedAtMillis=now+100))
                pause.onLocation(now+100,true,RunPhase.RUNNING,null,null,35f)
            }
        }
        assertEquals(1800.0, road.distanceMeters, 0.5)
        assertEquals(0.0,still.distanceMeters,0.01)
        assertTrue(auto)
        val meters = road.distanceMeters
        road.addPoint(TrackPoint(1301,37.0164,127.0,35f,600200))
        road.addPoint(TrackPoint(1302,37.018,127.0,5f,661000))
        assertEquals(meters,road.distanceMeters,0.01)
    }

    @Test fun personalBestRequiresEvidenceOfContinuity() {
        val run = RunRecord("id",1L,1500002L,5000.0,1500000L,1500001L,
            splits=(1..5).map { KmSplit(it,300000) })
        fun counts(evidence: String?) = RunPersonalRecords.from(listOf(run.copy(timingEvidence=evidence)),1500003).races.containsKey(5)
        assertTrue(counts("continuous"))
        assertFalse(counts("paused"))
        assertFalse(counts("gap"))
        assertFalse(counts(null))
        assertFalse(counts("transferred"))
    }

    @Test fun stageReadoutAndFuelRemindersUseActiveClockOnly() {
        val plan = OutdoorTraining(OutdoorLesson.REPEATS,3,26,true,true)
        val r = ActiveRun("r",RunPhase.RUNNING,activeDurationMillis=805000,distanceMeters=2230.0,accuracyMeters=5f)
        val rep = RepBoundary(4,1950.0,721000)
        assertEquals("120",TrainingStage.from(r,plan,rep)?.value)
        assertEquals("—",TrainingStage.from(r.copy(accuracyMeters=null),plan,rep)?.value)
        assertEquals("0:42", TrainingStage.from(r.copy(activeDurationMillis=889000),plan,RepBoundary(5,2350.0,841000))?.value)
        val alerts=TimedReminders()
        alerts.start(r,plan,rep)
        val after=r.copy(activeDurationMillis=900000)
        assertNotNull(alerts.observe(after,plan,rep,15,false))
        assertNull(alerts.observe(after,plan,rep,15,false))
        val finish=RepBoundary(12,4200.0,905000)
        assertNull(alerts.observe(after.copy(activeDurationMillis=1204999),plan,finish,15,true))
        assertNotNull(alerts.observe(after.copy(activeDurationMillis=1205000),plan,finish,15,true))
        assertNull(alerts.observe(after.copy(activeDurationMillis=1206000),plan,finish,15,true))
    }
}
