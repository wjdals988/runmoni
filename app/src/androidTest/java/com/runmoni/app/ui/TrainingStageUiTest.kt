package com.runmoni.app.ui

import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.test.core.app.ApplicationProvider
import com.runmoni.app.data.TrainingJournal
import com.runmoni.app.domain.*
import java.util.UUID
import org.junit.Assert.assertTrue
import org.junit.Test

class TrainingStageUiTest : RunmoniDesignTestBase() {
    @Test fun stageAndResultUseTheSameSetBoundaries() {
        val journal = TrainingJournal(ApplicationProvider.getApplicationContext())
        val id = UUID.randomUUID().toString()
        val run = ActiveRun(id, RunPhase.RUNNING, System.currentTimeMillis()-2000000,
            distanceMeters=2230.0, activeDurationMillis=805000, accuracyMeters=5f)
        val plan = OutdoorTraining(OutdoorLesson.REPEATS,3,26,true,true)
        val done = RunRecord(id,run.startedAtMillis,run.startedAtMillis+1774000,4800.0,1774000,1774000)
        var results by mutableStateOf(false)
        var preparing = false
        try {
            journal.begin(run,plan)
            var time = 300000L
            var meters = 850.0
            journal.saveBoundary(id, RepBoundary(0,meters,time))
            fun pair(index: Int, seconds: Int) {
                meters+=400.0
                time+=seconds*1000L
                journal.saveBoundary(id,RepBoundary(if (index==6) 12 else 2*index-1,meters,time))
                if (index<6) {
                    meters+=150
                    time+=90000
                    journal.saveBoundary(id,RepBoundary(2*index,meters,time))
                }
            }
            pair(1,121)
            pair(2,120)
            compose.setContent {
                RunmoniTheme(true) {
                    androidx.compose.material3.Surface(color=RunmoniColors.Chalk,contentColor=RunmoniColors.Ink) {
                        if (results) TrainingReview(done,listOf(done)) { preparing = true }
                        else OutdoorRunPanel(run, "기록 중", "GPS 수신 중", 300, RunGpsTone.Ready, onClose={})
                    }
                }
            }
            compose.onNodeWithText("120").assertIsDisplayed()
            compose.waitUntil(120000) { compose.onAllNodesWithTag("minimi_loading",useUnmergedTree=true).fetchSemanticsNodes().isEmpty() }
            capture("next-live")
            compose.runOnIdle {
                pair(3,119)
                pair(4,118)
                pair(5,122)
                pair(6,124)
                results=true
            }
            compose.onNodeWithTag("training_set_4").assertIsSelected()
            compose.onNodeWithTag("training_set_6").performScrollTo().performClick().assertIsSelected()
            capture("next-sets")
            compose.onNodeWithTag("record_prepare_again").performClick()
            compose.runOnIdle { assertTrue(preparing) }
        } finally { journal.forget(id) }
    }
}
