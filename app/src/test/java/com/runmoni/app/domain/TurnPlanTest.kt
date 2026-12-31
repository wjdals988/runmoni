package com.runmoni.app.domain

import org.junit.Assert.*
import org.junit.Test
import java.time.*

class TurnPlanTest {
    private val plan = TurnPlan(TurnKind.DISTANCE,5000)
    private val now = 1000000L
    private val run = ActiveRun("test",RunPhase.RUNNING,100L,2400.0,960000,960000,
        points=listOf(TrackPoint(1,37.0,127.0,5f,now)),accuracyMeters=5f)
    private fun status(r: ActiveRun = run, sent: Int = 0) = TurnLogic.status(plan,r,sent,null,now,0)
    @Test fun crossingBothBoundariesSkipsPreview() {
        assertEquals(0,status(run.copy(distanceMeters=2399.99)).stage)
        assertEquals(1,status().stage)
        assertNull(TurnLogic.cue(status(),1,true))
        val crossed = status(run.copy(distanceMeters=2530.0))
        assertTrue(TurnLogic.cue(crossed,0,true)!!.main)
        assertNull(TurnLogic.cue(crossed,2,true))
        assertNull(TurnLogic.cue(crossed,0,false))
        assertEquals(2,status(sent=2).stage)
    }
    @Test fun timeUsesActiveMillisWithoutAFix() {
        val t=TurnPlan(TurnKind.TIME,40)
        fun observe(mins: Long)=TurnLogic.status(t,run.copy(points=emptyList(),activeDurationMillis=mins*60000,
            elapsedDurationMillis=(mins+5)*60000),0,null,now,0)
        assertEquals(0,observe(18).stage)
        assertEquals(1,observe(19).stage)
        assertEquals(2,observe(20).stage)
    }
    @Test fun waitsForFreshGnss() {
        assertEquals(-1,status(run.copy(accuracyMeters=65f)).stage)
        assertEquals(-1,status(run.copy(alternativeFix=true)).stage)
        assertEquals(-1,status(run.copy(points=run.points.map { it.copy(recordedAtMillis=now-30000) })).stage)
    }
    @Test fun tailNeedsVerifiedPathAndTotalBudget() {
        val p=TurnPlan(TurnKind.DISTANCE,10000,source="id",index=21,tail=1600)
        assertEquals(4200.0,p.meters,0.001)
        assertEquals(p,TurnPlan.decode(p.encode()))
        assertFalse(p.copy(source="").valid())
        assertFalse(p.copy(target=1600).valid())
        assertEquals(-1,TurnLogic.status(p,run,0,null,now,0,-2).stage)
        assertEquals(2,TurnLogic.status(p,run.copy(distanceMeters=4200.0),0,null,now,0,1).stage)
    }
    @Test fun returnIsBasedOnActualMark() {
        val review=TurnLogic.status(plan.copy(target=10000),run.copy(distanceMeters=7180.0),2,
            TurnMark(5080.0,1829000L),now,0)
        assertTrue(review.compact.contains("2.98"))
        assertTrue(review.detail.contains("10.16"))
        assertNull(TurnLogic.cue(review,0,true))
    }
    @Test fun deadlineRollsOverLocalMidnightAndUsesClockBudget() {
        val p=TurnPlan(TurnKind.DEADLINE,30)
        val start=Instant.parse("2026-05-05T23:30:00Z").toEpochMilli()
        assertEquals(start+3600000,p.deadline(start,ZoneOffset.UTC))
        val r=run.copy(points=(0..90).map { TrackPoint(it,37.0+it*3.0/111195,127.0,5f,now+(it-90)*1000) })
        assertEquals(333.33,TurnLogic.pace(r)!!,0.5)
        assertEquals(2,TurnLogic.status(p,r,0,null,now,now+1090000L).stage)
        assertEquals(0,TurnLogic.status(p,r,0,null,now,now+1800000L).stage)
        assertEquals(-1,TurnLogic.status(p,run,0,null,now,now+1800000L).stage)
    }
    @Test fun approachRequiresDirectionAndMultipleNearbyFixes() {
        val points=(0..100).map { TrackPoint(it,37.0+it*3.0/111195,127.0,5f,now+it*1000) }
        val path=TurnRoute.from(RunRecord("track",now,distanceMeters=300.0,points=points))!!
        val p=TurnPlan(TurnKind.POINT,270,source="track",index=90)
        fun approach(list: List<TrackPoint>)=path.approach(run.copy(distanceMeters=270.0,points=list),p)
        val recent=points.slice(77..90)
        assertNotNull(approach(recent))
        assertNull(approach(recent.takeLast(1)))
        assertNull(approach(recent.map { it.copy(longitude=127.00035) }))
        assertNull(approach(recent.reversed().mapIndexed { i,it -> it.copy(recordedAtMillis=now+i*1000) }))
    }
}
