package com.runmoni.app.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.test.platform.app.InstrumentationRegistry
import com.runmoni.app.data.LocalCourses
import com.runmoni.app.data.TurnStore
import com.runmoni.app.domain.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class CourseUiTest : RunmoniDesignTestBase() {
    @Test fun recordedCourseCanBePreviewedAndReversedWithoutStartingOrReplacingGoal() {
        val goal = RunGoal(RunGoalKind.DISTANCE,5)
        val route = RunRecord("follow-fixture",1000000L,distanceMeters=300.0,points=(0..100).map {
            TrackPoint(it,37.0+it*3.0/111195,127.0,5f,1000000L+it*1000)
        })
        val state = mutableStateOf(AppState(plannedRunGoal=goal,records=listOf(route)))
        val actions = object : AppActions by RunmoniUiTest.FakeActions(state) {
            override suspend fun turnRoute(id: String) = route.takeIf { it.id == id }
            override fun planTurn(plan: TurnPlan?) { state.value=state.value.copy(turnPlan=plan) }
        }
        compose.setContent { ViewportBox(Viewport()) { RunmoniApp(state.value,actions) } }
        compose.onNodeWithTag("nav_run").performClick()
        compose.onNodeWithTag("choose_turn").performScrollTo().performClick()
        compose.onNodeWithTag("course_follow").performScrollTo().performClick()
        compose.onNodeWithTag("course_record_0").performClick()
        compose.waitUntil(5000) { compose.onAllNodesWithTag("course_trace").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("course_direction_1").performScrollTo().performClick()
        compose.onNodeWithTag("course_trace").performScrollTo().assertIsDisplayed()
        compose.waitUntil(15000) { compose.onAllNodesWithTag("minimi_loading",useUnmergedTree=true).fetchSemanticsNodes().isEmpty() }
        captureDevice("course-preview")
        compose.onNodeWithTag("course_apply").performClick()
        compose.runOnIdle {
            val selected = state.value.turnPlan!!
            assertEquals(TurnKind.REVERSE,selected.kind)
            assertEquals(route.id,selected.source)
            assertEquals(300,selected.target)
            assertEquals(goal,state.value.plannedRunGoal)
            assertEquals(RunPhase.IDLE,state.value.activeRun.phase)
        }
    }

    @Test fun gpxStaysLocalAndDebouncedAlertSurvivesStoreRecreation() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val files = LocalCourses(context)
        val store = TurnStore(context)
        val gpx = """<gpx xmlns="http://www.topografix.com/GPX/1/1"><trk><trkseg>
            <trkpt lat="0" lon="0"/><trkpt lat="0.005" lon="0"/>
            </trkseg></trk></gpx>"""
        val file = files.save(CourseGpx.read(gpx.byteInputStream()),"course-test")
        val id = UUID.randomUUID().toString()
        try {
            assertFalse(files.delete("../invalid"))
            val plan = TurnPlan(TurnKind.REVERSE,556,source=file,index=1)
            val route = runBlocking { store.resolve(plan) { error("local course must not query records") } }!!
            assertEquals(.005,route.points.first().latitude,.000001)
            fun run(t: Long,lon: Double) = ActiveRun(id,RunPhase.RUNNING,
                points=listOf(TrackPoint(0,.005,lon,4f,t)),accuracyMeters=4f)
            val start = run(1000,0.0)
            store.begin(start,plan)
            assertNull(store.observe(start,route,1000))
            assertNull(store.observe(run(2000,.001),route,2000))
            assertNull(store.observe(run(6000,.001),route,6000))
            val deviated = run(10000,.001)
            assertTrue(store.observe(deviated,route,10000)!!.main)
            assertEquals("코스 이탈",TurnStore(context).status(deviated,10000)!!.compact)
            assertNull(TurnStore(context).observe(deviated,route,10000))
            assertTrue(files.delete(file))
            assertNull(files.load(file))
        } finally {
            files.delete(file)
            store.forget(id)
        }
    }
}
