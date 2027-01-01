package com.runmoni.app.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.material.icons.outlined.ContentCopy
import com.runmoni.app.data.coach
import android.provider.CalendarContract
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.runmoni.app.domain.*

private fun Party.canAddToCalendar(now: Long) = (joined || isOrganizer) && !cancelled && startsAtMillis > now

private fun Party.calendarDraft() = Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI).apply {
    putExtra(CalendarContract.Events.TITLE, title)
    putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, startsAtMillis)
    if (kind == PartyKind.LOCAL && meetingLabel.isNotBlank())
        putExtra(CalendarContract.Events.EVENT_LOCATION, meetingLabel)
}

@Composable
internal fun PartyDialog(state: AppState, original: Party, actions: AppActions, onRun: () -> Unit = {}, onSignIn: () -> Unit = {}, onDismiss: () -> Unit) {
    val party = state.parties.firstOrNull { it.id == original.id } ?: original
    val crew = state.crews.firstOrNull { it.id == party.crewId }
    val context = LocalContext.current
    val clock = LocalPartyWallClock.current
    val gathering = party.startsAtMillis - PARTY_MEETING_WINDOW
    val now = rememberPartyScheduleTime(listOf(gathering, party.startsAtMillis, party.startsAtMillis + PARTY_MEETING_WINDOW))
    val imminent = now >= gathering && party.canPrepare(now) && crew?.joined == true
    val latestState by rememberUpdatedState(state)
    val interactionContext = remember(party.id, party.crewId, state.communityBackend, state.communityUid, state.signedIn) { Any() }
    val latestContext by rememberUpdatedState(interactionContext)
    var calendarUnavailable by remember(interactionContext) { mutableStateOf(false) }
    var confirmation by remember(interactionContext) { mutableStateOf(false) }
    var deleteRequest by remember(interactionContext) { mutableStateOf<Any?>(null) }
    var pageAlive by remember { mutableStateOf(true) }
    DisposableEffect(Unit) { onDispose { pageAlive = false; deleteRequest = null } }
    val canDelete = crew?.isOwner == true || party.isOrganizer
    val latestCanDelete by rememberUpdatedState(canDelete && !state.busy)
    val partyScroll = rememberScrollState()
    val initiallyPresent = remember { state.parties.any { it.id == original.id } }
    val latestPartyPresent by rememberUpdatedState(!initiallyPresent || state.parties.any { it.id == party.id })
    LaunchedEffect(canDelete) { if (!canDelete) { confirmation = false; deleteRequest = null } }
    LaunchedEffect(state.parties) { if (initiallyPresent && state.parties.none { it.id == original.id }) onDismiss() }
    BackHandler(enabled = !confirmation, onBack = onDismiss)
    val preparation: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(if (party.kind == PartyKind.LOCAL) "현장 러닝" else "각자의 장소에서 함께 뛰기",
                style = MaterialTheme.typography.bodyMedium, color = RunmoniColors.Muted)
            if (party.canPrepare(now) && crew?.joined == true) {
                val goal = RunGoal.kilometers(party.distanceKm)
                val inProgress = state.activeRun.phase != RunPhase.IDLE || state.indoorTimer != null
                var preview by remember(interactionContext, goal, inProgress) { mutableStateOf(false) }
                fun apply() {
                    val snapshot = latestState
                    val current = snapshot.parties.firstOrNull { it.id == party.id && it.crewId == party.crewId &&
                        it.canPrepare(clock()) }
                    if (!pageAlive || latestContext !== interactionContext || current == null ||
                        snapshot.crews.none { it.id == current.crewId && it.joined } ||
                        snapshot.runPersistence.finishing) return
                    if (snapshot.activeRun.phase == RunPhase.IDLE && snapshot.indoorTimer == null) {
                        if (!preview || goal == null || RunGoal.kilometers(current.distanceKm) != goal) return
                        actions.prepareParty(goal, current.id)
                    }
                    onDismiss()
                    onRun()
                }
                if (!inProgress) {
                    PartyLocation(state, actions)
                    SmallNote("개인 코스·반환 알림·인터벌·혼합 훈련은 이번만 제외해요.")
                }
                Button(onClick = { if (inProgress) apply() else preview = true },
                    enabled = inProgress || goal != null && !state.runPersistence.finishing,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("party_prepare")) {
                    Text(if (inProgress) "러닝으로 돌아가기" else goal?.let { "${it.label} 러닝 준비" } ?: "거리 확인 필요")
                }
                if (preview && goal != null && !inProgress) PartyPreparation(state, party, goal,
                    { preview = false }, { apply() })
                SmallNote("일정 알림은 내 캘린더에서 정할 수 있어요. 완주 후 파티 채팅에서 직접 기록을 인증해요.")
            }
            if (!party.cancelled && (party.joined || party.isOrganizer) && !party.canPrepare(now))
                SmallNote("모임 시각에서 한 시간이 지나 파티 출발을 마감했어요.")
            else SmallNote("파티 참가만으로 GPS 위치가 공유되지는 않아요.")
        }
    }
    Surface(Modifier.fillMaxSize().testTag("party_detail"), color = RunmoniColors.Cream) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.union(WindowInsets.ime))) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                Row(Modifier.widthIn(max = RunmoniLayout.ContentWidth).fillMaxWidth().heightIn(min = 64.dp)
                    .padding(start = pageGutter(), end = 8.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp).testTag("back_party")) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "뒤로가기") }
                    Text("파티", style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f).semantics { heading() })
                }
            }
            HorizontalDivider(color = RunmoniColors.Line)
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                Column(Modifier.widthIn(max = RunmoniLayout.ContentWidth).fillMaxSize()
                    .verticalScroll(partyScroll).testTag("party_content")
                    .padding(start = pageGutter(), end = pageGutter(), top = 20.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(RunmoniLayout.PageGap)) {
                    if (imminent) {
                        Row(Modifier.fillMaxWidth().background(Brush.linearGradient(
                            listOf(Color(0xff293342), Color(0xff14181b))), RunmoniShapes.Surface)
                            .padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(crew?.name.orEmpty(), color = Color(0xffd2deee),
                                    modifier = Modifier.testTag("parent_crew_name"))
                                Text(party.title, color = Color.White, style = MaterialTheme.typography.titleLarge,
                                    modifier = Modifier.semantics { heading() })
                                Text(RunGoal.kilometers(party.distanceKm)?.label ?: "거리 확인 필요",
                                    color = Color.White, style = MaterialTheme.typography.headlineLarge)
                            }
                            AvatarMini(state.profile.avatar, Modifier.width(86.dp).height(129.dp),
                                running = rememberPageAnimationsEnabled(), decorative = true)
                        }
                    } else Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Outlined.Groups, null, tint = RunmoniColors.Primary, modifier = Modifier.size(20.dp))
                            Text(crew?.name ?: "이전 버전 파티", style = MaterialTheme.typography.bodyMedium,
                                color = RunmoniColors.Primary, modifier = Modifier.testTag("parent_crew_name"))
                        }
                        Text(party.title, style = MaterialTheme.typography.headlineMedium,
                            modifier = Modifier.semantics { heading() })
                    }
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Icon(Icons.Outlined.Event, null, tint = RunmoniColors.Primary, modifier = Modifier.size(24.dp))
                            Text(dateTime(party.startsAtMillis), style = MaterialTheme.typography.titleLarge,
                                color = RunmoniColors.Primary, modifier = Modifier.weight(1f))
                        }
                        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Icon(Icons.Outlined.LocationOn, null, tint = RunmoniColors.Primary, modifier = Modifier.size(24.dp))
                            PartyFact(if (party.kind == PartyKind.LOCAL) "모이는 곳" else "출발 장소",
                                if (party.kind == PartyKind.LOCAL) party.meetingLabel.ifBlank { "모이는 장소 미정" } else "각자의 러닝 코스",
                                Modifier.weight(1f))
                            if (imminent && party.kind == PartyKind.LOCAL && party.meetingLabel.isNotBlank()) {
                                var copied by remember(interactionContext, party.meetingLabel) { mutableStateOf(false) }
                                TextButton(onClick = {
                                    val latest = latestState
                                    if (pageAlive && latestContext === interactionContext &&
                                        latest.parties.any { it == party && it.canPrepare(clock()) } &&
                                        latest.crews.any { it.id == party.crewId && it.joined }) {
                                        context.getSystemService(ClipboardManager::class.java)
                                            ?.setPrimaryClip(ClipData.newPlainText("집결지", party.meetingLabel))
                                        copied = true
                                    }
                                }, modifier = Modifier.heightIn(min = 48.dp).testTag("party_copy_meeting")) {
                                    Icon(Icons.Outlined.ContentCopy, null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (copied) "복사됨" else "집결지 복사")
                                }
                            }
                        }
                        if (imminent) PartyFact("목표 페이스", party.paceLabel)
                        else AdaptiveActions(
                            first = { modifier -> PartyFact("거리", "${party.distanceKm} km", modifier) },
                            second = { modifier -> PartyFact("페이스", party.paceLabel, modifier) },
                        )
                        if (imminent) preparation()
                        if (party.canAddToCalendar(now)) {
                            TextButton(onClick = {
                                val current = latestState.parties.firstOrNull { it.id == party.id && it.crewId == party.crewId }
                                if (pageAlive && latestContext === interactionContext && current?.canAddToCalendar(clock()) == true) {
                                    calendarUnavailable = try {
                                        context.startActivity(current.calendarDraft())
                                        false
                                    } catch (_: ActivityNotFoundException) { true }
                                    catch (_: SecurityException) { true }
                                }
                            }, shape = RunmoniShapes.Action, modifier = Modifier.heightIn(min = 48.dp)
                                .padding(start = 36.dp).testTag("party_calendar")) { Text("내 캘린더에 추가") }
                            if (calendarUnavailable) Text("캘린더 앱을 열 수 없어요. 일정 앱을 설치하거나 사용 설정해 주세요.",
                                style = MaterialTheme.typography.bodySmall, color = RunmoniColors.CoralInk,
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("참가 인원 ${party.participantCount} / ${party.capacity}명",
                                style = MaterialTheme.typography.bodyLarge)
                            if (party.isOrganizer || party.joined) Text(if (party.isOrganizer) "파티 주최자" else "참가 신청됨",
                                style = MaterialTheme.typography.bodyMedium, color = RunmoniColors.Primary)
                        }
                    }
                    if (party.cancelled) Text("취소된 파티예요", style = MaterialTheme.typography.bodyMedium, color = RunmoniColors.Muted)
                    else if (crew == null) SmallNote("이전 버전에서 만든 파티예요. 새로운 파티는 크루 안에서 만들 수 있어요.")
                    else if (!party.isOrganizer && !party.joined) {
                        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(shape = RunmoniShapes.Action, onClick = {
                                val current = latestState
                                val latestParty = current.parties.firstOrNull { it.id == party.id && it.crewId == party.crewId }
                                if (pageAlive && latestContext === interactionContext && !current.busy &&
                                    latestParty != null && current.crews.any { it.id == latestParty.crewId } &&
                                    latestParty.hasOpenRegistration(clock())) {
                                    if (current.signedIn) actions.joinParty(latestParty.id) else onSignIn()
                                }
                            }, enabled = !state.busy && party.hasOpenRegistration(now),
                                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("join_party_${party.id}")) {
                                Text(if (!crew.joined) "크루 가입하고 참가" else "파티 참가하기")
                            }
                            if (party.startsAtMillis <= now) Text("참가 신청 시간이 지났어요.",
                                style = MaterialTheme.typography.bodySmall, color = RunmoniColors.Muted,
                                modifier = Modifier.testTag("party_registration_closed").semantics { liveRegion = LiveRegionMode.Polite })
                            else if (party.participantCount >= party.capacity) SmallNote("정원이 가득 찼어요.")
                        }
                    }
                    if (party.joined && !party.cancelled && crew?.joined == true) Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(shape = RunmoniShapes.Action, onClick = { actions.openChat("party:${party.id}", party.title) },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("open_party_chat")) {
                            Icon(Icons.Outlined.ChatBubbleOutline, null, Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp)); Text("파티 공지 · 채팅")
                        }
                        if (state.communityBackend == CommunityBackend.HTTP) AudioPanel(state.audio, actions, "party:${party.id}")
                    }
                    HorizontalDivider(color = RunmoniColors.Line)
                    if (!imminent) preparation()
                    if (!party.cancelled && crew != null && !party.isOrganizer && party.joined) {
                        TextButton(shape = RunmoniShapes.Action, onClick = { if (!state.signedIn) onSignIn() else actions.leaveParty(party.id) },
                            enabled = !state.busy, modifier = Modifier.heightIn(min = 48.dp).testTag("join_party_${party.id}")) { Text("파티 나가기") }
                    }
                    if (canDelete) ScreenSection("파티 관리") {
                        TextButton(shape = RunmoniShapes.Action, onClick = {
                            if (pageAlive && latestContext === interactionContext && latestCanDelete && latestPartyPresent) {
                                deleteRequest = Any(); confirmation = true
                            }
                        }, enabled = !state.busy,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("delete_party_${party.id}")) {
                            Text("파티 삭제", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }
    if (confirmation) {
        val expectedRequest = deleteRequest
        val dismissConfirmation: () -> Unit = {
            if (deleteRequest === expectedRequest) { confirmation = false; deleteRequest = null }
        }
        DismissibleAlertDialog(shape = RunmoniShapes.Dialog, onDismissRequest = dismissConfirmation, title = { Text("파티를 삭제할까요?") },
        text = { DialogMessage("크루의 파티 목록에서 사라지고 더 이상 참가하거나 채팅할 수 없어요. 대화 기록과 내 러닝 기록은 보관돼요.") },
        confirmButton = { TextButton(shape = RunmoniShapes.Action, onClick = {
            if (pageAlive && expectedRequest != null && deleteRequest === expectedRequest && confirmation &&
                latestContext === interactionContext && latestCanDelete && latestPartyPresent) {
                confirmation = false; deleteRequest = null; actions.deleteParty(party.id)
            }
        }, enabled = !state.busy && canDelete && latestPartyPresent, modifier = Modifier.heightIn(min = 48.dp).testTag("confirm_delete_party")) { Text("삭제", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(shape = RunmoniShapes.Action, onClick = dismissConfirmation, modifier = Modifier.heightIn(min = 48.dp).testTag("cancel_delete_party")) { Text("유지하기") } })
    }
}

@Composable
private fun PartyFact(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = RunmoniColors.Muted)
        Text(value, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun PartyPreparation(state: AppState, party: Party, goal: RunGoal, dismiss: () -> Unit, confirm: () -> Unit) {
    TrainingSheet(if (party.kind == PartyKind.LOCAL) "현장 파티" else "온라인 파티", dismiss, footer = {
        Button(onClick = confirm, modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp).testTag("party_apply"),
            colors = ButtonDefaults.buttonColors(containerColor = RunmoniColors.Coral, contentColor = Color.Black)) {
            Text("야외 ${goal.label} 준비")
        }
    }) {
        Row(Modifier.fillMaxWidth().background(Brush.linearGradient(
            listOf(Color(0xff171931), Color(0xff523149), Color(0xffd76655))), RunmoniShapes.Surface)
            .padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(dateTime(party.startsAtMillis), color = Color(0xffffd7be), style = MaterialTheme.typography.labelLarge)
                Text(party.title, color = Color.White, style = MaterialTheme.typography.titleLarge)
                Text(goal.label, color = Color.White, style = MaterialTheme.typography.headlineLarge)
            }
            AvatarMini(state.profile.avatar, Modifier.width(94.dp).height(141.dp),
                running = rememberPageAnimationsEnabled(), decorative = true)
        }
        Text("파티 훈련으로 바꿀까요?", Modifier.padding(top = 20.dp), style = MaterialTheme.typography.titleLarge)
        SmallNote("시작 전까지 이전 훈련으로 돌아갈 수 있어요.")
        val current = if (state.prepareIndoor) state.indoorGoal?.label ?:
            if (state.indoorInterval != null) "인터벌" else "자유 러닝"
        else state.trainingDraft?.lesson?.title ?: state.plannedRunGoal?.label ?:
            if (state.plannedRunInterval != null) "인터벌" else "자유 러닝"
        val mixed = rememberJournal().prefs.coach().custom
        val exclusions = buildList {
            if (state.trainingDraft != null) add("개인 훈련")
            if (state.turnPlan?.follows == true) add("개인 코스")
            if (state.turnPlan != null && state.turnPlan?.follows == false) add("반환 알림")
            if (state.plannedRunInterval != null) add("인터벌")
            if (mixed) add("혼합 훈련")
        }
        if (exclusions.isNotEmpty()) SmallNote("이번에 제외할 설정  ·  " + exclusions.joinToString(" · "))
        listOf(Triple("항목", "현재 준비", "파티 훈련"),
            Triple("환경", if (state.prepareIndoor) "실내" else "야외", "야외"),
            Triple("목표", current, goal.label)
        ).forEachIndexed { index, row ->
            Row(Modifier.fillMaxWidth().padding(vertical = 14.dp)) {
                listOf(row.first, row.second, row.third).forEachIndexed { column, value ->
                    Text(value, Modifier.weight(1f), style = if (index == 0 || column == 0)
                        MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleSmall,
                        color = if (index == 0 || column == 0) RunmoniColors.Muted else RunmoniColors.Ink,
                        textAlign = if (column == 0) androidx.compose.ui.text.style.TextAlign.Start
                            else androidx.compose.ui.text.style.TextAlign.End)
                }
            }
            HorizontalDivider(color = RunmoniColors.Line)
        }
        PartyLocation(state)
        SmallNote("운동은 각자 시작해요. 위치 공개 설정은 그대로 유지돼요.")
    }
}

internal fun AppState.partyLocationLabel(): String {
    val current = when {
        publicLocation -> "공유 중"
        sharing.busy -> "연결 중"
        sharing.error != null -> "공유 오류"
        else -> "공유 전"
    }
    val scope = when {
        !sharingPreferenceEnabled -> "공유 안 함"
        singleRunSharing -> "이번만"
        else -> "매번"
    }
    return "지금 $current → 출발 후 $scope"
}

@Composable
private fun PartyLocation(state: AppState, actions: AppActions? = null) {
    val enabled = state.publicLocation || state.sharingPreferenceEnabled || state.sharing.busy
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("위치 공개", style = MaterialTheme.typography.titleSmall)
            Text(state.partyLocationLabel(), style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.testTag("party_location_scope").semantics { liveRegion = LiveRegionMode.Polite })
            if (enabled) SmallNote("파티 밖의 다른 연결 사용자에게도 약 100m 단위로 보여요.")
        }
        if (actions != null && (enabled || state.signedIn && state.communityBackend == CommunityBackend.FIREBASE))
            TextButton({ actions.setPublicLocation(!enabled) }, modifier = Modifier.heightIn(min = 48.dp)
                .testTag("party_location_settings")) { Text(if (enabled) "공유 끄기" else "공개 설정") }
    }
}
