package com.runmoni.app.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.test.platform.app.InstrumentationRegistry
import com.runmoni.app.data.*
import com.runmoni.app.domain.*
import org.junit.Assert.*
import org.junit.Test

class CoachUiTest:RunmoniDesignTestBase() {
    private val prefs get()=TrainingJournal(InstrumentationRegistry.getInstrumentation().targetContext).prefs
    @Test fun settingsAndMixedCoachResume() {
        val id="coach-test"
        val prev=prefs.coach()
        try {
            prefs.edit().remove("coach.").apply()
            val state=mutableStateOf(AppState())
            val actions=RunmoniUiTest.FakeActions(state)
            compose.setContent { ViewportBox(Viewport()) { RunmoniApp(state.value,actions) } }
            compose.onNodeWithTag("nav_run").performClick()
            compose.onNodeWithTag("coach_setup").performScrollTo().performClick()
            compose.onNodeWithTag("coach_tab_1").performClick()
            compose.onNodeWithText("혼합 인터벌").performClick()
            compose.onNodeWithText("회복   60초").assertExists()
            captureDevice("coach-interval")
            compose.onNodeWithTag("coach_tab_3").performScrollTo().performClick()
            compose.onNodeWithTag("coach_lap_0").performClick()
            compose.onNodeWithTag("coach_apply").performClick()
            compose.waitForIdle()
            val storage=CoachStore(prefs)
            val r=ActiveRun(id,RunPhase.RUNNING,accuracyMeters=5f)
            storage.start(r,true,true)
            assertTrue(storage.config.custom)
            val reached=r.copy(distanceMeters=400.0,activeDurationMillis=120000)
            assertNotNull(storage.change(reached))
            assertTrue(storage.lap(reached,true,true,true)!!.speech!!.contains("5분"))
            val restored=CoachStore(prefs)
            restored.start(reached,false,false)
            assertNull(restored.change(reached))
            assertNull(restored.lap(reached,true,true,true))
            assertEquals(1,prefs.stage(id).index)
            assertEquals(listOf(120000L),prefs.autoTimes(id))
        } finally {
            prefs.edit().putString("coach.",prev.encode()).remove("stage.$id").remove("auto.$id").remove("coach.$id").apply()
        }
    }

    @Test fun studioPreviewAndUnlocks() {
        compose.setContent { RunmoniTheme(true) { RunnerStudio(AvatarStyle(gender=AvatarGender.FEMALE),55.0) {} } }
        compose.onNodeWithTag("studio_0_3").assertIsNotEnabled()
        compose.onNodeWithTag("studio_0_2").performScrollTo().performClick()
        compose.onNodeWithTag("studio_tab_1").performClick()
        compose.onNodeWithTag("studio_1_1").performClick()
        compose.onNodeWithTag("studio_tab_2").performClick()
        compose.onNodeWithTag("studio_2_1").performClick()
        compose.waitForIdle()
        captureDevice("runner-studio")
    }

    @Test fun liveNumbersAndLockRespectDeliberateDrag() {
        val id="coach-live"
        val c=CoachConfig(360,false,5,500,metrics=listOf(CoachMetric.FIVE,CoachMetric.HALF),media=true)
        prefs.edit().putString("coach.$id",c.encode()).apply()
        val r=ActiveRun(id,RunPhase.RUNNING,distanceMeters=1000.0,activeDurationMillis=360000,
            accuracyMeters=5f,currentPaceSecondsPerKm=370)
        var unlocked=0
        try {
            compose.setContent { ViewportBox(Viewport()) {
                androidx.compose.foundation.layout.Column {
                    androidx.compose.material3.Surface(color=androidx.compose.ui.graphics.Color.Black) {
                        androidx.compose.foundation.layout.Column { CoachLive(r,false,AvatarStyle()) }
                    }
                    SlideToUnlock({unlocked++},{})
                }
            } }
            compose.onNodeWithText("10초 느림",substring=true).assertExists()
            compose.onNodeWithText("30:00").assertExists()
            compose.onNodeWithTag("coach_pages").performTouchInput { swipeLeft() }
            compose.waitForIdle()
            compose.onNodeWithContentDescription("다음 곡").assertExists()
            compose.onNodeWithTag("unlock_handle").performTouchInput { swipeRight() }
            compose.runOnIdle { assertEquals(0,unlocked) }
            compose.onNodeWithTag("unlock_handle").performTouchInput {
                swipe(center,androidx.compose.ui.geometry.Offset(width*5.65f,centerY),450L)
            }
            compose.runOnIdle { assertEquals(1,unlocked) }
        } finally { prefs.edit().remove("coach.$id").apply() }
    }

    @Test fun focusShowsRemainingPaceOnlyWithGoodGps() {
        val run = ActiveRun("pace-38", RunPhase.RUNNING, distanceMeters = 3000.0,
            activeDurationMillis = 1092000, currentPaceSecondsPerKm = 364, accuracyMeters = 6f,
            goal = RunGoal.kilometers(5.0))
        val gps = mutableStateOf(RunGpsTone.Ready)
        val key = "coach.${run.id}"
        try {
            prefs.edit().putString(key, CoachConfig(pace = 360).encode()).apply()
            compose.setContent { RunmoniTheme(true) {
                OutdoorRunPanel(run, "러닝 중", "GPS", 364, gps.value) {}
            } }
            compose.onNodeWithTag("required_finish_pace").assertIsDisplayed()
            compose.onNodeWithText("5′54″", substring = true, useUnmergedTree = true).assertExists()
            captureDevice("finish-pace")
            compose.runOnIdle { gps.value = RunGpsTone.Attention }
            compose.onNodeWithTag("required_finish_pace").assertDoesNotExist()
            compose.onNodeWithTag("run_distance").assertExists()
        } finally { prefs.edit().remove(key).apply() }
    }

    @Test fun splitTableHasExactFinish() {
        val prev = prefs.coach()
        try {
            prefs.edit().putString("coach.", CoachConfig(pace = 360).encode()).apply()
            compose.setContent { RunmoniTheme(false) { CoachRow(false, RunGoal.kilometers(5.0)) } }
            compose.onNodeWithTag("coach_setup").performClick()
            compose.onNodeWithTag("finish_passages").performScrollTo().assertIsDisplayed()
            compose.onAllNodesWithText("30:00").assertCountEquals(2)
            captureDevice("finish-table")
        } finally { prefs.edit().putString("coach.", prev.encode()).apply() }
    }
}
