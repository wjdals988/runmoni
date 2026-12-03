@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package com.runmoni.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusable
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.runmoni.app.domain.*
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.util.Locale
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun HomeScreen(state: AppState, onRun: () -> Unit, onCrew: () -> Unit, onRecord: (RunRecord) -> Unit, onParty: (Party) -> Unit = { onCrew() }, onRetrySave: () -> Unit = {}, onWeather: () -> Unit = {}, onWeatherEntry: () -> Unit = {}) {
    val homeClock = rememberHomeClock()
    val zone = ZoneId.systemDefault()
    val today = java.time.Instant.ofEpochMilli(homeClock).atZone(zone).toLocalDate()
    LaunchedEffect(Unit) { onWeatherEntry() }
    val largeText = LocalDensity.current.fontScale >= 1.3f
    val recentActivity = remember(state.records, today, zone, state.runPersistence.initialized, state.runPersistence.historyUnavailable) {
        recentRunActivity(state.records, today, zone, state.runPersistence.initialized, state.runPersistence.historyUnavailable)
    }
    val todayActivity = recentActivity.days.lastOrNull()?.takeIf { it.runCount > 0 && recentActivity.availability == RecentRunAvailability.READY }
    val weatherDetails = remember { BringIntoViewRequester() }
    val weatherHeading = remember { FocusRequester() }
    val weatherNavigation = rememberCoroutineScope()
    val hasForecast = state.weather.snapshot != null
    val forecastStillPresent by rememberUpdatedState(hasForecast)
    val activeRun = state.activeRun.takeIf { it.id.isNotBlank() && it.phase != RunPhase.IDLE }
    ScreenContent(spacing = RunmoniLayout.SectionGap, topPadding = RunmoniLayout.ContentGap) {
        if (activeRun != null) HomeActiveRun(activeRun, state.runPersistence, onRun)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val besideAvatar = maxWidth >= 240.dp && !largeText
            val avatarWidth = if (maxWidth < 280.dp) 80.dp else 96.dp
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(Modifier.fillMaxWidth().testTag("home_run_hero")
                    .padding(vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    if (besideAvatar) {
                        HomeHeading(homeClock, compact = false)
                        Row(Modifier.fillMaxWidth().testTag("home_avatar_conditions_row")
                            .then(if (hasForecast) Modifier.background(RunmoniColors.Paper, RunmoniShapes.Surface)
                                .padding(end = 12.dp) else Modifier),
                            verticalAlignment = if (state.weather.snapshot == null) Alignment.CenterVertically else Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            HomeRunnerStage(state.profile.avatar, avatarWidth)
                            HomeDepartureWeather(state.weather, homeClock, onWeather, Modifier.weight(1f))
                        }
                    } else {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            HomeHeading(homeClock, compact = largeText, modifier = Modifier.weight(1f))
                            HomeRunnerStage(state.profile.avatar, if (largeText) 48.dp else 80.dp)
                        }
                    }
                }
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (activeRun == null) Button(onClick = onRun, shape = RunmoniShapes.Action,
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = RunmoniColors.Primary, contentColor = RunmoniColors.OnPrimary),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp).testTag("home_start_run")) {
                        Icon(Icons.Outlined.DirectionsRun, null, Modifier.size(24.dp))
                        Spacer(Modifier.width(12.dp))
                        Text(when {
                            state.runPersistence.finishing -> "러닝 저장 상태 보기"
                            state.activeRun.phase == RunPhase.RECOVERY -> "중단된 러닝 보기"
                            state.activeRun.phase == RunPhase.IDLE -> "러닝 준비"
                            else -> "러닝 보기"
                        },
                            modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    }
                    if (hasForecast) TextButton(onClick = {
                        weatherNavigation.launch {
                            weatherDetails.bringIntoView()
                            if (forecastStillPresent) weatherHeading.requestFocus()
                        }
                    },
                        shape = RunmoniShapes.Action, contentPadding = PaddingValues(horizontal = 0.dp, vertical = 8.dp),
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).testTag("home_open_weather_details")) {
                        Icon(Icons.Outlined.Cloud, null, Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("날씨 자세히")
                    }
                    if (todayActivity != null) HomeTodaySummary(todayActivity)
                }
                // Enlarged text keeps forecast values after the primary and secondary actions.
                if (!besideAvatar) Box(Modifier.fillMaxWidth().testTag("home_avatar_conditions_stacked")
                    .then(if (hasForecast) Modifier.background(RunmoniColors.Paper, RunmoniShapes.Surface)
                        .padding(horizontal = RunmoniLayout.ContentGap) else Modifier)) {
                    HomeDepartureWeather(state.weather, homeClock, onWeather)
                }
            }
        }
        RunPersistenceNotice(state.runPersistence, onRetrySave)
        RecentRunActivitySection(recentActivity, onRecord, Modifier.testTag("home_recent_activity"))
        if (hasForecast) {
            val hasCurrentForecast = state.weather.currentHomeForecast(homeClock) != null
            var headingFocused by remember { mutableStateOf(false) }
            Column(Modifier.fillMaxWidth().bringIntoViewRequester(weatherDetails)
                .testTag("home_weather_details_target"), verticalArrangement = Arrangement.spacedBy(RunmoniLayout.TightGap)) {
                Text("날씨 자세히", style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.fillMaxWidth().focusRequester(weatherHeading)
                        .onFocusChanged { headingFocused = it.isFocused }.focusable()
                        .then(if (headingFocused) Modifier.background(RunmoniColors.PrimarySoft, RunmoniShapes.Action) else Modifier)
                        .testTag("home_weather_details_heading").semantics { heading() })
                HomeWeatherSummary(state.weather, homeClock, showTemperature = !hasCurrentForecast)
            }
            HomeWeatherDetails(state.weather, homeClock, onWeather, showAssessmentSummary = false,
                showRefresh = hasCurrentForecast)
        }

        val next = state.parties.filter { it.joined && !it.cancelled && it.startsAtMillis >= System.currentTimeMillis() }.minByOrNull { it.startsAtMillis }
        if (next != null) ScreenSection("예정된 파티", action = "모두 보기", onAction = onCrew) {
            PartySummary(next) { onParty(next) }
        }
        ScreenSection("함께 달리기") {
            DestinationRow("크루 찾기", "", Icons.Outlined.Groups, onCrew, Modifier.testTag("home_find_rooms"))
        }
    }
}

@Composable
private fun HomeHeading(nowMillis: Long, compact: Boolean, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HomeDateTime(nowMillis)
        Text(if (compact) "러닝" else "오늘의 러닝",
            style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.ExtraBold), color = RunmoniColors.Ink,
            modifier = Modifier.semantics { heading() })
    }
}

/** Only completed canonical records contribute; this is activity, not a target. */
@Composable
private fun HomeTodaySummary(activity: RecentRunDay) {
    FlowRow(Modifier.fillMaxWidth().padding(top = 8.dp).testTag("home_today_summary"),
        horizontalArrangement = Arrangement.spacedBy(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Outlined.Route, null, Modifier.size(20.dp), tint = RunmoniColors.Primary)
            Text("오늘 ${distance(activity.distanceMeters)} km", style = MaterialTheme.typography.titleMedium,
                color = RunmoniColors.Ink)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Outlined.CheckCircleOutline, null, Modifier.size(20.dp), tint = RunmoniColors.Muted)
            Text("${activity.runCount}회 완료", style = MaterialTheme.typography.bodyMedium, color = RunmoniColors.Muted)
        }
    }
}

@Composable
private fun HomeRunnerStage(avatar: AvatarStyle, width: androidx.compose.ui.unit.Dp) {
    // The outer measured node keeps the existing layout-observation tag; the inner stage is decorative.
    Box(Modifier.width(width).height(width * 1.5f).testTag("home_avatar")) {
        StudioAvatarStage(avatar, Modifier.fillMaxSize(), running = true)
    }
}

@Composable
internal fun ExploreScreen(state: AppState, actions: AppActions, onSignIn: () -> Unit, onRooms: () -> Unit, onCrew: (String) -> Unit = { onRooms() }) {
    RunnerDiscoveryScreen(state, actions, onProfile = onSignIn)
}

@Composable
internal fun CommunityUnavailable(actions: AppActions) {
    Column(Modifier.fillMaxWidth().background(RunmoniColors.CoralWash, RunmoniShapes.Surface).padding(16.dp)
        .semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("크루 목록을 불러오지 못했어요", style = MaterialTheme.typography.titleMedium, color = RunmoniColors.CoralInk,
            modifier = Modifier.semantics { heading() })
        Text("러닝과 내 기록은 계속 이용할 수 있어요.", style = MaterialTheme.typography.bodyMedium, color = RunmoniColors.Muted)
        TextButton(shape = RunmoniShapes.Action, onClick = actions::refreshCommunity, enabled = true,
            colors = ButtonDefaults.textButtonColors(contentColor = RunmoniColors.CoralInk),
            contentPadding = PaddingValues(0.dp), modifier = Modifier.heightIn(min = 48.dp)) { Text("다시 불러오기"); Spacer(Modifier.width(8.dp)); Icon(Icons.Outlined.Refresh, null, Modifier.size(18.dp)) }
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
internal fun ProfileScreen(state: AppState, actions: AppActions, onRun: () -> Unit, onRecord: (RunRecord) -> Unit, onSettings: () -> Unit, updates: AppUpdateUiState, onAppInformation: () -> Unit, onCloset: () -> Unit, onProfile: () -> Unit = {}, onMileageHelp: () -> Unit = {}) {
    var period by rememberSaveable { mutableIntStateOf(1) }
    var referenceEpoch by rememberSaveable { mutableLongStateOf(LocalDate.now().toEpochDay()) }
    var trainingFilter by rememberSaveable { mutableStateOf(RunHistoryFilter.ALL) }
    val reference = LocalDate.ofEpochDay(referenceEpoch)
    val zone = ZoneId.systemDefault()
    val today = Instant.ofEpochMilli(rememberHomeClock()).atZone(zone).toLocalDate()
    fun inPeriod(date: LocalDate) = when (period) {
        0 -> date == reference
        1 -> date.year == reference.year && date.month == reference.month
        else -> date.year == reference.year
    }
    val filteredHistory = remember(state.records, trainingFilter) { trainingFilter.apply(state.records) }
    val records = remember(filteredHistory, zone, period, reference) {
        filteredHistory.filter { inPeriod(Instant.ofEpochMilli(it.startedAtMillis).atZone(zone).toLocalDate()) }
            .sortedByDescending { it.startedAtMillis }
    }
    val trainingName = when (trainingFilter) {
        RunHistoryFilter.ALL -> null
        RunHistoryFilter.GOAL -> "목표 러닝"
        RunHistoryFilter.INTERVAL -> "인터벌 러닝"
    }
    val historyReady = state.runPersistence.initialized && !state.runPersistence.historyUnavailable
    var pickingDay by rememberSaveable { mutableStateOf(false) }
    if (pickingDay && filteredHistory.isNotEmpty()) {
        val dayCounts = remember(filteredHistory, zone) {
            filteredHistory.groupingBy { Instant.ofEpochMilli(it.startedAtMillis).atZone(zone).toLocalDate() }
                .eachCount().entries.sortedByDescending { it.key }
        }
        RecordedDayPicker(dayCounts, title = trainingName?.let { "$it 기록일 선택" } ?: "기록일 선택", onSelect = { day ->
            referenceEpoch = day.toEpochDay()
            period = 0
            pickingDay = false
        }, onClose = { pickingDay = false })
    }
    LaunchedEffect(filteredHistory.isEmpty()) { if (filteredHistory.isEmpty()) pickingDay = false }
    val historyControls = remember { BringIntoViewRequester() }
    val latestRecord = remember { BringIntoViewRequester() }
    var revealLatest by remember { mutableIntStateOf(0) }
    LaunchedEffect(revealLatest) {
        if (revealLatest > 0 && records.isNotEmpty()) latestRecord.bringIntoView()
    }
    val scope = rememberCoroutineScope()
    ScreenContent(spacing = 24.dp, topPadding = 16.dp) {
        EditorialHeading("", "프로필")
        // Identity and character editing are one open area, before the record browser.
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val details: @Composable (Modifier) -> Unit = { modifier ->
                    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(state.profile.name, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
                        TextButton(onClick = onProfile, shape = RunmoniShapes.Action,
                            contentPadding = PaddingValues(0.dp),
                            modifier = Modifier.heightIn(min = 48.dp).testTag("open_unified_profile")) {
                            Icon(Icons.Outlined.Edit, null, Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("프로필 편집")
                        }
                    }
                }
                if (maxWidth < 240.dp) {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        details(Modifier.fillMaxWidth())
                        ProfileArtwork(state.profile.avatar)
                    }
                } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    ProfileArtwork(state.profile.avatar)
                    details(Modifier.weight(1f))
                }
            }
            AdaptiveActions(first = { modifier ->
                FilledTonalButton(onClick = onCloset, shape = RunmoniShapes.Action,
                    colors = ButtonDefaults.filledTonalButtonColors(containerColor = RunmoniColors.MintWash, contentColor = RunmoniColors.Primary),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                    modifier = modifier.heightIn(min = 56.dp).testTag("open_closet")) {
                    Icon(Icons.Outlined.Checkroom, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("미니미 꾸미기")
                }
            }, second = { modifier ->
                OutlinedButton(onClick = { scope.launch { historyControls.bringIntoView() } }, shape = RunmoniShapes.Action,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                    modifier = modifier.heightIn(min = 56.dp).testTag("profile_history_shortcut")) {
                    Icon(Icons.Outlined.History, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("러닝 기록 보기")
                }
            })
        }
        TextButton(shape = RunmoniShapes.Action, onClick = onMileageHelp,
            contentPadding = PaddingValues(vertical = 12.dp),
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("open_mileage_help")) {
            Text("마일리지 ${state.profile.mileage} P", style = MaterialTheme.typography.titleMedium,
                color = RunmoniColors.Muted, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(12.dp))
            Icon(Icons.Outlined.Info, "마일리지 사용 안내", Modifier.size(20.dp), tint = RunmoniColors.Muted)
        }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(RunmoniLayout.ContentGap)) {
            Column(Modifier.fillMaxWidth().bringIntoViewRequester(historyControls),
                verticalArrangement = Arrangement.spacedBy(RunmoniLayout.ContentGap)) {
                Box(Modifier.fillMaxWidth().testTag("profile_history_heading")) { SectionHeading("러닝 기록") }
                DestinationTabs(listOf("일별", "월별", "연도별"), period, { period = it }, "history_period")
                HistoryPeriodNavigation(
                    label = when (period) { 0 -> reference.format(DateTimeFormatter.ofPattern("yyyy년 M월 d일")); 1 -> reference.format(DateTimeFormatter.ofPattern("yyyy년 M월")); else -> "${reference.year}년" },
                    onPrevious = { referenceEpoch = when (period) { 0 -> reference.minusDays(1); 1 -> reference.minusMonths(1); else -> reference.minusYears(1) }.toEpochDay() },
                    onNext = { referenceEpoch = when (period) { 0 -> reference.plusDays(1); 1 -> reference.plusMonths(1); else -> reference.plusYears(1) }.toEpochDay() },
                )
            }
            if (state.records.isNotEmpty()) HistoryTrainingFilters(trainingFilter) { trainingFilter = it }
            if (filteredHistory.isNotEmpty() || !inPeriod(today)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (filteredHistory.isNotEmpty()) OutlinedButton(onClick = { pickingDay = true },
                        shape = RunmoniShapes.Action, modifier = Modifier.heightIn(min = 48.dp).testTag("history_pick_day")) {
                        Icon(Icons.Outlined.DateRange, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("기록일 선택")
                    }
                    if (!inPeriod(today)) TextButton(onClick = { referenceEpoch = today.toEpochDay() },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("history_return_current")) {
                        Text(when (period) { 0 -> "오늘로"; 1 -> "이번 달로"; else -> "올해로" })
                    }
                }
            }
            RunPersistenceNotice(state.runPersistence, actions::retryRunPersistence)
            Column(Modifier.fillMaxWidth().background(RunmoniColors.Paper, RunmoniShapes.Surface).padding(20.dp)
                .testTag("history_period_summary"), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(trainingName?.let { "$it 총 거리" } ?: "총 거리", style = MaterialTheme.typography.bodyMedium, color = RunmoniColors.Muted)
                val unavailable = !historyReady && state.records.isEmpty()
                DistanceNumber((if (unavailable) "—" else distance(records.sumOf { it.distanceMeters })) + " km", RunmoniColors.Ink, maxSize = 32f)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (unavailable) "러닝 —회" else "러닝 ${records.size}회", style = MaterialTheme.typography.titleMedium,
                        color = RunmoniColors.Ink, modifier = Modifier.testTag("history_run_count"))
                    Text(if (unavailable) "시간 —" else "시간 ${duration(records.sumOf { it.activeDurationMillis })}",
                        style = MaterialTheme.typography.titleMedium, color = RunmoniColors.Ink,
                        modifier = Modifier.testTag("history_active_duration"))
                }
                if (state.records.isNotEmpty() && !historyReady)
                    Text("마지막으로 불러온 기록 기준", style = MaterialTheme.typography.bodyMedium, color = RunmoniColors.Muted)
            }
            HorizontalDivider(color = RunmoniColors.Line)
            if (records.isEmpty()) {
                if (trainingName != null && state.records.isNotEmpty()) {
                    val title = if (historyReady) "이 기간에 $trainingName 기록이 없어요"
                        else "이 기간에 불러온 $trainingName 기록이 없어요"
                    if (filteredHistory.isEmpty()) EmptyCard(title, "", "전체 기록 보기") { trainingFilter = RunHistoryFilter.ALL }
                    else EmptyCard(title, "", "다른 기록일 선택") { pickingDay = true }
                } else if (historyReady) {
                    val latestDate = filteredHistory.asSequence().filter { it.startedAtMillis > 0L }
                        .map { Instant.ofEpochMilli(it.startedAtMillis).atZone(zone).toLocalDate() }
                        .filter { it <= today }.maxOrNull()
                    if (latestDate != null) EmptyCard("이 기간에는 기록이 없어요", "다른 날에 저장한 러닝이 있어요.", "최근 기록일로") {
                        referenceEpoch = latestDate.toEpochDay()
                        period = 0
                        revealLatest++
                    } else EmptyCard("이 기간에는 기록이 없어요", "러닝을 마치면 여기에 기록돼요.", "러닝 준비", onRun)
                }
            }
            if (state.records.isNotEmpty()) RunPersonalRecordsSection(state.records,
                today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1,
                zone, cached = !historyReady, onRecord = onRecord)
            if (records.isNotEmpty()) Column(Modifier.fillMaxWidth()) {
                records.forEachIndexed { index, record ->
                    if (index == 0) Box(Modifier.bringIntoViewRequester(latestRecord)) { RecordRow(record) { onRecord(record) } }
                    else RecordRow(record) { onRecord(record) }
                }
            }
        }
        ScreenSection("계정 및 앱 정보") {
            DestinationRow("설정", "계정과 러닝 옵션", Icons.Outlined.Settings, onSettings)
            AppVersionCard(updates, onAppInformation)
        }
    }
}

@Composable
private fun HistoryTrainingFilters(selected: RunHistoryFilter, onSelect: (RunHistoryFilter) -> Unit) {
    val motion = rememberPageAnimationsEnabled()
    Column(verticalArrangement = Arrangement.spacedBy(RunmoniLayout.TightGap)) {
        Text("훈련 유형", style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
        FlowRow(Modifier.fillMaxWidth().selectableGroup().testTag("history_training_filters"),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            RunHistoryFilter.entries.forEach { filter ->
                val active = filter == selected
                val fill by animateColorAsState(if (active) RunmoniColors.PrimarySoft else RunmoniColors.Paper,
                    animationSpec = if (motion) tween(120) else snap(), label = "훈련 유형 선택")
                Row(Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).clip(RunmoniShapes.Action)
                    .background(fill)
                    .border(1.dp, if (active) RunmoniColors.Primary else RunmoniColors.Outline, RunmoniShapes.Action)
                    .selectable(selected = active, role = Role.RadioButton, onClick = { onSelect(filter) })
                    .testTag("history_training_${filter.name.lowercase()}").padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (active) Icon(Icons.Outlined.Check, null, Modifier.size(16.dp), tint = RunmoniColors.Primary)
                    else Spacer(Modifier.size(16.dp))
                    Text(when (filter) {
                        RunHistoryFilter.ALL -> "전체"
                        RunHistoryFilter.GOAL -> "목표"
                        RunHistoryFilter.INTERVAL -> "인터벌"
                    }, style = MaterialTheme.typography.labelLarge, color = RunmoniColors.Ink)
                }
            }
        }
    }
}

@Composable
private fun ProfileArtwork(avatar: AvatarStyle) {
    val width = if (LocalDensity.current.fontScale >= 1.3f) 64.dp else 88.dp
    StudioAvatarStage(avatar, Modifier.width(width).height(width * 1.5f), running = true)
}

@Composable
private fun HistoryPeriodNavigation(label: String, onPrevious: () -> Unit, onNext: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val labelSemantics = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
        val previous: @Composable () -> Unit = {
            IconButton(onClick = onPrevious, modifier = Modifier.size(48.dp).testTag("history_previous")) {
                Icon(Icons.Outlined.ChevronLeft, "이전 기간")
            }
        }
        val next: @Composable () -> Unit = {
            IconButton(onClick = onNext, modifier = Modifier.size(48.dp).testTag("history_next")) {
                Icon(Icons.Outlined.ChevronRight, "다음 기간")
            }
        }
        if (LocalDensity.current.fontScale >= 1.3f || maxWidth < 320.dp) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(label, style = MaterialTheme.typography.titleMedium, modifier = labelSemantics.fillMaxWidth(), textAlign = TextAlign.Center)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { previous(); next() }
            }
        } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            previous()
            Text(label, style = MaterialTheme.typography.titleMedium, modifier = labelSemantics.weight(1f), textAlign = TextAlign.Center)
            next()
        }
    }
}

@Composable
private fun RecordedDayPicker(days: List<Map.Entry<LocalDate, Int>>, title: String, onSelect: (LocalDate) -> Unit, onClose: () -> Unit) {
    val formatter = remember { DateTimeFormatter.ofPattern("yyyy년 M월 d일 (E)", Locale.KOREAN) }
    AlertDialog(onDismissRequest = onClose, shape = RunmoniShapes.Dialog,
        title = { Text(title, modifier = Modifier.semantics { heading() }) },
        text = {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp).testTag("history_saved_days")) {
                items(days, key = { it.key.toEpochDay() }) { (date, count) ->
                    TextButton(onClick = { onSelect(date) }, shape = RunmoniShapes.Action,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("history_date_$date")) {
                        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(date.format(formatter), style = MaterialTheme.typography.titleSmall)
                            Text("러닝 ${count}회", color = RunmoniColors.Muted, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose, modifier = Modifier.heightIn(min = 48.dp)) { Text("닫기") } })
}
