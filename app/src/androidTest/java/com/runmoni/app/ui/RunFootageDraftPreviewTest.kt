package com.runmoni.app.ui

import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.SystemClock
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.runmoni.app.domain.AvatarStyle
import com.runmoni.app.domain.RunRecord
import com.runmoni.app.domain.RunVideoMode
import com.runmoni.app.sharing.FootagePlacement
import com.runmoni.app.sharing.inspectRunVideoInput
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** The video comes from a FileProvider URI and is actually decoded before export. */
class RunFootageDraftPreviewTest : RunmoniDesignTestBase() {
    private val instrument = InstrumentationRegistry.getInstrumentation()
    private val app = instrument.targetContext
    private val timestamp = 1_780_000_000_000L
    private val record = RunRecord("draft-preview-fixture", timestamp, timestamp + 1_635_000,
        distanceMeters = 5_000.0, activeDurationMillis = 1_635_000)
    private val avatar = AvatarStyle(top = 1)

    @Test fun rotatedContentShowsTheSelectedSceneAndBothOverlayPositionsBeforeEncoding() {
        val directory = File(app.cacheDir, "exports").apply { mkdirs() }
        val source = File.createTempFile("run-video-draft-", ".mp4", directory)
        try {
            instrument.context.assets.open("run-video-source.mp4").use { input ->
                source.outputStream().use { output -> input.copyTo(output) }
            }
            val uri = contentUri(source)
            val info = inspectRunVideoInput(app, uri)
            assertEquals(3f / 4, info.outputAspect, .001f)
            assertEquals(4_000L, info.durationMs)
            val start = mutableStateOf(1_350L)
            val side = mutableStateOf(true)
            compose.setContent { RunmoniTheme { ViewportBox(Viewport(390, 1f)) {
                Column(Modifier.fillMaxWidth().padding(20.dp)) {
                    Text("촬영 영상 미리보기", style = MaterialTheme.typography.titleLarge)
                    Text("회전 검수 영상", style = MaterialTheme.typography.bodyMedium)
                    FootageDraftPreview(uri, info.outputAspect, start.value, side.value, record, avatar)
                }
            } } }

            awaitFrame("green scene, right Minimi and left metrics") { frame ->
                isGreen(frame.pixelAt(.51f, .025f)) && looksComposited(frame, right = true)
            }
            val bounds = draftFrame().fetchSemanticsNode().boundsInRoot
            assertEquals(info.outputAspect, bounds.width / bounds.height, .02f)
            capture("video-footage-draft-synthetic-green-right")

            compose.runOnIdle { side.value = false }
            awaitFrame("same green scene, left Minimi and right metrics") { frame ->
                isGreen(frame.pixelAt(.51f, .025f)) && looksComposited(frame, right = false)
            }
            compose.runOnIdle { start.value = 3_250L }
            awaitFrame("new yellow scene at 3.250s, same left Minimi and right metrics") { frame ->
                isYellow(frame.pixelAt(.51f, .025f)) && looksComposited(frame, right = false)
            }
            capture("video-footage-draft-synthetic-yellow-left")
        } finally { source.delete() }
    }

    @Test fun reviewCheckpointsPreserveIndependentDragPositions() {
        val source = File.createTempFile("review-", ".mp4", File(app.cacheDir, "exports").apply { mkdirs() })
        try {
            instrument.context.assets.open("run-video-source.mp4").use { input ->
                source.outputStream().use { output -> input.copyTo(output) }
            }
            val uri = contentUri(source)
            val layout = mutableStateOf(FootagePlacement.preset(true))
            compose.setContent { RunmoniTheme { ViewportBox(Viewport(390, 1f)) {
                FootageDraftPreview(uri, .75f, 1350L, true, record, avatar, 100, 2200L,
                    layout.value) { layout.value = it }
            } } }
            awaitFrame("green start") { isGreen(it.pixelAt(.51f, .025f)) }
            compose.onNodeWithTag("video_drag_METRICS").performTouchInput {
                swipe(center, center.copy(y = center.y + height))
            }
            val afterMetrics = compose.runOnIdle { layout.value }
            assertTrue(afterMetrics.metrics.y > 0)
            assertEquals(1f, afterMetrics.runner.y, 0f)
            compose.onNodeWithTag("video_drag_RUNNER").performTouchInput {
                swipe(center, center.copy(y = center.y - height))
            }
            val afterBoth = compose.runOnIdle { layout.value }
            assertTrue(afterBoth.runner.y < 1)
            assertEquals(afterMetrics.metrics, afterBoth.metrics)
            compose.onNodeWithTag("video_check_1").performClick().assertIsSelected()
            compose.onNodeWithTag("video_check_2").performClick().assertIsSelected()
            awaitFrame("yellow end") { isYellow(it.pixelAt(.51f, .025f)) }
            compose.runOnIdle { assertEquals(afterBoth, layout.value) }
        } finally { source.delete() }
    }

    @Test fun optionalPublicOutdoorClipShowsTheDraftBeforeEncoding() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("demoFootage") == "true")
        val file = File(app.cacheDir, "exports/filming-source.mp4")
        assertTrue("Install the credited Nesnad QA sample before enabling demoFootage", file.isFile)
        val uri = contentUri(file)
        val info = inspectRunVideoInput(app, uri)
        assertEquals(16f / 9, info.outputAspect, .001f)
        val mode = mutableStateOf(RunVideoMode.FOOTAGE)
        val trim = mutableStateOf(VideoTrim(info.durationMs).startAt(750))
        val overlayRight = mutableStateOf(true)
        val accepted = mutableStateOf(false)
        compose.setContent { RunmoniTheme { ViewportBox(Viewport(390, 1f)) {
            RunVideoEditorUi(mode = mode.value, routeEvaluated = true, routeAvailable = false, routeAccepted = false,
                trim = trim.value, sourceLoading = false, sourceAccepted = accepted.value, overlayRight = overlayRight.value,
                recordAvailable = true, canRender = accepted.value, output = null, operation = null, progress = 0f,
                error = null, message = null, onMode = { mode.value = it }, onRouteAccept = {}, onPickVideo = {},
                onTrim = { trim.value = it }, onSourceAccept = { accepted.value = it }, onOverlay = { overlayRight.value = it },
                onRender = {}, onCancel = {}, onSave = {}, onShare = {}, onBack = {},
                draftPreview = { FootageDraftPreview(uri, info.outputAspect, trim.value.startMs, overlayRight.value, record, avatar) })
        } } }

        val render = compose.onNodeWithTag("run_video_render")
        val left = compose.onNodeWithTag("run_video_overlay_left")
        val right = compose.onNodeWithTag("run_video_overlay_right")
        compose.onNodeWithTag("run_video_mode_footage").assertIsSelected()
        render.assertIsDisplayed().assertIsNotEnabled()
        compose.onNodeWithTag("run_video_footage_consent").performScrollTo().assertIsOff().performClick().assertIsOn()
        right.performScrollTo().assertIsSelected()
        left.performClick().assertIsSelected()
        compose.waitUntil(60_000) {
            compose.onAllNodesWithTag("run_video_draft_frame", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() ||
                compose.onAllNodesWithTag("run_video_draft_unavailable", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("run_video_draft_unavailable", useUnmergedTree = true).assertDoesNotExist()
        draftFrame().performScrollTo()
        awaitFrame("riverside recording before export") { true }
        draftFrame().assertContentDescriptionEquals("오른쪽 위 러닝 기록, 왼쪽 아래 미니미")
        val bounds = draftFrame().fetchSemanticsNode().boundsInRoot
        assertEquals(info.outputAspect, bounds.width / bounds.height, .02f)
        val visible = compose.onNodeWithTag("run_video_scroll").getUnclippedBoundsInRoot()
        for (element in listOf(draftFrame(), left, right)) {
            val item = element.assertIsDisplayed().getUnclippedBoundsInRoot()
            assertTrue("Draft preview and side controls must fit together",
                item.top >= visible.top - 1.dp && item.bottom <= visible.bottom + 1.dp)
        }
        render.assertIsDisplayed().assertIsEnabled().assertHeightIsAtLeast(48.dp)
        capture("video-footage-draft-actual-390")
    }

    private fun contentUri(file: File): Uri = FileProvider.getUriForFile(app, "${app.packageName}.files", file).also {
        assertEquals("content", it.scheme)
    }

    private fun draftFrame() = compose.onNodeWithTag("run_video_draft_frame", useUnmergedTree = true)

    private fun awaitFrame(description: String, condition: (Bitmap) -> Boolean) {
        val unavailable = compose.onNodeWithTag("run_video_draft_unavailable", useUnmergedTree = true)
        var nextSampleAt = 0L
        compose.waitUntil(60_000) {
            if (compose.onAllNodesWithTag("run_video_draft_unavailable", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
                return@waitUntil true
            if (compose.onAllNodesWithTag("run_video_draft_frame", useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
                return@waitUntil false
            val now = SystemClock.elapsedRealtime()
            if (now < nextSampleAt) return@waitUntil false
            nextSampleAt = now + 160
            val bitmap = draftFrame().captureToImage().asAndroidBitmap()
            try { condition(bitmap) } finally { bitmap.recycle() }
        }
        unavailable.assertDoesNotExist()
        val frame = draftFrame().assertIsDisplayed().captureToImage().asAndroidBitmap()
        try {
            assertTrue("The visible source and overlays should match $description", condition(frame))
        } finally { frame.recycle() }
    }

    private fun looksComposited(frame: Bitmap, right: Boolean): Boolean {
        val joint = if (right) .71f else .055f
        val unused = if (right) .055f else .71f
        val stats = if (right) .08f else .59f
        return isBlue(frame.pixelAt(.50f, .96f)) &&
            count(frame, joint, .70f, joint + .235f, .95f, ::isWarm) >= 16 &&
            count(frame, unused, .70f, unused + .235f, .95f, ::isWarm) == 0 &&
            count(frame, stats, .08f, stats + .31f, .151f, ::isLime) >= 16
    }

    private fun count(frame: Bitmap, left: Float, top: Float, right: Float, bottom: Float, matches: (Int) -> Boolean): Int {
        var found = 0
        for (y in (frame.height * top).toInt() until (frame.height * bottom).toInt() step 2) {
            for (x in (frame.width * left).toInt() until (frame.width * right).toInt() step 2) {
                if (matches(frame.getPixel(x, y))) found++
            }
        }
        return found
    }

    private fun Bitmap.pixelAt(x: Float, y: Float): Int = getPixel((width * x).toInt(), (height * y).toInt())
    private fun isGreen(color: Int) = Color.green(color) > 125 && Color.green(color) > Color.red(color) + 35 &&
        Color.green(color) > Color.blue(color) + 35
    private fun isYellow(color: Int) = Color.red(color) > 145 && Color.green(color) > 145 && Color.blue(color) < 90
    private fun isBlue(color: Int) = Color.blue(color) > 135 && Color.blue(color) > Color.red(color) + 50
    private fun isWarm(color: Int) = Color.red(color) > 140 && Color.red(color) > Color.green(color) + 14 &&
        Color.green(color) > Color.blue(color) + 15
    private fun isLime(color: Int) = Color.red(color) > 145 && Color.green(color) > 160 && Color.blue(color) in 90..188 &&
        Color.green(color) > Color.blue(color) + 30
}
