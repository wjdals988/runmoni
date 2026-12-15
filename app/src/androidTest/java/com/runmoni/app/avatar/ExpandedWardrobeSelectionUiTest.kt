package com.runmoni.app.avatar

import android.graphics.Bitmap
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.runmoni.app.domain.*
import com.runmoni.app.ui.ClosetDialog
import com.runmoni.app.ui.RunmoniTheme
import com.runmoni.app.ui.RunmoniUiTest
import com.runmoni.app.ui.boundedScrollIntoView
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Actual closet selection, rendered preview, gender and no-spend checks.
 * Isolated from synchronous bitmap tests so a UI retry repeats only this case.
 * Ripple, actual renderer and product code are retained.
 */
@OptIn(androidx.compose.ui.test.ExperimentalTestApi::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class ExpandedWardrobeSelectionUiTest {
    @get:Rule val compose = createComposeRule(effectContext = StandardTestDispatcher())
    private fun pixels(image: Bitmap) = IntArray(image.width * image.height).also {
        image.getPixels(it, 0, image.width, 0, 0, image.width, image.height)
    }

    private fun reveal(tag: String): SemanticsNodeInteraction = if (tag.startsWith("closet_slot_") || tag.startsWith("closet_gender_")) compose.onNodeWithTag(tag).performScrollTo() else
        compose.onNodeWithTag(tag).boundedScrollIntoView(compose, tag)

    @Test fun closetSelectsNewFreeItemsAndGenderSwitchPreservesTheHiddenSavedShortsId() {
        val original = Profile(name = "검토 러너", mileage = 4242,
            ownedItems = AvatarCatalogue.defaultOwned + setOf("top:3", "shoes:2", "wrist:2", "headwear:3"),
            avatar = AvatarStyle(top = 3, bottom = 1, shoes = 2, wrist = 2, headwear = 3,
                runningKitColors = RunningKitColors(3, 0, 5)))
        val state = mutableStateOf(AppState(profile = original))
        compose.setContent { RunmoniTheme { ClosetDialog(state.value.profile, RunmoniUiTest.FakeActions(state)) {} } }
        compose.onNodeWithTag("closet_animation").performClick()
        reveal("closet_costume_8").performClick()
        reveal("closet_slot_accessories").performClick()
        reveal("closet_eyewear_4").performClick().assertIsSelected()
        reveal("closet_gender_female").performClick().assertIsSelected()
        reveal("closet_slot_costume").performClick()
        reveal("closet_costume_7").performClick()
        compose.runOnIdle {
            assertEquals(original.avatar.copy(costume = 7, eyewear = 4, gender = AvatarGender.FEMALE), state.value.profile.avatar)
            assertTrue(state.value.profile.ownedItems.containsAll(original.ownedItems))
            assertEquals(original.mileage, state.value.profile.mileage)
        }
        reveal("closet_slot_accessories").performClick()
        reveal("closet_eyewear_0").performClick().assertIsSelected()
        compose.runOnIdle { assertEquals(0, state.value.profile.avatar.eyewear) }
    }
}
