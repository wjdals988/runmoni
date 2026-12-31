package com.runmoni.app.ui

import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import com.runmoni.app.domain.*
import kotlinx.coroutines.runBlocking
import org.junit.Test
import kotlin.math.*

/** Reproducible samples for release review, no account, camera or real GPS fixes. */
class RoadmapUiTest : RunmoniDesignTestBase() {
    private fun loop(id: String, time: Long, total: Long): RunRecord {
        val points = (0..500).map { i ->
            val a = 2*PI*i/500
            TrackPoint(i,37.0+.00716*sin(a),127.0+.00896*cos(a),4f,time+total*i/500,0)
        }
        val meters = points.zipWithNext().sumOf { (a,b) -> RunEngine.haversineMeters(a.latitude,a.longitude,b.latitude,b.longitude) }
        return RunRecord(id,time,time+total,meters,total,total,points,(1..5).map { KmSplit(it,total/5) },
            finishLook=AvatarStyle(costume=if (id=="now") 25 else 8))
    }
    @Test fun approvedFlow() {
        val start = System.currentTimeMillis()-7200000
        val now = loop("now",start,1594000)
        val prior = loop("prior",start-86400000,1632000)
        val replay = checkNotNull(runBlocking { GhostReplay.find(now,listOf(prior)) })
        val state = mutableStateOf(AppState(profile=Profile(avatar=now.finishLook!!),
            records=listOf(now,prior),plannedRunGoal=RunGoal(RunGoalKind.DISTANCE,3),trainingDraft=OutdoorTraining(OutdoorLesson.EASY,3,26)))
        val actions = RunmoniUiTest.FakeActions(state)
        val page = mutableStateOf("home")
        compose.setContent {
            RunmoniTheme(true) {
                key(page.value) {
                    androidx.compose.material3.Surface(color=RunmoniColors.Chalk,contentColor=RunmoniColors.Ink) {
                    when(page.value) {
                        "home" -> RunmoniApp(state.value,actions)
                        "result" -> RunRecordScreen(now,actions,comparisonRecords=state.value.records,onReplay={},onShare={},onBack={})
                        "ghost" -> GhostRunnerScreen(now,replay,state.value.profile.avatar,rememberShareSession(now),listOf(replay),{},{},{})
                        "indoor" -> IndoorScreen(state.value,actions,{},{})
                        "closet" -> ClosetDialog(state.value.profile,actions) {}
                        else -> TrainingHub(page.value,state.value,actions,{},{})
                    }
                    }
                }
            }
        }
        for (screen in listOf("home","result","ghost","indoor","plan","weekly","shoes","closet")) {
            compose.runOnIdle { page.value = screen }
            compose.waitForIdle()
            if (screen=="home") compose.onNodeWithTag("home_start_run").assertIsDisplayed()
            if (screen=="result") compose.waitUntil(30000) {
                compose.onAllNodesWithTag("record_ghost_replay").fetchSemanticsNodes().isNotEmpty()
            }
            if (screen=="ghost") compose.onNodeWithTag("ghost_runner").assertIsDisplayed()
            Thread.sleep(1200)
            // Lazy grids may precompose items outside the viewport on software devices.
            compose.waitUntil(if (screen == "closet") 300000 else 120000) {
                val loading = compose.onAllNodesWithTag("minimi_loading",useUnmergedTree=true)
                loading.fetchSemanticsNodes().indices.none { loading[it].isDisplayed() }
            }
            compose.onAllNodesWithTag("minimi_retry",useUnmergedTree=true).assertCountEquals(0)
            if (screen in setOf("plan","weekly","shoes")) captureDevice("next-$screen") else capture("next-$screen")
        }
    }
}
