package com.runmoni.app.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import com.runmoni.app.domain.AppState
import com.runmoni.app.domain.KmSplit
import com.runmoni.app.domain.RunRecord
import org.junit.Test

class RunLapPaceSpreadUiTest : RunmoniDesignTestBase() {
    @Test fun checkpointTableShowsRecordedActiveTimeAndLeavesTimesAfterGapsUnknown() {
        val record = RunRecord("checkpoints", 1_730_000_000_000, 1_730_002_200_000,
            distanceMeters = 5_250.0, activeDurationMillis = 1_800_000, elapsedDurationMillis = 2_200_000,
            splits = listOf(KmSplit(1, 304_900), KmSplit(2, 302_900), KmSplit(3, 301_000), KmSplit(5, 298_000)))
        val actions = RunmoniUiTest.FakeActions(mutableStateOf(AppState(records = listOf(record))))
        val viewport = mutableStateOf(Viewport(390, 1f))
        compose.setContent { RunmoniTheme(darkTheme = false) { ViewportBox(viewport.value) {
            RunRecordScreen(record, actions, onBack = {}, onShare = {})
        } } }

        compose.onNodeWithTag("record_split_2").performScrollTo().performClick().assertIsSelected()
        compose.onNodeWithTag("record_split_2").assertTextContains("10:07")
            .assertContentDescriptionEquals("1–2 km, 페이스 5:02 /km, 누적 러닝 시간 10:07")
        compose.onNodeWithTag("record_selected_split").assertTextContains("2km까지 누적 러닝 시간 10:07")
        compose.onNodeWithTag("record_split_5").assertTextContains("—")
        compose.onNodeWithTag("record_checkpoint_table").performScrollTo()
        capture("run-checkpoints-390")
        compose.runOnIdle { viewport.value = Viewport(320, 1.45f) }
        compose.onNodeWithTag("record_split_5").performScrollTo().performClick().assertIsSelected()
            .assertTextContains("누적 확인 불가")
        compose.onNodeWithTag("record_split_3").assertTextContains("누적 15:08")
    }

    @Test fun darkResultShowsMeasuredPaceSpreadAndJumpsToEachSavedExtreme() {
        val record = RunRecord("lap-spread", 1_730_000_000_000, 1_730_002_650_000,
            distanceMeters = 8_240.0, activeDurationMillis = 2_500_000, elapsedDurationMillis = 2_650_000,
            splits = listOf(KmSplit(1, 300_000), KmSplit(2, 300_900), KmSplit(3, 310_000), KmSplit(4, 318_000),
                KmSplit(5, 321_000), KmSplit(6, 325_000), KmSplit(8, 345_000)))
        val actions = RunmoniUiTest.FakeActions(mutableStateOf(AppState(records = listOf(record))))
        compose.setContent { RunmoniTheme(darkTheme = true) { ViewportBox(Viewport(390, 1f)) {
            RunRecordScreen(record, actions, onBack = {}, onShare = {})
        } } }

        compose.onNodeWithTag("record_lap_pace_spread").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("record_lap_pace_spread_value").assertTextEquals("45초 차이")
        compose.onNodeWithTag("record_lap_pace_spread_coverage").assertTextEquals("완료 8개 중 기록된 7개 기준")
        val faster = compose.onNodeWithTag("record_pace_spread_fastest").assertHeightIsAtLeast(48.dp)
            .assertTextContains("5:00 /km").assertTextContains("0–1 km · 공동 2개")
        val slower = compose.onNodeWithTag("record_pace_spread_slowest").assertHeightIsAtLeast(48.dp)
            .assertTextContains("5:45 /km").assertTextContains("7–8 km")
        capture("pace-spread-390-dark")

        slower.performClick().assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "선택한 구간"))
        compose.onNodeWithTag("record_selected_split").assertIsDisplayed().assertTextContains("7–8 km · 5:45 /km")
        compose.onNodeWithTag("record_pace_plot").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "8번 구간 선택"))
        compose.onNodeWithTag("record_split_8").performScrollTo().assertIsSelected()
        faster.performScrollTo().performClick()
        compose.onNodeWithTag("record_split_1").performScrollTo().assertIsSelected()
        compose.onNodeWithTag("record_split_7").assertDoesNotExist()
    }
}
