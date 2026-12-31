package com.runmoni.app.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import com.runmoni.app.domain.AppState
import com.runmoni.app.domain.KmSplit
import com.runmoni.app.domain.RunRecord
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Test

class RunPersonalRecordsUiTest : RunmoniDesignTestBase() {
    @Test fun opensStoredEffortsAndKeepsTheSelectedPeriod() {
        val today = LocalDate.now()
        val longest = run("personal-longest", today.minusDays(45), 8_150.0)
        val quicker = run("personal-quickest", today.minusDays(60), 2_530.0, listOf(KmSplit(1, 272_000)))
        val current = run("personal-current", today, 3_100.0)
        val state = mutableStateOf(AppState(records = listOf(longest, quicker, current)))
        val actions = RunmoniUiTest.FakeActions(state)
        compose.setContent { ViewportBox(Viewport(390, 1f)) { RunmoniApp(state.value, actions) } }
        compose.onNodeWithTag("nav_me").performClick()
        val toggle = action("history_personal_toggle")
        toggle.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "접힘")).performClick()
        toggle.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "펼쳐짐"))
        awaitMarks()
        compose.onNodeWithTag("history_run_count").assertTextEquals("러닝 1회")
        compose.onNodeWithTag("history_personal_scope").assertTextContains("5km와 10km는 정지 없이 달린 첫 구간 기준", substring = true)
        val longestRow = action("history_personal_longest").assert(hasText("8.15 km"))
        val fastestRow = action("history_personal_quickest").assert(hasText("4:32 /km"))
        compose.onNodeWithTag("history_personal_marks").performScrollTo()
        capture("history-personal-records-390")
        longestRow.performScrollTo().performClick()
        compose.onNodeWithTag("record_detail_page").assertIsDisplayed()
        compose.onNodeWithTag("record_distance").assertTextEquals("8.15 km")
        compose.onNodeWithTag("close_record").performClick()
        awaitMarks()
        compose.onNodeWithTag("history_period_1").assertIsSelected()
        fastestRow.performScrollTo().performClick()
        compose.onNodeWithTag("record_detail_page").assertIsDisplayed()
        compose.onNodeWithTag("record_distance").assertTextEquals("2.53 km")
    }

    @Test fun emptyPeriodCanJumpToTheMostRecentSavedDate() {
        val day = LocalDate.now().minusMonths(2).withDayOfMonth(10)
        val latest = run("latest-archived", day, 3_150.0)
        val older = run("older-archived", day.minusDays(1), 2_100.0)
        val state = mutableStateOf(AppState(records = listOf(older, latest)))
        val actions = RunmoniUiTest.FakeActions(state)
        compose.setContent { ViewportBox(Viewport(320, 2f)) { RunmoniApp(state.value, actions) } }
        compose.onNodeWithTag("nav_me").performClick()
        compose.onNodeWithTag("history_run_count").assertTextEquals("러닝 0회")
        compose.onNodeWithText("러닝 준비").assertDoesNotExist()
        compose.onNodeWithText("최근 기록일로").performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithTag("history_period_0").assertIsSelected()
        compose.onNodeWithTag("history_run_count").assertTextEquals("러닝 1회")
        compose.onNodeWithTag("record_${latest.id}").assertIsDisplayed()
        compose.onNodeWithTag("record_${older.id}").assertDoesNotExist()
        action("history_personal_toggle").performClick()
        awaitMarks()
        compose.onNodeWithTag("history_personal_quickest_empty").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("측정된 1km 구간이 없어요.").assertIsDisplayed()
        action("history_personal_longest").assert(hasText("3.15 km"))
        noTextOverflow("compact history and missing measured kilometer", awaitAvatarReady = false)
    }

    private fun awaitMarks() {
        compose.waitUntil(15_000) { compose.onAllNodesWithTag("history_personal_marks").fetchSemanticsNodes().isNotEmpty() }
    }

    private fun action(tag: String) = compose.onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
        .assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)

    private fun run(id: String, day: LocalDate, meters: Double, splits: List<KmSplit> = emptyList()): RunRecord {
        val start = day.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val active = maxOf(900_000L, (meters * 375).toLong())
        return RunRecord(id, start, start + active + 60_000L, distanceMeters = meters,
            activeDurationMillis = active, splits = splits)
    }
}
