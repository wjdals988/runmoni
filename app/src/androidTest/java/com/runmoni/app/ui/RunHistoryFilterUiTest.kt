package com.runmoni.app.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import com.runmoni.app.domain.AppState
import com.runmoni.app.domain.RunGoal
import com.runmoni.app.domain.RunGoalKind
import com.runmoni.app.domain.RunIntervalPlan
import com.runmoni.app.domain.RunPersistenceState
import com.runmoni.app.domain.RunRecord
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class RunHistoryFilterUiTest : RunmoniDesignTestBase() {
    private fun openFilters() = compose.onNodeWithTag("history_training_filters").performScrollTo().performClick()

    @Test fun trainingFilterScopesTotalsAndSavedDaysAndSurvivesTheRecordRoundTrip() {
        val today = LocalDate.now()
        val olderDay = today.minusMonths(2).withDayOfMonth(12)
        val olderOtherDay = olderDay.plusDays(2)
        val nowBasic = run("now-basic", today, 3_010.0)
        val nowGoal = run("now-goal", today, 5_020.0).copy(goal = RunGoal(RunGoalKind.DISTANCE, 5))
        val oldRepeat = run("older-repeat", olderDay, 4_130.0).copy(interval = RunIntervalPlan(60, 60, 6))
        val oldBasic = run("older-basic", olderOtherDay, 2_030.0)
        val state = mutableStateOf(AppState(records = listOf(nowBasic, oldRepeat, nowGoal, oldBasic),
            runPersistence = RunPersistenceState(initialized = true)))
        val actions = RunmoniUiTest.FakeActions(state)
        compose.setContent { ViewportBox(Viewport(390)) { RunmoniApp(state.value, actions) } }
        compose.onNodeWithTag("nav_me").performClick()

        openFilters()
        val goals = compose.onNodeWithTag("history_training_goal").assertHeightIsAtLeast(48.dp)
            .assertWidthIsAtLeast(48.dp).assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
        val intervals = compose.onNodeWithTag("history_training_interval")
        val all = compose.onNodeWithTag("history_training_all").assertIsSelected()
        val count = compose.onNodeWithTag("history_run_count")
        count.assertTextEquals("러닝 2회")
        goals.performClick()
        openFilters()
        goals.assertIsSelected()
        all.assertIsNotSelected()
        goals.performClick()
        count.assertTextEquals("러닝 1회")
        compose.onNodeWithText("목표 러닝 총 거리").assertExists()
        compose.onNode(hasText("5.02 km") and hasAnyAncestor(hasTestTag("history_period_summary"))).assertExists()
        compose.onNodeWithTag("history_active_duration").assertTextEquals("시간 19:10")
        compose.onNodeWithTag("record_${nowGoal.id}").assertExists()
        compose.onNodeWithTag("record_${nowBasic.id}").assertDoesNotExist()
        compose.onNodeWithTag("history_period_summary").performScrollTo()
        capture("history-training-filters-390")

        openFilters()
        intervals.performClick()
        count.assertTextEquals("러닝 0회")
        compose.onNodeWithText("이 기간에 인터벌 러닝 기록이 없어요").assertExists()
        compose.onNodeWithText("다른 기록일 선택").performScrollTo().performClick()
        compose.onNodeWithText("인터벌 러닝 기록일 선택").assertIsDisplayed()
        compose.onNodeWithTag("history_date_$today").assertDoesNotExist()
        compose.onNodeWithTag("history_date_$olderOtherDay").assertDoesNotExist()
        compose.onNodeWithTag("history_date_$olderDay").assertHeightIsAtLeast(48.dp).performClick()

        compose.onNodeWithTag("history_period_0").assertIsSelected()
        val saved = compose.onNodeWithTag("record_${oldRepeat.id}").performScrollTo()
        saved.performClick()
        compose.onNodeWithTag("record_detail_page").assertIsDisplayed()
        compose.onNodeWithTag("close_record").performClick()
        openFilters()
        intervals.assertIsSelected().performClick()
        compose.onNodeWithTag("history_period_0").assertIsSelected()
        saved.assertExists()
        compose.onNodeWithTag("history_return_current").performScrollTo().performClick()
        count.assertTextEquals("러닝 0회")
        openFilters()
        all.performClick()
        openFilters()
        all.assertIsSelected().performClick()
        compose.onNodeWithTag("history_period_0").assertIsSelected()
        count.assertTextEquals("러닝 2회")
    }

    @Test fun compactFilterKeepsEveryActionReachableAndCachedEmptyResultsExplicit() {
        val today = LocalDate.now()
        val basic = run("cached-basic", today, 3_000.0)
        val state = mutableStateOf(AppState(records = listOf(basic),
            runPersistence = RunPersistenceState(initialized = true, historyUnavailable = true)))
        val actions = RunmoniUiTest.FakeActions(state)
        compose.setContent { ViewportBox(Viewport(320, 2f)) { RunmoniApp(state.value, actions) } }
        compose.onNodeWithTag("nav_me").performClick()
        val filters = listOf("all", "goal", "interval").map { compose.onNodeWithTag("history_training_$it") }
        openFilters()
        filters.forEach { it.assertIsDisplayed().assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp) }
        filters.last().performClick()
        openFilters()
        filters.last().assertIsSelected().performClick()
        compose.onNodeWithText("마지막으로 불러온 기록 기준").assertExists()
        compose.onNodeWithText("이 기간에 불러온 인터벌 러닝 기록이 없어요").assertExists()
        compose.onNodeWithTag("history_pick_day").assertDoesNotExist()
        compose.onNodeWithText("전체 기록 보기").performScrollTo().performClick()
        openFilters()
        filters.first().assertIsSelected().performClick()
        compose.onNodeWithTag("record_${basic.id}").assertExists()
    }

    private fun run(id: String, day: LocalDate, meters: Double): RunRecord {
        val start = day.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        return RunRecord(id, start, start + 1_200_000, meters, 1_150_000, 1_200_000)
    }
}
