package com.runmoni.app.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.text.AnnotatedString
import com.runmoni.app.domain.*
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class RunnerChoicesUiTest : RunmoniDesignTestBase() {
    @Test fun sameGoalPreservesTrainingAndChangedGoalNeedsConfirmation() {
        val plan = OutdoorTraining(OutdoorLesson.PACE, 3, 28)
        val state = mutableStateOf(AppState(trainingDraft = plan, plannedRunGoal = plan.goal))
        val actions = object : AppActions by RunmoniUiTest.FakeActions(state) {
            override fun setRunGoal(goal: RunGoal?) {
                state.value = state.value.copy(plannedRunGoal = goal, trainingDraft = null)
            }
        }
        compose.setContent { RunmoniApp(state.value, actions) }
        compose.onNodeWithTag("nav_run").performClick()
        fun open() = compose.onNodeWithTag("choose_run_goal").performScrollTo().performClick()
        open()
        compose.onNodeWithTag("run_goal_apply").performClick()
        compose.runOnIdle { assertEquals(plan, state.value.trainingDraft) }
        open()
        compose.onNodeWithTag("goal_value").performSemanticsAction(SemanticsActions.SetText) { it(AnnotatedString("7")) }
        compose.onNodeWithTag("run_goal_apply").performClick()
        compose.onNodeWithText("기존 훈련 유지").performClick()
        compose.runOnIdle { assertEquals(plan, state.value.trainingDraft) }
    }

    @Test fun weekdayOpensRealMorningAndEveningRunsWithoutAPlan() {
        val today = LocalDate.now()
        val start = today.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val morning = RunRecord("first", start, start + 600000, 1500.0, 600000)
        val second = morning.copy(id = "second", startedAtMillis = start + 900000, finishedAtMillis = start + 1500000)
        val state = mutableStateOf(AppState(records = listOf(second, morning)))
        var opened: RunRecord? = null
        val actions = RunmoniUiTest.FakeActions(state)
        compose.setContent { RunmoniTheme {
            HomeScreen(state.value, {}, {}, { opened = it }, actions = actions)
        } }
        compose.onNodeWithTag("home_weekday_${today.dayOfWeek.value - 1}").performClick()
        compose.onNodeWithTag("day_summary").assertTextContains("3.00 km", substring = true)
        compose.onNodeWithTag("day_record_second").assertExists()
        compose.onNodeWithTag("day_record_first").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(morning, opened) }
    }

    @Test fun longPressExposesLockAndShuffleKeepsHatAndGoggles() {
        val original = AvatarStyle(costume = 25, headwear = 10, eyewear = 8)
        val state = mutableStateOf(AppState(profile = Profile(avatar = original)))
        val actions = RunmoniUiTest.FakeActions(state)
        compose.setContent { RunmoniTheme { ClosetDialog(state.value.profile, actions) {} } }
        for (tab in listOf("headwear", "accessories"))
            compose.onNodeWithTag("closet_slot_$tab").performSemanticsAction(SemanticsActions.OnLongClick)
        compose.onNodeWithTag("closet_shuffle").performClick()
        compose.runOnIdle {
            val next = state.value.profile.avatar
            assertNotEquals(original.costume, next.costume)
            assertEquals(original.headwear, next.headwear)
            assertEquals(original.eyewear, next.eyewear)
        }
    }
}
