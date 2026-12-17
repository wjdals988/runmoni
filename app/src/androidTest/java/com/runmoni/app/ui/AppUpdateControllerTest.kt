package com.runmoni.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.junit4.createComposeRule
import com.runmoni.app.BuildConfig
import com.runmoni.app.data.AppUpdateRepository
import com.runmoni.app.data.AppUpdateSource
import com.runmoni.app.domain.AppRelease
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.IOException

/** Deterministic cache/failure/concurrency checks, no HTTP requests or APK downloads. */
class AppUpdateControllerTest {
    @get:Rule val compose = createComposeRule()
    private var now = 1_000_000_000L
    private fun release(code: Long): AppRelease {
        val version = "99.0.$code-dev"
        return AppRelease(version, code, "runmoni-$version.apk", 200_000_000, "a".repeat(64),
            AppRelease.RELEASE_CERTIFICATE, true, "com.runmoni.app",
            "${AppRelease.REPOSITORY}/releases/download/v$version/runmoni-$version.apk",
            "${AppRelease.REPOSITORY}/releases/tag/v$version")
    }
    private inner class Source(var cache: AppUpdateRepository.Cached) : AppUpdateSource {
        var attempts = 0
        var failure = false
        var gate: CompletableDeferred<Unit>? = null
        var next = release(10)
        override fun cached() = cache
        override suspend fun check(includeDevelopment: Boolean): AppUpdateRepository.Cached {
            attempts++
            gate?.await()
            if (failure) throw IOException("offline fixture")
            return AppUpdateRepository.Cached(next, now).also { cache = it }
        }
    }
    private fun withController(source: Source, block: (AppUpdateController) -> Unit) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        compose.setContent { }
        lateinit var controller: AppUpdateController
        compose.runOnIdle { controller = AppUpdateController(source, scope) { now } }
        try { block(controller) } finally { scope.cancel() }
    }

    @Test fun launchRefreshesFreshCacheAndShowsDotWhenFeedAdvances() {
        val installed = BuildConfig.VERSION_CODE.toLong()
        val gate = CompletableDeferred<Unit>()
        val source = Source(AppUpdateRepository.Cached(release(installed), System.currentTimeMillis())).also {
            it.next = release(installed + 1)
            it.gate = gate
        }
        compose.setContent {
            val updates = rememberAppUpdates(source)
            RunmoniTheme { AppVersionShortcut(updates.state) {} }
        }
        val dot = compose.onNodeWithTag("top_app_version_red_dot", useUnmergedTree = true)
        dot.assertDoesNotExist()
        compose.runOnIdle { assertEquals(1, source.attempts); gate.complete(Unit) }
        dot.assertIsDisplayed()
    }

    @Test fun resumesRefreshAfterThirtySecondsOrClockRollback() {
        val installed = BuildConfig.VERSION_CODE.toLong()
        val source = Source(AppUpdateRepository.Cached(release(installed), now))
        source.next = release(installed)
        withController(source) { controller ->
            compose.runOnIdle { controller.check() }
            compose.waitUntil(3000) { !controller.state.checking }
            assertFalse(controller.state.updateAvailable)
            source.next = release(installed + 1)
            compose.runOnIdle {
                controller.check(force = true)
                assertNull(controller.state.error)
                assertNotNull(controller.state.notice)
            }
            now += 29_999
            compose.runOnIdle { controller.check(); assertEquals(1, source.attempts) }
            now++
            compose.runOnIdle { controller.check() }
            compose.waitUntil(3000) { !controller.state.checking }
            compose.runOnIdle { assertEquals(2, source.attempts); assertTrue(controller.state.updateAvailable) }
            now -= 60_000
            compose.runOnIdle { controller.check() }
            compose.waitUntil(3000) { !controller.state.checking }
            compose.runOnIdle { assertEquals(3, source.attempts) }
        }
    }

    @Test fun failedRefreshKeepsOfferAndThirtySecondRetryCanRecover() {
        val source = Source(AppUpdateRepository.Cached(release(BuildConfig.VERSION_CODE + 1L), now)).apply { failure = true }
        withController(source) { controller ->
            compose.runOnIdle { controller.check(force = true) }
            compose.waitUntil(3000) { !controller.state.checking }
            compose.runOnIdle { assertNotNull(controller.state.error); assertTrue(controller.state.updateAvailable); controller.check(force = true); assertEquals(1, source.attempts) }
            now += 30_000
            source.failure = false
            compose.runOnIdle { controller.check(force = true) }
            compose.waitUntil(3000) { !controller.state.checking }
            compose.runOnIdle { assertEquals(2, source.attempts); assertNull(controller.state.error); assertEquals(10L, controller.state.release!!.versionCode) }
        }
    }

    @Test fun repeatedChecksCannotStartAnotherInFlightRequest() {
        val source = Source(AppUpdateRepository.Cached(null, 0)).apply { gate = CompletableDeferred() }
        withController(source) { controller ->
            compose.runOnIdle { controller.check(force = true); controller.check(force = true); assertEquals(1, source.attempts); assertTrue(controller.state.checking) }
            compose.runOnIdle { source.gate!!.complete(Unit) }
            compose.waitUntil(3000) { !controller.state.checking }
            compose.runOnIdle { assertEquals(1, source.attempts) }
        }
    }
}
