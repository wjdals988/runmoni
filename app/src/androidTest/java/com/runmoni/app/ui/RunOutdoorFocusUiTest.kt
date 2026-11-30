package com.runmoni.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.runmoni.app.data.AppearancePreferences
import com.runmoni.app.domain.ActiveRun
import com.runmoni.app.domain.AppActions
import com.runmoni.app.domain.AppAppearance
import com.runmoni.app.domain.AppState
import com.runmoni.app.domain.LocationAccess
import com.runmoni.app.domain.PauseReason
import com.runmoni.app.domain.RunGoal
import com.runmoni.app.domain.RunGoalKind
import com.runmoni.app.domain.RunIntervalPlan
import com.runmoni.app.domain.RunPersistenceState
import com.runmoni.app.domain.RunPhase
import org.junit.Assert.*
import org.junit.Test

/** Real Compose geometry and line pixels with injected recorder state, not an outdoor GPS test. */
class RunOutdoorFocusUiTest : RunmoniDesignTestBase() {
    @Test fun normalTextPaletteSeparatesNavigationAndOutdoorGpsInBothThemes() {
        val preference = AppearancePreferences(InstrumentationRegistry.getInstrumentation().targetContext)
        val original = preference.preferences.getString(AppearancePreferences.KEY, null)
        val idle = AppState(locationAccess = LocationAccess(true, true),
            runPersistence = RunPersistenceState(initialized = true))
        val acquiring = ActiveRun(id = "outdoor-palette", phase = RunPhase.RUNNING,
            distanceMeters = 1_230.0, activeDurationMillis = 62_000, interval = RunIntervalPlan(60, 60, 6),
            gpsStatus = "GPS 재수신 중")
        val state = mutableStateOf(idle)
        val actions = RunmoniUiTest.FakeActions(state)
        try {
            preference.write(AppAppearance.LIGHT)
            compose.setContent { ViewportBox(Viewport(390, 1f)) { RunmoniApp(state.value, actions) } }
            for (appearance in listOf(AppAppearance.LIGHT, AppAppearance.DARK)) {
                compose.runOnIdle {
                    state.value = idle
                    preference.write(appearance)
                }
                compose.onNodeWithTag("nav_home").performClick().assertIsSelected()
                compose.onNodeWithTag("home_start_run").assertIsDisplayed()
                compose.waitUntil(30_000) {
                    compose.onAllNodesWithTag("minimi_loading", useUnmergedTree = true).fetchSemanticsNodes().isEmpty()
                }
                capture("palette-home-390-${appearance.wireValue}-fixture")

                compose.runOnIdle { state.value = idle.copy(activeRun = acquiring) }
                compose.onNodeWithTag("nav_run").performClick().assertIsSelected()
                compose.onNodeWithTag("open_run_outdoor").assertIsDisplayed().performClick()
                compose.onNodeWithTag("app_wordmark").assertDoesNotExist()
                compose.onNodeWithTag("nav_run").assertDoesNotExist()
                fullyVisible("gps_status", "running_scroll_viewport").assertTextEquals("GPS 재수신 중")
                fullyVisible("outdoor_interval_stage", "running_scroll_viewport").assertTextEquals("회복 1/6회")
                fullyVisible("outdoor_interval_remaining", "running_scroll_viewport").assertContentDescriptionEquals("남은 시간 0분 58초")
                fullyVisible("pause_run", "run_control_bar", minimumTarget = true)
                fullyVisible("finish_run", "run_control_bar", minimumTarget = true)
                capture("palette-outdoor-390-${appearance.wireValue}-fixture")

                compose.runOnIdle { state.value = idle.copy(activeRun = acquiring.copy(accuracyMeters = 6f)) }
                fullyVisible("gps_status", "running_scroll_viewport").assertTextEquals("GPS 수신 중")
                compose.onNodeWithTag("close_run_outdoor").performClick()
                compose.onNodeWithTag("nav_run").assertIsSelected()
            }
        } finally {
            preference.preferences.edit().apply {
                if (original == null) remove(AppearancePreferences.KEY) else putString(AppearancePreferences.KEY, original)
            }.commit()
        }
    }

    @Test fun shortLargeTextWindowKeepsDistanceGpsAndRunControlsUsable() {
        val state = mutableStateOf(AppState(activeRun = ActiveRun(id = "outdoor-focus", phase = RunPhase.RUNNING,
            distanceMeters = 5_230.0, activeDurationMillis = 1_200_000, currentPaceSecondsPerKm = 233,
            accuracyMeters = 6f, goal = RunGoal(RunGoalKind.DISTANCE, 6)),
            locationAccess = LocationAccess(true, true), runPersistence = RunPersistenceState(initialized = true)))
        val actions = RunmoniUiTest.FakeActions(state)
        compose.setContent { ViewportBox(Viewport(320, 2f)) {
            Box(Modifier.height(520.dp)) { RunmoniApp(state.value, actions) }
        } }
        compose.onNodeWithTag("nav_run").performClick()
        compose.onNodeWithTag("open_run_outdoor").assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
        fullyVisible("run_distance", "running_scroll_viewport").assertTextEquals("5.23")
        fullyVisible("gps_status", "running_scroll_viewport").assertTextEquals("GPS 수신 중")
        fullyVisible("outdoor_run_goal", "running_scroll_viewport").assertTextEquals("6 km 목표 · 770 m 남음")
        fullyVisible("close_run_outdoor", "running_scroll_viewport", minimumTarget = true)
        fullyVisible("pause_run", "run_control_bar", minimumTarget = true)
        fullyVisible("finish_run", "run_control_bar", minimumTarget = true)
        capture("run-outdoor-distance-320-font2-fixture")

        compose.runOnIdle { state.value = state.value.copy(locationAccess = LocationAccess(true, false)) }
        fullyVisible("gps_status", "running_scroll_viewport").assertTextEquals("GPS 꺼짐")
        compose.onNodeWithTag("outdoor_run_goal").assertTextEquals("6 km 목표 · 770 m 남음 (기록 기준)")
        compose.onNodeWithTag("pause_run").performClick()
        compose.onNodeWithTag("outdoor_run_goal").assertTextEquals("6 km 목표 · 770 m 남음 (기록 기준)")
        fullyVisible("resume_run", "run_control_bar", minimumTarget = true)
        compose.onNodeWithTag("finish_run").performClick()
        compose.onNodeWithTag("cancel_finish_run").performClick()

        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithTag("run_outdoor_panel").assertDoesNotExist()
        compose.onNodeWithTag("nav_run").assertIsSelected()
        compose.onNodeWithTag("open_run_outdoor").assertExists()
        compose.runOnIdle {
            assertEquals("outdoor-focus", state.value.activeRun.id)
            assertEquals(1, actions.pauses)
            assertEquals(0, actions.finishes)
            assertEquals(0, actions.starts)
            assertEquals(0, actions.locationSettings)
        }
        compose.runOnIdle {
            state.value = state.value.copy(activeRun = ActiveRun(id = "outdoor-interval-focus", phase = RunPhase.RUNNING,
                activeDurationMillis = 62_000, interval = RunIntervalPlan(60, 60, 6), gpsStatus = "GPS 재수신 중"),
                locationAccess = LocationAccess(true, true))
        }
        compose.onNodeWithTag("open_run_outdoor").performClick()
        fullyVisible("outdoor_interval_stage", "running_scroll_viewport").assertTextEquals("회복 1/6회")
        fullyVisible("outdoor_interval_remaining", "running_scroll_viewport").assertContentDescriptionEquals("남은 시간 0분 58초")
        fullyVisible("outdoor_interval_next", "running_scroll_viewport").assertTextEquals("다음 달리기 01:00")
        fullyVisible("pause_run", "run_control_bar", minimumTarget = true)
        fullyVisible("finish_run", "run_control_bar", minimumTarget = true)
        capture("run-outdoor-interval-320-font2-fixture")
    }

    @Test fun configuredTimeGoalUsesActiveTimeAndYieldsToTheCurrentInterval() {
        val run = ActiveRun(id = "outdoor-goal", phase = RunPhase.RUNNING, distanceMeters = 2_740.0,
            activeDurationMillis = 1_020_000, currentPaceSecondsPerKm = 368, accuracyMeters = 6f,
            goal = RunGoal(RunGoalKind.DURATION, 20), interval = RunIntervalPlan(120, 60, 6))
        val state = mutableStateOf(AppState(activeRun = run, locationAccess = LocationAccess(true, true),
            runPersistence = RunPersistenceState(initialized = true)))
        val actions = RunmoniUiTest.FakeActions(state)
        compose.setContent { ViewportBox(Viewport(390, 1f)) {
            CompositionLocalProvider(LocalRunmoniMotionEnabled provides false) { RunmoniApp(state.value, actions) }
        } }
        compose.onNodeWithTag("nav_run").performClick()
        compose.onNodeWithTag("open_run_outdoor").performClick()
        compose.onNodeWithTag("outdoor_interval_stage").assertTextEquals("회복 6/6회")
        compose.onNodeWithTag("outdoor_run_goal").assertDoesNotExist()

        compose.runOnIdle { state.value = state.value.copy(activeRun = run.copy(activeDurationMillis = 1_080_000)) }
        compose.onNodeWithTag("outdoor_interval_stage").assertTextEquals("인터벌 완료 · 기록 계속")
        val goal = fullyVisible("outdoor_run_goal", "running_scroll_viewport")
        goal.assertTextEquals("20분 목표 · 2:00 남음")
        capture("outdoor-goal-390")

        compose.onNodeWithTag("pause_run").performClick()
        goal.assertTextEquals("20분 목표 · 2:00 남음")
        compose.runOnIdle { state.value = state.value.copy(activeRun = run.copy(activeDurationMillis = 1_200_000)) }
        goal.assertTextEquals("20분 목표 달성")
    }

    @Test fun finishConfirmationShowsLiveMetricsAndCancellingKeepsTheRecorderPhase() {
        val run = ActiveRun(id = "outdoor-finish", phase = RunPhase.RUNNING, distanceMeters = 2_580.0,
            activeDurationMillis = 922_000, currentPaceSecondsPerKm = 367, accuracyMeters = 6f)
        val state = mutableStateOf(AppState(activeRun = run, locationAccess = LocationAccess(true, true),
            runPersistence = RunPersistenceState(initialized = true)))
        val viewport = mutableStateOf(Viewport(390, 1f))
        val delegate = RunmoniUiTest.FakeActions(state)
        val savedIds = mutableListOf<String>()
        val actions = object : AppActions by delegate {
            override fun finishRun(expectedRunId: String) {
                savedIds += expectedRunId
                assertEquals(state.value.activeRun.id, expectedRunId)
                delegate.finishRun()
            }
        }
        compose.setContent { ViewportBox(viewport.value) {
            CompositionLocalProvider(LocalRunmoniMotionEnabled provides false) { RunmoniApp(state.value, actions) }
        } }
        compose.onNodeWithTag("nav_run").performClick()
        compose.onNodeWithTag("open_run_outdoor").performClick()
        compose.onNodeWithTag("finish_run").performClick()
        val status = compose.onNodeWithTag("finish_run_status")
        status.assertTextEquals("이 화면을 보는 동안에도 기록하고 있어요.")
        compose.onNodeWithTag("finish_run_distance").assertTextEquals("2.58 km")
        compose.onNodeWithTag("finish_run_time").assertTextEquals("15:22")
        compose.runOnIdle {
            assertEquals(0, delegate.pauses)
            assertTrue(savedIds.isEmpty())
            state.value = state.value.copy(activeRun = run.copy(distanceMeters = 2_590.0, activeDurationMillis = 924_000))
        }
        compose.onNodeWithTag("finish_run_distance").assertTextEquals("2.59 km")
        compose.onNodeWithTag("finish_run_time").assertTextEquals("15:24")
        fullyVisible("confirm_finish_run", "form_dialog", minimumTarget = true)
        capture("outdoor-finish-confirmation-390-fixture")
        compose.runOnIdle { state.value = state.value.copy(activeRun = state.value.activeRun.copy(
            phase = RunPhase.PAUSED, pauseReason = PauseReason.AUTOMATIC)) }
        status.assertTextEquals("자동 일시정지 중이에요. 움직임이 확인되면 다시 기록해요.")
        compose.runOnIdle { state.value = state.value.copy(activeRun = state.value.activeRun.copy(
            phase = RunPhase.RUNNING, pauseReason = null)) }
        fullyVisible("cancel_finish_run", "form_dialog", minimumTarget = true).performClick()
        compose.onNodeWithTag("pause_run").assertIsDisplayed().performClick()

        compose.runOnIdle { viewport.value = Viewport(320, 2f) }
        compose.onNodeWithTag("finish_run").performClick()
        status.assertTextEquals("취소해도 일시정지 상태가 유지돼요.")
        compose.onNodeWithTag("finish_run_time").assertTextEquals("15:24")
        fullyVisible("confirm_finish_run", "form_dialog", minimumTarget = true)
        capture("outdoor-finish-confirmation-font2-fixture")
        fullyVisible("cancel_finish_run", "form_dialog", minimumTarget = true).performClick()
        compose.onNodeWithTag("resume_run").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(1, delegate.pauses)
            assertEquals(0, delegate.resumes)
            assertTrue(savedIds.isEmpty())
        }

        compose.onNodeWithTag("finish_run").performClick()
        fullyVisible("confirm_finish_run", "form_dialog", minimumTarget = true).performClick()
        compose.onNodeWithTag("confirm_finish_run").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf(run.id), savedIds) }
    }

    @Test fun intervalFocusUsesCurrentAndNextPhaseAndMovesOnlyOnTheAdjacentLiveTransition() {
        val run = mutableStateOf(ActiveRun(id = "outdoor-interval", phase = RunPhase.RUNNING,
            activeDurationMillis = 9_000, interval = RunIntervalPlan(10, 10, 2)))
        val motion = mutableStateOf(true)
        compose.setContent { ViewportBox(Viewport(320, 2f)) {
            CompositionLocalProvider(LocalRunmoniMotionEnabled provides motion.value) {
                RunmoniTheme(darkTheme = true) {
                    OutdoorRunPanel(run.value, "기록 중", "GPS 재수신 중", null, RunGpsTone.Attention, onClose = {})
                }
            }
        } }
        val lane = compose.onNodeWithTag("outdoor_interval_lane", useUnmergedTree = true)
        fun activeLineCenter(): Float {
            val bitmap = lane.captureToImage().asAndroidBitmap()
            var first = bitmap.width
            var last = -1
            var samples = 0
            var sum = 0L
            val colors = mutableMapOf<Int, Int>()
            for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) {
                val pixel = bitmap.getPixel(x, y)
                colors[pixel] = colors.getOrDefault(pixel, 0) + 1
                val red = android.graphics.Color.red(pixel)
                val green = android.graphics.Color.green(pixel)
                val blue = android.graphics.Color.blue(pixel)
                // Count the lime stroke even when a thin edge is composited over the board.
                if (green - blue >= 40 && green >= red && red - blue >= 15) {
                    first = minOf(first, x)
                    last = maxOf(last, x)
                    samples++
                    sum += x
                }
            }
            if (samples == 0 || last - first < bitmap.width / 8) {
                capture("run-outdoor-marker-missing-fixture")
                val palette = colors.entries.sortedByDescending { it.value }.take(8)
                    .joinToString { "#${it.key.toUInt().toString(16)}=${it.value}" }
                fail("Lime lane stroke missing in ${bitmap.width}×${bitmap.height}px capture ($samples samples, palette $palette)")
            }
            return sum.toFloat() / samples / bitmap.width
        }
        val stage = compose.onNodeWithTag("outdoor_interval_stage")
        val time = compose.onNodeWithTag("outdoor_interval_remaining")
        val next = compose.onNodeWithTag("outdoor_interval_next")
        stage.assertTextEquals("달리기 1/2회")
        time.assertContentDescriptionEquals("남은 시간 0분 1초")
        next.assertTextEquals("다음 회복 00:10")
        val start = activeLineCenter()
        assertTrue("The run marker begins on the left", start < .25f)

        compose.mainClock.autoAdvance = false
        try {
            compose.runOnIdle { run.value = run.value.copy(activeDurationMillis = 10_000) }
            val intermediate = List(3) {
                compose.mainClock.advanceTimeBy(32)
                activeLineCenter()
            }
            stage.assertTextEquals("회복 1/2회")
            time.assertContentDescriptionEquals("남은 시간 0분 10초")
            next.assertTextEquals("다음 달리기 00:10")
            compose.mainClock.advanceTimeBy(200)
            val settled = activeLineCenter()
            assertTrue("The recovery marker settles on the right", settled > .75f)
            assertTrue("The line has an intermediate rendered frame during its short transition",
                intermediate.any { it > start + .02f && it < settled - .02f })

            compose.runOnIdle { run.value = run.value.copy(activeDurationMillis = 19_000) }
            compose.mainClock.advanceTimeBy(48)
            assertEquals(settled, activeLineCenter(), .01f)
            compose.runOnIdle {
                motion.value = false
                run.value = run.value.copy(activeDurationMillis = 20_000)
            }
            compose.mainClock.advanceTimeBy(32)
            stage.assertTextEquals("달리기 2/2회")
            assertEquals(start, activeLineCenter(), .01f)
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }

    private fun fullyVisible(tag: String, scope: String, minimumTarget: Boolean = false): SemanticsNodeInteraction {
        val interaction = compose.onNodeWithTag(tag).assertIsDisplayed()
        if (minimumTarget) interaction.assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
        val element = interaction.fetchSemanticsNode()
        val viewport = compose.onNodeWithTag(scope).fetchSemanticsNode().boundsInRoot
        val origin = element.positionInRoot
        assertTrue("$tag stays fully visible in $scope", origin.x >= viewport.left - 1f && origin.y >= viewport.top - 1f &&
            origin.x + element.size.width <= viewport.right + 1f && origin.y + element.size.height <= viewport.bottom + 1f)
        return interaction
    }
}
