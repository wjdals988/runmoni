package com.runmoni.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.runmoni.app.domain.*
import kotlinx.coroutines.delay

private enum class DiscoveryPanel { LOCATION, RUNNERS }
private data class PendingMapLocation(val previousFixTime: Long?, val failureSerial: Long)

@Composable
internal fun RunnerDiscoveryScreen(state: AppState, actions: AppActions, onProfile: () -> Unit) {
    val owner = LocalLifecycleOwner.current
    var clock by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var panel by rememberSaveable { mutableStateOf<DiscoveryPanel?>(null) }
    var lookupAccount by rememberSaveable { mutableStateOf<String?>(null) }
    var explicitLookupPending by remember { mutableStateOf(false) }
    val canLookup = state.signedIn && state.communityUid.isNotBlank()
    val lookupActive = canLookup && lookupAccount == state.communityUid
    DisposableEffect(owner, actions, lookupActive) {
        if (lookupActive) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_START) {
                    actions.setDiscoveryVisible(true)
                    if (explicitLookupPending) {
                        explicitLookupPending = false
                        actions.refreshRunners()
                    }
                }
                if (event == Lifecycle.Event.ON_STOP) actions.setDiscoveryVisible(false)
            }
            owner.lifecycle.addObserver(observer)
            onDispose { owner.lifecycle.removeObserver(observer); actions.setDiscoveryVisible(false) }
        } else {
            onDispose { }
        }
    }
    LaunchedEffect(owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) { clock = System.currentTimeMillis(); delay(1000) }
        }
    }
    var pendingLocation by remember { mutableStateOf<PendingMapLocation?>(null) }
    var recenterRequest by remember { mutableStateOf<MapRecenterRequest?>(null) }
    val fixTime = state.currentArea.checkedAtMillis
    val verifiedFix = state.discoveryCenter?.takeIf {
        it.valid() && state.currentArea.location == WeatherLocation.approximate(it.latitude, it.longitude)
    }
    val failureSerial = state.exploreLocationFailureSerial
    LaunchedEffect(pendingLocation, fixTime, verifiedFix, failureSerial) {
        val pending = pendingLocation ?: return@LaunchedEffect
        if (failureSerial != pending.failureSerial) pendingLocation = null
        else if (fixTime != null && fixTime != pending.previousFixTime && verifiedFix != null) {
            recenterRequest = MapRecenterRequest(verifiedFix)
            pendingLocation = null
        }
    }
    val publicRunners = if (lookupActive) state.liveRunners.filter {
        it.id != state.communityUid && it.hasValidCoordinates() &&
            clock - it.updatedAtMillis in 0..RunnerPresencePolicy.MAX_MARKER_AGE_MILLIS
    } else emptyList()
    val point = state.activeRun.points.lastOrNull()?.takeIf { RunnerPresencePolicy.shareable(it, clock) }
    val own = point?.takeIf { state.activeRun.phase in listOf(RunPhase.RUNNING, RunPhase.PAUSED) }?.let {
        LiveRunner("local-self", "나", it.latitude, it.longitude, it.recordedAtMillis, state.profile.avatar)
    }
    val center = state.discoveryCenter ?: own?.let { RouteMapCenter(it.latitude, it.longitude) }
    val sharingEnabled = state.sharingPreferenceEnabled || state.publicLocation
    val sharingPrepared = state.sharingPreferenceEnabled && !state.publicLocation && !state.sharing.busy
    val needsProfile = panel == DiscoveryPanel.RUNNERS && !state.signedIn && !sharingEnabled
    BackHandler(enabled = panel != null) { panel = null }
    val scroll = rememberScrollState()
    BoxWithConstraints(Modifier.fillMaxSize().testTag("runner_discovery")) {
        val density = LocalDensity.current
        val fontScale = density.fontScale
        var headerHeightPx by remember { mutableIntStateOf(0) }
        val constrained = maxHeight < 560.dp || fontScale >= 1.3f || (panel != null && maxHeight < 640.dp)
        val showTitle = maxHeight >= (if (fontScale >= 1.3f) 480.dp else 400.dp)
        val headerHeight = with(density) { headerHeightPx.toDp() }
        val preferredMapHeight = when {
            fontScale >= 1.8f -> 360.dp
            fontScale >= 1.3f -> 288.dp
            else -> 256.dp
        }
        // Fit the map and its attribution after the measured commands and title.
        // Extremely short windows can scroll to retain a usable map.
        val mapHeight = (maxHeight - headerHeight).coerceIn(216.dp, preferredMapHeight)
        Column(Modifier.widthIn(max = RunmoniLayout.ContentWidth).fillMaxSize().align(Alignment.TopCenter)
            .then(if (constrained) Modifier.verticalScroll(scroll) else Modifier)) {
            Column(Modifier.fillMaxWidth().onSizeChanged { headerHeightPx = it.height }) {
                if (showTitle) Text("탐색", style = MaterialTheme.typography.headlineLarge,
                    modifier = Modifier.padding(horizontal = pageGutter(), vertical = 8.dp).semantics { heading() })
                DiscoveryCommands(
                    lookupActive = lookupActive,
                    showingRunnerDetails = panel == DiscoveryPanel.RUNNERS,
                    runnersEnabled = panel != DiscoveryPanel.RUNNERS || !canLookup || !state.discovery.loading,
                    onLocate = {
                        panel = DiscoveryPanel.LOCATION
                        if (state.weather.phase == WeatherPhase.LOADING && verifiedFix != null && state.currentArea.isRecent(clock)) {
                            pendingLocation = null
                            recenterRequest = MapRecenterRequest(verifiedFix)
                        } else {
                            pendingLocation = PendingMapLocation(fixTime, failureSerial)
                            actions.locateExplore()
                        }
                    },
                    onRunners = {
                        val alreadyShowing = panel == DiscoveryPanel.RUNNERS
                        panel = DiscoveryPanel.RUNNERS
                        if (canLookup) {
                            lookupAccount = state.communityUid
                            if (!state.discovery.loading) {
                                if (!lookupActive) explicitLookupPending = true else if (alreadyShowing) actions.refreshRunners()
                            }
                        }
                    },
                )
                if (sharingEnabled) Row(Modifier.fillMaxWidth().background(RunmoniColors.Paper)
                    .padding(horizontal = pageGutter()).testTag("runner_discovery_sharing_controls"),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(when {
                        state.publicLocation -> "위치 공유 중"
                        state.sharing.busy -> "공유 연결 중"
                        else -> "공유 준비됨"
                    }, style = MaterialTheme.typography.bodyMedium, color = RunmoniColors.Primary,
                        modifier = Modifier.weight(1f).testTag(if (sharingPrepared) "runner_sharing_prepared" else "runner_sharing_status")
                            .semantics { liveRegion = LiveRegionMode.Polite })
                    val stopLabel = if (state.publicLocation) "내 위치 공유 끄기" else "위치 공유 설정 끄기"
                    TextButton(onClick = { actions.setPublicLocation(false) }, shape = RunmoniShapes.Action,
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).testTag("toggle_runner_sharing")
                            .semantics { contentDescription = stopLabel }) { Text("끄기") }
                }
            }
            if (panel != null) Column(Modifier.fillMaxWidth().background(RunmoniColors.Paper)
                .padding(start = pageGutter(), end = pageGutter(), bottom = 8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) {
                        if (panel == DiscoveryPanel.LOCATION)
                            CurrentAreaLabel(state.currentArea, clock, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                        else RunnerDiscoveryStatus(state, lookupActive, publicRunners.size)
                    }
                    IconButton(onClick = { panel = null }, modifier = Modifier.size(48.dp).testTag("close_discovery_panel")) {
                        Icon(Icons.Outlined.Close, "지도 안내 닫기")
                    }
                }
                if (panel == DiscoveryPanel.LOCATION) when (state.currentArea.phase) {
                    CurrentAreaPhase.PERMISSION_REQUIRED -> DiscoveryAction("앱 권한 설정", actions::openAppPermissionSettings, "explore_location_settings")
                    CurrentAreaPhase.LOCATION_DISABLED -> DiscoveryAction("기기 위치 설정", actions::openLocationSettings, "explore_location_settings")
                    else -> Unit
                }
                if (needsProfile) DiscoveryAction("프로필 연결", onProfile, "toggle_runner_sharing", enabled = !state.sharing.busy)
                if (lookupActive) DiscoveryAction("지도에서 러너 숨기기", {
                    lookupAccount = null
                    if (panel == DiscoveryPanel.RUNNERS) panel = null
                }, "hide_discovered_runners")
            }
            MapPane(emptyList(), publicRunners + listOfNotNull(own),
                modifier = Modifier.fillMaxWidth().then(if (constrained) Modifier.height(mapHeight) else Modifier.weight(1f)),
                interactiveMap = true, followCenter = center, onBoundsChanged = actions::setDiscoveryBounds,
                recenterRequest = recenterRequest)
            if ((canLookup && !sharingEnabled) || sharingPrepared || state.sharing.error != null) Column(Modifier.fillMaxWidth().background(RunmoniColors.Paper)
                .padding(horizontal = pageGutter(), vertical = 12.dp).testTag("runner_discovery_details"),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (canLookup && !sharingEnabled) DiscoveryAction(if (state.sharing.busy) "연결 중…" else "러닝 위치 공유 설정",
                    { actions.setPublicLocation(true) }, "toggle_runner_sharing", enabled = !state.sharing.busy)
                if (sharingPrepared) Text(if (state.singleRunSharing) "이번 야외 러닝에만 약 100m 단위로 공유해요." else "러닝을 시작하면 약 100m 단위 위치를 공유해요.",
                    style = MaterialTheme.typography.bodyMedium, color = RunmoniColors.Muted)
                state.sharing.error?.let { Text(it, color = RunmoniColors.CoralInk, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

@Composable
private fun DiscoveryCommands(lookupActive: Boolean, showingRunnerDetails: Boolean, runnersEnabled: Boolean,
                              onLocate: () -> Unit, onRunners: () -> Unit) {
    val locationLabel = "내 위치"
    val viewingRunners = lookupActive && showingRunnerDetails
    val runnersLabel = when {
        viewingRunners -> "새로고침"
        lookupActive -> "러너 표시 중"
        else -> "러너 보기"
    }
    val density = LocalDensity.current
    val measure = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelLarge
    val labelWidth = with(density) {
        listOf(locationLabel, runnersLabel).maxOf {
            measure.measure(AnnotatedString(it), style = labelStyle, maxLines = 1, softWrap = false).size.width
        }.toDp()
    }
    val horizontalPadding = 6.dp
    val spacing = 8.dp
    val contentPadding = PaddingValues(horizontal = horizontalPadding, vertical = 8.dp)
    BoxWithConstraints(Modifier.fillMaxWidth().background(RunmoniColors.Paper)
        .padding(horizontal = pageGutter(), vertical = 4.dp).testTag("discovery_commands")) {
        val locate: @Composable (Modifier) -> Unit = { modifier ->
            FilledTonalButton(onClick = onLocate, shape = RunmoniShapes.Action, contentPadding = contentPadding,
                colors = ButtonDefaults.filledTonalButtonColors(containerColor = RunmoniColors.BlueWash, contentColor = RunmoniColors.RouteBlue),
                modifier = modifier.heightIn(min = 48.dp).testTag("locate_explore")) { Text(locationLabel, style = labelStyle) }
        }
        val runners: @Composable (Modifier) -> Unit = { modifier ->
            TextButton(onClick = onRunners, enabled = runnersEnabled, shape = RunmoniShapes.Action,
                contentPadding = contentPadding, modifier = modifier.heightIn(min = 48.dp).testTag("refresh_runners")
                    .then(if (viewingRunners) Modifier.semantics { contentDescription = "러너 새로고침" } else Modifier)) {
                Text(runnersLabel, style = labelStyle)
            }
        }
        val buttonWidth = maxOf(48.dp, labelWidth + horizontalPadding * 2)
        if (maxWidth >= buttonWidth * 2 + spacing) Row(horizontalArrangement = Arrangement.spacedBy(spacing)) {
            locate(Modifier.weight(1f)); runners(Modifier.weight(1f))
        } else Column(verticalArrangement = Arrangement.spacedBy(spacing)) {
            locate(Modifier.fillMaxWidth()); runners(Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun DiscoveryAction(label: String, onClick: () -> Unit, tag: String, enabled: Boolean = true) {
    TextButton(onClick = onClick, enabled = enabled, shape = RunmoniShapes.Action,
        contentPadding = PaddingValues(horizontal = 0.dp, vertical = 8.dp),
        modifier = Modifier.heightIn(min = 48.dp).testTag(tag)) { Text(label) }
}

@Composable
private fun RunnerDiscoveryStatus(state: AppState, lookupActive: Boolean, runnerCount: Int) {
    val error = state.discovery.error
    val status = when {
        !state.signedIn -> "위치를 공유한 러너를 보려면 프로필을 연결해 주세요."
        state.communityUid.isBlank() -> "현재 연결에서는 러너 위치를 확인할 수 없어요."
        !lookupActive -> "러너 보기를 눌러 공유 위치를 확인해 주세요."
        error != null -> error
        state.discovery.loading -> "근처 러너를 확인하고 있어요…"
        state.discovery.requiresZoom -> "지도를 확대하면 근처 러너를 확인할 수 있어요."
        state.discovery.checkedAtMillis == null -> "보고 있는 지역의 위치 공유를 확인해요."
        state.discovery.partial -> "일부 러너를 표시했어요. 지도를 더 확대해 보세요."
        runnerCount == 0 -> "이 화면에 표시할 공유 위치가 없어요."
        else -> "위치를 공유한 러너 ${runnerCount}명 · 약 100m 단위"
    }
    Text(status, style = MaterialTheme.typography.bodyMedium,
        color = if (lookupActive && error != null) RunmoniColors.CoralInk else RunmoniColors.Muted,
        modifier = Modifier.fillMaxWidth().testTag("runner_discovery_status").semantics { liveRegion = LiveRegionMode.Polite })
}

@Composable
internal fun RunnerSharingConsent(state: AppState, actions: AppActions) {
    val runId = state.sharingConsentRunId ?: return
    val requestNonce = state.sharingConsentNonce
    var once by remember(runId, requestNonce) { mutableStateOf(true) }
    var adult by remember(runId, requestNonce) { mutableStateOf(false) }
    DismissibleAlertDialog(onDismissRequest = { actions.dismissSharingConsent(requestNonce) }, title = { Text("근처 위치를 공유할까요?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("러닝 중 닉네임·미니미와 약 100m 단위 위치를 다른 연결 사용자에게 보여줘요. 정확한 GPS 경로와 포인트는 공유하지 않아요.")
                listOf(true,false).forEach { single ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .testTag(if (single) "sharing_once" else "sharing_always")
                        .selectable(once == single, role = Role.RadioButton) { once = single },
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(once == single, null)
                        Text(if (!single) "이 계정으로 매번 공유" else if (state.activeRun.id.isBlank()) "다음 야외 러닝 한 번만" else "이번 러닝만")
                    }
                }
                Text("일시정지·종료하면 전송을 멈춰요. 연결이 끊기면 이전 위치가 최장 75초 남을 수 있어요.")
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .testTag("sharing_adult_consent").toggleable(adult, role = Role.Checkbox, onValueChange = { adult = it }),
                    verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(adult, onCheckedChange = null)
                    Text("성인이며 위치 공개에 동의해요.", Modifier.weight(1f))
                }
            }
        }, confirmButton = {
            TextButton(onClick = { actions.confirmLocationScope(runId, adult, requestNonce, once) }, enabled = adult,
                modifier = Modifier.heightIn(min = 48.dp).testTag("confirm_runner_sharing")) { Text(if (runId == com.runmoni.app.data.RunnerSharingPreferenceStore.NEXT_RUN) "설정 저장" else "공유 시작") }
        }, dismissButton = { TextButton(onClick = { actions.dismissSharingConsent(requestNonce) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("취소") } })
}
