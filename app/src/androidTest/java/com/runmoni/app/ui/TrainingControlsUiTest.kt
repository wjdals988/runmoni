package com.runmoni.app.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.AnnotatedString
import com.runmoni.app.domain.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class TrainingControlsUiTest : RunmoniDesignTestBase() {
    @Test fun customTargetsAndSetsStayIndependent() {
        val state = mutableStateOf(AppState())
        val actions = object : AppActions by RunmoniUiTest.FakeActions(state) {
            override fun setRunGoal(goal: RunGoal?) { state.value = state.value.copy(plannedRunGoal = goal) }
            override fun setRunInterval(plan: RunIntervalPlan?) { state.value = state.value.copy(plannedRunInterval = plan) }
        }
        compose.setContent { RunmoniApp(state.value, actions) }
        fun tap(tag: String) = compose.onNodeWithTag(tag).performClick()
        fun input(tag: String, value: String) = compose.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.SetText) { it(AnnotatedString(value)) }
        tap("nav_run")
        compose.onNodeWithTag("choose_run_goal").performScrollTo().performClick()
        compose.onNodeWithTag("goal_value").assertIsDisplayed()
        captureDevice("251-goal")
        input("goal_value","101")
        compose.onNodeWithTag("run_goal_apply").assertIsNotEnabled()
        compose.onNodeWithTag("goal_scale").performSemanticsAction(SemanticsActions.SetProgress) { it(7f) }
        tap("run_goal_apply")
        compose.runOnIdle { assertEquals(7,state.value.plannedRunGoal?.target) }
        compose.onNodeWithTag("choose_run_interval").performScrollTo().performClick()
        compose.onNodeWithTag("interval_total").assertTextEquals("12:00")
        captureDevice("251-interval")
        compose.onNodeWithTag("run_interval_run_row").performScrollTo().performClick()
        input("run_interval_run","90")
        compose.onNodeWithTag("interval_total").assertTextEquals("15:00")
        tap("interval_done")
        tap("run_interval_confirm")
        compose.runOnIdle {
            assertEquals(7,state.value.plannedRunGoal?.target)
            assertEquals(90,state.value.plannedRunInterval?.runSeconds)
        }
    }

    @Test fun monthlyChart() {
        val today = LocalDate.now()
        val runs = listOf(470.0,5000.0,7770.0,8000.0).mapIndexed { i, distance ->
            val t = today.withDayOfMonth(listOf(19,15,9,3)[i]).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val ms = listOf(157000L,1500000L,2400000L,2435000L)[i]
            RunRecord("chart-$i",t,t+ms,distance,ms,ms)
        }
        val state = mutableStateOf(AppState(records = runs,runPersistence = RunPersistenceState(initialized = true)))
        val actions = RunmoniUiTest.FakeActions(state)
        compose.setContent { RunmoniApp(state.value,actions) }
        compose.onNodeWithTag("nav_me").performClick()
        compose.onNodeWithTag("history_chart").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("history_run_count").assertTextEquals("러닝 4회")
        captureDevice("251-history")
    }
}
