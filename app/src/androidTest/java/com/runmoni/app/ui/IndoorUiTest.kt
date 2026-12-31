package com.runmoni.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.runmoni.app.data.*
import com.runmoni.app.domain.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class IndoorUiTest : RunmoniDesignTestBase() {
    @Test fun bundledOcrReadsConsoleWithoutNetwork() = runBlocking {
        val image = Bitmap.createBitmap(1120,540,Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image)
        canvas.drawColor(android.graphics.Color.WHITE)
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 72f }
        listOf("TIME   30:24","DISTANCE   5.12","CALORIES   342").forEachIndexed { index, line ->
            canvas.drawText(line,60f,120f + index * 160,ink)
        }
        val result = TreadmillReader.recognize(image)
        assertEquals(result.toString(),"00:30:24",result.time)
        assertEquals(result.toString(),"5.12",result.distance)
        assertEquals(result.toString(),"342",result.calories)
    }

    @Test fun timerPersistsAndBlocksConcurrentRecorder() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context,RunDatabase::class.java).build()
        val repo = RunRepository(db,credit = { _,_ -> })
        try {
            assertTrue(repo.indoor(IndoorCommand.Start(null,RunIntervalPlan.Default),3))
            val timer = repo.indoorTimer.value!!
            assertTrue(runCatching { repo.begin() }.isFailure)
            assertTrue(repo.indoor(IndoorCommand.Toggle(timer),3))
            assertFalse(repo.indoor(IndoorCommand.Toggle(timer),3))
            val paused = repo.indoorTimer.value!!
            val entry = IndoorCommand.Save(timer.id,paused,System.currentTimeMillis(),1800000,5000.0,IndoorMetrics(IndoorSource.PHOTO,320))
            assertTrue(repo.indoor(entry,3))
            assertFalse(repo.indoor(entry,3))
            val saved = repo.record(timer.id)!!
            assertEquals(entry.metrics,saved.indoor)
            assertTrue(saved.points.isEmpty())
            assertEquals(RunIntervalPlan.Default,saved.interval)
            assertNull(db.cloudBackups().origin(timer.id))
        } finally { repo.close(); db.close() }
    }

    @Test fun rebootRestoresOnlyConfirmedIndoorTimeAndLeavesTimerPaused() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context,RunDatabase::class.java).build()
        try {
            val first = RunRepository(db, credit = { _, _ -> }, currentBoot = { 3 })
            try {
                assertTrue(first.indoor(IndoorCommand.Start(null,null),3))
                val timer = first.indoorTimer.value!!
                first.checkpointIndoor(timer, requireNotNull(timer.since) + 30_000)
                assertEquals(timer, first.indoorTimer.value)
            } finally { first.close() }
            val next = RunRepository(db, credit = { _, _ -> }, currentBoot = { 4 })
            try {
                withTimeout(10_000) { while (!next.persistence.value.initialized) delay(20) }
                val restored = next.indoorTimer.value!!
                assertNull(restored.since)
                assertEquals(30_000L, restored.accumulated)
                assertTrue(next.indoor(IndoorCommand.Toggle(restored),4))
                assertNotNull(next.indoorTimer.value!!.since)
                assertEquals(4, next.indoorTimer.value!!.boot)
            } finally { next.close() }
        } finally { db.close() }
    }

    @Test fun manualEntryAndPhotoFallback() {
        val state = mutableStateOf(AppState(runPersistence = RunPersistenceState(initialized = true)))
        var saved: IndoorCommand.Save? = null
        val actions = object : AppActions by RunmoniUiTest.FakeActions(state) {
            override suspend fun indoor(command: IndoorCommand): Boolean {
                saved = command as IndoorCommand.Save
                return true
            }
        }
        compose.setContent { RunmoniApp(state.value,actions) }
        fun node(tag: String) = compose.onNodeWithTag(tag)
        node("nav_run").performClick()
        node("run_env_1").performClick()
        node("indoor_start").assertIsEnabled()
        captureDevice("260-indoor")
        node("indoor_photo").performScrollTo().performClick()
        node("indoor_gallery").assertExists()
        node("indoor_camera").assertExists()
        node("indoor_save").assertIsNotEnabled()
        compose.onNodeWithContentDescription("닫기").performClick()
        node("indoor_manual").performScrollTo().performClick()
        node("indoor_time").performTextReplacement("3024")
        node("indoor_distance").performTextReplacement("5.12")
        node("indoor_save").assertIsEnabled().performClick()
        compose.runOnIdle {
            assertEquals(1824000L,saved!!.millis)
            assertEquals(5120.0,saved!!.meters,0.01)
        }
    }
}
