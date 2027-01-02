@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package com.runmoni.app.ui

import com.runmoni.app.data.coach

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.geometry.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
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
internal fun HomeScreen(state: AppState, onRun: () -> Unit, onCrew: () -> Unit, onRecord: (RunRecord) -> Unit, onParty: (Party) -> Unit = { onCrew() }, onRetrySave: () -> Unit = {}, onWeather: () -> Unit = {}, onWeatherEntry: () -> Unit = {}, actions: AppActions? = null, onCloset: (() -> Unit)? = null) {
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
    val meeting = state.parties.filter { party ->
        party.nearStart(homeClock) && state.crews.any { it.id == party.crewId && it.joined }
    }.minByOrNull { kotlin.math.abs(it.startsAtMillis - homeClock) }
    var page by rememberSaveable { mutableStateOf<String?>(null) }
    var switchIndoor by remember(state.preParty, activeRun, state.indoorTimer) { mutableStateOf(false) }
    if (switchIndoor && actions != null) DismissibleAlertDialog(
        onDismissRequest = { switchIndoor = false },
        title = { Text("실내 러닝으로 바꿀까요?") },
        text = { Text("파티 참가 상태는 유지돼요. 파티 출발 준비를 취소하고 이전 야외 훈련 설정을 복원해요.") },
        confirmButton = { TextButton({
            switchIndoor = false
            actions.restorePreParty()
            actions.planIndoor(state.indoorGoal, state.indoorInterval)
            onRun()
        }, Modifier.testTag("confirm_home_indoor")) { Text("실내로 전환") } },
        dismissButton = { TextButton({ switchIndoor = false }) { Text("취소") } })
    var alertShoe by rememberSaveable { mutableStateOf<Int?>(null) }
    if (actions != null) page?.let {
        TrainingHub(it, state, actions, onDismiss = { page = null; alertShoe = null },
            onRun = onRun, onRecord = onRecord, initialShoe = alertShoe)
    }
    ScreenContent(spacing = RunmoniLayout.ContentGap, topPadding = RunmoniLayout.ContentGap) {
        if (activeRun != null) HomeActiveRun(activeRun, state.runPersistence, onRun)
        Column(Modifier.fillMaxWidth().testTag("home_run_hero"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (largeText) HomeHeading(homeClock, compact = true)
            else Row(Modifier.fillMaxWidth().testTag("home_avatar_conditions_row"),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                HomeHeading(homeClock, compact = false, modifier = Modifier.weight(1.12f))
                HomeDepartureWeather(state.weather, homeClock, onWeather, Modifier.weight(1f))
            }
            if (activeRun == null && actions != null) RaceDayRow(today, hideEmpty = true)
            if (meeting != null) HomeMeeting(meeting, homeClock) { onParty(meeting) }
            if (activeRun == null && actions != null && state.preParty == null) TurnHome(state,actions,onRun)
            if (activeRun == null) HomeTrainingCard(state, onRun, if (actions == null) null else ({ page = "plan" }), actions, today, onRecord)
            if (largeText) Box(Modifier.fillMaxWidth().testTag("home_avatar_conditions_stacked")) {
                HomeDepartureWeather(state.weather, homeClock, onWeather)
            }
            if (hasForecast) FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton(onClick = {
                    weatherNavigation.launch {
                        weatherDetails.bringIntoView()
                        if (forecastStillPresent) weatherHeading.requestFocus()
                    }
                }, modifier = Modifier.heightIn(min = 48.dp).testTag("home_open_weather_details")) {
                    Icon(Icons.Outlined.Cloud, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("날씨 자세히")
                }
                if (activeRun == null && state.indoorTimer == null && actions != null &&
                    RunningEnvironmentScore.from(state.weather, homeClock)?.band in
                        setOf(RunningEnvironmentBand.CAUTION, RunningEnvironmentBand.POOR)) {
                    TextButton(onClick = {
                        if (state.preParty != null) switchIndoor = true
                        else {
                            actions.planIndoor(state.indoorGoal, state.indoorInterval)
                            onRun()
                        }
                    }, modifier = Modifier.heightIn(min = 48.dp).testTag("home_indoor")) {
                        Text("실내 러닝 준비")
                    }
                }
            }
        }
        RunPersistenceNotice(state.runPersistence, onRetrySave)
        val shortcuts: @Composable () -> Unit = {
            if (onCloset != null) DestinationRow("미니미 옷장", "", Icons.Outlined.Checkroom, onCloset, Modifier.testTag("home_closet"))
            if (actions != null) {
                ValueRow("훈련 플랜", "5 km 도전", "home_plan") { page = "plan" }
                ValueRow("러닝화 관리", "누적 거리", "home_shoes") { page = "shoes" }
            }
        }
        if (actions != null && recentActivity.availability == RecentRunAvailability.READY) {
            RunnerDashboard(state, today, recentActivity, onRecord, openWeekly = { page = "weekly" },
                openShoe = { id -> alertShoe = id; page = "shoes" },
                todaySummary = { if (todayActivity != null) HomeTodaySummary(todayActivity) }, shortcuts = shortcuts, actions = actions, onRun = onRun)
        } else {
            if (todayActivity != null) HomeTodaySummary(todayActivity)
            RecentRunActivitySection(recentActivity, onRecord, Modifier.testTag("home_recent_activity"), shortcuts)
        }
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

        val next = state.parties.filter { it.joined && !it.cancelled && it.startsAtMillis >= homeClock && it.id != meeting?.id }.minByOrNull { it.startsAtMillis }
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
            Text(if (activity.timeOnly && activity.activeDurationMillis == 0L && activity.watchElapsed > 0) "워치 경과 ${duration(activity.watchElapsed)}"
                else if (activity.timeOnly) "오늘 ${duration(activity.activeDurationMillis)}" else "오늘 ${distance(activity.distanceMeters)} km", style = MaterialTheme.typography.titleMedium,
                color = RunmoniColors.Ink)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Outlined.CheckCircleOutline, null, Modifier.size(20.dp), tint = RunmoniColors.Muted)
            Text("${activity.runCount}회 완료", style = MaterialTheme.typography.bodyMedium, color = RunmoniColors.Muted)
        }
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
    var environment by rememberSaveable { mutableStateOf(RunHistoryFilter.ALL) }
    val trainingJournal = rememberJournal()
    val filteredHistory = remember(state.records, environment, trainingFilter, trainingJournal) {
        val matches = environment.apply(state.records)
        trainingFilter.apply(matches) { id ->
            trainingJournal.lesson(id)?.lesson == OutdoorLesson.REPEATS || trainingJournal.prefs.coach(id).custom
        }
    }
    val records = remember(filteredHistory, zone, period, reference) {
        filteredHistory.filter { inPeriod(Instant.ofEpochMilli(it.startedAtMillis).atZone(zone).toLocalDate()) }
            .sortedByDescending { it.startedAtMillis }
    }
    val trainingName = listOfNotNull(when (environment) { RunHistoryFilter.INDOOR -> "실내"; RunHistoryFilter.OUTDOOR -> "야외"; else -> null }, when (trainingFilter) {
        RunHistoryFilter.ALL -> null
        RunHistoryFilter.INDOOR -> "실내 러닝"
        RunHistoryFilter.OUTDOOR -> "야외 러닝"
        RunHistoryFilter.GOAL -> "목표 러닝"
        RunHistoryFilter.INTERVAL -> "인터벌 러닝"
    }).joinToString(" · ").ifEmpty { null }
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
        WatchImportEntry(state.records)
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
                TextButton(onClick = onCloset,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                    modifier = modifier.heightIn(min = 56.dp).testTag("open_closet")) {
                    Icon(Icons.Outlined.Checkroom, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("미니미 꾸미기")
                }
            }, second = { modifier ->
                TextButton(onClick = { scope.launch { historyControls.bringIntoView() } }, shape = RunmoniShapes.Action,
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
                    onDay = if (filteredHistory.isEmpty()) null else ({ pickingDay = true }),
                    filter = trainingFilter.takeIf { state.records.isNotEmpty() }, onFilter = { trainingFilter = it },
                    environment = environment, onEnvironment = { environment = it },
                    onPrevious = { referenceEpoch = when (period) { 0 -> reference.minusDays(1); 1 -> reference.minusMonths(1); else -> reference.minusYears(1) }.toEpochDay() },
                    onNext = { referenceEpoch = when (period) { 0 -> reference.plusDays(1); 1 -> reference.plusMonths(1); else -> reference.plusYears(1) }.toEpochDay() },
                )
            }
            if (!inPeriod(today)) TextButton(onClick = { referenceEpoch = today.toEpochDay() },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("history_return_current")) {
                        Text(when (period) { 0 -> "오늘로"; 1 -> "이번 달로"; else -> "올해로" })
                    }
            RunPersistenceNotice(state.runPersistence, actions::retryRunPersistence)
            Column(Modifier.fillMaxWidth()
                .testTag("history_period_summary"), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(trainingName?.let { "$it 총 거리" } ?: "총 거리", style = MaterialTheme.typography.bodyMedium, color = RunmoniColors.Muted)
                val unavailable = !historyReady && state.records.isEmpty()
                if (records.isNotEmpty() && records.all { it.distanceMeters == 0.0 && (it.indoor != null || it.watchSource != null) })
                    Text("시간만 기록", style = MaterialTheme.typography.headlineMedium)
                else DistanceNumber((if (unavailable) "—" else distance(records.sumOf { it.distanceMeters })) + " km", RunmoniColors.Ink, maxSize = 48f)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (unavailable) "러닝 —회" else "러닝 ${records.size}회", style = MaterialTheme.typography.titleMedium,
                        color = RunmoniColors.Ink, modifier = Modifier.testTag("history_run_count"))
                    val watch = records.filter { it.watchSource != null }
                    val active = records.filter { it.watchSource == null }
                    Text(if (unavailable || watch.isNotEmpty() && active.isEmpty()) "시간 —" else "시간 ${duration(active.sumOf { it.activeDurationMillis })}",
                        style = MaterialTheme.typography.titleMedium, color = RunmoniColors.Ink,
                        modifier = Modifier.testTag("history_active_duration"))
                    if (watch.isNotEmpty()) Text("워치 경과 ${duration(watch.sumOf { it.elapsedDurationMillis })} · 휴식 포함 가능",
                        style = MaterialTheme.typography.bodyMedium, color = RunmoniColors.Muted)
                }
                if (period != 0 && records.any { it.distanceMeters > 0 }) PeriodBars(records,reference,zone,period == 2) {
                    referenceEpoch = it.toEpochDay()
                    period = if (period == 2) 1 else 0
                }
                if (state.records.isNotEmpty() && !historyReady)
                    Text("마지막으로 불러온 기록 기준", style = MaterialTheme.typography.bodyMedium, color = RunmoniColors.Muted)
            }
            HorizontalDivider(color = RunmoniColors.Line)
            if (records.isEmpty()) {
                if (trainingName != null && state.records.isNotEmpty()) {
                    val title = if (historyReady) "이 기간에 $trainingName 기록이 없어요"
                        else "이 기간에 불러온 $trainingName 기록이 없어요"
                    if (filteredHistory.isEmpty()) EmptyCard(title, "", "전체 기록 보기") { trainingFilter = RunHistoryFilter.ALL; environment = RunHistoryFilter.ALL }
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
            val favorites = remember(state.records, trainingJournal) {
                state.records.filter { it.hasRoute && trainingJournal.prefs.getBoolean("savedCourse.${it.id}",false) }
            }
            if (favorites.isNotEmpty()) {
                var expanded by rememberSaveable { mutableStateOf(false) }
                ValueRow("자주 뛰는 코스", "${favorites.size}개 · ${if(expanded) "접기" else "보기"}","saved_courses") {expanded=!expanded}
                if (expanded) favorites.forEach { r ->
                    ValueRow(dateTime(r.startedAtMillis), "${distance(r.distanceMeters)} km", "course_${r.id}") {onRecord(r)}
                }
            }
            if (state.records.isNotEmpty()) RunPersonalRecordsSection(state.records,
                today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1,
                zone, cached = !historyReady, onRecord = onRecord)
            if (records.isNotEmpty()) Column(Modifier.fillMaxWidth()) {
                var visible by rememberSaveable(referenceEpoch, period, environment, trainingFilter) { mutableIntStateOf(24) }
                records.take(visible).forEachIndexed { index, record ->
                    if (index == 0) Box(Modifier.bringIntoViewRequester(latestRecord)) { RecordRow(record) { onRecord(record) } }
                    else RecordRow(record) { onRecord(record) }
                }
                if (visible < records.size) TextButton({ visible += 24 },Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text("이전 기록 더 보기 · ${records.size - visible}개 남음")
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
private fun ProfileArtwork(avatar: AvatarStyle) {
    val width = if (LocalDensity.current.fontScale >= 1.3f) 64.dp else 88.dp
    StudioAvatarStage(avatar, Modifier.width(width).height(width * 1.5f), running = true)
}

@Composable
private fun HistoryPeriodNavigation(label: String, onPrevious: () -> Unit, onNext: () -> Unit,
    onDay: (() -> Unit)?, filter: RunHistoryFilter?, onFilter: (RunHistoryFilter) -> Unit, environment: RunHistoryFilter, onEnvironment: (RunHistoryFilter) -> Unit) {
    val dates: @Composable RowScope.() -> Unit = {
        IconButton(onPrevious, Modifier.size(48.dp).testTag("history_previous")) {
            Icon(Icons.Outlined.ChevronLeft, "이전 기간")
        }
        Row(Modifier.weight(1f).then(if (onDay == null) Modifier else Modifier
            .clickable(role = Role.Button, onClickLabel = "기록일 선택", onClick = onDay).testTag("history_pick_day"))
            .heightIn(min = 48.dp).semantics { liveRegion = LiveRegionMode.Polite },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            Text(label, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center, modifier = Modifier.weight(1f,false))
            if (onDay != null) Icon(Icons.Outlined.ExpandMore, null, Modifier.size(18.dp))
        }
        IconButton(onNext, Modifier.size(48.dp).testTag("history_next")) {
            Icon(Icons.Outlined.ChevronRight, "다음 기간")
        }
    }
    val selector: @Composable () -> Unit = {
        if (filter != null) {
            var open by remember { mutableStateOf(false) }
            val names = mapOf(RunHistoryFilter.ALL to "전체", RunHistoryFilter.GOAL to "목표", RunHistoryFilter.INTERVAL to "인터벌",
                RunHistoryFilter.INDOOR to "실내", RunHistoryFilter.OUTDOOR to "야외")
            Box {
                TextButton({ open = true },Modifier.testTag("history_training_filters"),contentPadding = PaddingValues(horizontal = 6.dp)) {
                    Icon(Icons.Outlined.Tune, "훈련 유형",Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(listOf(environment,filter).filter { it != RunHistoryFilter.ALL }.joinToString(" · ") { names.getValue(it) }.ifEmpty { "전체" })
                }
                DropdownMenu(open, { open = false }) {
                    listOf(true,false).forEach { indoor ->
                        val selected = if (indoor) environment else filter
                        Text(if (indoor) "러닝 환경" else "훈련 유형", Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            color = RunmoniColors.Muted, style = MaterialTheme.typography.bodySmall)
                        Column(Modifier.selectableGroup()) {
                            val types = if (indoor) listOf(RunHistoryFilter.ALL,RunHistoryFilter.INDOOR,RunHistoryFilter.OUTDOOR)
                                else listOf(RunHistoryFilter.ALL,RunHistoryFilter.GOAL,RunHistoryFilter.INTERVAL)
                            types.forEach { type ->
                                Row(Modifier.widthIn(min = 178.dp).heightIn(min = 48.dp)
                                    .selectable(type == selected,role = Role.RadioButton) {
                                        open = false
                                        if (indoor) onEnvironment(type) else onFilter(type)
                                    }.testTag(if (indoor && type == RunHistoryFilter.ALL) "history_environment_all" else "history_training_${type.name.lowercase()}")
                                    .padding(horizontal = 16.dp),verticalAlignment = Alignment.CenterVertically) {
                                    Text(names.getValue(type),Modifier.weight(1f))
                                    if (selected == type) Icon(Icons.Outlined.Check,null,Modifier.size(18.dp),tint = RunmoniColors.Coral)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth < 324.dp || LocalDensity.current.fontScale > 1.18f) {
            Column {
                Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically,content = dates)
                selector()
            }
        } else Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
            dates()
            selector()
        }
    }
}

@Composable
private fun PeriodBars(records: List<RunRecord>, reference: LocalDate, zone: ZoneId, yearly: Boolean,
    onSelect: (LocalDate) -> Unit) {
    val totals = remember(records, reference, zone, yearly) {
        DoubleArray(if (yearly) 12 else reference.lengthOfMonth()).apply {
            records.forEach { record ->
                val date = Instant.ofEpochMilli(record.startedAtMillis).atZone(zone).toLocalDate()
                val i = if (yearly) date.monthValue else date.dayOfMonth
                this[i-1] += record.distanceMeters.takeIf { it.isFinite() && it > 0 } ?: 0.0
            }
        }
    }
    val max = totals.maxOrNull() ?: return
    if (max <= 0) return
    val last = totals.indexOfLast { it > 0 }
    val ink = RunmoniColors.Ink
    val accent = RunmoniColors.Coral
    val rule = RunmoniColors.Line
    val suffix = if(yearly) "월" else "일"
    fun open(index: Int) {
        onSelect(if (yearly) reference.withDayOfMonth(1).withMonth(index+1) else reference.withDayOfMonth(index+1))
    }
    Column(Modifier.fillMaxWidth().testTag("history_chart")) {
        Canvas(Modifier.fillMaxWidth().height(104.dp)
            .semantics {
                contentDescription = "거리 그래프, 가장 최근 ${last+1}$suffix ${distance(totals[last])} km"
                customActions = totals.indices.filter { totals[it] > 0 }.map { index ->
                    CustomAccessibilityAction("${index+1}$suffix ${distance(totals[index])} km") { open(index); true }
                }
            }
            .pointerInput(totals) {
                detectTapGestures { position ->
                    val width = size.width.toFloat() / totals.size
                    fun distanceToBar(index: Int) = kotlin.math.abs(position.x - width * (index + .5f))
                    totals.indices.filter { totals[it] > 0 }.minByOrNull(::distanceToBar)
                        ?.takeIf { distanceToBar(it) <= maxOf(24.dp.toPx(), width / 2) }?.let(::open)
                }
            }) {
            val cell = size.width / totals.size
            for (j in 0..3) {
                val y = size.height * j / 3f
                drawLine(rule, Offset(0f,y),Offset(size.width,y),1.dp.toPx())
            }
            totals.forEachIndexed { i,meters ->
                val h = if (meters == 0.0) 3.dp.toPx() else maxOf(6.dp.toPx(), (meters/max).toFloat()*size.height)
                val w = minOf(cell*.62f,16.dp.toPx())
                drawRoundRect(if (meters==0.0) rule else if(i==last) accent else ink,
                    Offset(cell*(i+.5f)-w/2,size.height-h),Size(w,h),CornerRadius(2.dp.toPx()))
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp),horizontalArrangement = Arrangement.SpaceBetween) {
            val ticks = if (yearly) listOf(1,4,7,10,12) else listOf(1,8,15,22,totals.size)
            ticks.forEach { Text("$it$suffix", style = MaterialTheme.typography.labelSmall,color = RunmoniColors.Muted) }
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

@Composable
private fun HomeMeeting(party: Party, now: Long, prepare: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val left = (party.startsAtMillis - now + 59_999L) / 60_000L
    var copied by remember(party) { mutableStateOf(false) }
    ScreenSection(if (left > 0) "모임까지 ${left}분" else "모임이 시작됐어요",
        action = "출발 준비", onAction = prepare, modifier = Modifier.testTag("home_meeting")) {
        PartySummary(party, prepare)
        if (party.kind == PartyKind.LOCAL && party.meetingLabel.isNotBlank()) {
            TextButton(onClick = {
                if (party.nearStart(System.currentTimeMillis())) {
                    context.getSystemService(android.content.ClipboardManager::class.java)?.let {
                        it.setPrimaryClip(android.content.ClipData.newPlainText("집결지", party.meetingLabel))
                        copied = true
                    }
                }
            }, modifier = Modifier.testTag("home_meeting_copy")) {
                Icon(Icons.Outlined.ContentCopy, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (copied) "복사됨" else "집결지 복사")
            }
        }
    }
}
