package com.runmoni.app.ui

import android.view.KeyEvent
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiSelector
import com.runmoni.app.domain.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** Compares unclipped physical window positions, not just partially-visible semantics. */
internal fun assertClosetActionInsideSafeArea(compose: OfflineMapComposeRule, tag: String) {
    val target = compose.onNodeWithTag(tag).assertIsDisplayed().assertHeightIsAtLeast(48.dp).fetchSemanticsNode()
    val safe = compose.onNodeWithTag("closet_safe_content").fetchSemanticsNode()
    val list = compose.onNodeWithTag("closet_item_list").fetchSemanticsNode()
    val top = target.positionInWindow.y
    val bottom = top + target.size.height
    val safeBottom = safe.positionInWindow.y + safe.size.height
    val listTop = list.positionInWindow.y
    assertTrue("Full $tag must be below the fixed closet header: $top / $listTop", top + .5f >= listTop)
    assertTrue("Full $tag must remain inside safe content: $bottom / $safeBottom", bottom <= safeBottom + .5f)
    val decor = compose.activity.window.decorView
    val insets = ViewCompat.getRootWindowInsets(decor)
    assertNotNull("Actual Android window insets are required", insets)
    val bars = insets!!.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime())
    val navigationTop = decor.height - bars.bottom
    assertTrue("Full $tag must be above actual system navigation: $bottom / $navigationTop", bottom <= navigationTop + .5f)
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    File(context.cacheDir, "design-review").apply { mkdirs() }.resolve("closet-navigation-window-bounds.txt")
        .appendText("$tag topPx=$top bottomPx=$bottom safeBottomPx=$safeBottom systemNavigationTopPx=$navigationTop bottomInsetPx=${bars.bottom}\n")
}

class ClosetNavigationUiTest : RunmoniDesignTestBase() {
    @Test fun rootClosetRemovesMainNavigationAndBackRestoresTheSelectedHistoryPeriod() {
        val original = Profile(name = "옷장 검토", mileage = 777, avatar = AvatarStyle(top = 4, costume = 3),
            ownedItems = AvatarCatalogue.defaultOwned + setOf("top:4", "costume:3"))
        val state = mutableStateOf(AppState(profile = original))
        compose.setContent { RunmoniApp(state.value, RunmoniUiTest.FakeActions(state)) }
        compose.onNodeWithTag("nav_me").performClick()
        compose.onNodeWithTag("history_period_0").performScrollTo().performClick().assertIsSelected()
        compose.onNodeWithTag("open_closet").performScrollTo().performClick()
        for (key in listOf("home", "explore", "run", "crew", "me")) compose.onNodeWithTag("nav_$key").assertDoesNotExist()
        compose.onNodeWithTag("app_wordmark").assertDoesNotExist()
        compose.onNodeWithTag("settings_button").assertDoesNotExist()
        compose.onNodeWithTag("open_avatar_reference").assertDoesNotExist()
        compose.onNodeWithTag("closet_top_4").assertDoesNotExist()
        compose.onNodeWithTag("closet_costume_6").assertIsSelected()
        compose.runOnIdle { assertEquals(original, state.value.profile) }
        compose.onNodeWithTag("closet_close").performClick()
        compose.onNodeWithTag("nav_me").assertIsSelected()
        compose.onNodeWithTag("history_period_0").performScrollTo().assertIsSelected()
        compose.onNodeWithTag("open_closet").performScrollTo().performClick()
        compose.onNodeWithTag("closet_close").assertIsDisplayed()
        compose.runOnIdle {
            assertFalse(compose.activity.isFinishing)
            assertTrue("Closet back callback must be registered before actual key injection", compose.activity.onBackPressedDispatcher.hasEnabledCallbacks())
        }
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        // TCG can show a platform ANR late. Acknowledge only this exact system
        // dialog, record it, and require real app focus before native key input.
        val systemError = device.findObject(UiSelector().textMatches("System UI (isn't|isn’t) responding"))
        if (systemError.exists()) {
            val folder = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "design-review").apply { mkdirs() }
            device.takeScreenshot(File(folder, "native-back-system-ui-dialog.png"))
            assertTrue(device.findObject(UiSelector().text("Wait")).click())
            File(folder, "native-back-environment.txt").appendText("Acknowledged exact System UI not-responding dialog with Wait before key injection.\n")
        }
        compose.waitUntil(30_000) { compose.activity.hasWindowFocus() }
        assertTrue("Native Back requires app window focus", compose.activity.hasWindowFocus())
        File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "design-review").apply { mkdirs() }
            .resolve("native-back-focus.txt").writeText("appWindowFocusedBeforeNativeBack=true\n")
        assertTrue(device.pressKeyCode(KeyEvent.KEYCODE_BACK))
        compose.waitUntil(30_000) {
            assertFalse("Actual Back must keep the Activity alive", compose.activity.isFinishing)
            runCatching { compose.onAllNodesWithTag("nav_me").fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)
        }
        compose.onNodeWithTag("nav_me").assertIsSelected()
        compose.onNodeWithTag("history_period_0").performScrollTo().assertIsSelected()
        compose.runOnIdle { assertEquals(original, state.value.profile) }
    }

    @Test fun lastAvailableGogglesCanBeTouchedAboveSystemNavigation() {
        val original = Profile(mileage = 777)
        val state = mutableStateOf(AppState(profile = original))
        compose.setContent { RunmoniApp(state.value, RunmoniUiTest.FakeActions(state)) }
        compose.onNodeWithTag("nav_me").performClick()
        compose.onNodeWithTag("open_closet").performScrollTo().performClick()
        compose.onNodeWithTag("closet_animation").performClick()
        compose.onNodeWithTag("closet_slot_accessories").assertIsDisplayed().performClick()
        compose.onNodeWithTag("closet_item_list").performScrollToKey("eyewear:15")
        compose.onNodeWithTag("closet_eyewear_15").performScrollTo().assertIsEnabled()
        assertClosetActionInsideSafeArea(compose, "closet_eyewear_15")
        compose.onNodeWithTag("closet_eyewear_15").performClick().assertIsSelected()
        compose.runOnIdle {
            assertEquals(15, state.value.profile.avatar.eyewear)
            assertEquals(777, state.value.profile.mileage)
        }
    }
}

/** Uses the actual system window at320dp/fontScale2; no logical-only viewport override. */
class ClosetNavigationNativeUiTest : RunmoniDesignTestBase() {
    @Test fun largeSystemTextKeepsTheLastGogglesAboveSystemNavigation() {
        val config = InstrumentationRegistry.getInstrumentation().targetContext.resources.configuration
        assertTrue("Requires actual system fontScale2", config.fontScale >= 1.9f)
        assertTrue("Requires actual320dp Android window", config.screenWidthDp in 315..325)
        val state = mutableStateOf(AppState(profile = Profile(mileage = 777)))
        compose.setContent { RunmoniApp(state.value, RunmoniUiTest.FakeActions(state)) }
        compose.onNodeWithTag("nav_me").performClick()
        compose.onNodeWithTag("open_closet").performScrollTo().performClick()
        compose.onNodeWithTag("closet_animation").performClick()
        compose.onNodeWithTag("closet_slot_accessories").assertIsDisplayed().performClick()
        compose.onNodeWithTag("closet_item_list").performScrollToKey("eyewear:15")
        compose.onNodeWithTag("closet_eyewear_15").performScrollTo().assertIsEnabled()
        assertClosetActionInsideSafeArea(compose, "closet_eyewear_15")
        compose.onNodeWithTag("closet_eyewear_15").performClick().assertIsSelected()
        compose.runOnIdle {
            assertEquals(15, state.value.profile.avatar.eyewear)
            assertEquals(777, state.value.profile.mileage)
        }
    }
}

class ClosetLooksUiTest : RunmoniDesignTestBase() {
    @Test fun favoritesSavedLooksShuffleAndComparisonRespectTheOriginalInventory() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = context.getSharedPreferences("closet_library", android.content.Context.MODE_PRIVATE)
        val studioPrefs = com.runmoni.app.data.TrainingJournal(context).prefs
        val originalStudio = studioPrefs.look()
        val studio = StudioLook(scene = 2, pet = 1, gear = com.runmoni.app.avatar.RaceFinish(4, "007", 1))
        val saved = prefs.getString("looks", null)
        val favorites = prefs.getStringSet("favorites", null)?.toSet()
        val avatar = AvatarStyle(costume = 25, headwear = 10, eyewear = 8, hair = 3)
        val look = ClosetLook(avatar, studio)
        val original = Profile(avatar = avatar, mileage = 888, ownedItems = AvatarCatalogue.defaultOwned + "hair:3")
        val state = mutableStateOf(AppState(profile = original))
        val actions = RunmoniUiTest.FakeActions(state)
        fun node(tag: String) = compose.onNodeWithTag("closet_$tag")
        try {
            prefs.edit().remove("looks").remove("favorites").apply()
            studioPrefs.saveLook(studio)
            compose.setContent { RunmoniTheme { ClosetDialog(state.value.profile, actions) {} } }
            node("animation").performClick()
            node("item_list").performScrollToKey("costume:25")
            node("favorite_costume:25").performClick()
            node("favorite_costume:25").assertIsOn()
            node("library").performClick()
            node("save_look").performClick()
            node("look_${look.key}").performClick()
            compose.runOnIdle {
                val restored = ClosetLibrary(context)
                assertEquals(setOf("costume:25"), restored.favorites)
                assertEquals(listOf(look), restored.looks)
            }
            node("shuffle").performClick()
            node("compare").performClick()
            node("restore").performClick()
            compose.runOnIdle { assertEquals(avatar, state.value.profile.avatar) }
            node("shuffle").performClick()
            compose.runOnIdle {
                assertNotEquals(avatar.costume, state.value.profile.avatar.costume)
                assertEquals(0, studioPrefs.look().gear.edition)
                studioPrefs.saveLook(StudioLook())
            }
            node("library").performClick()
            node("look_${look.key}").performClick()
            compose.runOnIdle {
                assertEquals(avatar, state.value.profile.avatar)
                assertEquals(studio, studioPrefs.look())
                assertEquals(888, state.value.profile.mileage)
                assertTrue(state.value.profile.ownedItems.containsAll(original.ownedItems))
                assertTrue(actions.purchases.isEmpty())
            }
        } finally {
            studioPrefs.saveLook(originalStudio)
            prefs.edit().putString("looks", saved).putStringSet("favorites", favorites).apply()
        }
    }
}
