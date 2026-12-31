package com.runmoni.app.ui

import androidx.compose.foundation.layout.size
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import kotlinx.coroutines.test.StandardTestDispatcher
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import com.runmoni.app.avatar.AvatarArtwork
import com.runmoni.app.domain.*
import org.junit.Assert.*
import org.junit.Test


@OptIn(androidx.compose.ui.test.ExperimentalTestApi::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class ConsumerClosetTestRail : RunmoniDesignTestBase(
    OfflineMapComposeRule(createAndroidComposeRule<ComponentActivity>(effectContext = StandardTestDispatcher())),
) {
    @Test fun completeSetsKeepExistingItems() {
        val avatar = AvatarStyle(top = 12, hair = 3, gender = AvatarGender.FEMALE)
        val state = mutableStateOf(AppState(profile = Profile(avatar = avatar, ownedItems = setOf("hair:3"))))
        val actions = RunmoniUiTest.FakeActions(state)
        compose.setContent { ViewportBox(Viewport(411, 1f)) {
            RunmoniTheme { ClosetDialog(state.value.profile, actions) {} }
        } }
        compose.onNodeWithTag("closet_animation").performClick()
        compose.onNodeWithTag("closet_slot_top").assertDoesNotExist()
        compose.onNodeWithTag("closet_costume_7").assertIsSelected()
        fun bounds(id: Int) = compose.onNodeWithTag("closet_costume_$id").getUnclippedBoundsInRoot()
        assertEquals(bounds(6).top, bounds(8).top)
        assertEquals(bounds(6).left, bounds(7).left)
        assertTrue(bounds(6).right < bounds(8).left)
        assertTrue(bounds(7).top > bounds(6).bottom)
        for (kit in listOf(RunningSet.RACE, RunningSet.NIGHT, RunningSet.TRAIL, RunningSet.WINTER, RunningSet.WEDDING, RunningSet.BEACH)) {
            compose.onNodeWithTag("closet_item_list").performScrollToKey("costume:${kit.costume}")
            compose.mainClock.advanceTimeByFrame()
            compose.onNodeWithTag("closet_costume_${kit.costume}").boundedScrollIntoView(compose)
                .performClick().assertIsSelected()
            compose.runOnIdle {
                assertEquals(avatar.copy(costume = kit.costume), state.value.profile.avatar)
                assertTrue("hair:3" in state.value.profile.ownedItems)
            }
        }
        fun waitForPreviews() = compose.waitUntil(90_000) {
            compose.onAllNodes(hasTestTag("minimi_loading"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty()
        }
        waitForPreviews()
        capture("complete-sets")
        compose.onNodeWithTag("closet_slot_accessories").performClick()
        compose.onNodeWithTag("closet_eyewear_1").boundedScrollIntoView(compose).performClick().assertIsSelected()
        waitForPreviews()
        capture("complete-goggles")
        compose.onNodeWithTag("closet_slot_headwear").performClick()
        compose.onNodeWithTag("closet_headwear_1").boundedScrollIntoView(compose).performClick().assertIsSelected()
        compose.runOnIdle { assertEquals(avatar.copy(costume = 23, eyewear = 1, headwear = 1), state.value.profile.avatar) }
        waitForPreviews()
        capture("complete-headwear")
        compose.onNodeWithTag("closet_headwear_0").boundedScrollIntoView(compose).performClick().assertIsSelected()
        compose.onNodeWithTag("closet_slot_costume").performClick()
        compose.onNodeWithTag("closet_costume_23").assertIsDisplayed().assertIsSelected()
        compose.onNodeWithTag("closet_item_list").performScrollToKey("costume:8")
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithTag("closet_costume_8").boundedScrollIntoView(compose).performClick()
        compose.runOnIdle { assertEquals(avatar.copy(costume = 8, eyewear = 1, headwear = 0), state.value.profile.avatar) }
        compose.onNodeWithTag("closet_slot_accessories").performClick()
        compose.onNodeWithTag("closet_eyewear_0").boundedScrollIntoView(compose).performClick()
        compose.runOnIdle { assertEquals(avatar.copy(costume = 8, headwear = 0), state.value.profile.avatar) }
    }
}
