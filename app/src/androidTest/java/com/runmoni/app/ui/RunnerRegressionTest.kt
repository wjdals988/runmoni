package com.runmoni.app.ui
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.test.platform.app.InstrumentationRegistry
import com.runmoni.app.data.*
import com.runmoni.app.domain.*
import org.junit.Assert.*
import org.junit.Test

class RunnerRegressionTest : RunmoniDesignTestBase() {
    val store get() = TrainingJournal(InstrumentationRegistry.getInstrumentation().targetContext).prefs
    @Test fun mixedIntervalAppearsInFilter(){
        val id="qa-mixed"
        val prev=store.getString("coach.",null)
        try {
            store.edit().putString("coach.",CoachConfig(custom=true).encode()).apply()
            val start=System.currentTimeMillis()
            CoachStore(store).start(ActiveRun(id,RunPhase.RUNNING,startedAtMillis=start),true,true)
            assertTrue(store.coach(id).custom)
            val record=RunRecord(id,start,start+1200000,3200.0,1200000,1200000)
            val state=mutableStateOf(AppState(records=listOf(record),runPersistence=RunPersistenceState(initialized=true)))
            val actions=RunmoniUiTest.FakeActions(state)
            compose.setContent { RunmoniApp(state.value,actions) }
            compose.onNodeWithTag("nav_me").performClick()
            compose.onNodeWithTag("record_$id").assertExists()
            compose.onNodeWithTag("history_training_filters").performScrollTo().performClick()
            compose.onNodeWithTag("history_training_interval").performClick()
            compose.waitForIdle()
            captureDevice("qa-mixed")
            compose.onNodeWithTag("record_$id").assertExists()
        }finally{store.edit().putString("coach.",prev).remove("coach.$id").apply()}
    }
    @Test fun returnSummaryReflectsMutedTurn(){
        val prev=store.getString("coach.",null)
        try{
            store.edit().putString("coach.",CoachConfig(speakTurn=false).encode()).apply()
            assertFalse(CoachStore(store).speakTurn)
            val state=mutableStateOf(AppState(voiceGuidance=true,lapVibration=false,plannedRunGoal=RunGoal(RunGoalKind.DISTANCE,5)))
            val actions=RunmoniUiTest.FakeActions(state)
            compose.setContent { RunmoniApp(state.value,actions) }
            compose.onNodeWithTag("nav_run").performClick()
            compose.onNodeWithTag("choose_turn").performScrollTo().performClick()
            compose.onNodeWithTag("turn_alert").performScrollTo().assertIsDisplayed()
            captureDevice("qa-mute")
            compose.onNodeWithTag("turn_alert").assertTextContains("화면만")
        }finally{store.edit().putString("coach.",prev).apply()}
    }
    @Test fun pausedMixedStepRetainsDistance(){
        val r=ActiveRun("qa-pause",RunPhase.PAUSED,distanceMeters=220.0,activeDurationMillis=60000,accuracyMeters=5f,pauseReason=PauseReason.MANUAL)
        try{
            store.edit().putString("coach.qa-pause",CoachConfig(custom=true).encode()).apply()
            compose.setContent { RunmoniTheme(true) { androidx.compose.material3.Surface {
                androidx.compose.foundation.layout.Column { CoachLive(r,false,AvatarStyle()) }
            } } }
            compose.waitForIdle()
            captureDevice("qa-pause")
            compose.onNodeWithText("GPS 대기",substring=true).assertDoesNotExist()
            compose.onNodeWithText("180").assertExists()
        }finally{store.edit().remove("coach.qa-pause").apply()}
    }
}
