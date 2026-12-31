package com.runmoni.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import com.runmoni.app.domain.*
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Synthetic forecast/viewport fixtures; no actual location, weather or server request. */
class HomeWeatherLayoutTest : RunmoniDesignTestBase() {
    private fun snapshot(now: Long = System.currentTimeMillis()) = RunningWeatherSnapshot(
        WeatherLocation(3757, 12698), now, now, now, 7.0, 7.2, 3.6, WeatherCondition.RAIN)

    @Test fun departureKeepsWeatherAboveTheRunnerAndThePrimaryActionInView() {
        compose.setContent { RunmoniTheme { ViewportBox(Viewport(480, 1f)) {
            HomeScreen(AppState(), {}, {}, {}, actions = RunmoniUiTest.FakeActions(mutableStateOf(AppState())))
        } } }
        val host = compose.onNodeWithTag("audit_viewport").getUnclippedBoundsInRoot()
        val avatar = compose.onNodeWithTag("home_avatar").assertIsDisplayed()
            .assertWidthIsEqualTo(116.dp).assertHeightIsEqualTo(174.dp).getUnclippedBoundsInRoot()
        val runAction = compose.onNodeWithTag("home_start_run").assertIsDisplayed().assertHeightIsAtLeast(64.dp)
            .getUnclippedBoundsInRoot()
        val weather = compose.onNodeWithTag("refresh_home_weather").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
            .getUnclippedBoundsInRoot()
        assertTrue("The full action fits above the fold after the weekday selector",
            runAction.bottom <= host.bottom && runAction.top - host.top <= 390.dp)
        assertEquals(avatar.right.value, runAction.right.value, 1f)
        assertTrue("The weather action stays above the running card", weather.bottom <= avatar.top)
        assertTrue("The avatar and action never overlap", avatar.bottom <= runAction.top + 1.dp)
    }

    @Test fun activeSessionAppearsBeforeDepartureAndOpensTheSameRun() {
        val viewport = mutableStateOf(Viewport(390, 1f))
        val run = ActiveRun(id = "home-current-run", phase = RunPhase.RUNNING,
            distanceMeters = 3_210.0, activeDurationMillis = 1_115_000)
        val state = mutableStateOf(AppState(activeRun = run, locationAccess = LocationAccess(true, true),
            runPersistence = RunPersistenceState(initialized = true), weather = RunningWeatherState(WeatherPhase.READY, snapshot())))
        val actions = RunmoniUiTest.FakeActions(state)
        compose.setContent { ViewportBox(viewport.value) {
            Box(Modifier.height(if (viewport.value.width == 320) 520.dp else 640.dp)) { RunmoniApp(state.value, actions) }
        } }
        val status = compose.onNodeWithTag("home_active_run_status")
        val action = compose.onNodeWithTag("home_start_run")
        val distance = compose.onNodeWithTag("home_active_run_distance")
        val time = compose.onNodeWithTag("home_active_run_time")
        status.assertIsDisplayed().assertTextEquals("러닝 기록 중")
        distance.assertIsDisplayed().assertTextEquals("3.21 km")
        time.assertIsDisplayed().assertTextEquals("18:35")
        action.assertIsDisplayed().assertHeightIsAtLeast(56.dp).assertTextContains("러닝으로 돌아가기")
        val card = compose.onNodeWithTag("home_active_run").getUnclippedBoundsInRoot()
        val hero = compose.onNodeWithTag("home_run_hero").getUnclippedBoundsInRoot()
        assertTrue("Current run precedes the forecast and departure hero", card.bottom <= hero.top)
        compose.waitUntil(30_000) {
            compose.onAllNodesWithTag("minimi_loading", useUnmergedTree = true).fetchSemanticsNodes().isEmpty()
        }
        capture("home-active-run-390")
        action.performClick()
        compose.onNodeWithTag("nav_run").assertIsSelected()
        compose.onNodeWithTag("run_distance").assertTextEquals("3.21")
        compose.onNodeWithTag("nav_home").performClick().assertIsSelected()
        compose.runOnIdle {
            assertEquals(run.id, state.value.activeRun.id)
            assertEquals(0, actions.starts)
            assertEquals(0, actions.resumes)
            viewport.value = Viewport(320, 2f)
            state.value = state.value.copy(activeRun = run.copy(phase = RunPhase.PAUSED, pauseReason = PauseReason.MANUAL))
        }
        status.assertTextEquals("일시정지 중")
        time.assertIsDisplayed().assertTextEquals("18:35")
        action.assertIsDisplayed().assertHeightIsAtLeast(56.dp).assertTextContains("러닝 보기")
        val navigation = compose.onNodeWithTag("nav_home").getUnclippedBoundsInRoot()
        val returnAction = action.getUnclippedBoundsInRoot()
        capture("home-paused-run-320-font2")
        assertTrue("The entire return action must remain above bottom navigation: $returnAction / $navigation",
            returnAction.bottom <= navigation.top)
        val actionText = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText("러닝 보기", useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(actionText) }
        assertEquals("Compact return action stays on one line at 200%", 1, actionText.single().lineCount)
        noTextOverflow("active run at 320dp and 200% text", awaitAvatarReady = false)

        compose.runOnIdle { state.value = state.value.copy(activeRun = run.copy(phase = RunPhase.PAUSED, pauseReason = PauseReason.AUTOMATIC)) }
        status.assertTextEquals("자동 일시정지 중")
        compose.runOnIdle { state.value = state.value.copy(activeRun = run.copy(phase = RunPhase.RECOVERY)) }
        status.assertTextEquals("중단된 러닝")
        action.assertTextContains("중단된 러닝 보기")
        compose.runOnIdle { state.value = state.value.copy(runPersistence = RunPersistenceState(initialized = true,
            finishing = true, issue = RunPersistenceIssue.FINISH)) }
        status.assertTextEquals("러닝 저장 확인 필요")
        action.assertTextContains("러닝 저장 상태 보기")
        compose.runOnIdle { state.value = state.value.copy(activeRun = ActiveRun(), runPersistence = RunPersistenceState(initialized = true)) }
        compose.onNodeWithTag("home_active_run").assertDoesNotExist()
        action.assertTextContains("러닝 준비")
    }

    @Test fun emptyRecentActivityKeepsTheRunPreparationAndFirstWeekReadable() {
        val state = mutableStateOf(AppState())
        var preparationOpens = 0
        compose.setContent { RunmoniTheme { ViewportBox(Viewport(320, 2f)) {
            HomeScreen(state.value, { preparationOpens++ }, {}, {})
        } } }
        compose.onNodeWithTag("home_start_run").assertTextContains("러닝 준비").performScrollTo().performClick()
        compose.onNodeWithTag("recent_run_activity_empty").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("recent_run_activity_rows").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(1, preparationOpens)
            val now = System.currentTimeMillis()
            state.value = state.value.copy(records = listOf(RunRecord("home-run", now, now + 300_000L,
                distanceMeters = 1000.0, activeDurationMillis = 300_000L)))
        }
        compose.onNodeWithTag("recent_run_activity_empty").assertDoesNotExist()
        compose.onNodeWithTag("recent_run_activity_rows").assertExists()
    }

    @Test fun oneHomeActionOpensTheLatestSavedResultAndSevenDayTotalsStayHonestWithCachedHistory() {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        fun savedRun(id: String, daysAgo: Long, meters: Double, activeMillis: Long): RunRecord {
            val start = today.minusDays(daysAgo).atStartOfDay(zone).toInstant().toEpochMilli()
            return RunRecord(id, start, start + activeMillis, meters, activeMillis)
        }
        val latest = savedRun("home-latest-restored", 1L, 3750.0, 1_200_000L)
        val previous = savedRun("home-previous", 4L, 2250.0, 2_400_000L)
        val outside = savedRun("home-outside-week", 8L, 9000.0, 4_500_000L)
        val state = mutableStateOf(AppState(records = listOf(previous, outside, latest)))
        val actions = RunmoniUiTest.FakeActions(state)
        compose.setContent { ViewportBox(Viewport(320, 2f)) { RunmoniApp(state.value, actions) } }

        compose.onNodeWithTag("home_start_run").assertIsDisplayed().assertHeightIsAtLeast(64.dp)
        val shortcut = compose.onNodeWithTag("record_${latest.id}")
        shortcut.performScrollTo().assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
            .assertTextContains("최근 러닝 보기").performClick()
        compose.onNodeWithTag("record_detail_page").assertIsDisplayed()
        compose.onNodeWithTag("record_distance").assertTextEquals("3.75 km")
        compose.onNodeWithTag("close_record").performClick()
        compose.onNodeWithTag("nav_home").assertIsSelected()

        compose.onNodeWithTag("recent_run_total_distance").performScrollTo().assertTextContains("6.00 km")
        compose.onNodeWithTag("recent_run_total_count").performScrollTo().assertTextContains("2회")
        compose.onNodeWithTag("recent_run_total_time").performScrollTo().assertTextContains("1:00:00")
        noTextOverflow("Home history at 320dp and 200% text")

        compose.runOnIdle { state.value = state.value.copy(runPersistence = RunPersistenceState(initialized = true, historyUnavailable = true)) }
        compose.onNodeWithTag("recent_run_activity_cached").performScrollTo().assertIsDisplayed()
        shortcut.assertIsEnabled()
        compose.onNodeWithTag("recent_run_total_count").assertTextContains("2회")
        compose.runOnIdle { state.value = state.value.copy(records = emptyList()) }
        compose.onNodeWithTag("recent_run_activity_unavailable").performScrollTo().assertIsDisplayed()
        shortcut.assertDoesNotExist()
        compose.onNodeWithTag("recent_run_totals").assertDoesNotExist()
    }

    @Test fun weatherHeaderPrecedesTheAvatarAndReflowsWithLargeText() {
        val viewport = mutableStateOf(Viewport(320, 1f))
        val state = AppState(weather = RunningWeatherState(WeatherPhase.READY, snapshot()))
        var entries = 0
        compose.setContent {
            RunmoniTheme {
                ViewportBox(viewport.value) {
                    HomeScreen(state, {}, {}, {}, onWeatherEntry = { entries++ })
                }
            }
        }
        for (width in listOf(320, 360, 411)) for (scale in listOf(1f, 1.5f, 2f)) {
            compose.runOnIdle { viewport.value = Viewport(width, scale) }
            // Previous scroll positions belong to the same route; bring the
            // heading back into view before comparing real measured bounds.
            compose.onNodeWithTag("home_date_time").performScrollTo()
            val avatar = compose.onNodeWithTag("home_avatar").getUnclippedBoundsInRoot()
            if (scale == 1f) {
                compose.onNodeWithTag("home_avatar_conditions_row").assertExists()
                compose.onNodeWithTag("home_avatar_conditions_stacked").assertDoesNotExist()
                val weather = compose.onNodeWithTag("home_departure_weather").getUnclippedBoundsInRoot()
                assertTrue("Weather header must precede avatar at $width", weather.bottom <= avatar.top)
                val number = compose.onNodeWithTag("home_plan_value").getUnclippedBoundsInRoot()
                assertTrue("Hero number must not overlap the avatar at $width", number.right <= avatar.left)
                val action = compose.onNodeWithTag("home_start_run").getUnclippedBoundsInRoot()
                assertTrue("Departure conditions precede the run action", weather.bottom <= action.top)
                compose.onNodeWithTag("home_environment_score").assertExists()
                val temperature = compose.onNodeWithTag("home_weather_temperature").assertIsDisplayed().getUnclippedBoundsInRoot()
                assertTrue("The current temperature is inside the first fold above the avatar",
                    temperature.left >= weather.left && temperature.bottom <= avatar.top)
                if (width == 320) capture("home-weather-beside-320-fixture")
                if (width == 411) capture("home-departure-fresh-411-fixture")
            } else {
                compose.onNodeWithTag("home_avatar_conditions_row").assertDoesNotExist()
                compose.onNodeWithTag("home_avatar_conditions_stacked").assertExists()
                compose.onNodeWithTag("home_start_run").assertIsDisplayed()
                val action = compose.onNodeWithTag("home_start_run").getUnclippedBoundsInRoot()
                val weather = compose.onNodeWithTag("home_departure_weather").getUnclippedBoundsInRoot()
                assertTrue("Large text weather must follow the primary action", weather.top >= action.bottom)
                if (width == 320 && scale == 2f) capture("home-weather-stacked-320-font2-fixture")
            }
            compose.onNodeWithTag("home_weather_temperature").assertTextEquals("7°C")
            compose.onNodeWithTag("home_weather_wind").assertTextEquals("바람 7.2 m/s")
            compose.onNodeWithTag("home_weather_rain").assertTextEquals("1시간 강수 3.6 mm")
            compose.onNodeWithTag("home_header_temperature").assertDoesNotExist()
            compose.onNodeWithTag("home_attire_guidance").assertExists()
            compose.onNodeWithTag("home_weather_source").performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp)
            noTextOverflow("home weather $width / $scale")
        }
        compose.runOnIdle { assertEquals("Resizing must not request location again", 1, entries) }
    }

    @Test fun failedRefreshAndOldForecastKeepValuesWithoutFreshClothingAdvice() {
        val fresh = snapshot()
        val state = mutableStateOf(AppState(weather = RunningWeatherState(WeatherPhase.READY, fresh)))
        var refreshes = 0
        var runClicks = 0
        compose.setContent {
            RunmoniTheme {
                ViewportBox(Viewport(320, 1f)) {
                    HomeScreen(state.value, { runClicks++ }, {}, {}, onWeather = { refreshes++ })
                }
            }
        }
        compose.onNodeWithTag("home_attire_guidance").assertExists()
        compose.runOnIdle { state.value = state.value.copy(weather = RunningWeatherState(WeatherPhase.LOADING, fresh)) }
        compose.onNodeWithTag("home_attire_guidance").assertDoesNotExist()
        compose.onNodeWithTag("home_running_guidance").assertDoesNotExist()
        compose.onNodeWithTag("refresh_home_weather").assertIsDisplayed().assertIsNotEnabled()
        compose.runOnIdle { state.value = state.value.copy(weather = RunningWeatherState(WeatherPhase.UNAVAILABLE, fresh)) }
        compose.onNodeWithTag("home_weather_temperature").assertTextEquals("7°C")
        compose.onNodeWithTag("home_weather_status").assertExists()
        compose.onNodeWithTag("home_attire_guidance").assertDoesNotExist()
        compose.onNodeWithTag("home_running_guidance").assertDoesNotExist()
        compose.onNodeWithTag("refresh_home_weather").assertIsDisplayed().assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(1, refreshes) }
        compose.runOnIdle {
            state.value = state.value.copy(weather = RunningWeatherState(WeatherPhase.READY,
                fresh.copy(forecastAtMillis = fresh.forecastAtMillis - 2 * 60 * 60_000L)))
        }
        compose.onNodeWithTag("home_weather_forecast").assertTextContains("이전 정보", substring = true)
        compose.onNodeWithTag("refresh_home_weather").assertIsDisplayed().assertIsEnabled()
        compose.onNodeWithTag("home_attire_guidance").assertDoesNotExist()
        compose.onNodeWithTag("home_running_guidance").assertDoesNotExist()
        compose.onNodeWithTag("home_start_run").performScrollTo().assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(1, runClicks) }
    }

    @Test fun weatherShortcutShowsAndFocusesTheExistingForecastWithoutRefreshingIt() {
        val fresh = snapshot()
        val weather = mutableStateOf(RunningWeatherState(WeatherPhase.READY, fresh))
        val viewport = mutableStateOf(Viewport(390, 1f))
        val dark = mutableStateOf(false)
        var requests = 0
        var entries = 0
        compose.setContent { RunmoniTheme(darkTheme = dark.value) { ViewportBox(viewport.value) {
            Box(Modifier.height(520.dp)) {
                HomeScreen(AppState(weather = weather.value), {}, {}, {},
                    onWeather = { requests++ }, onWeatherEntry = { entries++ })
            }
        } } }
        val shortcut = compose.onNodeWithTag("home_open_weather_details")
        val heading = compose.onNodeWithTag("home_weather_details_heading")
        for ((case, theme, captureName) in listOf(
            Triple(Viewport(390, 1f), false, "home-weather-decision-390-light-fixture"),
            Triple(Viewport(390, 1f), true, "home-weather-decision-390-dark-fixture"),
            Triple(Viewport(320, 2f), false, "home-weather-decision-320-font2-fixture"),
        )) {
            compose.runOnIdle { viewport.value = case; dark.value = theme }
            compose.onNodeWithTag("home_date_time").performScrollTo()
            val run = compose.onNodeWithTag("home_start_run").assertIsDisplayed().assertHeightIsAtLeast(64.dp)
            val target = shortcut.assertIsDisplayed().assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
            assertTrue("The weather detail action follows the primary running action",
                target.getUnclippedBoundsInRoot().top >= run.getUnclippedBoundsInRoot().bottom)
            compose.waitUntil(30_000) {
                compose.onAllNodesWithTag("minimi_loading", useUnmergedTree = true).fetchSemanticsNodes().isEmpty()
            }
            capture(captureName)
            target.performClick()
            heading.assertIsDisplayed().assertIsFocused()
            compose.onNodeWithTag("home_weather_wind").assertIsDisplayed().assertTextEquals("바람 7.2 m/s")
            compose.onNodeWithTag("home_weather_rain").assertIsDisplayed().assertTextEquals("1시간 강수 3.6 mm")
        }
        compose.runOnIdle {
            viewport.value = Viewport(390, 1f)
            weather.value = RunningWeatherState(WeatherPhase.UNAVAILABLE, fresh)
        }
        compose.onNodeWithTag("home_date_time").performScrollTo()
        shortcut.assertIsDisplayed().performClick()
        heading.assertIsDisplayed()
        compose.onNodeWithTag("home_weather_forecast").assertIsDisplayed().assertTextContains("이전 정보", substring = true)
        compose.onNodeWithTag("home_running_guidance").assertDoesNotExist()
        compose.runOnIdle { assertEquals(0, requests); assertEquals(1, entries) }
    }

    @Test fun runTabUsesTrueSessionStatusOnHomeAndAllFiveTabsStayReachableInANarrowWindow() {
        val active = ActiveRun(id = "nav-active-run", phase = RunPhase.RUNNING, activeDurationMillis = 120_000L)
        val state = mutableStateOf(AppState(activeRun = active,
            runPersistence = RunPersistenceState(initialized = true)))
        val viewport = mutableStateOf(Viewport(390, 1f))
        val actions = RunmoniUiTest.FakeActions(state)
        compose.setContent { ViewportBox(viewport.value) { RunmoniApp(state.value, actions) } }

        val runTab = compose.onNodeWithTag("nav_run")
        val indicator = compose.onNodeWithTag("nav_run_indicator", useUnmergedTree = true)
        val homeTab = compose.onNodeWithTag("nav_home")
        homeTab.assertIsSelected()
        runTab.assertIsNotSelected().assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "기록 중"))
        indicator.assertIsDisplayed()
        compose.waitUntil(30_000) {
            compose.onAllNodesWithTag("minimi_loading", useUnmergedTree = true).fetchSemanticsNodes().isEmpty()
        }
        capture("home-recording-nav-390-fixture")

        compose.runOnIdle { state.value = state.value.copy(activeRun = active.copy(phase = RunPhase.PAUSED)) }
        runTab.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "일시정지 중"))
        indicator.assertIsDisplayed()
        capture("home-paused-nav-390-fixture")

        val profileTab = compose.onNodeWithTag("nav_me").performClick().assertIsSelected()
        compose.runOnIdle { viewport.value = Viewport(240, 2f) }
        val navigation = compose.onNodeWithTag("main_navigation").getUnclippedBoundsInRoot()
        val profile = profileTab.assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue("The selected tab stays fully reachable after narrowing", profile.left >= navigation.left &&
            profile.right <= navigation.right + 1.dp)
        homeTab.performScrollTo().performClick().assertIsSelected()
        val tags = listOf("nav_home", "nav_explore", "nav_run", "nav_crew", "nav_me")
        tags.zip(listOf("홈", "탐색", "러닝", "크루", "나")).forEach { (tag, title) ->
            compose.onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
                .assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp).assertTextEquals(title)
        }
        runTab.performScrollTo().assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "일시정지 중"))
        compose.runOnIdle { state.value = state.value.copy(runPersistence = RunPersistenceState(initialized = true, saving = true, finishing = true)) }
        runTab.assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.StateDescription))
        indicator.assertDoesNotExist()
        noTextOverflow("navigation at 240dp/200%")
    }
}
