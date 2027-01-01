package com.runmoni.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Bundle
import android.util.DisplayMetrics
import android.util.SizeF
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.RemoteViews
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.runmoni.app.R
import com.runmoni.app.domain.*
import com.runmoni.app.tracking.RunNotifications
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.util.UUID
import kotlin.math.roundToInt

/** Inflates factory output only. Never pins a widget, sends an action, starts
 * a Service, or changes the application's real widget cache/run/profile data. */
@RunWith(AndroidJUnit4::class)
class RunWidgetFactoryTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val created = mutableSetOf<PendingIntent>()
    private val preferencesName = "widget-test-${UUID.randomUUID()}"
    private val storage = RunPersistenceState(initialized = true)
    private val run = ActiveRun(id = "widget-factory-${UUID.randomUUID()}", phase = RunPhase.RUNNING,
        distanceMeters = 1234.0, activeDurationMillis = 75_000, currentSpeedMetersPerSecond = 2.5,
        gpsStatus = "PRIVATE_COORDINATE 37.1234567,127.7654321",
        points = listOf(TrackPoint(0, 37.1234567, 127.7654321, 5f, 1000)))

    private fun snapshot(active: ActiveRun = run) = RunWidgetSnapshot.from(active, storage, 1000)

    @Test fun idleLooksKeepTheirStartControlAndYieldToRunningControls() {
        val display = context.createConfigurationContext(Configuration(context.resources.configuration).apply { fontScale = 1f })
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            for (look in RunWidgetLook.entries) {
                val face = WidgetFace(look, "42.20 km")
                val root = RunWidgetViews.forSize(display, snapshot(ActiveRun()), false, 300, 72,
                    RunWidgetActions(needsApp = true), face).apply(display, FrameLayout(display))
                assertEquals(look == RunWidgetLook.WEEK, root.findViewById<View>(R.id.run_widget_week).visibility == View.VISIBLE)
                assertEquals(look == RunWidgetLook.RUNNER, root.findViewById<View>(R.id.run_widget_runner).visibility == View.VISIBLE)
                assertEquals(display.getString(R.string.run_widget_prepare), root.findViewById<Button>(R.id.run_widget_open).text.toString())
                val active = RunWidgetViews.forSize(display, snapshot(), true, 300, 72,
                    RunWidgetActions(), face).apply(display, FrameLayout(display))
                assertNull(active.findViewById<View>(R.id.run_widget_week))
                assertNotNull(active.findViewById<View>(R.id.run_widget_duration))
            }
        }
    }

    private fun installedProvider() = AppWidgetManager.getInstance(context).installedProviders.single {
        it.provider == ComponentName(context, RunWidgetProvider::class.java)
    }

    private fun inflate(state: RunWidgetSnapshot?, live: Boolean, minimal: Boolean = false, fontScale: Float = 1f): View {
        val display = context.createConfigurationContext(Configuration(context.resources.configuration).apply { this.fontScale = fontScale })
        lateinit var view: View
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            view = (if (minimal) RunWidgetViews.forSize(display, state, live, 128, 140)
                else RunWidgetViews.create(display, state, live, minimal = false)).apply(display, null)
            val density = display.resources.displayMetrics.density
            view.measure(View.MeasureSpec.makeMeasureSpec(((if (minimal) 128 else 256) * density).toInt(), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(((if (minimal) 140 else 220) * density).toInt(), View.MeasureSpec.AT_MOST))
            view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        }
        // The idle open action has a shared identity used by a real pinned widget.
        // Do not cancel that existing application action as test cleanup.
        if (!state?.runId.isNullOrBlank()) created += RunWidgetViews.open(context, state)
        state?.let {
            created += RunWidgetViews.control(context, it.runId, RunWidgetControl.PAUSE)
            created += RunWidgetViews.control(context, it.runId, RunWidgetControl.RESUME)
            created += RunNotifications.activity(context, it.runId, true)
        }
        return view
    }

    @After fun removeOnlyThisTestsCacheAndPendingIntents() {
        context.deleteSharedPreferences(preferencesName)
        created.forEach { it.cancel() }
    }

    @Test fun indoorWidgetReplacesOutdoorStartAndInvalidatesStaleControls() {
        val cache = RunWidgetCache(context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE))
        cache.writeStartToken("old")
        cache.saveReceipt("old")
        for (running in listOf(true, false)) {
            cache.setIndoor(running)
            assertEquals(running,cache.indoorRunning())
            assertNull(cache.startToken())
            assertNull(cache.savedRunId())
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                val views = RunWidgetViews.forSize(context, snapshot(ActiveRun()), false, 320, 240,
                    RunWidgetActions(needsApp = true, indoorRunning = cache.indoorRunning())).apply(context, null)
                assertEquals(context.getString(R.string.run_widget_indoor),
                    views.findViewById<TextView>(R.id.run_widget_open).text.toString())
                val status = if (running) R.string.run_widget_indoor_running else R.string.run_widget_indoor_paused
                assertEquals(context.getString(status), views.findViewById<TextView>(R.id.run_widget_title).text.toString())
            }
        }
        cache.setIndoor(null)
        assertNull(cache.indoorRunning())
    }

    @Test fun metricsCacheRoundTripsOnlyTheExplicitSafeFieldsAndRejectsCorruption() {
        val preferences = context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
        val cache = RunWidgetCache(preferences)
        val state = snapshot()
        cache.write(state)
        assertEquals(state, cache.read())
        val encoded = preferences.getString(RunWidgetCache.KEY, "")!!
        val json = JSONObject(encoded)
        assertEquals(setOf("version", "runId", "phase", "distanceMeters", "activeDurationMillis", "speedMetersPerSecond",
            "automaticPause", "blocked", "finishing", "updatedAtMillis"), json.keys().asSequence().toSet())
        for (privateValue in listOf("37.1234567", "127.7654321", "PRIVATE_COORDINATE", "latitude", "longitude", "points", "profile"))
            assertFalse(encoded.contains(privateValue))
        preferences.edit().putString(RunWidgetCache.KEY, "broken").commit()
        assertNull(cache.read())
        preferences.edit().putString(RunWidgetCache.KEY, json.put("version", 2).toString()).commit()
        assertNull(cache.read())
    }

    @Test fun runningAndPausedViewsExposeCurrentMetricsAndSeparateControls() {
        val running = inflate(snapshot(), live = true)
        assertEquals("1.23 km", running.findViewById<TextView>(R.id.run_widget_distance).text.toString())
        assertEquals("01:15", running.findViewById<TextView>(R.id.run_widget_duration).text.toString())
        assertEquals("현재 9.0 km/h", running.findViewById<TextView>(R.id.run_widget_speed).text.toString())
        assertEquals(View.VISIBLE, running.findViewById<View>(R.id.run_widget_actions).visibility)
        assertEquals(View.GONE, running.findViewById<View>(R.id.run_widget_open).visibility)
        assertEquals("일시정지", running.findViewById<Button>(R.id.run_widget_control).text.toString())
        assertEquals(View.VISIBLE, running.findViewById<View>(R.id.run_widget_metrics).visibility)
        val distance = running.findViewById<TextView>(R.id.run_widget_distance)
        val duration = running.findViewById<TextView>(R.id.run_widget_duration)
        val speed = running.findViewById<TextView>(R.id.run_widget_speed)
        assertEquals("Duration and distance share the same value baseline",
            duration.top + duration.baseline, distance.top + distance.baseline)
        assertTrue("Elapsed time has priority over distance", duration.textSize > distance.textSize)
        assertTrue("Both recorded values retain readable system-scaled type", duration.textSize >= 20 * duration.resources.displayMetrics.scaledDensity)
        assertTrue("Secondary metrics keep a different weight", duration.textSize > speed.textSize)
        assertEquals("러닝 시간 01:15", duration.contentDescription)
        val surface = context.getColor(R.color.run_widget_surface)
        for (id in listOf(R.id.run_widget_title, R.id.run_widget_distance, R.id.run_widget_duration, R.id.run_widget_speed))
            assertTrue("Readable widget text contrast for $id", ColorUtils.calculateContrast(
                running.findViewById<TextView>(id).currentTextColor, surface) >= 4.5)
        assertTrue("Primary control remains readable", ColorUtils.calculateContrast(
            running.findViewById<Button>(R.id.run_widget_control).currentTextColor,
            context.getColor(R.color.run_widget_primary)) >= 4.5)
        assertTrue("Secondary finish remains readable", ColorUtils.calculateContrast(
            running.findViewById<Button>(R.id.run_widget_finish).currentTextColor,
            context.getColor(R.color.run_widget_secondary)) >= 4.5)
        val paused = inflate(snapshot(run.copy(phase = RunPhase.PAUSED)), live = true)
        assertEquals("재개", paused.findViewById<Button>(R.id.run_widget_control).text.toString())
        assertEquals("현재 속도 —", paused.findViewById<TextView>(R.id.run_widget_speed).text.toString())
        assertEquals("Pause does not show a redundant empty speed row", View.GONE,
            paused.findViewById<View>(R.id.run_widget_speed).visibility)
        for (id in listOf(R.id.run_widget_control, R.id.run_widget_finish))
            assertTrue(running.findViewById<View>(id).measuredHeight >= 48 * context.resources.displayMetrics.density)
        captureFixture("widget-refresh-running-256x220-fixture", snapshot(), true, 256, 220)
        captureFixture("widget-refresh-paused-128x140-fixture", snapshot(run.copy(phase = RunPhase.PAUSED)), true, 128, 140)
    }

    @Test fun coldOrRecoveryViewsHaveNoServiceControlsAndNeverUseAChronometer() {
        for (state in listOf(snapshot(), snapshot(run.copy(phase = RunPhase.RECOVERY)), snapshot(run.copy(phase = RunPhase.IDLE)))) {
            val view = inflate(state, live = false)
            assertEquals(View.GONE, view.findViewById<View>(R.id.run_widget_actions).visibility)
            assertEquals(View.VISIBLE, view.findViewById<View>(R.id.run_widget_open).visibility)
            assertFalse(view.findViewById<View>(R.id.run_widget_duration) is android.widget.Chronometer)
            assertTrue(view.findViewById<TextView>(R.id.run_widget_speed).text.toString().contains("—"))
            if (state.phase == RunPhase.IDLE) {
                assertEquals("Idle does not publish empty run statistics", View.GONE,
                    view.findViewById<View>(R.id.run_widget_metrics).visibility)
                assertEquals(View.GONE, view.findViewById<View>(R.id.run_widget_footer).visibility)
                assertEquals("러닝 열기", view.findViewById<Button>(R.id.run_widget_open).text.toString())
                assertFalse(view.contentDescription.toString().contains("—"))
                captureFixture("widget-refresh-idle-256x160-fixture", state, false, 256, 160)
            } else assertEquals(View.VISIBLE, view.findViewById<View>(R.id.run_widget_metrics).visibility)
        }
    }

    @Test fun largeTextKeepsOneCompleteAccessibleAction() {
        val view = inflate(snapshot(), live = true, minimal = true, fontScale = 2f)
        val direct = view.findViewById<View>(R.id.run_widget_actions)?.visibility == View.VISIBLE
        val button = view.findViewById<View>(if (direct) R.id.run_widget_control else R.id.run_widget_open)
        assertTrue(button.contentDescription.toString().startsWith(if (direct) "러닝 일시정지" else "러닝 열기"))
        assertTrue(button.isClickable)
        assertTrue(button.measuredHeight >= 48 * context.resources.displayMetrics.density)
        assertTrue(button.measuredWidth >= 48 * context.resources.displayMetrics.density)
        assertTrue(button.left >= view.paddingLeft)
        assertTrue(button.right <= view.width - view.paddingRight)
        assertTrue(button.bottom <= view.height - view.paddingBottom)
        view.findViewById<View>(R.id.run_widget_footer)?.takeIf { it.visibility == View.VISIBLE }?.let {
            assertTrue(it.bottom <= view.height - view.paddingBottom)
        }
        val summary = if (button is ImageButton && !direct) button.contentDescription else view.contentDescription
        assertTrue(summary.toString().contains("1.23 km"))
        assertTrue(summary.toString().contains("01:15"))
    }

    @Test fun immutableVerbAndRunIdentitiesSeparateOldControlsAndConfirmedFinish() {
        val first = RunWidgetViews.control(context, run.id, RunWidgetControl.PAUSE).also { created += it }
        val repeat = RunWidgetViews.control(context, run.id, RunWidgetControl.PAUSE).also { created += it }
        val resume = RunWidgetViews.control(context, run.id, RunWidgetControl.RESUME).also { created += it }
        val other = RunWidgetViews.control(context, run.id + "-new", RunWidgetControl.PAUSE).also { created += it }
        val open = RunWidgetViews.open(context, snapshot()).also { created += it }
        val finish = RunNotifications.activity(context, run.id, true).also { created += it }
        assertEquals(first, repeat)
        assertNotEquals(first, resume)
        assertNotEquals(first, other)
        assertNotEquals(open, finish)
        if (Build.VERSION.SDK_INT >= 31) {
            for (intent in created) assertTrue(intent.isImmutable)
            assertTrue(first.isBroadcast)
            assertTrue(open.isActivity)
            assertTrue(finish.isActivity)
        }
    }

    @Test fun narrowWidgetMatrixMeasuresWholeTextAndButtonsAtNormalAndEnlargedFontSizes() {
        val states = listOf(
            null to false,
            snapshot() to true,
            snapshot(run.copy(phase = RunPhase.PAUSED, pauseReason = PauseReason.AUTOMATIC)) to true,
            snapshot(run.copy(phase = RunPhase.RECOVERY)) to false,
            snapshot().copy(blocked = true, finishing = true) to true,
            snapshot(run.copy(distanceMeters = 123_456_789.0, activeDurationMillis = 123L * 3600_000 + 45 * 60_000 + 56_000)) to true,
        )
        for ((state, _) in states) rememberIntents(state)
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            // 112x124 also represents a 128x140 cell with the common 8dp
            // launcher margins removed. The padding-specific test below uses
            // this platform's actual value rather than assuming all hosts do.
            val sizes = listOf(96 to 96, 112 to 124, 128 to 140, 160 to 156, 180 to 156, 256 to 220,
                320 to 128, 360 to 156)
            for ((state, live) in states) for ((widthDp, heightDp) in sizes) for (scale in listOf(1f, 1.3f, 1.5f, 2f)) {
                val display = context.createConfigurationContext(Configuration(context.resources.configuration).apply { fontScale = scale })
                val density = display.resources.displayMetrics.density
                val expectedWidth = (widthDp * density).toInt()
                val maximumHeight = (heightDp * density).toInt()
                val remote = RunWidgetViews.forSize(display, state, live, widthDp, heightDp)
                val root = remote.apply(display, FrameLayout(display)) as ViewGroup
                root.measure(View.MeasureSpec.makeMeasureSpec(expectedWidth, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
                root.layout(0, 0, root.measuredWidth, root.measuredHeight)
                val label = "${widthDp}x${heightDp}dp fontScale=$scale phase=${state?.phase} live=$live"
                assertFits(root, expectedWidth, maximumHeight, density, label)
                // Measure the final result exactly as a launcher does too.
                root.measure(View.MeasureSpec.makeMeasureSpec(expectedWidth, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(maximumHeight, View.MeasureSpec.EXACTLY))
                root.layout(0, 0, root.measuredWidth, root.measuredHeight)
                assertFits(root, expectedWidth, maximumHeight, density, label + " exact host")
                val summary = if (remote.layoutId == R.layout.run_widget_action_only) root.findViewById<View>(R.id.run_widget_open).contentDescription
                else root.contentDescription
                assertTrue(summary.toString().contains(RunWidgetContent.from(state, live).title))
                if (widthDp == 256 && heightDp == 220 && scale == 1f && state == snapshot())
                    assertEquals("A roomy widget retains direct controls", View.VISIBLE, root.findViewById<View>(R.id.run_widget_actions).visibility)
                if (widthDp == 128 && heightDp == 140 && scale == 1f && state == snapshot()) {
                    assertNull("Small widget reserves room for the time and primary action", root.findViewById<View>(R.id.run_widget_distance))
                    assertEquals("일시정지", root.findViewById<Button>(R.id.run_widget_control).text.toString())
                    assertNull(root.findViewById<View>(R.id.run_widget_finish))
                    assertEquals("Default widget retains duration", View.VISIBLE, root.findViewById<View>(R.id.run_widget_duration).visibility)
                    assertEquals("Default widget retains direct controls", View.VISIBLE, root.findViewById<View>(R.id.run_widget_actions).visibility)
                }
            }
        }
    }

    @Test fun launcherPaddingAndTinyFallbackKeepTheAppActionAccessible() {
        val state = snapshot()
        rememberIntents(state)
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            for (scale in listOf(1f, 1.5f, 2f)) {
                val display = context.createConfigurationContext(Configuration(context.resources.configuration).apply { fontScale = scale })
                val density = display.resources.displayMetrics.density
                val padding = AppWidgetHostView.getDefaultPaddingForWidget(display,
                    ComponentName(display, RunWidgetProvider::class.java), null)
                val width = 128 - kotlin.math.ceil((padding.left + padding.right) / density).toInt()
                val height = 140 - kotlin.math.ceil((padding.top + padding.bottom) / density).toInt()
                val remote = RunWidgetViews.forSize(display, state, true, width, height)
                val root = remote.apply(display, FrameLayout(display)) as ViewGroup
                val pixelsWide = (width * density).toInt()
                val pixelsHigh = (height * density).toInt()
                root.measure(View.MeasureSpec.makeMeasureSpec(pixelsWide, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(pixelsHigh, View.MeasureSpec.EXACTLY))
                root.layout(0, 0, root.measuredWidth, root.measuredHeight)
                assertFits(root, pixelsWide, pixelsHigh, density, "actual launcher padding, font=$scale")
                val direct = root.findViewById<View>(R.id.run_widget_actions)?.visibility == View.VISIBLE
                val action = root.findViewById<View>(if (direct) R.id.run_widget_control else R.id.run_widget_open)
                assertEquals(View.VISIBLE, action.visibility)
                assertTrue(action.isClickable)
                assertTrue(action.contentDescription.toString().startsWith(if (direct) "러닝 일시정지" else "러닝 열기"))
                val summary = if (remote.layoutId == R.layout.run_widget_action_only) action.contentDescription else root.contentDescription
                assertTrue(summary.toString().contains("01:15"))
            }
            for ((width, height) in listOf(64 to 48, 0 to 0)) {
                val remote = RunWidgetViews.forSize(context, state, true, width, height)
                assertEquals(R.layout.run_widget_action_only, remote.layoutId)
                val root = remote.apply(context, FrameLayout(context)) as ViewGroup
                val density = context.resources.displayMetrics.density
                root.measure(View.MeasureSpec.makeMeasureSpec((64 * density).toInt(), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec((48 * density).toInt(), View.MeasureSpec.EXACTLY))
                root.layout(0, 0, root.measuredWidth, root.measuredHeight)
                assertFits(root, root.width, root.height, density, "icon-only app action")
                val action = root.findViewById<ImageButton>(R.id.run_widget_open)
                assertTrue(action.isClickable)
                assertFalse(root.isClickable)
                assertTrue(action.contentDescription.toString().startsWith("러닝 열기"))
                assertTrue(action.contentDescription.toString().contains("1.23 km"))
            }
            val needsApp = RunWidgetViews.forSize(context, null, false, 0, 0, RunWidgetActions(needsApp = true))
                .apply(context, FrameLayout(context))
            assertTrue(needsApp.findViewById<View>(R.id.run_widget_open).contentDescription.toString().startsWith("앱에서 준비"))
        }
    }

    @Test fun idlePanelUsesItsContentHeightAndRetainsIdentityWithoutEmptyStatistics() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            for (scale in listOf(1f, 2f)) {
                val display = context.createConfigurationContext(Configuration(context.resources.configuration).apply { fontScale = scale })
                val density = display.resources.displayMetrics.density
                val width = (256 * density).toInt()
                val height = (320 * density).toInt()
                val root = RunWidgetViews.forSize(display, null, false, 256, 320)
                    .apply(display, FrameLayout(display)) as ViewGroup
                root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                root.layout(0, 0, width, height)
                assertFits(root, width, height, density, "idle content panel font=$scale")
                val panel = root.findViewById<View>(R.id.run_widget_panel)
                assertTrue("An idle widget must not stretch its paper panel through a tall empty host", panel.height < height - 24 * density)
                val panelBounds = Rect().also { panel.getDrawingRect(it); root.offsetDescendantRectToMyCoords(panel, it) }
                assertTrue("Unused host height is balanced around the content panel",
                    kotlin.math.abs(panelBounds.top - (height - panelBounds.bottom)) <= 1)
                assertEquals(View.VISIBLE, root.findViewById<View>(R.id.run_widget_identity).visibility)
                assertEquals(View.VISIBLE, root.findViewById<View>(R.id.run_widget_brand_icon).visibility)
                assertEquals("runmoni", root.findViewById<TextView>(R.id.run_widget_brand).text.toString())
                assertTrue(root.findViewById<View>(R.id.run_widget_open).isClickable)
                assertEquals("러닝 열기", root.findViewById<View>(R.id.run_widget_open).contentDescription)
                assertTrue(root.findViewById<View>(R.id.run_widget_metrics)?.visibility != View.VISIBLE)
                assertFalse("Idle is not an unfinished live run", root.contentDescription.toString().contains("—"))
            }
        }
        val idle = snapshot(run.copy(phase = RunPhase.IDLE))
        rememberIntents(idle)
        captureFixture("widget-refresh-idle-tall-256x320-fixture", idle, false, 256, 320)
    }

    @Test fun wideShortLiveWidgetKeepsTwoMetricsAndSeparateNamedIconControls() {
        val running = snapshot()
        val paused = snapshot(run.copy(phase = RunPhase.PAUSED))
        val stale = running.copy()
        listOf(running, paused, stale).forEach(::rememberIntents)
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val display = context.createConfigurationContext(Configuration(context.resources.configuration).apply { fontScale = 1f })
            val density = display.resources.displayMetrics.density
            val width = (320 * density).toInt()
            val height = (128 * density).toInt()
            for (state in listOf(running, paused)) {
                val views = RunWidgetViews.forSize(display, state, true, 320, 128)
                assertEquals("A short wide live host uses its horizontal space", R.layout.run_widget_wide, views.layoutId)
                val root = views.apply(display, FrameLayout(display)) as ViewGroup
                root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                root.layout(0, 0, width, height)
                assertFits(root, width, height, density, "wide live ${state.phase}")
                assertEquals("1.23 km", root.findViewById<TextView>(R.id.run_widget_distance).text.toString())
                assertEquals("01:15", root.findViewById<TextView>(R.id.run_widget_duration).text.toString())
                val control = root.findViewById<ImageButton>(R.id.run_widget_control)
                val finish = root.findViewById<ImageButton>(R.id.run_widget_finish)
                assertTrue(control.isClickable && finish.isClickable)
                assertEquals(if (state.phase == RunPhase.RUNNING) "러닝 일시정지" else "러닝 재개", control.contentDescription)
                assertEquals("러닝 종료 확인창 열기", finish.contentDescription)
            }
            assertNotEquals("Cached data must not gain live controls from the wide layout",
                R.layout.run_widget_wide, RunWidgetViews.forSize(display, stale, false, 320, 128).layoutId)
        }
        captureFixture("widget-refresh-running-wide-320x128-fixture", running, true, 320, 128)
    }

    @Test fun directActionsFitAndExposeSeparateFinishConfirmationAndSavedResult() {
        val start = UUID.randomUUID().toString()
        val activeToken = UUID.randomUUID().toString()
        val confirmation = UUID.randomUUID().toString()
        val idle = snapshot(ActiveRun())
        val running = snapshot()
        val startTap = RunWidgetTap(RunWidgetOperation.START, "", start)
        val finishTap = RunWidgetTap(RunWidgetOperation.FINISH, run.id, confirmation)
        for (tap in listOf(startTap, finishTap, RunWidgetTap(RunWidgetOperation.CANCEL_FINISH, run.id, confirmation),
            RunWidgetTap(RunWidgetOperation.ASK_FINISH, run.id, activeToken), RunWidgetTap(RunWidgetOperation.PAUSE, run.id, activeToken)))
            created += RunWidgetIntents.pending(context, tap)
        created += RunWidgetIntents.result(context, run.id)
        rememberIntents(running)
        assertEquals(startTap, RunWidgetIntents.decode(RunWidgetIntents.service(context, startTap)))
        assertEquals(finishTap, RunWidgetIntents.decode(RunWidgetIntents.service(context, finishTap)))

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            fun render(state: RunWidgetSnapshot, running: Boolean, width: Int, actions: RunWidgetActions, fontScale: Float = 1f): ViewGroup {
                val display = context.createConfigurationContext(Configuration(context.resources.configuration).apply { this.fontScale = fontScale })
                val density = display.resources.displayMetrics.density
                val widthPx = (width * density).toInt()
                val heightPx = (160 * density).toInt()
                val root = RunWidgetViews.forSize(display, state, running, width, 160, actions).apply(display, FrameLayout(display)) as ViewGroup
                root.measure(View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY))
                root.layout(0, 0, widthPx, heightPx)
                assertFits(root, widthPx, heightPx, density, "direct widget host $width/$fontScale")
                return root
            }
            val ready = render(idle, false, 256, RunWidgetActions(start = start))
            assertEquals("기본 러닝 시작", ready.findViewById<Button>(R.id.run_widget_open).text.toString())
            val confirm = render(running, true, 320, RunWidgetActions(live = activeToken, confirmation = confirmation), 2f)
            if (confirm.findViewById<TextView>(R.id.run_widget_title).text.toString() != "러닝을 마칠까요?") {
                val large = context.createConfigurationContext(Configuration(context.resources.configuration).apply { fontScale = 2f })
                val density = large.resources.displayMetrics.density
                val width = (320 * density).toInt()
                val height = (160 * density).toInt()
                val candidate = android.widget.RemoteViews(context.packageName, R.layout.run_widget_pair).apply {
                    setTextViewText(R.id.run_widget_title, "러닝을 마칠까요?")
                    setTextViewText(R.id.run_widget_control, "취소")
                    setTextViewText(R.id.run_widget_finish, "마치고 저장")
                }.apply(large, FrameLayout(large)) as ViewGroup
                candidate.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
                candidate.layout(0, 0, candidate.measuredWidth, candidate.measuredHeight)
                assertFits(candidate, width, height, density, "natural confirmation at 200%")
            }
            assertEquals("러닝을 마칠까요?", confirm.findViewById<TextView>(R.id.run_widget_title).text.toString())
            val withMetrics = render(running, true, 320, RunWidgetActions(live = activeToken, confirmation = confirmation))
            val metrics = withMetrics.findViewById<TextView>(R.id.run_widget_confirm_metrics)
            assertEquals("01:15 · 1.23 km", metrics.text.toString())
            assertEquals("러닝 시간 01:15, 거리 1.23 km", metrics.contentDescription.toString())
            assertEquals("취소", confirm.findViewById<Button>(R.id.run_widget_control).text.toString())
            assertTrue(confirm.findViewById<View>(R.id.run_widget_finish).right < confirm.findViewById<View>(R.id.run_widget_control).left)
            assertEquals("마치고 저장", confirm.findViewById<Button>(R.id.run_widget_finish).text.toString())
            assertTrue(confirm.findViewById<View>(R.id.run_widget_control).isClickable)
            assertTrue(confirm.findViewById<View>(R.id.run_widget_finish).isClickable)
            val compact = render(running, true, 128, RunWidgetActions(live = activeToken, confirmation = confirmation), 2f)
            assertNull(compact.findViewById<View>(R.id.run_widget_finish))
            val smallSaved = render(idle, false, 128, RunWidgetActions(start = start, savedRunId = run.id))
            assertTrue(smallSaved.findViewById<View>(R.id.widget_second).isClickable)
            assertTrue(smallSaved.findViewById<View>(R.id.run_widget_open).contentDescription.contains("결과 보기"))
            val saved = render(idle, false, 320, RunWidgetActions(start = start, savedRunId = run.id))
            assertEquals("기기에 저장 완료", saved.findViewById<TextView>(R.id.run_widget_title).text.toString())
            assertEquals("결과 보기", saved.findViewById<Button>(R.id.run_widget_finish).text.toString())
            assertEquals("시작", saved.findViewById<Button>(R.id.run_widget_control).text.toString())
        }
        captureFixture("widget-direct-ready-256x160-fixture", idle, false, 256, 160, RunWidgetActions(start = start))
        captureFixture("widget-direct-confirm-320x160-fixture", running, true, 320, 160,
            RunWidgetActions(live = activeToken, confirmation = confirmation))
        captureFixture("widget-direct-saved-320x160-fixture", idle, false, 320, 160,
            RunWidgetActions(start = start, savedRunId = run.id))
    }

    @Test fun idleTicketCanOnlyBeConsumedOnceAndReceiptSurvivesNewCacheInstances() {
        val preferences = context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
        val cache = RunWidgetCache(preferences)
        val token = UUID.randomUUID().toString()
        cache.writeStartToken(token)
        assertFalse(cache.consumeStart(UUID.randomUUID().toString()))
        assertTrue(cache.consumeStart(token))
        assertFalse(RunWidgetCache(preferences).consumeStart(token))
        cache.saveReceipt(run.id)
        assertEquals(run.id, RunWidgetCache(preferences).savedRunId())
    }

    @Test fun pausedWidgetWithLocationOffCanFinishButResumesThroughTheApp() {
        val paused = snapshot(run.copy(phase = RunPhase.PAUSED, pauseReason = PauseReason.MANUAL))
        val elapsed = 1000L
        val session = RunWidgetSession().apply { observe(paused, live = true, elapsedMillis = elapsed) }
        val actions = session.actions(paused, elapsed, retryable = false).copy(resumeNeedsApp = true)
        val ask = RunWidgetTap(RunWidgetOperation.ASK_FINISH, run.id, requireNotNull(actions.live))
        assertFalse(session.accept(ask.copy(runId = "another-run"), paused, elapsed, retryable = false))
        assertTrue(session.accept(ask, paused, elapsed, retryable = false))
        val confirming = session.actions(paused, elapsed, retryable = false).copy(resumeNeedsApp = true)
        val save = RunWidgetTap(RunWidgetOperation.FINISH, run.id, requireNotNull(confirming.confirmation))
        created += RunWidgetIntents.pending(context, ask)
        created += RunWidgetIntents.pending(context, save)
        created += RunWidgetIntents.pending(context, save.copy(operation = RunWidgetOperation.CANCEL_FINISH))
        created += RunWidgetIntents.result(context, run.id)
        rememberIntents(paused)

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val display = context.createConfigurationContext(Configuration(context.resources.configuration).apply { fontScale = 1f })
            fun render(state: RunWidgetSnapshot, live: Boolean, width: Int, controls: RunWidgetActions): View {
                return RunWidgetViews.forSize(display, state, live, width, 160, controls).apply(display, FrameLayout(display))
            }
            for (mode in listOf(Configuration.UI_MODE_NIGHT_NO, Configuration.UI_MODE_NIGHT_YES)) {
                val modeContext = context.createConfigurationContext(Configuration(display.resources.configuration).apply {
                    uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or mode
                })
                val views = RunWidgetViews.forSize(modeContext, paused, true, 320, 160, actions)
                assertEquals(R.layout.run_widget_wide, views.layoutId)
                val wide = views.apply(modeContext, FrameLayout(modeContext))
                val density = modeContext.resources.displayMetrics.density
                val width = (320 * density).toInt()
                val height = (160 * density).toInt()
                wide.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                wide.layout(0, 0, width, height)
                val resume = wide.findViewById<ImageButton>(R.id.run_widget_control)
                assertEquals("앱에서 재개", resume.contentDescription.toString())
                assertTrue(resume.isClickable)
                assertTrue(wide.findViewById<View>(R.id.run_widget_finish).isClickable)

                // Paint the actual RemoteViews action so a correctly chosen palette
                // cannot conceal a glyph bound to the same role as its background.
                val rendered = Bitmap.createBitmap(resume.width, resume.height, Bitmap.Config.ARGB_8888)
                try {
                    resume.draw(Canvas(rendered))
                    val pixels = IntArray(rendered.width * rendered.height)
                    rendered.getPixels(pixels, 0, rendered.width, 0, 0, rendered.width, rendered.height)
                    val foreground = modeContext.getColor(R.color.run_widget_on_primary)
                    val background = modeContext.getColor(R.color.run_widget_primary)
                    assertTrue("Resume glyph and button fill are both visible for mode $mode",
                        foreground in pixels && background in pixels)
                    assertTrue(ColorUtils.calculateContrast(foreground, background) >= 4.5)
                } finally { rendered.recycle() }
            }

            val confirm = render(paused, true, 320, confirming)
            assertEquals("마치고 저장", confirm.findViewById<Button>(R.id.run_widget_finish).text.toString())
            assertTrue(confirm.findViewById<View>(R.id.run_widget_finish).isClickable)

            val compact = render(paused, true, 160, confirming)
            assertTrue(compact.findViewById<View>(R.id.run_widget_open).contentDescription.toString().startsWith("마치고 저장"))
            assertTrue(compact.findViewById<View>(R.id.widget_second).contentDescription.toString().startsWith("종료 취소"))
            assertNull(compact.findViewById<View>(R.id.run_widget_finish))

            val stale = render(paused, false, 320, RunWidgetActions(resumeNeedsApp = true))
            assertTrue(stale.findViewById<View>(R.id.run_widget_open).contentDescription.toString().startsWith("러닝 열기"))
            assertFalse(stale.findViewById<View>(R.id.run_widget_actions)?.visibility == View.VISIBLE)

            val saved = render(snapshot(ActiveRun()), false, 320, RunWidgetActions(needsApp = true, savedRunId = run.id))
            assertEquals("결과 보기", saved.findViewById<Button>(R.id.run_widget_open).text.toString())
        }
    }

    /** Native RemoteViews draw with synthetic metrics. Not a launcher/MainActivity screenshot. */
    @Test fun pairedReviewCapturesIdleActivePausedWideAndDarkAtFixedHostSizes() {
        val idle = snapshot(run.copy(id = "", phase = RunPhase.IDLE))
        val running = snapshot()
        val paused = snapshot(run.copy(phase = RunPhase.PAUSED, pauseReason = PauseReason.MANUAL))
        val start = UUID.randomUUID().toString()
        val active = UUID.randomUUID().toString()
        val readyActions = RunWidgetActions(start = start)
        val activeActions = RunWidgetActions(live = active)
        rememberIntents(running)
        created += RunWidgetIntents.pending(context, RunWidgetTap(RunWidgetOperation.START, "", start))
        for (verb in listOf(RunWidgetOperation.PAUSE, RunWidgetOperation.RESUME, RunWidgetOperation.ASK_FINISH)) {
            created += RunWidgetIntents.pending(context, RunWidgetTap(verb, run.id, active))
        }

        captureFixture("widget-compact-idle-128x140", idle, false, 128, 140, readyActions)
        captureFixture("widget-compact-active-128x140", running, true, 128, 140, activeActions)
        captureFixture("widget-compact-paused-128x140", paused, true, 128, 140, activeActions)
        captureFixture("widget-wide-active-320x128", running, true, 320, 128, activeActions)
        captureFixture("widget-wide-paused-320x160", paused, true, 320, 160, activeActions)
        captureFixture("widget-dark-wide-320x160", running, true, 320, 160, activeActions, night = true)
        captureFixture("widget-dark-idle-256x320-font2", idle, false, 256, 320, readyActions, night = true, font = 2f)
    }

    @Test fun oneRowKeepsDirectActionsAndKnownResizeTargets() {
        val readyToken = UUID.randomUUID().toString()
        val liveToken = UUID.randomUUID().toString()
        val ready = RunWidgetActions(start = readyToken)
        val controls = RunWidgetActions(live = liveToken)
        val state = snapshot()
        val paused = snapshot(run.copy(phase = RunPhase.PAUSED, pauseReason = PauseReason.MANUAL))
        rememberIntents(state)
        created += RunWidgetIntents.pending(context, RunWidgetTap(RunWidgetOperation.START, "", readyToken))
        for (operation in listOf(RunWidgetOperation.PAUSE, RunWidgetOperation.RESUME))
            created += RunWidgetIntents.pending(context, RunWidgetTap(operation, run.id, liveToken))

        captureFixture("widget-one-row-idle-128x56", snapshot(ActiveRun()), false, 128, 56, ready)
        captureFixture("widget-one-row-active-128x56", state, true, 128, 56, controls)
        captureFixture("widget-one-row-paused-128x56", paused, true, 128, 56, controls)
        captureFixture("widget-one-row-dark-wide-320x64", state, true, 320, 64, controls, night = true)

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            fun render(state: RunWidgetSnapshot?, live: Boolean, actions: RunWidgetActions,
                       width: Int = 128, height: Int = 56, font: Float = 1f): ViewGroup {
                val display = context.createConfigurationContext(Configuration(context.resources.configuration).apply { fontScale = font })
                val options = Bundle().apply {
                    putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, width)
                    putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, height)
                }
                val remote = RunWidgetViews.forOptions(display, state, live, options, actions)
                assertEquals(R.layout.run_widget_strip, remote.layoutId)
                val root = remote.apply(display, FrameLayout(display)) as ViewGroup
                val density = display.resources.displayMetrics.density
                val w = (width * density).toInt()
                val h = (height * density).toInt()
                root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
                root.layout(0, 0, w, h)
                assertFits(root, w, h, density, "one row $width x $height font=$font")
                val panel = root.findViewById<View>(R.id.run_widget_panel)
                assertNull("Unused host space must show the wallpaper", root.background)
                assertNotNull(panel.background)
                val expectedHeight = (minOf(height, 56) * density).roundToInt()
                assertEquals("The colored strip hugs its controls", expectedHeight, panel.height)
                assertTrue("The visible strip is centered", kotlin.math.abs(h - panel.height - 2 * panel.top) <= 1)
                return root
            }

            val idle = render(null, false, ready)
            render(null, false, ready, width = 164, height = 123)
            val start = idle.findViewById<Button>(R.id.run_widget_strip_start)
            assertEquals(View.VISIBLE, start.visibility)
            assertTrue(start.isClickable)
            assertTrue(start.contentDescription.toString().startsWith("기본 러닝 시작"))
            assertEquals(View.VISIBLE, idle.findViewById<View>(R.id.run_widget_brand_icon).visibility)
            assertEquals(View.GONE, idle.findViewById<View>(R.id.run_widget_metrics).visibility)
            val running = render(state, true, controls, width = 112, height = 48)
            assertTrue(running.findViewById<View>(R.id.run_widget_open).right < running.findViewById<View>(R.id.widget_second).left)
            assertEquals(View.GONE, running.findViewById<View>(R.id.run_widget_metrics).visibility)
            assertTrue(running.findViewById<View>(R.id.widget_second).isClickable)
            val check = render(state, true, controls.copy(confirmation = UUID.randomUUID().toString()))
            assertTrue(check.findViewById<View>(R.id.run_widget_open).contentDescription.toString().startsWith("마치고 저장"))
            assertTrue(check.findViewById<View>(R.id.widget_second).contentDescription.toString().startsWith("종료 취소"))
            assertEquals("01:15", running.findViewById<TextView>(R.id.run_widget_duration).text.toString())
            assertTrue(running.findViewById<View>(R.id.run_widget_open).contentDescription.toString().startsWith("러닝 일시정지"))
            val bigPaused = render(paused, true, controls, width = 112, height = 48, font = 2f)
            val resume = bigPaused.findViewById<View>(R.id.run_widget_open)
            assertTrue(resume.isClickable)
            assertTrue(resume.contentDescription.toString().startsWith("러닝 재개"))
            assertTrue(resume.contentDescription.toString().contains("01:15"))
            val stale = render(state, false, controls)
            assertTrue(stale.findViewById<View>(R.id.run_widget_open).contentDescription.toString().startsWith("러닝 열기"))
            assertEquals(View.GONE, stale.findViewById<View>(R.id.run_widget_status_mark).visibility)
            val noLocation = render(paused, true, controls.copy(resumeNeedsApp = true))
            assertTrue(noLocation.findViewById<View>(R.id.run_widget_open).contentDescription.toString().startsWith("앱에서 재개"))
            val wide = render(state, true, controls, width = 320, height = 64)
            assertEquals(View.VISIBLE, wide.findViewById<View>(R.id.run_widget_distance).visibility)

            if (Build.VERSION.SDK_INT >= 31) {
                val exact = Bundle().apply {
                    putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, arrayListOf(SizeF(128f, 56f)))
                }
                assertEquals(R.layout.run_widget_strip, RunWidgetViews.forOptions(context, state, true, exact, controls).layoutId)
            }
        }
    }

    @Test fun pickerProviderDeclaresBrandedPreviewAndItInflatesAsRemoteViews() {
        val provider = installedProvider()
        assertEquals(R.layout.run_widget_action_only, provider.initialLayout)
        val heightInPixels = (48 * context.resources.displayMetrics.density).roundToInt()
        assertEquals(heightInPixels, provider.minHeight)
        assertEquals(heightInPixels, provider.minResizeHeight)
        assertEquals(android.appwidget.AppWidgetProviderInfo.RESIZE_BOTH, provider.resizeMode)
        if (Build.VERSION.SDK_INT >= 31) {
            assertEquals(R.layout.run_widget_preview, provider.previewLayout)
            assertEquals(2, provider.targetCellWidth)
            assertEquals(1, provider.targetCellHeight)
        }
        context.resources.getXml(R.xml.run_widget_info).use { manifest ->
            while (manifest.next() != XmlPullParser.START_TAG) {
                check(manifest.eventType != XmlPullParser.END_DOCUMENT)
            }
            val namespace = "http://schemas.android.com/apk/res/android"
            assertEquals(R.drawable.run_widget_picker_image, manifest.getAttributeResourceValue(namespace, "previewImage", 0))
            assertEquals(if (Build.VERSION.SDK_INT >= 31) R.layout.run_widget_preview else 0,
                manifest.getAttributeResourceValue(namespace, "previewLayout", 0))
        }
        lateinit var start: TextView
        captureNativeFixture("widget-picker-preview-128x56", 128, 56) { display ->
            val root = RemoteViews(display.packageName, R.layout.run_widget_preview)
                .apply(display, FrameLayout(display)) as ViewGroup
            val track = root.findViewById<ImageView>(R.id.run_widget_brand_icon)
            start = root.findViewById(R.id.run_widget_strip_start)
            assertNotNull(track.drawable)
            assertEquals(display.getString(R.string.run_widget_start_short), start.text.toString())
            assertFalse("The picker artwork must not send an action", start.isClickable)
            assertFalse("The pictured action must stay out of the focus order", start.isFocusable)
            root
        }
        assertEquals("The standard-size picker label should stay on one line", 1, start.lineCount)
    }

    @Test fun olderAndroidLoadsTheRegisteredRasterWidgetPreview() {
        val provider = installedProvider()
        assertEquals(R.drawable.run_widget_picker_image, provider.previewImage)
        captureNativeFixture("widget-picker-preview-api29-128x56", 128, 56) { display ->
            val preview = provider.loadPreviewImage(display, DisplayMetrics.DENSITY_DEFAULT) as BitmapDrawable
            assertEquals(128, preview.bitmap.width)
            assertEquals(56, preview.bitmap.height)
            FrameLayout(display).apply {
                addView(ImageView(display).apply { setImageDrawable(preview) },
                    FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            }
        }
    }

    @Test fun reusedRemoteViewsReplaceTheRecordingMarkAndClearItWhenStale() {
        val state = snapshot()
        rememberIntents(state)
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val stale = RunWidgetViews.create(context, state, live = false, minimal = false)
            val running = RunWidgetViews.create(context, state, live = true, minimal = false)
            val paused = RunWidgetViews.create(context, state.copy(phase = RunPhase.PAUSED), live = true, minimal = false)
            val root = stale.apply(context, FrameLayout(context))
            val title = root.findViewById<TextView>(R.id.run_widget_title)
            val mark = root.findViewById<ImageView>(R.id.run_widget_status_mark)
            fun pixels(drawable: Drawable): IntArray {
                val side = 32
                val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
                try {
                    val oldBounds = Rect(drawable.bounds)
                    drawable.setBounds(0, 0, side, side)
                    drawable.draw(Canvas(bitmap))
                    drawable.bounds = oldBounds
                    return IntArray(side * side).also { bitmap.getPixels(it, 0, side, 0, 0, side, side) }
                } finally { bitmap.recycle() }
            }
            assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, mark.importantForAccessibility)
            assertEquals(View.GONE, mark.visibility)
            running.reapply(context, root)
            assertEquals("러닝 중", title.text.toString())
            assertEquals(View.VISIBLE, mark.visibility)
            val recordPixels = pixels(requireNotNull(mark.drawable))
            paused.reapply(context, root)
            assertEquals("일시정지 중", title.text.toString())
            assertEquals(View.VISIBLE, mark.visibility)
            val pausedPixels = pixels(requireNotNull(mark.drawable))
            assertTrue("Running and paused have distinct visible marks", recordPixels.any { it != 0 } &&
                pausedPixels.any { it != 0 } && !recordPixels.contentEquals(pausedPixels))
            stale.reapply(context, root)
            assertEquals("마지막 러닝 정보", title.text.toString())
            assertEquals(View.GONE, mark.visibility)
        }
    }

    private fun captureFixture(name: String, state: RunWidgetSnapshot, live: Boolean, widthDp: Int, heightDp: Int,
        actions: RunWidgetActions = RunWidgetActions(), night: Boolean = false, font: Float = 1f) {
        captureNativeFixture(name, widthDp, heightDp, night, font) { display ->
            RunWidgetViews.forSize(display, state, live, widthDp, heightDp, actions)
                .apply(display, FrameLayout(display)) as ViewGroup
        }
    }

    private fun captureNativeFixture(name: String, widthDp: Int, heightDp: Int,
        night: Boolean = false, font: Float = 1f, inflate: (Context) -> ViewGroup) {
        val display = context.createConfigurationContext(Configuration(context.resources.configuration).apply {
            fontScale = font
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                if (night) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        })
        var output: Bitmap? = null
        try {
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                val density = display.resources.displayMetrics.density
                val width = (widthDp * density).toInt()
                val height = (heightDp * density).toInt()
                val root = inflate(display)
                root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                root.layout(0, 0, width, height)
                assertFits(root, width, height, density, "native widget render fixture $name")
                val rendered = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                output = rendered
                root.draw(Canvas(rendered))
            }
            val target = File(context.cacheDir, "widget-review/$name.png")
            check(target.parentFile!!.isDirectory || target.parentFile!!.mkdirs())
            target.outputStream().use { assertTrue(requireNotNull(output).compress(Bitmap.CompressFormat.PNG, 100, it)) }
        } finally { output?.recycle() }
    }

    private fun rememberIntents(state: RunWidgetSnapshot?) {
        // The idle open action has a shared identity used by a real pinned widget.
        // Do not cancel that existing application action as test cleanup.
        if (!state?.runId.isNullOrBlank()) created += RunWidgetViews.open(context, state)
        state?.let {
            created += RunWidgetViews.control(context, it.runId, RunWidgetControl.PAUSE)
            created += RunWidgetViews.control(context, it.runId, RunWidgetControl.RESUME)
            created += RunNotifications.activity(context, it.runId, true)
        }
    }

    private fun assertFits(root: ViewGroup, width: Int, height: Int, density: Float, label: String) {
        assertTrue("Widget exceeds launcher bounds: $label", root.measuredHeight <= height)
        fun inspect(view: View) {
            if (view.visibility != View.VISIBLE) return
            val rect = Rect().also { view.getDrawingRect(it); root.offsetDescendantRectToMyCoords(view, it) }
            assertTrue("Clipped child at $label: $rect", rect.left >= 0 && rect.top >= 0 && rect.right <= width && rect.bottom <= height)
            if (view is Button || view is ImageButton) {
                assertTrue("Button height at $label", view.height + 0.5f >= 48 * density)
                assertTrue("Button width at $label", view.width + 0.5f >= 48 * density)
            }
            if (view is TextView && view.text.isNotEmpty()) {
                val layout = requireNotNull(view.layout)
                assertTrue("No text lines at $label", layout.lineCount > 0)
                assertEquals("Truncated text at $label", view.text.length, layout.getLineEnd(layout.lineCount - 1))
                assertTrue("Text height at $label", layout.getLineBottom(layout.lineCount - 1) <= view.height - view.compoundPaddingTop - view.compoundPaddingBottom)
                val available = view.width - view.compoundPaddingLeft - view.compoundPaddingRight
                val originY = view.baseline - layout.getLineBaseline(0)
                for (line in 0 until layout.lineCount) {
                    assertEquals("Ellipsized text at $label", 0, layout.getEllipsisCount(line))
                    assertTrue("Horizontal text clipping at $label", layout.getLineWidth(line) <= available + 0.5f)
                    val text = view.text.toString().substring(layout.getLineStart(line), layout.getLineEnd(line)).trimEnd()
                    if (text.isEmpty()) continue
                    val ink = Rect().also { view.paint.getTextBounds(text, 0, text.length, it) }
                    val baseline = originY + layout.getLineBaseline(line)
                    assertTrue("Glyph top clipping at $label: $ink", baseline + ink.top >= view.compoundPaddingTop - 1)
                    assertTrue("Glyph bottom clipping at $label: $ink", baseline + ink.bottom <= view.height - view.compoundPaddingBottom + 1)
                }
            }
            if (view is ViewGroup) (0 until view.childCount).forEach { inspect(view.getChildAt(it)) }
        }
        (0 until root.childCount).forEach { inspect(root.getChildAt(it)) }
    }
}
