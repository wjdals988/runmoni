package com.runmoni.app.ui

import android.content.ContentUris
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.test.platform.app.InstrumentationRegistry
import com.runmoni.app.domain.*
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RunVideoUiTest : RunmoniDesignTestBase() {
    private fun action(tag: String, scroll: Boolean = false): SemanticsNodeInteraction {
        val node = compose.onNodeWithTag(tag)
        if (scroll) node.performScrollTo()
        return node.assertIsDisplayed().assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
    }

    @Test fun protectedRadiusAndFinishLookFollowFormatButDisablingPrivacyDoesNot() {
        val points = (0..40).map { TrackPoint(it, 37.0, 127.0 + it*.001, 4f, 1000L + it * 20_000L) }
        val record = RunRecord("cross-format",1000L,801000L,3540.0,800000L,800000L,points,
            finishLook = AvatarStyle(gender = AvatarGender.FEMALE))
        val video = mutableStateOf(false)
        compose.setContent {
            RunmoniTheme {
                ViewportBox(Viewport(390,1f)) {
                    val session = rememberShareSession(record)
                    if (video.value) RunVideoScreen(record, AvatarStyle(), true, authorize = { true },
                        onOpenPhoto = { video.value = false }, session = session, onBack = {})
                    else RunShareScreen(record, AvatarStyle(), "러너", true, authorize = { true },
                        onOpenVideo = { video.value = true }, session = session, onBack = {})
                }
            }
        }
        compose.waitUntil(60_000) {
            compose.onAllNodes(hasTestTag("run_share_route") and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onAllNodesWithTag("privacy_1000").assertCountEquals(0)
        action("run_share_route", true).assertIsOff().performClick()
        compose.waitUntil(30_000) { compose.onAllNodesWithTag("privacy_1000").fetchSemanticsNodes().isNotEmpty() }
        action("privacy_1000",true).performClick()
        action("finish_look",true).assertIsSelected()
        action("current_look",true).performClick()
        action("make_video_from_image").performClick()
        compose.waitUntil(30_000) { compose.onAllNodes(hasTestTag("run_video_mode_course") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        action("run_video_mode_course",true).performClick()
        action("privacy_1000",true).assertIsSelected()
        action("current_look",true).assertIsSelected()
        action("privacy_0",true).performClick()
        action("share_photo_tab").performClick()
        compose.waitUntil(60_000) {
            compose.onAllNodes(hasTestTag("run_share_route") and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onAllNodesWithTag("privacy_1000").assertCountEquals(0)
        action("run_share_route", true).assertIsOff().performClick()
        compose.waitUntil(30_000) { compose.onAllNodesWithTag("privacy_1000").fetchSemanticsNodes().isNotEmpty() }
        action("privacy_1000",true).assertIsSelected()
    }

    @Test fun courseModeForgettingUnprotectedChoice() {
        val points = (0..40).map { TrackPoint(it, 37.0, 127.0 + it*.001, 4f, 1000L + it * 20_000L) }
        val record = RunRecord("mode",1000L,801000L,3540.0,800000L,800000L,points)
        compose.setContent {
            RunmoniTheme { ViewportBox(Viewport(390,1f)) {
                RunVideoScreen(record, AvatarStyle(), true, authorize = { true }, onBack = {})
            } }
        }
        fun course() {
            compose.waitUntil(60_000) { compose.onAllNodes(hasTestTag("run_video_mode_course") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
            action("run_video_mode_course",true).performClick()
        }
        course()
        action("privacy_500",true).performClick()
        for (key in listOf("card","footage")) {
            action("privacy_0",true).performClick().assertIsSelected()
            action("run_video_mode_$key",true).performClick()
            course()
            action("privacy_500",true).assertIsSelected()
            action("run_video_route_consent",true).assertIsOff()
        }
    }

    @Test fun privateCoursePreviewResetsConsentAndBlocksShortRoutes() {
        val points = (0..14).map { TrackPoint(it, 37.0, 127.0 + it*.001, 4f, 1000L + it * 20_000L) }
        val record = RunRecord("privacy-test",1000L,301000L,1240.0,300000L,300000L,points)
        compose.setContent {
            RunmoniTheme(darkTheme = false) {
                ViewportBox(Viewport(390,1f)) {
                    RunVideoScreen(record, AvatarStyle(), true, authorize = { true }, onBack = {})
                }
            }
        }
        compose.waitUntil(30000) {
            compose.onAllNodes(hasTestTag("run_video_mode_course") and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
        action("run_video_mode_course").performClick()
        action("privacy_200",scroll = true).assertIsSelected()
        action("run_video_route_consent",scroll = true).performClick()
        action("run_video_render").assertIsEnabled()
        action("privacy_1000",scroll = true).performClick()
        compose.waitUntil(30000) {
            compose.onAllNodesWithText("보호 구간을 빼면",substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("run_video_route_consent").assertIsOff().assertIsNotEnabled()
        action("run_video_render").assertIsNotEnabled()
        action("privacy_500",scroll = true).performClick()
        compose.waitUntil(30000) {
            compose.onAllNodesWithText("공유될 코스 윤곽").fetchSemanticsNodes().isNotEmpty()
        }
        action("run_video_route_consent",scroll = true).assertIsOff()
        capture("privacy-protected-course")
    }

    @Test fun monthlyCourseDefaultsOffAndCannotDisableLocationProtection() {
        val points = (0..40).map { TrackPoint(it, 37.0, 127.0 + it*.001, 4f, 1000L + it * 20_000L) }
        val record = RunRecord("monthly",1000L,801000L,3540.0,800000L,800000L,points)
        val safe = RoutePrivacy.checkedSegments(points, 200, emptyList())
        val privacy = ProtectedCourse(true, requireNotNull(RunShareRoute.outlineOf(safe)), safe)
        val month = requireNotNull(RunVideoMonth.from(record, listOf(record), ZoneId.of("UTC")))
        val consent = mutableStateOf(false)
        compose.setContent {
            RunmoniTheme {
                ViewportBox(Viewport(390, 1f)) {
                    RunVideoEditorUi(RunVideoMode.MONTH, routeEvaluated = true, routeAvailable = true,
                        routeAccepted = consent.value, trim = null, sourceLoading = false, sourceAccepted = false,
                        overlayRight = true, recordAvailable = true, canRender = true, output = null, operation = null,
                        progress = 0f, error = null, message = null, month = month, protection = privacy, onRadius = {},
                        onMode = {}, onRouteAccept = { consent.value = it }, onPickVideo = {}, onTrim = {},
                        onSourceAccept = {}, onOverlay = {}, onRender = {}, onCancel = {},
                        onSave = {}, onShare = {}, onBack = {})
                }
            }
        }
        action("run_video_mode_month", true).assertIsSelected()
        action("run_video_month_consent", true).assertIsOff().performClick().assertIsOn()
        compose.onNodeWithTag("privacy_0").assertDoesNotExist()
        compose.onNodeWithTag("privacy_200").assertExists()
    }

    @Test fun courseOptionsRequireConsentAndRemainUsableAtLargeText() {
        val viewport = mutableStateOf(Viewport(390, 1f))
        val mode = mutableStateOf(RunVideoMode.CARD)
        val routeAvailable = mutableStateOf(false)
        val routeAccepted = mutableStateOf(false)
        compose.setContent {
            RunmoniTheme(darkTheme = viewport.value.scale > 1f) {
                ViewportBox(viewport.value) {
                    RunVideoEditorUi(mode.value, routeEvaluated = true, routeAvailable = routeAvailable.value,
                        routeAccepted = routeAccepted.value, trim = null, sourceLoading = false, sourceAccepted = false,
                        overlayRight = true, recordAvailable = true, canRender = mode.value == RunVideoMode.CARD || routeAccepted.value,
                        output = null, operation = null, progress = 0f, error = null, message = null,
                        onMode = { mode.value = it; routeAccepted.value = false }, onRouteAccept = { routeAccepted.value = it },
                        onPickVideo = {}, onTrim = {}, onSourceAccept = {}, onOverlay = {}, onRender = {}, onCancel = {},
                        onSave = {}, onShare = {}, onBack = {})
                }
            }
        }
        action("run_video_mode_card").assertIsSelected()
        compose.onNodeWithText("미니미 완주 카드").assertExists()
        action("run_video_mode_course").assertIsNotEnabled()
        compose.onNodeWithText("표시할 수 있는 경로가 없어요").assertExists()
        compose.runOnIdle { routeAvailable.value = true }
        action("run_video_mode_course").performClick().assertIsSelected()
        compose.onNodeWithText("코스 드론뷰").assertExists()
        compose.onNodeWithTag("video_route_transparency").assertDoesNotExist()
        compose.onNodeWithTag("video_record_transparency").assertDoesNotExist()
        action("run_video_render").assertIsNotEnabled()
        action("run_video_route_consent", scroll = true).assertIsOff().performClick().assertIsOn()
        action("run_video_render").assertIsEnabled()
        capture("video-course-options-390")
        noTextOverflow("390dp route consent", awaitAvatarReady = false)
        compose.runOnIdle { viewport.value = Viewport(320, 2f) }
        action("close_run_video")
        action("run_video_route_consent", scroll = true).assertIsOn()
        capture("video-course-options-320-large")
        // Footer becomes scrollable when a small host cannot fit it and the form together.
        compose.onNodeWithTag("run_video_render").assertIsEnabled()
        noTextOverflow("320dp 200% course consent", awaitAvatarReady = false)
    }

    @Test fun footageTrimOverlayAndCancelFollowTheSelectedDraft() {
        val mode = mutableStateOf(RunVideoMode.CARD)
        val trim = mutableStateOf<VideoTrim?>(null)
        val overlay = mutableStateOf(true)
        val transparency = mutableStateOf(0)
        val sourceConsent = mutableStateOf(false)
        val operation = mutableStateOf<VideoOperation?>(null)
        var picks = 0
        compose.setContent {
            RunmoniTheme {
                ViewportBox(Viewport(390, 1f)) {
                    RunVideoEditorUi(mode.value, routeEvaluated = true, routeAvailable = true, routeAccepted = false,
                        trim = trim.value, sourceLoading = false, sourceAccepted = sourceConsent.value, overlayRight = overlay.value,
                        recordAvailable = true, canRender = sourceConsent.value, output = null, operation = operation.value, progress = .5f,
                        error = null, message = null, onMode = { mode.value = it }, onRouteAccept = {},
                        onPickVideo = { picks++; trim.value = VideoTrim(75_000) }, onTrim = { trim.value = it },
                        transparency = transparency.value, onTransparency = { transparency.value = it },
                        onSourceAccept = { sourceConsent.value = it }, onOverlay = { overlay.value = it },
                        onRender = { operation.value = VideoOperation.RENDER }, onCancel = { operation.value = null },
                        onSave = {}, onShare = {}, onBack = {})
                }
            }
        }
        action("run_video_mode_footage").performClick()
        compose.onNodeWithText("직접 촬영 영상").assertExists()
        action("run_video_pick", scroll = true).performClick()
        compose.runOnIdle {
            assertEquals(1, picks)
            assertEquals(VideoTrim(75_000, 0, 10_000), trim.value)
        }
        compose.onNodeWithTag("run_video_trim_start").performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(25_000f) }
        compose.onNodeWithTag("run_video_trim_end").performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(30_000f) }
        compose.runOnIdle { assertEquals(VideoTrim(75_000, 25_000, 30_000), trim.value) }
        action("video_record_transparency", scroll = true)
            .performSemanticsAction(SemanticsActions.SetProgress) { it(35f) }
        compose.runOnIdle { assertEquals(35, transparency.value) }
        action("run_video_overlay_left", scroll = true).performClick().assertIsSelected()
        capture("video-footage-options-390")
        action("run_video_render").assertIsNotEnabled()
        action("run_video_footage_consent", scroll = true).performClick().assertIsOn()
        action("run_video_render").performClick()
        compose.onNodeWithTag("run_video_progress").assertIsDisplayed()
        action("run_video_pick", scroll = true).assertIsNotEnabled()
        action("run_video_cancel").performClick()
        compose.onNodeWithTag("run_video_progress").assertDoesNotExist()
        action("run_video_render").assertIsEnabled()
    }

    @Test fun resultAndImageEditorOpenVideoAndBackKeepsTheImageDraft() {
        val now = System.currentTimeMillis()
        val today = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val started = maxOf(today, now - 1_200_000L)
        val record = RunRecord("video-navigation-fixture", started, maxOf(now, started + 1L),
            distanceMeters = 5140.0, activeDurationMillis = 1_200_000L)
        val state = mutableStateOf(AppState(records = listOf(record), runPersistence = RunPersistenceState(initialized = true)))
        val actions = object : AppActions by RunmoniUiTest.FakeActions(state) {
            override fun canShareRun(record: RunRecord): Boolean = RunShareAccess.allowed(state.value, record)
        }
        compose.setContent { RunmoniApp(state.value, actions) }
        action("nav_me").performClick()
        action("history_period_1", scroll = true).performClick()
        action("record_${record.id}", scroll = true).performClick()
        action("share_run_record").performClick()
        action("make_video_from_image").performClick()
        compose.onNodeWithTag("run_video_page").assertIsDisplayed()
        action("close_run_video").performClick()
        compose.onNodeWithTag("run_share_page").assertIsDisplayed()
        compose.onNodeWithTag("run_share_tools").performScrollTo()
        val initial = compose.onNodeWithTag("run_share_tool_1")
        initial.performClick().assertIsSelected()
        capture("share-photo-tabs")
        action("make_video_from_image").performClick()
        action("run_video_mode_footage").performClick()
        action("share_photo_tab").performClick()
        initial.assertIsSelected()
        action("make_video_from_image").performClick()
        action("run_video_mode_footage").assertIsSelected()
        capture("share-video-tabs")
        compose.onNodeWithTag("run_video_page").assertIsDisplayed()
        action("close_run_video").performClick()
        initial.assertIsSelected()
        action("close_run_share").performClick()
        val video = compose.onNodeWithTag("share_run_record").fetchSemanticsNode().config[RecordActionSnapshot]
        compose.runOnIdle {
            state.value = state.value.copy(records = emptyList())
            video.invoke()
        }
        compose.onNodeWithTag("run_video_page").assertDoesNotExist()
        action("share_run_record").assertIsNotEnabled()
    }

    @Test fun completedFileSuppliesThePosterAndPlaysOnlyOnRequest() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val fixture = File.createTempFile("video-ui-fixture-", ".mp4", instrumentation.targetContext.cacheDir)
        instrumentation.context.assets.open("run-video-source.mp4").use { input -> fixture.outputStream().use { input.copyTo(it) } }
        val attached = mutableStateOf(true)
        var save = 0
        var share = 0
        try {
            compose.setContent {
                RunmoniTheme {
                    ViewportBox(Viewport(390, 1f)) {
                        if (attached.value) RunVideoEditorUi(RunVideoMode.CARD, routeEvaluated = true,
                            routeAvailable = true, routeAccepted = false, trim = null, sourceLoading = false, sourceAccepted = false,
                            overlayRight = true, recordAvailable = true, canRender = true, output = fixture, operation = null,
                            progress = 1f, error = null, message = null, onMode = {}, onRouteAccept = {}, onPickVideo = {},
                            onTrim = {}, onSourceAccept = {}, onOverlay = {}, onRender = {}, onCancel = {},
                            onSave = { save++ }, onShare = { share++ }, onBack = {})
                    }
                }
            }
            compose.waitUntil(30_000) { compose.onAllNodesWithTag("run_video_poster").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("run_video_poster").assertIsDisplayed()
            compose.onNodeWithTag("run_video_player").assertDoesNotExist()
            action("run_video_play").performClick()
            compose.onNodeWithTag("run_video_player").assertIsDisplayed()
            action("run_video_save").performClick()
            action("run_video_share").performClick()
            compose.runOnIdle { assertEquals(1, save); assertEquals(1, share) }
        } finally {
            compose.runOnIdle { attached.value = false }
            compose.waitForIdle()
            fixture.delete()
        }
    }

    @Test fun actualCardRendersSavesTheExactMp4OnceAndBackClearsTheEditor() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val resolver = app.contentResolver
        val collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val generatedName = Regex("Runmoni-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.mp4")
        fun ownedVideos(): Set<Uri> = buildSet {
            resolver.query(collection, arrayOf(MediaStore.Video.Media._ID,
                MediaStore.Video.Media.DISPLAY_NAME, MediaStore.Video.Media.RELATIVE_PATH),
                "${MediaStore.MediaColumns.OWNER_PACKAGE_NAME} = ? AND ${MediaStore.Video.Media.DISPLAY_NAME} LIKE ?",
                arrayOf(app.packageName, "Runmoni-%.mp4"), null)!!.use { cursor ->
                while (cursor.moveToNext()) if (cursor.getString(1).matches(generatedName) &&
                    cursor.getString(2)?.trimEnd('/') == "Movies/Runmoni") {
                    add(ContentUris.withAppendedId(collection, cursor.getLong(0)))
                }
            }
        }
        val cache = File(app.cacheDir, "exports/run-videos")
        fun cachedVideos() = cache.listFiles().orEmpty().filter { generatedName.matches(it.name.replaceFirst("run-", "Runmoni-")) }.toSet()
        val before = ownedVideos()
        val beforeCache = cachedVideos()
        val allowed = AtomicBoolean(true)
        val visible = mutableStateOf(true)
        val now = System.currentTimeMillis()
        val record = RunRecord("actual-video-card-fixture", now - 1_200_000L, now,
            distanceMeters = 5140.0, activeDurationMillis = 1_200_000L)
        try {
            compose.setContent {
                if (visible.value) RunmoniTheme(darkTheme = false) {
                    ViewportBox(Viewport(390, 1f)) {
                        RunVideoScreen(record, AvatarStyle(top = 1, bottom = 1, shoes = 2), recordAvailable = true,
                            authorize = { allowed.get() }, onBack = { visible.value = false })
                    }
                }
            }
            compose.waitUntil(30_000) {
                compose.activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && compose.activity.hasWindowFocus()
            }
            action("run_video_render").performClick()
            compose.waitUntil(600_000) { compose.onAllNodesWithTag("run_video_poster").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("run_video_poster").assertIsDisplayed()
            capture("video-card-ready")
            compose.onNodeWithTag("run_video_player").assertDoesNotExist()
            val file = (cachedVideos() - beforeCache).single()
            val save = action("run_video_save").assertIsEnabled()
            val click = requireNotNull(save.fetchSemanticsNode().config[SemanticsActions.OnClick].action)
            compose.runOnIdle {
                allowed.set(false)
                click.invoke()
            }
            assertEquals(before, ownedVideos())
            compose.runOnIdle {
                allowed.set(true)
                // Two duplicate taps can be dispatched before the button recomposes disabled.
                click.invoke()
                click.invoke()
            }
            compose.waitUntil(90_000) { compose.onAllNodesWithText("갤러리에 영상을 저장했어요.").fetchSemanticsNodes().isNotEmpty() }
            val saved = (ownedVideos() - before).single()
            assertEquals("video/mp4", resolver.getType(saved))
            resolver.query(saved, arrayOf(MediaStore.Video.Media.IS_PENDING), null, null, null)!!.use {
                assertTrue(it.moveToFirst())
                assertEquals(0, it.getInt(0))
            }
            val metadata = MediaMetadataRetriever()
            try {
                metadata.setDataSource(app, saved)
                assertEquals("5000", metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION))
            } finally { metadata.release() }
            assertArrayEquals(file.readBytes(), resolver.openInputStream(saved)!!.use { it.readBytes() })
            // Keep only the synthetic fixture alongside the instrumentation screenshots.
            file.copyTo(File(app.cacheDir, "design-review/runner-card.mp4"), overwrite = true)
            action("close_run_video").performClick()
            compose.onNodeWithTag("run_video_page").assertDoesNotExist()
            compose.runOnIdle { click.invoke() }
            assertEquals(setOf(saved), ownedVideos() - before)
            assertTrue("Back disposes the unpublished app-cache copy", !file.exists())
        } finally {
            try {
                compose.runOnIdle { visible.value = false }
                compose.waitForIdle()
            } finally {
                (ownedVideos() - before).forEach { resolver.delete(it, null, null) }
            }
        }
    }
}
