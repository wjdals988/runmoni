package com.runmoni.app.ui

import android.graphics.*
import androidx.compose.ui.test.*
import androidx.test.platform.app.InstrumentationRegistry
import com.runmoni.app.avatar.*
import com.runmoni.app.domain.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class Wardrobe39UiTest : RunmoniDesignTestBase() {
    @Test fun styleAndCollectionControlsRemainReachable() {
        compose.setContent { RunmoniTheme(true) {
            RunnerStudio(AvatarStyle(gender=AvatarGender.FEMALE),0.0) {}
        } }
        fun choose(tag:String) = compose.onNodeWithTag(tag).performScrollTo().performClick()
        choose("studio_tab_4")
        choose("club_1")
        compose.onNodeWithTag("club_1").assertIsSelected()
        choose("studio_tab_5")
        choose("fit_shape_0")
        choose("fit_hair_3")
        choose("fit_gear_2")
        compose.onNodeWithTag("fit_shape_0").assertIsSelected()
        compose.onNodeWithTag("studio_apply").assertIsDisplayed()
    }

    @Test fun renderBothBodiesWithClubKitsAndAccessories() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val renderer = RunnerArtwork(context.assets)
        val sheet = Bitmap.createBitmap(2048,1536,Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        canvas.drawColor(Color.WHITE)
        for ((row,gender) in AvatarGender.entries.withIndex()) {
            val avatar = AvatarStyle(gender=gender)
            val ref = renderer.draw(avatar,4)
            for (kit in ClubKit.entries) {
                val gear = RaceFinish(collection=kit.id,hair=kit.ordinal%4+1,accessories=7)
                val bitmap = renderer.draw(avatar,4,gear)
                assertFalse(ref.sameAs(bitmap))
                canvas.drawBitmap(bitmap,(kit.ordinal%8)*256f,(2*row+kit.ordinal/8)*384f,null)
                bitmap.recycle()
            }
            for (i in 1..4) assertFalse(ref.sameAs(renderer.draw(avatar,4,RaceFinish(hair=i))))
            for (i in listOf(1,2,4)) assertFalse(ref.sameAs(renderer.draw(avatar,4,RaceFinish(accessories=i))))
            ref.recycle()
        }
        val directory = File(context.cacheDir,"design-review").apply { mkdirs() }
        File(directory,"club-catalogue.png").outputStream().use {
            assertTrue(sheet.compress(Bitmap.CompressFormat.PNG,100,it))
        }
        sheet.recycle()
    }
}
