package com.runmoni.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.runmoni.app.domain.Party
import kotlinx.coroutines.delay

internal val LocalPartyWallClock = staticCompositionLocalOf<() -> Long> { System::currentTimeMillis }

internal fun Party.hasOpenRegistration(nowMillis: Long): Boolean =
    !cancelled && !joined && !isOrganizer && participantCount < capacity && startsAtMillis > nowMillis

/** Keep the lifecycle/time-zone refresh and wake precisely at the next scheduled start. */
@Composable
internal fun rememberPartyScheduleTime(startTimes: List<Long>): Long {
    val clock = LocalPartyWallClock.current
    val minute = rememberHomeClock()
    val now = clock()
    val nextStart = startTimes.asSequence().filter { it > now }.minOrNull()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var boundaryTime by remember(minute, nextStart, clock) { mutableLongStateOf(now) }
    LaunchedEffect(lifecycle, minute, nextStart, clock) {
        if (nextStart == null) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var sampledTime = clock()
            while (sampledTime < nextStart) {
                delay(nextStart - sampledTime)
                sampledTime = clock()
            }
            boundaryTime = sampledTime
        }
    }
    return maxOf(now, boundaryTime)
}
