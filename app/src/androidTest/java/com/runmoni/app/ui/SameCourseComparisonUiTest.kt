package com.runmoni.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import com.runmoni.app.domain.RunRecord
import com.runmoni.app.domain.TrackPoint
import org.junit.Assert.assertTrue
import org.junit.Test

class SameCourseComparisonUiTest : RunmoniDesignTestBase() {
    @Test fun matchedPacesReadInDateOrderAndOtherRecordsRemainManuallySelectable() {
        val current = run("current", 5, 300)
        val prior = run("prior", 3, 325)
        val older = run("older", 1, 350)
        val other = run("other", 4, 330).copy(points = emptyList())
        val history = mutableStateOf(listOf(current, other, prior, older))
        compose.setContent {
            ViewportBox(Viewport(360, 1f)) {
                RunmoniTheme {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        RunRecordComparison(current, history.value)
                    }
                }
            }
        }

        compose.waitUntil(10_000) { compose.onAllNodesWithTag("record_same_course").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("같은 코스 · 최근 3회").assertIsDisplayed()
        val earlier = compose.onNodeWithTag("record_same_course_run_older").assertTextContains("5:50 /km")
        val later = compose.onNodeWithTag("record_same_course_run_prior").assertTextContains("5:25 /km")
        val recent = compose.onNodeWithTag("record_same_course_run_current").assertTextContains("5:00 /km")
        assertTrue(earlier.fetchSemanticsNode().boundsInRoot.top < later.fetchSemanticsNode().boundsInRoot.top)
        assertTrue(later.fetchSemanticsNode().boundsInRoot.top < recent.fetchSemanticsNode().boundsInRoot.top)
        compose.onNodeWithTag("record_same_course_run_other").assertDoesNotExist()
        capture("same-course-comparison-360-fixture")

        compose.onNodeWithTag("record_compare_pick").performScrollTo().performClick()
        compose.onNodeWithTag("record_compare_other").performClick()
        compose.onNodeWithTag("record_comparison").assertExists()
        compose.runOnIdle { history.value = listOf(current, other) }
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("record_same_course").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithTag("record_comparison").assertExists()
    }

    private fun run(id: String, day: Int, pace: Long): RunRecord {
        val started = 1_700_000_000_000 + day * 86_400_000L
        val elapsed = 500 * pace
        val points = List(101) { index ->
            TrackPoint(index, 37.0, 127.0 + index * 0.0000563, 6f, started + 1_000 + index * elapsed / 100)
        }
        return RunRecord(id, started, started + elapsed + 2_000, 500.0, elapsed, elapsed + 2_000, points)
    }
}
