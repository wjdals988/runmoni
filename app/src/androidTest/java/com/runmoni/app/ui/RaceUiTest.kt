package com.runmoni.app.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.test.platform.app.InstrumentationRegistry
import com.runmoni.app.data.TrainingJournal
import com.runmoni.app.domain.*
import org.junit.Test
import java.time.LocalDate

class RaceUiTest : RunmoniDesignTestBase() {
    private val prefs get() = TrainingJournal(InstrumentationRegistry.getInstrumentation().targetContext).prefs
    @Test fun raceEditorUsesLocalDay() {
        val today = LocalDate.now()
        val old = prefs.getString("raceDay",null)
        try {
            prefs.edit().remove("raceDay").apply()
            compose.setContent { RunmoniTheme(false) { RaceDayRow(today) } }
            compose.onNodeWithTag("race_day").performClick()
            compose.onNodeWithText("D-28").assertExists()
            compose.onNodeWithTag("race_save").performClick()
            compose.onNodeWithText("D-28", substring=true).assertExists()
            compose.onNodeWithTag("race_day").performClick()
            compose.onNodeWithText("대회 목표 삭제").performScrollTo().performClick()
            compose.onNodeWithText("대회 D-Day").assertExists()
        } finally { prefs.edit().putString("raceDay",old).apply() }
    }

    @Test fun personalRaceInFocusAndSignalGap() {
        val old = prefs.getBoolean("raceGhost",false)
        val before = prefs.getInt("focusPrimary",0)
        try {
            prefs.edit().putBoolean("raceGhost",true).putInt("focusPrimary",2).apply()
            val prior = RunRecord("race-pr",1L,1800001L,5000.0,1800000,1800000,
                splits=List(5){ KmSplit(it+1,360000) })
            val live = ActiveRun("race-live", RunPhase.RUNNING, startedAtMillis=2000000L, distanceMeters=2500.0,
                activeDurationMillis=888000, elapsedDurationMillis=888000, accuracyMeters=6f,
                currentPaceSecondsPerKm=354, goal=RunGoal.kilometers(5.0))
            val tone = mutableStateOf(RunGpsTone.Ready)
            compose.setContent { RunmoniTheme(true) {
                OutdoorRunPanel(live,"러닝 중","GPS 수신 중",354,tone.value,records=listOf(prior)) {}
            } }
            compose.waitUntil(20000) { compose.onAllNodesWithTag("race_gap").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("12초 앞서요").assertExists()
            compose.onNodeWithTag("run_duration").assertIsDisplayed()
            capture("race-focus")
            compose.runOnIdle { tone.value = RunGpsTone.Attention }
            compose.onNodeWithTag("race_gap").assertDoesNotExist()
        } finally { prefs.edit().putBoolean("raceGhost",old).putInt("focusPrimary",before).apply() }
    }
}
