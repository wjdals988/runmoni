package com.runmoni.app.domain

import com.runmoni.app.ui.summaryRows
import org.junit.Assert.*
import org.junit.Test
import java.time.*

class RoadmapTest {
    private val run = RunRecord("5k",1000,1501000,5000.0,1500000,1500000,
        splits=(1..5).map { KmSplit(it,300000) })
    @Test fun manualAndWatchRunsCannotTakeOutdoorPr() {
        val imported = run.copy(id="watch",watchSource="Health Connect",distanceMeters=6500.0)
        val indoor = run.copy(id="manual",indoor=IndoorMetrics(IndoorSource.MANUAL),distanceMeters=7500.0)
        val result = RunPersonalRecords.from(listOf(imported,indoor,run),2000000)
        assertEquals(run,result.longest)
        assertEquals(1500000L,result.races[5]?.durationMillis)
        assertTrue(RunPersonalRecords.from(listOf(run.copy(elapsedDurationMillis=1600000)),2000000).races.isEmpty())
        val csv = summaryRows(listOf(imported,indoor,run),ZoneOffset.UTC)
        assertEquals(2,csv.size)
        assertEquals("1970-01-01,indoor,1500,7500.0",csv.first())
    }
    @Test fun timedWarmupAndSkippingTheLastRestAreIndependentOfRunningDistance() {
        val plan = OutdoorTraining(OutdoorLesson.REPEATS,3,26,true,true)
        assertEquals(plan, OutdoorTraining.decode(plan.encode()))
        val run = ActiveRun(phase=RunPhase.RUNNING,distanceMeters=700.0,activeDurationMillis=290000)
        val initial = RepBoundary()
        assertSame(initial,initial.advance(run,plan))
        val start = initial.advance(run.copy(activeDurationMillis=300000),plan)
        assertFalse(start.recovering)
        assertEquals(700.0,start.meters,0.0)
        val last = RepBoundary(10,5000.0,1500000).advance(run.copy(distanceMeters=5400.0,activeDurationMillis=1600000),plan)
        assertTrue(last.done(6))
    }
    @Test fun overlappingWatchSourcesAreExcluded() {
        val candidate = WatchWorkout("hc-test",1000,1501000,5000.0,false)
        assertTrue(candidate.valid(1600000))
        assertTrue(candidate.overlaps(301000,2000000))
        assertFalse(candidate.overlaps(1501000,2000000))
        assertFalse(candidate.copy(meters=Double.NaN).valid(1600000))
        assertFalse(candidate.copy(finish=2000000).valid(1600000))
    }
    @Test fun voluntarySummariesAreRoomScopedAndDeduplicated() {
        val room="crew:example"
        val body=checkNotNull(CrewMileage.message(room,run))
        val msg=ChatMessage("1",room,"runner",body,2000000)
        assertEquals(5000L,CrewMileage.total(listOf(msg,msg.copy(id="2"),msg.copy(roomId="other")),room,
            YearMonth.of(1970,1),ZoneOffset.UTC))
        assertNull(CrewMileage.message(room,run.copy(watchSource="Health Connect")))
        assertNull(CrewMileage.message(room,run.copy(interrupted=true)))
    }
}
