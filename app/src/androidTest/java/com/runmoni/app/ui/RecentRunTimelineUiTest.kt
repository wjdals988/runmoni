package com.runmoni.app.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import com.runmoni.app.domain.RunRecord
import com.runmoni.app.domain.recentRunActivity
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

/** Synthetic saved runs exercise the same Home section without location or network data. */
class RecentRunTimelineUiTest : RunmoniDesignTestBase() {
    private val today = LocalDate.of(2026, 11, 30)
    private val zone = ZoneId.of("Asia/Seoul")

    @Test fun weeklyBarsReadActualDistancesAndTheSelectedDayShowsItsSavedFigures() {
        fun saved(id: String, daysAgo: Long, meters: Double, activeMillis: Long): RunRecord {
            val start = today.minusDays(daysAgo).atStartOfDay(zone).plusHours(8).toInstant().toEpochMilli()
            return RunRecord(id, start, start + activeMillis, meters, activeMillis)
        }
        val small = saved("week-small", 6, 3_000.0, 1_200_000L)
        val longer = saved("week-long", 4, 3_750.0, 1_200_000L)
        val second = saved("week-second", 4, 2_250.0, 930_000L)
        val loggedZero = saved("week-zero", 2, 0.0, 360_000L)
        val latest = saved("week-latest", 1, 2_400.0, 860_000L)
        val records = listOf(small, longer, second, loggedZero, latest)
        val ready = recentRunActivity(records, today, zone, initialized = true, historyUnavailable = false)
        val activity = mutableStateOf(ready)
        val viewport = mutableStateOf(Viewport(390, 1f))
        val reduced = mutableStateOf(false)
        val opened = mutableListOf<String>()
        compose.setContent {
            RunmoniTheme(darkTheme = reduced.value) {
                CompositionLocalProvider(LocalRunmoniMotionEnabled provides !reduced.value) {
                    ViewportBox(viewport.value) {
                        Surface(Modifier.fillMaxSize(), color = RunmoniColors.Cream, contentColor = RunmoniColors.Ink) {
                            ScreenContent { RecentRunActivitySection(activity.value, { opened += it.id }) }
                        }
                    }
                }
            }
        }

        fun day(daysAgo: Long) = compose.onNodeWithTag("recent_run_day_${today.minusDays(daysAgo)}")
        fun bar(daysAgo: Long) = compose.onNodeWithTag("recent_run_bar_${today.minusDays(daysAgo)}", useUnmergedTree = true)
        val plot = compose.onNodeWithTag("recent_run_activity_plot")
        val date = compose.onNodeWithTag("recent_run_selected_date")
        val distance = compose.onNodeWithTag("recent_run_selected_distance")
        val count = compose.onNodeWithTag("recent_run_selected_count")
        val time = compose.onNodeWithTag("recent_run_selected_time")
        val empty = compose.onNodeWithTag("recent_run_selected_empty")
        plot.assertIsDisplayed()
        bar(6).assertHeightIsEqualTo(30.dp)
        bar(4).assertHeightIsEqualTo(60.dp)
        bar(0).assertDoesNotExist()
        bar(2).assertDoesNotExist()
        day(1).assertIsSelected()
        distance.assertTextContains("2.40 km")
        day(4).assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
            .performClick().assertIsSelected()
        day(1).assertIsNotSelected()
        date.assertTextContains("11월 26일", substring = true)
        distance.assertTextContains("6.00 km")
        count.assertTextContains("2회")
        time.assertTextContains("35:30")
        capture("week-390-light")

        compose.runOnIdle { reduced.value = true }
        capture("week-390-dark")
        compose.runOnIdle { viewport.value = Viewport(320, 2f) }
        plot.assertDoesNotExist()
        compose.onNodeWithTag("recent_run_activity_rows").assertExists()
        day(4).assertIsSelected()
        day(2).performScrollTo().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
            .performClick().assertIsSelected()
        distance.assertTextContains("0.00 km")
        count.assertTextContains("1회")
        time.assertTextContains("06:00")
        day(0).performScrollTo().performClick().assertIsSelected()
        empty.assertTextEquals("이날 저장된 러닝이 없어요.")
        distance.assertDoesNotExist()

        compose.runOnIdle {
            activity.value = recentRunActivity(records, today, zone, initialized = true, historyUnavailable = true)
        }
        empty.assertTextEquals("이날 불러온 러닝 기록이 없어요.")
        day(6).performScrollTo().performClick().assertIsSelected()
        compose.runOnIdle {
            activity.value = recentRunActivity(records, today.plusDays(1), zone, initialized = true, historyUnavailable = false)
        }
        day(6).assertDoesNotExist()
        day(1).assertIsSelected()
        compose.onNodeWithTag("record_week-latest").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf("week-latest"), opened) }
        noTextOverflow("selected recent week at 320dp and 200%")
    }
}
