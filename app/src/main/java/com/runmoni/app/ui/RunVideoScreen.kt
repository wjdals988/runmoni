package com.runmoni.app.ui

import com.runmoni.app.avatar.RaceFinish

import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Route
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.runmoni.app.domain.AvatarStyle
import com.runmoni.app.domain.GhostReplay
import com.runmoni.app.domain.RunRecord
import com.runmoni.app.domain.RunShareContent
import com.runmoni.app.domain.RoutePrivacy
import com.runmoni.app.domain.TrackPoint
import com.runmoni.app.domain.RunVideoMode
import com.runmoni.app.domain.RunVideoMonth
import com.runmoni.app.sharing.RunVideoMapUnavailableException
import com.runmoni.app.sharing.FootagePlacement
import com.runmoni.app.sharing.RunVideoFiles
import com.runmoni.app.sharing.inspectRunVideoInput
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToLong
import kotlinx.coroutines.*

private const val CardTimeMs = 5_000L
private const val CourseTimeMs = 10_000L
private const val DefaultFootageMs = 10_000L
private const val MaxFootageMs = 30_000L
private const val MinFootageMs = 1_000L

internal data class VideoTrim(val totalMs: Long, val startMs: Long = 0L,
    val lengthMs: Long = minOf(DefaultFootageMs, totalMs)) {
    val minimum get() = minOf(MinFootageMs, totalMs)
    val maxStart get() = totalMs - minimum
    val maxLength get() = minOf(MaxFootageMs, totalMs - startMs)
    fun startAt(position: Long): VideoTrim {
        val start = position.coerceIn(0L, maxStart)
        return copy(startMs = start, lengthMs = lengthMs.coerceAtMost(totalMs - start))
    }
    fun endAt(position: Long) = copy(lengthMs = (position - startMs).coerceIn(minimum, maxLength))
}

internal enum class VideoOperation { RENDER, SAVE }

private data class VideoInput(val record: RunRecord, val avatar: AvatarStyle, val mode: RunVideoMode, val gear: RaceFinish,
    val route: List<List<TrackPoint>>? = null, val source: Uri? = null, val startMs: Long = 0L,
    val durationMs: Long, val replay: GhostReplay? = null, val audio: Boolean = false, val highRate: Boolean = false, val overlayRight: Boolean = true, val transparency: Int = 0,
    val placement: FootagePlacement? = null, val month: RunVideoMonth? = null)
private data class VideoOutput(val input: VideoInput, val file: File, val shared: AtomicBoolean = AtomicBoolean()) {
    fun discard() { if (!shared.get()) file.delete() }
}

internal class VideoDraft {
    val mode = mutableStateOf(RunVideoMode.CARD)
    val compare = mutableStateOf(false)
    val inspected = mutableStateOf<com.runmoni.app.sharing.RunVideoInput?>(null)
    val source = mutableStateOf<Uri?>(null)
    val clipAspect = mutableFloatStateOf(1f)
    val trim = mutableStateOf<VideoTrim?>(null)
    val recordTransparency = mutableIntStateOf(100)
    val overlayRight = mutableStateOf(true)
    val placement = mutableStateOf(FootagePlacement.preset(true))
}

/** A local video draft tied to the exact canonical record and current avatar. */
@Composable
internal fun RunVideoScreen(record: RunRecord, avatar: AvatarStyle, recordAvailable: Boolean,
    authorize: () -> Boolean, draft: VideoDraft = remember(record.id) { VideoDraft() },
    onOpenPhoto: (() -> Unit)? = null, session: ShareSession = rememberShareSession(record), replay: GhostReplay? = null, onBack: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val files = remember(context) { RunVideoFiles(context.applicationContext) }
    var mode by draft.mode
    var unprotected by remember(record.id) { mutableStateOf(false) }
    val radius = when {
        mode == RunVideoMode.MONTH -> maxOf(RoutePrivacy.DEFAULT, session.radius.intValue)
        unprotected -> 0
        else -> session.radius.intValue
    }
    val shownAvatar = if (session.original.value) record.finishLook ?: avatar else avatar
    val gear = rememberJournal().prefs.look().gear.forExport(session.original.value && record.finishLook != null)
    var compare by draft.compare
    val requested = replay?.takeIf { compare && mode == RunVideoMode.COURSE && radius > 0 }
    val runs = (context.applicationContext as com.runmoni.app.RunmoniApplication).runs
    val monthly = mode == RunVideoMode.MONTH
    val records = if (monthly || mode == RunVideoMode.COURSE) runs.records.collectAsState().value else null
    val historyReady = monthly && !runs.persistence.collectAsState().value.historyUnavailable
    // A history change can turn a place into a frequent location. Regenerate the
    // protected outline and require fresh consent before showing it on the recap.
    var refresh by remember(record.id) { mutableIntStateOf(0) }
    val protection = key(records, refresh) { protectedCourse(record, radius, requested?.previous) }
    val comparison = remember(requested, protection) {
        requested?.takeIf { it.window(protection?.segments.orEmpty()) != null }
    }
    var routeAccepted by remember(record.id, record.points, records) { mutableStateOf(false) }
    var source by draft.source
    var clipAspect by draft.clipAspect
    var trim by draft.trim
    var audio by remember { mutableStateOf(false) }
    var highRate by remember { mutableStateOf(false) }
    var inspected by draft.inspected
    var sourceAccepted by remember { mutableStateOf(false) }
    var recordTransparency by draft.recordTransparency
    var overlayRight by draft.overlayRight
    var placement by draft.placement
    var loading by remember { mutableStateOf(false) }
    var sourceJob by remember { mutableStateOf<Job?>(null) }
    var operation by remember { mutableStateOf<VideoOperation?>(null) }
    var operatingOn by remember { mutableStateOf<VideoInput?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var revision by remember { mutableLongStateOf(0L) }
    val composedRevision = revision
    var progress by remember { mutableFloatStateOf(0f) }
    var output by remember { mutableStateOf<VideoOutput?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var alive by remember { mutableStateOf(true) }
    val available by rememberUpdatedState(recordAvailable)
    val allowed by rememberUpdatedState(authorize)
    val course = protection?.segments?.takeIf { it.isNotEmpty() }
    val valid = recordAvailable && RunShareContent.from(record) != null
    val outline = protection?.outline?.takeIf { monthly && routeAccepted && radius > 0 }
    val zone = java.time.ZoneId.systemDefault()
    val month = remember(record, records, historyReady, outline, zone) {
        if (historyReady && records != null) RunVideoMonth.from(record, records, zone, outline) else null
    }
    val currentRecords by rememberUpdatedState(records)
    val input = when {
        !valid -> null
        monthly && month != null && (!routeAccepted || outline != null) ->
            VideoInput(record, shownAvatar, mode, gear, durationMs = CourseTimeMs, month = month)
        mode == RunVideoMode.CARD -> VideoInput(record, shownAvatar, mode, gear, durationMs = CardTimeMs)
        mode == RunVideoMode.COURSE && routeAccepted && course != null && (requested == null || comparison != null) ->
            VideoInput(record, shownAvatar, mode, gear, route = course, durationMs = CourseTimeMs, replay = comparison)
        mode == RunVideoMode.FOOTAGE && sourceAccepted -> {
            val clip = source
            val timing = trim
            if (clip != null && timing != null) VideoInput(record, shownAvatar, mode, gear, source = clip,
                startMs = timing.startMs, durationMs = timing.lengthMs, overlayRight = overlayRight,
                audio = audio, highRate = highRate, transparency = recordTransparency, placement = placement) else null
        }
        else -> null
    }
    val latestInput by rememberUpdatedState(input)
    val latestOutput = output?.takeIf { it.input == input }
    fun permitted() = alive && available && allowed() && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
        (currentRecords == null || currentRecords == runs.records.value)
    fun invalidate() {
        revision++
        job?.cancel()
        job = null
        operation = null
        operatingOn = null
        output?.discard()
        output = null
        error = null
        message = null
    }
    fun edit(change: () -> Unit) {
        if (loading || !permitted() || operation != null) return
        invalidate()
        change()
    }
    LaunchedEffect(protection) {
        if (mode == RunVideoMode.COURSE && protection?.originalAvailable == false) mode = RunVideoMode.CARD
    }
    LaunchedEffect(input) {
        if (output != null && latestOutput == null || operatingOn != null && operatingOn != input) invalidate()
    }
    DisposableEffect(lifecycle) {
        alive = true
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && operation != null) {
                message = if (operation == VideoOperation.RENDER)
                    "화면을 벗어나 만들기가 중단됐어요. 설정을 유지했으니 다시 만들어 주세요."
                else "영상 저장이 중단됐어요. 갤러리를 확인한 뒤 다시 저장해 주세요."
                revision++
                job?.cancel()
                job = null
                operation = null
                operatingOn = null
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            alive = false
            revision++
            job?.cancel()
            sourceJob?.cancel()
            output?.discard()
            lifecycle.removeObserver(observer)
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null && alive && available && operation == null && mode == RunVideoMode.FOOTAGE) {
            error = null
            message = null
            loading = true
            sourceJob?.cancel()
            sourceJob = scope.launch {
                try {
                    val clip = withContext(Dispatchers.IO) { inspectRunVideoInput(context, uri) }
                    ensureActive()
                    val timing = VideoTrim(clip.durationMs)
                    if (alive && mode == RunVideoMode.FOOTAGE && available && operation == null) {
                        // Commit the replacement only after inspection. While waiting the previous
                        // input must stay stable so LaunchedEffect(input) keeps its rendered cache.
                        invalidate()
                        sourceAccepted = false
                        audio = false
                        highRate = false
                        inspected = clip
                        source = uri
                        clipAspect = clip.outputAspect
                        trim = timing
                    }
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { if (alive) error = "영상을 읽지 못했어요. 다른 영상을 선택해 주세요." }
                finally { if (alive && isActive) loading = false }
            }
        }
    }
    fun render() {
        val candidate = input ?: return
        if (loading || composedRevision != revision || latestInput != candidate || !permitted() || operation != null || output != null) return
        val ticket = ++revision
        progress = 0f
        error = null
        message = null
        operatingOn = candidate
        operation = VideoOperation.RENDER
        job = scope.launch {
            var rendered: File? = null
            try {
                val finished = files.render(candidate.record, candidate.avatar, candidate.mode, candidate.route,
                    candidate.source, candidate.startMs, candidate.durationMs, candidate.overlayRight,
                    candidate.transparency, replay = candidate.replay, audio = candidate.audio, highRate = candidate.highRate,
                    placement = candidate.placement, month = candidate.month, gear = candidate.gear) { value ->
                    if (ticket == revision && value.isFinite()) progress = maxOf(progress, value.coerceIn(0f, 1f))
                }.also { rendered = it }
                ensureActive()
                if (ticket == revision && latestInput == candidate && permitted()) {
                    output = VideoOutput(candidate, finished)
                    rendered = null
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: RunVideoMapUnavailableException) {
                if (alive && ticket == revision) error = "코스 지도를 불러오지 못했어요. 연결을 확인하고 다시 만들어 주세요."
            }
            catch (_: Exception) {
                if (alive && ticket == revision) error = "영상을 만들지 못했어요. 다시 시도해 주세요."
            } finally {
                rendered?.delete()
                if (ticket == revision) { operation = null; operatingOn = null; job = null }
            }
        }
    }
    fun export(gallery: Boolean) {
        val candidate = latestOutput ?: return
        if (loading || composedRevision != revision || output !== candidate || latestInput != candidate.input || !permitted() || operation != null) return
        val ticket = ++revision
        fun current() = ticket == revision && output === candidate && latestInput == candidate.input && permitted()
        error = null
        message = null
        operatingOn = candidate.input
        operation = VideoOperation.SAVE
        job = scope.launch {
            try {
                if (!current()) return@launch
                if (routeAccepted && (monthly || mode == RunVideoMode.COURSE)) {
                    val fresh = computeProtection(context.applicationContext as com.runmoni.app.RunmoniApplication,
                        record, radius, requested?.previous)
                    if (!current()) return@launch
                    if (fresh.failed || fresh.segments != protection?.segments) {
                        refresh++
                        routeAccepted = false
                        output?.discard()
                        output = null
                        error = "위치 보호 범위를 다시 확인하고 영상을 만들어 주세요."
                        return@launch
                    }
                }
                if (!gallery) {
                    val send = files.share(candidate.file)
                    val chooser = Intent.createChooser(send, "러닝 영상 공유").apply {
                        clipData = send.clipData
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(chooser)
                    candidate.shared.set(true)
                    return@launch
                }
                files.save(candidate.file, ::current)
                ensureActive()
                if (current()) message = "갤러리에 영상을 저장했어요."
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) {
                if (current()) error = if (gallery) "영상을 저장하지 못했어요. 저장 공간을 확인해 주세요." else "공유할 앱을 열지 못했어요."
            } finally { if (ticket == revision) { operation = null; operatingOn = null; job = null } }
        }
    }
    fun leave() {
        invalidate()
        onBack()
    }
    RunVideoEditorUi(mode, protection != null, protection?.originalAvailable == true, routeAccepted, trim, loading, sourceAccepted,
        overlayRight, valid, input != null, latestOutput?.file, operation, progress,
        if (valid) error else "이 기록을 확인할 수 없어요. 뒤로 가서 기록을 다시 선택해 주세요.", message,
        onOpenPhoto = onOpenPhoto,
        lookPicker = { enabled ->
            LookPicker(record, session, enabled)
            if (mode == RunVideoMode.COURSE && replay != null) {
                VideoConsent("고스트 러너와 비교", compare && radius > 0, enabled && radius > 0,
                    "ghost_compare") { value -> edit { compare = value; routeAccepted = false } }
                if (radius == 0) Text("고스트 러너는 위치 보호를 켜야 표시할 수 있어요.")
                else if (compare && protection != null && comparison == null) {
                    Text("보호 구간 사이에 단절이 있어 단독 영상만 만들 수 있어요. 비교를 꺼 주세요.")
                } else if (compare) Text("이전 기록을 현재 코스에 맞춰 보간해요. 보호한 구간은 영상에서 제외해요.",
                    style = MaterialTheme.typography.bodySmall, color = RunmoniColors.Muted)
            }
        },
        timeOnly = RunShareContent.from(record)?.timeOnly == true,
        cardPreview = { FinishCardPreview(record, shownAvatar, gear, month) },
        month = month,
        soundEnabled = audio && mode == RunVideoMode.FOOTAGE,
        clipOptions = { enabled ->
            if (inspected?.supports30 == true) {
                VideoConsent("30fps로 저장", highRate, enabled, "video_30fps") { edit { highRate = it } }
            }
            Text(if (highRate) "30fps · 내보내는 시간이 늘어날 수 있어요." else "24fps · 원본 비율에 맞춰 내보내요.",
                style = MaterialTheme.typography.bodySmall, color = RunmoniColors.Muted)
            if (inspected?.hasAudio == true) {
                VideoConsent("원본 소리 포함", audio, enabled, "video_audio") { edit { audio = it } }
                Text("선택한 구간의 목소리와 주변 대화가 공개될 수 있어요. 공유 전에 권한을 확인해 주세요.",
                    style = MaterialTheme.typography.bodySmall, color = RunmoniColors.Muted)
            }
        },
        protection = protection, radius = radius, onRadius = { next ->
            edit { unprotected = next == 0; if (next > 0) session.radius.intValue = next; routeAccepted = false }
        },
        draftPreview = {
            source?.let { uri -> trim?.let { timing ->
                FootageDraftPreview(uri, clipAspect, timing.startMs, overlayRight, record, shownAvatar,
                    recordTransparency, timing.lengthMs, placement, highRate, gear) { next ->
                    if (placement != next) edit { placement = next }
                }
            } }
        },
        onMode = { next -> if (mode != next) edit { mode = next; compare = false; unprotected = false; routeAccepted = false; sourceAccepted = false; audio = false } },
        onRouteAccept = { consent -> edit { routeAccepted = consent } },
        onPickVideo = { if (permitted() && !loading && operation == null) {
            try { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) }
            catch (_: Exception) { error = "영상 선택기를 열지 못했어요. 다시 시도해 주세요." }
        } },
        onTrim = { next -> if (trim != next) edit { trim = next; sourceAccepted = false; audio = false } },
        onSourceAccept = { consent -> edit { sourceAccepted = consent } },
        transparency = recordTransparency,
        onTransparency = { value ->
            if (mode == RunVideoMode.FOOTAGE && value != recordTransparency) edit { recordTransparency = value }
        },
        onOverlay = { right -> edit { overlayRight = right; placement = FootagePlacement.preset(right) } },
        onRender = ::render, onCancel = ::invalidate, onSave = { export(true) }, onShare = { export(false) }, onBack = ::leave)
}

@Composable
internal fun RunVideoEditorUi(mode: RunVideoMode, routeEvaluated: Boolean, routeAvailable: Boolean, routeAccepted: Boolean,
    trim: VideoTrim?, sourceLoading: Boolean, sourceAccepted: Boolean, overlayRight: Boolean, recordAvailable: Boolean,
    canRender: Boolean, output: File?, operation: VideoOperation?, progress: Float, error: String?, message: String?,
    onMode: (RunVideoMode) -> Unit, onRouteAccept: (Boolean) -> Unit, onPickVideo: () -> Unit, onTrim: (VideoTrim) -> Unit,
    onSourceAccept: (Boolean) -> Unit, onOverlay: (Boolean) -> Unit, onRender: () -> Unit, onCancel: () -> Unit,
    onSave: () -> Unit, onShare: () -> Unit, onBack: () -> Unit,
    onOpenPhoto: (() -> Unit)? = null, transparency: Int = 0, onTransparency: (Int) -> Unit = {}, draftPreview: @Composable () -> Unit = {},
    protection: ProtectedCourse? = null, radius: Int = RoutePrivacy.DEFAULT, onRadius: ((Int) -> Unit)? = null, lookPicker: @Composable (Boolean) -> Unit = {},
    soundEnabled: Boolean = false, clipOptions: @Composable (Boolean) -> Unit = {},
    timeOnly: Boolean = false, month: RunVideoMonth? = null, cardPreview: @Composable () -> Unit = {}) {
    BackHandler(onBack = onBack)
    val scroll = rememberScrollState()
    LaunchedEffect(output) { if (output != null) scroll.scrollTo(0) }
    Surface(Modifier.fillMaxSize().testTag("run_video_page"), color = RunmoniColors.Cream, contentColor = RunmoniColors.Ink) {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
            val gutter = pageGutter(maxWidth)
            val scrollFooter = maxHeight <= 380.dp || LocalDensity.current.fontScale >= 1.3f && maxHeight <= 560.dp
            val enabled = recordAvailable && operation == null && !sourceLoading
            val footer: @Composable () -> Unit = {
                VideoActions(canRender && !sourceLoading, output != null && !sourceLoading, operation, progress, error, message,
                    onRender, onCancel, onSave, onShare, gutter)
            }
            Column(Modifier.fillMaxSize()) {
                ShareFormatBar(true, enabled && !sourceLoading, onBack, onOpenPhoto)
                HorizontalDivider(color = RunmoniColors.Line)
                Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(scroll).testTag("run_video_scroll"),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Column(Modifier.widthIn(max = RunmoniLayout.ContentWidth).fillMaxWidth()
                        .padding(horizontal = gutter, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        if (output != null) RunVideoPlayback(output)
                        if (recordAvailable) {
                            Text("영상 유형", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
                            Column(Modifier.fillMaxWidth().selectableGroup().testTag("run_video_modes")) {
                                RunVideoMode.entries.sortedBy { if (it == RunVideoMode.COURSE && !routeAvailable) 1 else 0 }.forEachIndexed { index, option ->
                                    if (index > 0) HorizontalDivider(color = RunmoniColors.Line)
                                    VideoModeRow(option, selected = mode == option, timeOnly = timeOnly,
                                        enabled = enabled && (option != RunVideoMode.COURSE || routeAvailable),
                                        routeEvaluated = routeEvaluated, routeAvailable = routeAvailable, onSelect = { onMode(option) })
                                }
                            }
                            lookPicker(enabled)
                            when (mode) {
                                RunVideoMode.CARD -> if (output == null && operation == null) cardPreview()
                                RunVideoMode.MONTH -> {
                                    if (month == null) Text("월간 기록을 확인할 수 없어요. 기록을 다시 열어 주세요.")
                                    else {
                                        Text("${month.title}  ·  ${month.runs}회  ·  ${month.days}일" +
                                            (month.kilometers?.let { "  ·  ${it} km" } ?: ""),
                                            style = MaterialTheme.typography.titleMedium)
                                        if (output == null && operation == null) cardPreview()
                                        if (routeAvailable && onRadius != null) {
                                            VideoConsent("이 기록의 코스 윤곽을 대표 코스로 넣기", routeAccepted,
                                                enabled && protection?.outline != null, "run_video_month_consent", onRouteAccept)
                                            RoutePrivacyControl(radius, protection, enabled, canDisable = false, choose = onRadius)
                                        } else Text(if (routeEvaluated) "코스를 넣으려면 해당 월의 야외 기록에서 영상을 열어 주세요."
                                            else "공유할 수 있는 경로를 확인하고 있어요.",
                                            style = MaterialTheme.typography.bodySmall, color = RunmoniColors.Muted)
                                    }
                                }
                                RunVideoMode.COURSE -> {
                                    if (onRadius != null) RoutePrivacyControl(radius, protection, enabled, choose = onRadius)
                                    Text("코스 주변 지도를 불러와요. 영상에 주변 지명과 도로가 보여요.",
                                        style = MaterialTheme.typography.bodyMedium, color = RunmoniColors.Muted)
                                    VideoConsent("지도에 내 러닝 코스를 표시할게요", routeAccepted, enabled && routeAvailable && (onRadius == null || protection?.outline != null),
                                        "run_video_route_consent", onRouteAccept)
                                }
                                RunVideoMode.FOOTAGE -> {
                                    OutlinedButton(onClick = onPickVideo, enabled = enabled && !sourceLoading,
                                        shape = RunmoniShapes.Action, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                            .testTag("run_video_pick")) {
                                        Icon(Icons.Outlined.Videocam, null, Modifier.size(20.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text(if (trim != null) "다른 영상 선택" else "기기에서 영상 선택")
                                    }
                                    if (sourceLoading) Text("선택한 영상 확인 중…", style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                                    if (trim != null) {
                                        VideoTrimControls(trim, enabled, onTrim)
                                        if (output == null && operation == null) draftPreview()
                                        TransparencyControl("기록", transparency, enabled, "video_record_transparency", onTransparency)
                                        Text("100%에서 배경이 사라지고 기록과 미니미만 남아요.",
                                            style = MaterialTheme.typography.bodySmall, color = RunmoniColors.Muted)
                                        VideoOverlayControls(overlayRight, enabled, onOverlay)
                                        clipOptions(enabled)
                                        Text("얼굴과 장소가 영상에 보일 수 있어요.", color = RunmoniColors.Muted,
                                            style = MaterialTheme.typography.bodyMedium)
                                        VideoConsent("선택한 장면을 영상에 넣을게요", sourceAccepted, enabled,
                                            "run_video_footage_consent", onSourceAccept)
                                    }
                                }
                            }
                            Text(if (mode == RunVideoMode.MONTH) "이 기기에 있는 해당 월의 전체 기록을 합산해요. 소리 없는 MP4로 저장해요."
                                else if (soundEnabled) "선택한 구간의 소리까지 MP4에 포함해요." else "소리 없이 MP4로 만들어요. 선택한 미니미와 이 러닝의 기록이 들어가요.",
                                style = MaterialTheme.typography.bodySmall, color = RunmoniColors.Muted)
                        }
                    }
                    if (scrollFooter) footer()
                }
                if (!scrollFooter) footer()
            }
        }
    }
}

@Composable
private fun VideoModeRow(mode: RunVideoMode, timeOnly: Boolean, selected: Boolean, enabled: Boolean,
    routeEvaluated: Boolean, routeAvailable: Boolean, onSelect: () -> Unit) {
    val (label, detail, glyph) = when (mode) {
        RunVideoMode.MONTH -> Triple("월간 결산", "선택한 기록이 속한 달의 누적 기록과 미니미 · 10초", Icons.Outlined.CalendarMonth)
        RunVideoMode.CARD -> Triple("미니미 완주 카드", if (timeOnly) "러닝 시간과 미니미 · 5초" else "거리·시간·페이스와 미니미 · 5초", Icons.Outlined.Timer)
        RunVideoMode.COURSE -> Triple("코스 드론뷰", when {
            !routeEvaluated -> "기록의 경로 확인 중…"
            !routeAvailable -> "표시할 수 있는 경로가 없어요"
            else -> "미니미가 지도 위 내 코스를 달려요 · 10초"
        }, Icons.Outlined.Route)
        RunVideoMode.FOOTAGE -> Triple("직접 촬영 영상", "원본 화면 위에 기록과 미니미 겹치기", Icons.Outlined.Videocam)
    }
    val ink = if (selected) RunmoniColors.OnPrimarySoft else RunmoniColors.Ink
    val detailInk = if (selected) RunmoniColors.OnPrimarySoft else RunmoniColors.Muted
    val surface by animateColorAsState(if (selected) RunmoniColors.PrimarySoft else RunmoniColors.Cream,
        animationSpec = tween(if (rememberPageAnimationsEnabled()) 120 else 0), label = "video mode selection")
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(RunmoniShapes.Action)
        .background(surface)
        .selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onSelect)
        .testTag("run_video_mode_${mode.name.lowercase()}").padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(glyph, null, Modifier.size(20.dp), tint = detailInk)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(label, style = MaterialTheme.typography.titleSmall, color = ink)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = detailInk)
        }
        if (selected) Icon(Icons.Outlined.Check, null, Modifier.size(20.dp), tint = ink)
        else Spacer(Modifier.size(20.dp))
    }
}

@Composable
private fun VideoConsent(label: String, checked: Boolean, enabled: Boolean, tag: String, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RunmoniShapes.Action)
        .background(RunmoniColors.Paper).toggleable(checked, enabled = enabled, role = Role.Checkbox, onValueChange = onChange)
        .testTag(tag).padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, onCheckedChange = null, enabled = enabled, modifier = Modifier.size(48.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun VideoTrimControls(trim: VideoTrim, enabled: Boolean, onTrim: (VideoTrim) -> Unit) {
    Column(Modifier.fillMaxWidth().testTag("run_video_trim"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("영상 구간", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        Text("선택한 길이 ${clipTime(trim.lengthMs)} / 최대 30초", style = MaterialTheme.typography.bodySmall, color = RunmoniColors.Muted)
        if (trim.totalMs <= MaxFootageMs) {
            val end = trim.startMs + trim.lengthMs
            Text("${clipTime(trim.startMs)} – ${clipTime(end)}", style = MaterialTheme.typography.labelLarge)
            if (trim.totalMs > trim.minimum) RangeSlider(
                value = trim.startMs.toFloat()..end.toFloat(),
                onValueChange = { range ->
                    val start = range.start.roundToLong().coerceIn(0L, end - trim.minimum)
                    onTrim(trim.startAt(start).endAt(range.endInclusive.roundToLong()))
                },
                enabled = enabled, valueRange = 0f..trim.totalMs.toFloat(),
                modifier = Modifier.fillMaxWidth().testTag("run_video_trim_range"))
            return@Column
        }
        Text("시작 ${clipTime(trim.startMs)}", style = MaterialTheme.typography.labelLarge)
        if (trim.maxStart > 0L) Slider(value = trim.startMs.toFloat(),
            onValueChange = { onTrim(trim.startAt(it.roundToLong())) }, valueRange = 0f..trim.maxStart.toFloat(), enabled = enabled,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("run_video_trim_start").semantics {
                contentDescription = "시작 ${clipTime(trim.startMs)}"
            })
        Text("끝 ${clipTime(trim.startMs + trim.lengthMs)}", style = MaterialTheme.typography.labelLarge)
        if (trim.maxLength > trim.minimum) Slider(value = trim.lengthMs.toFloat(),
            onValueChange = { onTrim(trim.endAt(trim.startMs + it.roundToLong())) },
            valueRange = trim.minimum.toFloat()..trim.maxLength.toFloat(), enabled = enabled,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("run_video_trim_end").semantics {
                contentDescription = "끝 ${clipTime(trim.startMs + trim.lengthMs)}"
            })
    }
}

private fun clipTime(millis: Long): String = "${duration(millis)}.${millis % 1_000 / 100}"

@Composable
private fun VideoOverlayControls(right: Boolean, enabled: Boolean, onOverlay: (Boolean) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("기본 배치로 되돌리기", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        Text("미니미를 놓을 쪽을 고르면 기록은 반대쪽으로 이동해요.", style = MaterialTheme.typography.bodySmall, color = RunmoniColors.Muted)
        Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(false, true).forEach { option ->
                InlineChoice(if (option) "오른쪽" else "왼쪽", right == option,
                    if (option) "run_video_overlay_right" else "run_video_overlay_left", enabled) { onOverlay(option) }
            }
        }
    }
}

@Composable
private fun VideoActions(canRender: Boolean, ready: Boolean, operation: VideoOperation?, progress: Float,
    error: String?, message: String?, onRender: () -> Unit, onCancel: () -> Unit, onSave: () -> Unit, onShare: () -> Unit,
    gutter: androidx.compose.ui.unit.Dp) {
    Surface(color = RunmoniColors.Paper, modifier = Modifier.fillMaxWidth()) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            HorizontalDivider(color = RunmoniColors.Line)
            Column(Modifier.widthIn(max = RunmoniLayout.ContentWidth).fillMaxWidth().padding(horizontal = gutter, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val status = error ?: message
                if (status != null) Text(status, color = if (error != null) RunmoniColors.CoralInk else RunmoniColors.Ink,
                    modifier = Modifier.testTag("run_video_status").semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodyMedium)
                when {
                    operation == VideoOperation.RENDER -> {
                        Text("영상 만드는 중 · 이 화면을 유지해 주세요", style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                        LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().testTag("run_video_progress"))
                        OutlinedButton(onClick = onCancel, shape = RunmoniShapes.Action,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("run_video_cancel")) { Text("만들기 취소") }
                    }
                    ready -> AdaptiveActions(first = { modifier ->
                        OutlinedButton(onClick = onSave, enabled = operation == null, shape = RunmoniShapes.Action,
                            modifier = modifier.heightIn(min = 48.dp).testTag("run_video_save")) {
                            Text(if (operation == VideoOperation.SAVE) "저장 중…" else "영상 저장")
                        }
                    }, second = { modifier ->
                        Button(onClick = onShare, enabled = operation == null, shape = RunmoniShapes.Action,
                            modifier = modifier.heightIn(min = 48.dp).testTag("run_video_share")) { Text("영상 공유") }
                    })
                    else -> Button(onClick = onRender, enabled = canRender, shape = RunmoniShapes.Action,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("run_video_render")) { Text("영상 만들기") }
                }
            }
        }
    }
}

@Composable
private fun RunVideoPlayback(file: File) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var poster by remember(file) { mutableStateOf<Bitmap?>(null) }
    var play by remember(file) { mutableStateOf(false) }
    var playbackFailed by remember(file) { mutableStateOf(false) }
    var playbackAspect by remember(file) { mutableFloatStateOf(9f / 16f) }
    LaunchedEffect(file) {
        poster = withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(file.absolutePath)
                retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            } catch (_: Exception) { null }
            finally { runCatching { retriever.release() } }
        }
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE) play = false }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("영상 미리보기", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            val ratio = poster?.let { it.width.toFloat() / it.height } ?: playbackAspect
            val width = minOf(maxWidth, 230.dp * ratio)
            Box(Modifier.size(width, width / ratio).clip(RunmoniShapes.Surface)
                .background(RunmoniTrack.Board).testTag("run_video_preview")) {
                if (!play) poster?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize().testTag("run_video_poster"),
                    contentScale = ContentScale.Fit) }
                if (play) AndroidView(factory = { context ->
                    VideoView(context).apply {
                        setOnPreparedListener { media ->
                            if (media.videoWidth > 0 && media.videoHeight > 0) {
                                playbackAspect = media.videoWidth.toFloat() / media.videoHeight
                            }
                            start()
                        }
                        setOnCompletionListener { play = false }
                        setOnErrorListener { _, _, _ -> playbackFailed = true; play = false; true }
                        setVideoPath(file.absolutePath)
                    }
                }, modifier = Modifier.fillMaxSize().testTag("run_video_player"), onReset = null, onRelease = { it.stopPlayback() })
            }
        }
        FilledTonalButton(onClick = { playbackFailed = false; play = !play }, shape = RunmoniShapes.Action,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("run_video_play")) {
            Icon(if (play) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(if (play) "재생 멈추기" else "미리보기 재생")
        }
        if (playbackFailed) Text("이 기기에서 재생하지 못했어요. 저장한 뒤 다른 재생 앱에서 열어 보세요.",
            style = MaterialTheme.typography.bodyMedium, color = RunmoniColors.CoralInk,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    }
}

/** The thumbnail is a frame of the same painter used by the encoder. */
@Composable
private fun FinishCardPreview(record: RunRecord, avatar: AvatarStyle, gear: RaceFinish, month: RunVideoMonth? = null) {
    val app = LocalContext.current.applicationContext
    val preview = key(record, avatar, gear, month) {
        produceState<Bitmap?>(null) {
            value = try {
                withContext(Dispatchers.Default) {
                    val content = requireNotNull(RunShareContent.from(record))
                    val runner = strideBitmap(app, avatar, 0, gear)
                    val painter = com.runmoni.app.sharing.RunVideoPainter(content, null, listOf(runner), month = month)
                    Bitmap.createBitmap(360, 640, Bitmap.Config.ARGB_8888).apply {
                        if (month == null) painter.draw(android.graphics.Canvas(this), RunVideoMode.CARD, 3_000, CardTimeMs)
                        else painter.draw(android.graphics.Canvas(this), RunVideoMode.MONTH, 9_000, CourseTimeMs)
                    }
                }
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { null }
        }.value
    }
    Box(Modifier.fillMaxWidth().height(244.dp), contentAlignment = Alignment.Center) {
        if (preview != null) Image(preview.asImageBitmap(), if (month == null) "완주 카드 미리보기" else "월간 결산 미리보기",
            Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
    }
}
