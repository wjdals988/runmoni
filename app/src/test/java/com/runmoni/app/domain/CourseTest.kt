package com.runmoni.app.domain

import com.runmoni.app.domain.CourseFollower.State
import org.junit.Assert.*
import org.junit.Test

class CourseTest {
    private fun node(north: Int, east: Int = 0, time: Long = 10_000) =
        TrackPoint(0,north/111195.0,east/111195.0,4f,time)
    private fun line() = TurnRoute.planned("track",listOf(node(0),node(1000)))!!
    private fun run(north: Int,east: Int,time: Long) = ActiveRun(
        "test",RunPhase.RUNNING,distanceMeters=north.toDouble(),
        points=listOf(node(north,east,time)),accuracyMeters=5f)

    @Test fun validAndReversedRoutesKeepTheirLengthAndOrientation() {
        val route = TurnRoute.planned("track",listOf(node(0),node(150),node(950)))!!
        val reverse = route.forDirection(true)
        assertEquals(800.0,reverse.progress[1],.1)
        assertEquals(route.progress.last(),reverse.progress.last(),0.001)
        assertEquals(route.points.last().latitude,reverse.points.first().latitude,0.0)
        assertEquals(1,RouteGeometry.from(reverse.points).segments.size)
        val plan = TurnPlan(TurnKind.REVERSE,950,source="track",index=2)
        assertEquals(plan,TurnPlan.decode(plan.encode()))
        assertTrue(reverse.accepts(plan))
        assertFalse(route.accepts(plan.copy(index=1,target=150)))
        assertFalse(plan.copy(tail=100).valid())
        assertFalse(plan.copy(source="").valid())
        assertNull(TurnRoute.planned("id",listOf(node(0),node(20))))
        assertNull(TurnRoute.planned("id",listOf(node(0),node(8000))))
        assertNull(TurnRoute.planned("id",listOf(node(0),node(300).copy(segment=1))))
    }

    @Test fun sparseLineProjectsToSegmentAndWaitsForReliableStart() {
        val tracker = line().follower
        var state = tracker.observe(run(300,0,1000),1000,State())
        assertEquals(State.WAITING,state.mode)
        state = tracker.observe(run(0,0,2000),2000,state)
        assertEquals(State.FOLLOWING,state.mode)
        for (i in 1..30) {
            state = tracker.observe(run(i*20,4,2000+i*5000L),2000+i*5000L,state)
        }
        assertEquals(600,state.meters)
        assertEquals(State.FOLLOWING,state.mode)
        val stale = run(700,0,165000)
        assertEquals(state,tracker.observe(stale,185000,state))
        assertEquals(state,tracker.observe(stale.copy(alternativeFix=true),165000,state))
        assertEquals(state,tracker.observe(stale.copy(phase=RunPhase.PAUSED),165000,state))
    }

    @Test fun deviationNeedsThreeDistinctFixesAndRecoversWithHysteresis() {
        val tracker = line().follower
        var state = State()
        fun sample(t: Long,east: Int) {
            state = tracker.observe(run(0,east,t),t,state)
        }
        sample(1000,0)
        sample(2000,60)
        sample(6000,60)
        sample(6000,60)
        sample(9900,60)
        assertEquals(State.FOLLOWING,state.mode)
        sample(10000,60)
        assertEquals(State.OUTSIDE,state.mode)
        sample(15000,35)
        sample(19000,22)
        sample(23000,18)
        assertEquals(State.OUTSIDE,state.mode)
        sample(27000,15)
        assertEquals(State.FOLLOWING,state.mode)
    }

    @Test fun loopStartCannotSkipForwardToCoincidentFinish() {
        val route = TurnRoute.planned("loop",listOf(node(0),node(100),node(100,100),node(0,100),node(0)))!!
        val tracker = route.follower
        var state = tracker.observe(run(0,0,1000),1000,State())
        state = tracker.observe(run(0,0,2000),2000,state)
        assertEquals(State.FOLLOWING,state.mode)
        assertEquals(0,state.meters)
    }

    @Test fun dateLineRouteDoesNotJumpAcrossTheGlobe() {
        val route = TurnRoute.planned("id",listOf(node(0).copy(longitude=179.999),
            node(0).copy(longitude=-179.999)))!!
        assertEquals(222.39,route.progress.last(),.1)
        var state = State()
        for (i in 0..10) {
            val lng = 179.999+i*.0002
            val fix = node(0,0,i*5000L).copy(longitude=if (lng>180) lng-360 else lng)
            val live = run(0,0,i*5000L).copy(points=listOf(fix),distanceMeters=i*22.2)
            state = route.follower.observe(live,i*5000L,state)
        }
        assertEquals(State.FINISHED,state.mode)
    }

    @Test fun bearingUsesNorthNotPhoneOrientationAndWithholdsWeakFixes() {
        val r = run(100,0,10000).copy(points=listOf(node(0),node(100)))
        assertEquals("출발점 남 · 직선 0.10 km",homeBearing(r,10000))
        assertNull(homeBearing(r,26000))
        assertNull(homeBearing(r.copy(alternativeFix=true),10000))
        assertNull(homeBearing(r.copy(accuracyMeters=25f),10000))
    }

    @Test fun etaUsesRecentPaceAndActualMarkWithoutOverwritingTheTrainingGoal() {
        val points = (0..80).map { node(it*3,0,1000L*it).copy(sequence=it) }
        val live = run(240,0,80000).copy(points=points)
        val mark = TurnMark(160.0,60000)
        val s = TurnLogic.status(TurnPlan(TurnKind.DISTANCE,1000),live,2,mark,80000,0)
        assertTrue(s.detail.contains("0.32 km"))
        assertTrue(s.detail.contains("복귀 예상"))
        assertNull(returnEstimate(live,mark,0,100000))
        assertNull(returnEstimate(live.copy(distanceMeters=350.0),mark,0,80000))
    }

    private fun parse(text: String) = CourseGpx.read(text.byteInputStream())
    private val route = """<gpx xmlns="http://www.topografix.com/GPX/1/1"><rte>
        <rtept lat="37" lon="127"/><rtept lat="37.003" lon="127"/>
        </rte></gpx>"""

    @Test fun readsStandardGpxTracksAndRoutesAndOnlyRetainsCoordinates() {
        assertEquals(333.6,parse(route).progress.last(),.1)
        val track = """<gpx><trk><trkseg>
            <trkpt lat="0" lon="0"><time>2001-02-03</time></trkpt>
            <trkpt lat="0" lon="0.002"/>
            </trkseg></trk></gpx>"""
        assertEquals(222.39,parse(track).progress.last(),.1)
        assertEquals(0L,parse(track).points.first().recordedAtMillis)
    }

    @Test fun refusesExternalEntitiesUnboundedOrDisconnectedData() {
        for (bad in listOf(
            "<!DOCTYPE gpx SYSTEM 'file:///example'>$route",
            "<!DOCTYPE gpx [<!ENTITY x 'x'>]>$route",
            route.replace("</rte>","</rte><rte></rte>"),
            route.replace("37.003","NaN"),route.replace("37.003","38"),route.replace("127","181"),
            route.replace("<rte>","<rte>" + "<a>".repeat(30)+"</a>".repeat(30)),
            route + " ".repeat(2*1024*1024),
            "<gpx><trk><trkseg><trkpt lat='0' lon='0'/></trkseg><trkseg><trkpt lat='0' lon='0.002'/></trkseg></trk></gpx>"
        )) assertTrue(runCatching { parse(bad) }.isFailure)
    }
}
