package com.runmoni.app.avatar

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.test.core.app.ApplicationProvider
import com.runmoni.app.domain.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class Stride39Test {
    private val app = ApplicationProvider.getApplicationContext<Context>()
    private val art = ApprovedAvatarRenderer(app)
    private val dir = File(app.cacheDir, "design-review").apply { mkdirs() }

    private fun capture(name:String, sheet:Bitmap) {
        File(dir, "$name.png").outputStream().use {
            assertTrue(sheet.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }

    @Test fun shoulderAndLandingAcrossBothBuilds() {
        val sheet = Bitmap.createBitmap(5*256,3*384,Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        canvas.drawColor(0xfff8f6f3.toInt())
        val poses = listOf(0,9,18,24,36)
        for (row in 0..2) for ((column, frame) in poses.withIndex()) {
            val style = AvatarStyle(gender = if (row == 0) AvatarGender.MALE else AvatarGender.FEMALE,
                costume = RunningSet.RACE.costume)
            val bmp = art.renderStride(frame, style, RaceFinish(slim = row != 1))
            if (row == 2) {
                val baseline = art.renderStride(frame, style, RaceFinish(slim = false))
                // A different silhouette below the chin must not reshape the face or hair.
                assertFalse(baseline.sameAs(bmp))
                val a = Bitmap.createBitmap(baseline,0,0,256,160)
                val b = Bitmap.createBitmap(bmp,0,0,256,160)
                assertTrue("Face changed at pose $frame", a.sameAs(b))
            }
            canvas.drawBitmap(bmp, 256f*column, 384f*row, null)
        }
        capture("stride-39",sheet)
    }

    @Test fun shoulderAndWaistAcrossGarments() {
        val outfits = listOf(RunningSet.NIGHT, RunningSet.TRAIL, RunningSet.SPRING,
            RunningSet.SUMMER, RunningSet.WEDDING, RunningSet.BEACH)
        val sheet = Bitmap.createBitmap(6*256, outfits.size*384, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        canvas.drawColor(0xfff8f6f3.toInt())
        val line = IntArray(256)
        for ((row, outfit) in outfits.withIndex()) for (gender in AvatarGender.entries) {
            val style = AvatarStyle(gender = gender, costume = outfit.costume)
            for ((key, frame) in listOf(0,15,24).withIndex()) {
                val bmp = art.renderStride(frame, style)
                for (y in 180..295 step 2) {
                    bmp.getPixels(line,0,256,0,y,256,1)
                    assertTrue("Gap $outfit/$gender/$frame at $y", line.count { it ushr 24 >= 128 } >= 15)
                }
                canvas.drawBitmap(bmp, (3*gender.spriteRow + key)*256f, row*384f, null)
            }
        }
        capture("kit-motion-39", sheet)
    }

    @Test fun idleShoeCheckAndBlinkHaveNoDetachedRows() {
        val sheet = Bitmap.createBitmap(4*256,2*384,Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        canvas.drawColor(0xfff8f6f3.toInt())
        val line = IntArray(256)
        for (gender in AvatarGender.entries) {
            val style = AvatarStyle(gender = gender, costume = RunningSet.RACE.costume)
            for ((index, frame) in listOf(0,8,18,22).withIndex()) {
                val bmp = art.renderStride(frame, style, RaceFinish(idle = 1))
                for (y in 160..330) {
                    bmp.getPixels(line,0,256,0,y,256,1)
                    assertTrue("Detached $gender/$frame at $y", line.any { (it ushr 24) > 128 })
                }
                canvas.drawBitmap(bmp,index*256f,gender.spriteRow*384f,null)
            }
        }
        capture("idle-39",sheet)
    }
}
