package com.runmoni.app.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import com.runmoni.app.domain.*
import org.junit.Assert.*
import org.junit.Test

class RunPreparationUiTest : RunmoniDesignTestBase() {
    @Test fun blockedLocationOffersTheRightSettingsBesideTheFixedStartButton() {
        val state = mutableStateOf(AppState(locationAccess = LocationAccess(false, false)))
        var appPermissions = 0
        var locationSettings = 0
        val actions = object : AppActions by RunmoniUiTest.FakeActions(state) {
            override fun openAppPermissionSettings() { appPermissions++ }
            override fun openLocationSettings() { locationSettings++ }
        }
        compose.setContent { ViewportBox(Viewport(360)) { RunmoniApp(state.value, actions) } }
        compose.onNodeWithTag("nav_run").performClick()
        compose.onNodeWithTag("choose_run_goal").assertHeightIsEqualTo(48.dp)
        compose.onNodeWithTag("choose_run_interval").assertHeightIsEqualTo(48.dp)
        val bar = hasAnyAncestor(hasTestTag("run_control_bar"))
        compose.onNode(hasTestTag("app_permission_settings") and bar)
            .assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
        compose.onNode(hasTestTag("gps_status") and bar).assertTextEquals("정확한 위치 권한 필요")
        compose.onNode(hasTestTag("start_run") and bar).assertIsDisplayed()
        capture("run-start-permission-360-fixture")

        compose.runOnIdle { state.value = state.value.copy(locationAccess = LocationAccess(true, false)) }
        compose.onNode(hasTestTag("location_settings") and bar)
            .assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
        compose.onNode(hasTestTag("gps_status") and bar).assertTextEquals("GPS 꺼짐")
        compose.runOnIdle {
            assertEquals(1, appPermissions)
            assertEquals(1, locationSettings)
            state.value = state.value.copy(locationAccess = LocationAccess(true, true))
        }
        // AppState is a fixture. The foreground fix listener still observes the device's
        // actual permission and satellite availability. Never assert a fabricated fix.
        val acquiring = hasText("GPS 찾는 중", substring = true) or hasText("GPS 수신 · 정확도 약", substring = true) or
            hasText("GPS 불안정 · 시간부터 시작 가능") or hasText("위치 권한을 확인해 주세요") or
            hasText("GPS를 사용할 수 없어요")
        compose.onNode(hasTestTag("gps_status") and bar).assert(acquiring).assertIsDisplayed()
        compose.onNode(hasTestTag("start_run") and bar).assertIsDisplayed()
        compose.onNodeWithTag("location_settings").assertDoesNotExist()
    }

    @Test fun savingSelectingAndDeletingATrainingKeepsTheRunUnstarted() {
        val goal = RunGoal(RunGoalKind.DISTANCE, 5)
        val interval = RunIntervalPlan(60, 30, 8, vibration = true)
        val draft = RunTrainingPreset(goal, interval)
        val state = mutableStateOf(AppState(locationAccess = LocationAccess(true, true), plannedRunGoal = goal,
            plannedRunInterval = interval))
        val actions = object : AppActions by RunmoniUiTest.FakeActions(state) {
            override fun saveRunTraining(preset: RunTrainingPreset) {
                state.value = state.value.copy(savedRunTrainings = listOf(preset))
            }
            override fun loadRunTraining(preset: RunTrainingPreset) {
                state.value = state.value.copy(plannedRunGoal = preset.goal, plannedRunInterval = preset.interval)
            }
            override fun removeRunTraining(preset: RunTrainingPreset) {
                state.value = state.value.copy(savedRunTrainings = state.value.savedRunTrainings - preset)
            }
        }
        compose.setContent { ViewportBox(Viewport(390)) { RunmoniApp(state.value, actions) } }
        compose.onNodeWithTag("nav_run").performClick()
        compose.onNodeWithTag("choose_run_goal").assertHeightIsEqualTo(48.dp)
        compose.onNodeWithTag("choose_run_interval").assertHeightIsEqualTo(48.dp)
        compose.onNodeWithTag("save_run_training").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithTag("load_run_training_0").performScrollTo().assertIsSelected()
        capture("run-start-saved-training-390-fixture")

        compose.runOnIdle {
            assertEquals(listOf(draft), state.value.savedRunTrainings)
            state.value = state.value.copy(plannedRunGoal = null, plannedRunInterval = null)
        }
        compose.onNodeWithTag("load_run_training_0").performScrollTo().assertIsNotSelected().performClick().assertIsSelected()
        compose.runOnIdle {
            assertEquals(draft, RunTrainingPreset.fromDraft(state.value))
            assertEquals(RunPhase.IDLE, state.value.activeRun.phase)
        }

        compose.onNodeWithTag("remove_run_training_0").performScrollTo().performClick()
        compose.onNodeWithText("취소").performClick()
        compose.onNodeWithTag("load_run_training_0").assertExists()
        compose.onNodeWithTag("remove_run_training_0").performScrollTo().performClick()
        compose.onNodeWithTag("confirm_remove_run_training").performClick()
        compose.onNodeWithTag("load_run_training_0").assertDoesNotExist()
        compose.runOnIdle { assertEquals(draft, RunTrainingPreset.fromDraft(state.value)) }
    }
}
