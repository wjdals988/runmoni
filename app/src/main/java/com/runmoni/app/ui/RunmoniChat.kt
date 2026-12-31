@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.runmoni.app.ui

import androidx.activity.compose.BackHandler
import android.animation.ValueAnimator
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.runmoni.app.domain.*
import kotlinx.coroutines.launch

/** One Activity window owns the system bars, IME and full-screen chat. */
@Composable
internal fun ChatScreen(state: AppState, actions: AppActions) {
    key(state.openedRoomId, state.communityBackend, state.communityUid, state.apiUrl, state.signedIn) {
        ChatRoomContent(state, actions)
    }
}

@Composable
private fun ChatRoomContent(state: AppState, actions: AppActions) {
    var input by rememberSaveable { mutableStateOf("") }
    var notice by rememberSaveable(state.openedRoomId) { mutableStateOf(false) }
    var noticesOnly by remember(state.openedRoomId) { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var sendUnconfirmed by rememberSaveable { mutableStateOf(false) }
    val crewId = if (state.openedRoomId.startsWith("crew:")) state.openedRoomId.removePrefix("crew:") else state.parties.firstOrNull { "party:${it.id}" == state.openedRoomId }?.crewId
    val crew = state.crews.firstOrNull { it.id == crewId }
    val canNotice = if (state.communityBackend == CommunityBackend.FIREBASE) state.chatCanNotice else state.crews.any { it.id == crewId && (it.isOwner || it.isDj) } || state.parties.any { "party:${it.id}" == state.openedRoomId && it.isOrganizer }
    val messages = state.messages.filter { it.roomId == state.openedRoomId && (!noticesOnly || it.notice) }.sortedBy { it.createdAtMillis }
    val scroll = key(state.openedRoomId, noticesOnly) { rememberLazyListState() }
    var followLatest by remember(state.openedRoomId, noticesOnly) { mutableStateOf(true) }
    var unread by remember(state.openedRoomId, noticesOnly) { mutableIntStateOf(0) }
    var lastId by remember(state.openedRoomId, noticesOnly) { mutableStateOf<String?>(null) }
    var challenge by remember { mutableStateOf(false) }
    var retryId by rememberSaveable { mutableStateOf<String?>(null) }
    var retryNotice by rememberSaveable { mutableStateOf(false) }
    fun editDraft(text: String) {
        if (input != text) {
            retryId = null
            sendUnconfirmed = false
            input = text
        }
    }
    if (challenge) CrewChallenge(state, { editDraft(it); notice = false }, { challenge = false }, actions as? ChatDelivery)
    val scope = rememberCoroutineScope()
    LaunchedEffect(scroll) {
        snapshotFlow { scroll.isScrollInProgress to scroll.canScrollForward }.collect { (moving,more) ->
            if (moving || !more) followLatest = !more
            if (!more) unread = 0
        }
    }
    LaunchedEffect(scroll,messages.lastOrNull()?.id) {
        val previous = messages.indexOfLast { it.id == lastId }
        lastId = messages.lastOrNull()?.id
        if (followLatest) {
            withFrameNanos { }
            scroll.scrollToItem(messages.size)
        } else if (messages.isNotEmpty()) unread += if (previous < 0) 1 else messages.lastIndex-previous
    }
    var menuExpanded by remember(state.openedRoomId) { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val close: () -> Unit = { keyboard?.hide(); focusManager.clearFocus(force = true); actions.closeChat() }
    val imeVisible = WindowInsets.isImeVisible
    BackHandler(enabled = !imeVisible, onBack = close)
    LaunchedEffect(canNotice) { if (!canNotice) notice = false }
    BoxWithConstraints(Modifier.fillMaxSize().background(RunmoniColors.Cream)
        .pointerInput(state.openedRoomId) { detectTapGestures { focusManager.clearFocus() } }
        .windowInsetsPadding(WindowInsets.safeDrawing.union(WindowInsets.ime))
        .padding(vertical = 8.dp)) {
        val compact = imeVisible || maxHeight < 480.dp ||
            (LocalDensity.current.fontScale >= 1.3f && maxHeight < 720.dp)
        val composerMaxLines = if (maxHeight < 300.dp) 1 else if (compact) 2 else 4
        LaunchedEffect(maxHeight, compact) { if (followLatest) { withFrameNanos { }; scroll.scrollToItem(messages.size) } }
        Surface(Modifier.widthIn(max = RunmoniLayout.ContentWidth).fillMaxSize().align(Alignment.Center).testTag("chat_dialog").semantics {
            testTagsAsResourceId = true; paneTitle = "채팅 · ${state.openedRoomTitle}"
        }, color = RunmoniColors.Cream) {
            Column(Modifier.padding(horizontal = pageGutter()), verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp)) {
                Row(Modifier.fillMaxWidth().heightIn(min = if (compact) 48.dp else 64.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IconButton(onClick = close, modifier = Modifier.size(48.dp).testTag("close_chat")) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, "채팅 닫기")
                    }
                    IconButton({ challenge = true },enabled = !sending && input.isBlank()) {
                        Icon(Icons.Outlined.EmojiEvents,"챌린지 · 러닝 인증")
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(if (notice) "공지 작성 · ${state.openedRoomTitle}" else state.openedRoomTitle,
                            style = if (compact) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleLarge,
                            modifier = Modifier.semantics { heading() },
                            maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis)
                        if (!compact && state.openedRoomId.startsWith("crew:") && crew != null) Text("크루 멤버 ${crew.memberCount}명",
                            style = MaterialTheme.typography.bodyMedium, color = RunmoniColors.Muted)
                    }
                    Box {
                        IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(48.dp).testTag("chat_options")) { Icon(Icons.Outlined.MoreVert, "채팅 보기와 공지 설정") }
                        DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                            DropdownMenuItem(text = { Text("전체 채팅 보기") }, onClick = { noticesOnly = false; menuExpanded = false }, trailingIcon = { if (!noticesOnly) Icon(Icons.Outlined.Check, null) }, modifier = Modifier.semantics { stateDescription = if (!noticesOnly) "선택됨" else "선택 안 됨" })
                            DropdownMenuItem(text = { Text("공지만 보기") }, onClick = { noticesOnly = true; menuExpanded = false }, trailingIcon = { if (noticesOnly) Icon(Icons.Outlined.Check, null) }, modifier = Modifier.semantics { stateDescription = if (noticesOnly) "선택됨" else "선택 안 됨" })
                            if (canNotice) DropdownMenuItem(text = { Text("공지로 보내기") }, onClick = { notice = !notice; menuExpanded = false }, trailingIcon = { if (notice) Icon(Icons.Outlined.Check, null) }, modifier = Modifier.semantics { stateDescription = if (notice) "선택됨" else "선택 안 됨" })
                        }
                    }
                }
                if (state.communityBackend == CommunityBackend.FIREBASE && state.chatFromCache) Text("연결 확인 중 · 저장된 메시지", style = MaterialTheme.typography.bodySmall, color = RunmoniColors.RouteBlue, modifier = Modifier.testTag("chat_connection_status"))
                if (!compact) Column(Modifier.testTag("chat_filters")) {
                    DestinationTabs(listOf("전체 채팅", "공지"), if (noticesOnly) 1 else 0,
                        { noticesOnly = it == 1 }, "chat_scope")
                }
                if (compact) HorizontalDivider(color = RunmoniColors.Line)
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    LazyColumn(Modifier.fillMaxSize().testTag("chat_history"), state = scroll, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (messages.isEmpty()) item {
                            if (state.communityBackend == CommunityBackend.FIREBASE && state.chatFromCache) EmptyCard("메시지 불러오는 중", "")
                            else EmptyCard(if (noticesOnly) "아직 공지가 없어요" else "첫 메시지를 보내보세요", "")
                        }
                        items(messages, key = { it.id }) { message ->
                            key(message.id) {
                                Column(Modifier.fillMaxWidth(), horizontalAlignment = if (message.mine && !message.notice) Alignment.End else Alignment.Start,
                                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    FlowRow(Modifier.padding(horizontal = 4.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        if (message.notice) Icon(Icons.Outlined.Campaign, null, tint = RunmoniColors.RouteBlue,
                                            modifier = Modifier.size(18.dp))
                                        Text(if (message.notice) "공지 · ${message.author}" else message.author,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = if (message.notice) RunmoniColors.RouteBlue else RunmoniColors.Navy)
                                        Text(clock(message.createdAtMillis), style = MaterialTheme.typography.bodySmall,
                                            color = RunmoniColors.Muted)
                                    }
                                    Surface(shape = RunmoniShapes.Surface,
                                        color = if (message.notice) RunmoniColors.BlueWash else if (message.mine) RunmoniColors.MintWash else RunmoniColors.Paper,
                                        contentColor = RunmoniColors.Navy,
                                        modifier = Modifier.fillMaxWidth(if (compact || message.notice) 1f else 0.86f)) {
                                        Text(message.body, style = MaterialTheme.typography.bodyLarge,
                                            modifier = Modifier.padding(16.dp))
                                    }
                                }
                            }
                        }
                        item { Spacer(Modifier.height(24.dp)) }
                    }
                    // Keep the action available in small windows without taking
                    // height away from the message composer when the IME is open.
                    if (unread > 0) TextButton(shape = RunmoniShapes.Action,
                        colors = ButtonDefaults.textButtonColors(containerColor = RunmoniColors.Paper, contentColor = RunmoniColors.Primary),
                        onClick = { followLatest = true; unread = 0; scope.launch {
                            if (ValueAnimator.areAnimatorsEnabled()) scroll.animateScrollToItem(messages.size) else scroll.scrollToItem(messages.size)
                        } },
                        modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp).heightIn(min = 48.dp)
                            .border(1.dp, RunmoniColors.Outline, RunmoniShapes.Action).testTag("chat_jump_latest")
                            .semantics { contentDescription = "새 메시지 · 맨 아래로" }) {
                        Icon(Icons.Outlined.ArrowDownward, null, Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("새 메시지 ${unread}개")
                    }
                }
                HorizontalDivider(color = RunmoniColors.Line)
                if (sending || sendUnconfirmed) Text(
                    if (sending) "보내는 중…" else "전송을 확인하지 못했어요. 대화에 표시되는지 확인한 뒤 다시 보내 주세요.",
                    color = if (sending) RunmoniColors.Muted else RunmoniColors.CoralInk,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.testTag("chat_send_status").semantics { liveRegion = LiveRegionMode.Polite },
                )
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextField(value = input, onValueChange = { if (it.length <= if (state.communityBackend == CommunityBackend.FIREBASE) 1000 else 2000) editDraft(it) }, label = { Text(if (notice) "공지 작성" else "메시지 작성") }, modifier = Modifier.weight(1f).testTag("chat_input"), textStyle = MaterialTheme.typography.bodyLarge, maxLines = composerMaxLines, shape = RunmoniShapes.Input)
                    FilledIconButton(shape = RunmoniShapes.Action, onClick = {
                        if (sending || input.isBlank()) return@FilledIconButton
                        val draft = input
                        val sendNotice = notice && canNotice
                        val id = retryId?.takeIf { retryNotice == sendNotice } ?: newMessageId()
                        retryId = id
                        retryNotice = sendNotice
                        followLatest = true
                        sending = true
                        sendUnconfirmed = true
                        scope.launch {
                            try {
                                val acknowledged = if (actions is ChatDelivery) actions.deliver(state.openedRoomId,
                                    state.communityUid, state.communityBackend, draft.trim(), sendNotice, id)
                                else actions.sendMessage(state.openedRoomId, state.communityUid,
                                    state.communityBackend, draft.trim(), sendNotice)
                                if (acknowledged && id == retryId && input == draft) editDraft("")
                            } finally { sending = false }
                        }
                    }, enabled = input.isNotBlank() && !state.busy && !sending,
                        modifier = Modifier.size(52.dp).testTag("send_message")) { Icon(Icons.Outlined.Send, "메시지 보내기") }
                }
            }
        }
    }
}
