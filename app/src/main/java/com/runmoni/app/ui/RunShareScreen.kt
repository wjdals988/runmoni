package com.runmoni.app.ui

import android.app.UiModeManager
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.view.accessibility.AccessibilityManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.DirectionsRun
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.runmoni.app.domain.*
import com.runmoni.app.sharing.RunShareCardRenderer
import com.runmoni.app.sharing.RunShareImageStore
import com.runmoni.app.sharing.RunSharePhotoLoader
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.conflate

internal val RunShareDraftSaver = listSaver<RunShareDraft, Any>(
    save = { listOf(it.ratio.name, it.theme.name, it.placement.name, it.caption, it.showDate, it.showName,
        it.showAvatar, it.avatarX, it.avatarY, it.avatarScale, it.photoZoom, it.photoX, it.photoY,
        it.style.name, it.textTone.name, it.recordX, it.recordY, it.showRoute, it.recordTransparency, it.routeTransparency) },
    restore = { values -> runCatching {
        RunShareDraft(RunShareRatio.valueOf(values[0] as String), RunShareTheme.valueOf(values[1] as String),
            RunSharePlacement.valueOf(values[2] as String), values[3] as String, values[4] as Boolean,
            values[5] as Boolean, values[6] as Boolean, values[7] as Float, values[8] as Float,
            values[9] as Float, values[10] as Float, values[11] as Float, values[12] as Float).let { old ->
                // Thirteen-field drafts predate styles and independent record placement.
                if (values.size >= 17) old.copy(style = RunShareStyle.valueOf(values[13] as String),
                    textTone = RunShareTextTone.valueOf(values[14] as String),
                    recordX = values[15] as Float, recordY = values[16] as Float,
                    showRoute = values.getOrNull(17) as? Boolean ?: false,
                    recordTransparency = values.getOrNull(18) as? Int ?: 100,
                    routeTransparency = values.getOrNull(19) as? Int ?: 100) else old
            }
    }.getOrNull() },
)

private data class SharePhoto(val uri: String, val bitmap: Bitmap)
private data class ShareRenderInput(val content: RunShareContent, val draft: RunShareDraft,
    val photo: Bitmap?, val avatar: Bitmap?, val name: String, val route: RunShareRoute?)
private data class RenderedShare(val input: ShareRenderInput, val bitmap: Bitmap)


internal enum class ShareExportDestination { Gallery, Chooser }

/** An editor owns only its transient photo/draft. It never changes the record, wallet or avatar. */
@Composable
internal fun RunShareScreen(record: RunRecord, avatar: AvatarStyle, runnerName: String,
    recordAvailable: Boolean, authorize: () -> Boolean, onOpenVideo: (() -> Unit)? = null, session: ShareSession = rememberShareSession(record), onBack: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val imageStore = remember(context) { RunShareImageStore(context.applicationContext) }
    val loader = remember(context) { RunSharePhotoLoader(context.applicationContext) }
    var draft by rememberSaveable(record.id, stateSaver = RunShareDraftSaver) { mutableStateOf(RunShareDraft()) }
    var tool by rememberSaveable(record.id) { mutableIntStateOf(0) }
    var savedPhotoUri by rememberSaveable(record.id) { mutableStateOf<String?>(null) }
    var requestedPhotoUri by remember(record.id) { mutableStateOf(savedPhotoUri) }
    var photoAttempt by remember { mutableIntStateOf(0) }
    var photo by remember { mutableStateOf<SharePhoto?>(null) }
    var photoLoading by remember { mutableStateOf(false) }
    var photoError by remember { mutableStateOf<String?>(null) }
    val shownAvatar = if (session.original.value) record.finishLook ?: avatar else avatar
    val gear = rememberJournal().prefs.look().gear.forExport(session.original.value && record.finishLook != null)
    var avatarImage by remember(shownAvatar, gear) { mutableStateOf<Bitmap?>(null) }
    var avatarError by remember(shownAvatar, gear) { mutableStateOf(false) }
    var rendered by remember { mutableStateOf<RenderedShare?>(null) }
    var renderError by remember { mutableStateOf<String?>(null) }
    var operationError by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var exportDestination by remember { mutableStateOf<ShareExportDestination?>(null) }
    var editRevision by remember { mutableLongStateOf(0L) }
    val renderedEditRevision = editRevision
    var alive by remember { mutableStateOf(true) }
    var operation by remember { mutableLongStateOf(0L) }
    var exportJob by remember { mutableStateOf<Job?>(null) }
    val available by rememberUpdatedState(recordAvailable)
    val content = remember(record) { RunShareContent.from(record) }
    var unprotected by remember(record.id) { mutableStateOf(false) }
    val radius = if (unprotected) 0 else session.radius.intValue
    val app = context.applicationContext as com.runmoni.app.RunmoniApplication
    var refresh by remember(record.id) { mutableIntStateOf(0) }
    val history by app.runs.records.collectAsState()
    var reviewedHistory by remember(record.id) { mutableStateOf(history) }
    LaunchedEffect(history) {
        if (reviewedHistory != history && draft.showRoute) {
            editRevision++
            draft = draft.copy(showRoute = false)
            message = "기록이 바뀌었어요. 코스 보호 범위를 확인하고 다시 켜 주세요."
        }
        reviewedHistory = history
    }
    val preparedRoute = key(refresh) { protectedCourse(record,radius) }
    val outline = preparedRoute?.outline
    val normalized = draft.normalized().copy(showRoute = draft.showRoute && outline != null)
    val includedName = if (normalized.showName) RunShareText.clean(runnerName, 32) else ""
    val resolvingRequestedRoute = draft.showRoute && preparedRoute == null
    LaunchedEffect(preparedRoute) {
        if (preparedRoute != null && outline == null && draft.showRoute) {
            editRevision++
            draft = draft.copy(showRoute = false)
        }
    }
    LaunchedEffect(recordAvailable, content) {
        if (!recordAvailable || content == null) { operation++; exportJob?.cancel(); exportDestination = null }
    }
    DisposableEffect(lifecycle) {
        alive = true
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                if (exportDestination != null) message = "이미지 내보내기가 중단됐어요. 편집 내용을 유지했으니 다시 시도해 주세요."
                operation++
                exportJob?.cancel()
                exportDestination = null
            }
        }
        lifecycle.addObserver(observer)
        onDispose { alive = false; operation++; exportJob?.cancel(); lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(shownAvatar, gear) {
        try {
            // The airborne stride keeps both shoes and the front of the outfit visible.
            avatarImage = withContext(Dispatchers.Default) { strideBitmap(context, shownAvatar, 0, gear) }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { avatarError = true }
    }
    LaunchedEffect(requestedPhotoUri, photoAttempt) {
        val uri = requestedPhotoUri
        if (uri == null) { photo = null; photoLoading = false; return@LaunchedEffect }
        if (photo?.uri == uri) return@LaunchedEffect
        photoLoading = true
        try {
            val bitmap = loader.load(android.net.Uri.parse(uri))
            ensureActive()
            photo = SharePhoto(uri, bitmap); savedPhotoUri = uri; photoError = null
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) {
            photoError = when {
                photo != null -> "새 사진을 불러오지 못해 기존 사진을 보여드려요."
                savedPhotoUri != null -> "사진을 불러오지 못했어요. 다른 사진을 선택하거나 빼 주세요."
                else -> "사진을 불러오지 못했어요. 다른 사진을 선택해 주세요."
            }
            requestedPhotoUri = savedPhotoUri
        } finally { photoLoading = false }
    }
    val photoReady = !photoLoading && (savedPhotoUri == null || photo?.uri == savedPhotoUri) &&
        (requestedPhotoUri == null || requestedPhotoUri == photo?.uri)
    val input = content?.takeUnless { resolvingRequestedRoute }?.let { ShareRenderInput(it, normalized, photo?.bitmap,
        if (normalized.showAvatar) avatarImage else null, includedName,
        outline.takeIf { normalized.showRoute }) }
    val renderInput by rememberUpdatedState(input)
    LaunchedEffect(Unit) {
        // One worker follows the latest draft while a gesture is still moving.
        // Conflation bounds work; a quiet-period debounce would freeze the preview until release.
        snapshotFlow { renderInput }.conflate().collect { candidate ->
            renderError = null
            if (candidate == null || candidate.draft.showAvatar && candidate.avatar == null || rendered?.input == candidate) return@collect
            var produced: Bitmap? = null
            var adopted = false
            try {
                val bitmap = withContext(Dispatchers.Default) {
                    ensureActive()
                    RunShareCardRenderer.render(candidate.content, candidate.draft, candidate.photo, candidate.avatar,
                        candidate.name, candidate.route).also { produced = it }
                }
                ensureActive(); rendered = RenderedShare(candidate, bitmap); adopted = true
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) {
                if (candidate == renderInput) renderError = "이미지를 만들지 못했어요. 사진이나 꾸미기 설정을 바꿔 다시 시도해 주세요."
            } finally { if (!adopted) produced?.recycle() }
            delay(32)
        }
    }
    val currentBitmap = rendered?.takeIf { it.input == input }?.bitmap
    val ready = content != null && recordAvailable && photoReady && currentBitmap != null &&
        (!normalized.showAvatar || avatarImage != null)
    val readyNow by rememberUpdatedState(ready)
    val latestInput by rememberUpdatedState(input)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null && alive && available && exportDestination == null) {
            editRevision++; requestedPhotoUri = uri.toString(); photoAttempt++; photoError = null
            operationError = null; message = null
        }
    }
    fun edit(next: RunShareDraft) {
        if (exportDestination == null && alive && available) {
            if (draft.showRoute && !next.showRoute) unprotected = false
            editRevision++
            draft = next
            operationError = null
            message = null
        }
    }
    fun export(toGallery: Boolean) {
        val snapshot = currentBitmap ?: return
        if (renderedEditRevision != editRevision || !readyNow || latestInput != input || exportDestination != null || !alive || !available || !authorize() ||
            !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        val ticket = ++operation
        fun stillCurrent() = alive && available && ticket == operation && renderedEditRevision == editRevision &&
            latestInput == input && authorize() && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        exportDestination = if (toGallery) ShareExportDestination.Gallery else ShareExportDestination.Chooser
        operationError = null; message = null
        // These immutable values describe the exact preview, not a later selection.
        val summary = content?.let {
            val title = if (it.indoor) "runmoni · 실내 러닝" else "runmoni"
            val time = if (it.watchElapsed) "${it.timeLabel} ${it.duration}" else it.duration
            if (it.timeOnly) "$title · $time" else "$title · ${it.distance} km · $time · ${it.pace} /km"
        }.orEmpty()
        exportJob = scope.launch {
            try {
                if (normalized.showRoute) {
                    val fresh = computeProtection(app, record, radius)
                    if (!stillCurrent()) return@launch
                    if (fresh.failed || fresh.segments != preparedRoute?.segments || history != app.runs.records.value) {
                        refresh++
                        editRevision++
                        draft = draft.copy(showRoute = false)
                        operationError = "위치 보호 범위를 다시 확인하고 코스를 켜 주세요."
                        return@launch
                    }
                }
                if (toGallery) {
                    if (!stillCurrent()) return@launch
                    imageStore.save(snapshot, isCurrent = ::stillCurrent)
                    ensureActive()
                    if (stillCurrent()) message = "사진 앱에 저장했어요."
                } else {
                    val uri = imageStore.cache(snapshot)
                    ensureActive()
                    if (stillCurrent()) {
                        val send = imageStore.shareIntent(uri, summary)
                        val chooser = Intent.createChooser(send, "러닝 기록 공유").apply {
                            clipData = send.clipData; addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(chooser)
                        // Opening the system chooser does not establish delivery to another app.
                    }
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) {
                if (alive && ticket == operation) operationError = if (toGallery)
                    "저장하지 못했어요. 저장 공간을 확인한 뒤 다시 시도해 주세요."
                else "공유할 앱을 열지 못했어요. 이미지를 저장하거나 다시 시도해 주세요."
            } finally { if (ticket == operation) exportDestination = null }
        }
    }
    val problem = when {
        !recordAvailable -> "기록을 확인할 수 없어 공유를 잠시 멈췄어요. 뒤로 돌아가 기록을 확인해 주세요."
        content == null -> "완료된 러닝 기록을 확인할 수 없어요. 뒤로 돌아가 다시 선택해 주세요."
        normalized.showAvatar && avatarError -> "미니미를 불러오지 못했어요. 미니미 표시를 끄거나 편집 화면을 다시 열어 주세요."
        else -> photoError ?: renderError
    }
    val preview = rendered?.takeIf { frame ->
        (!frame.input.draft.showDate || normalized.showDate && frame.input.content.date == content?.date) &&
            (frame.input.name.isBlank() || frame.input.name == includedName) &&
            (frame.input.route == null || normalized.showRoute && frame.input.route === outline)
    }
    val displayedPhoto = photo?.bitmap?.takeIf { photoReady && preview?.input?.photo === it }
    val exporting = exportDestination != null
    RunShareEditorUi(draft, tool, preview?.bitmap, photo?.bitmap != null,
        ready, exporting, !exporting && recordAvailable, problem, message,
        onDraft = ::edit, onTool = { if (exportDestination == null) tool = it },
        onPickPhoto = { if (exportDestination == null && available) {
            try { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
            catch (_: Exception) { photoError = "사진 선택기를 열지 못했어요. 다시 시도해 주세요." }
        } },
        onRemovePhoto = {
            if (exportDestination == null && alive && available) {
                editRevision++; savedPhotoUri = null; requestedPhotoUri = null; photo = null; photoError = null
                operationError = null; message = null
            }
        },
        onTransform = { centroid, pan, zoom ->
            if (tool == 0) displayedPhoto?.let { bitmap ->
                val moved = RunSharePhotoTransform.gesture(draft, bitmap.width, bitmap.height,
                    centroid.x, centroid.y, pan.x, pan.y, zoom)
                edit(draft.copy(photoZoom = moved.photoZoom, photoX = moved.photoX, photoY = moved.photoY))
            } else if (tool == 1 && content != null) {
                val placed = RunShareCardRenderer.constrainRecord(content, draft, runnerName)
                val fitted = RunShareCardRenderer.constrainRecord(content,
                    placed.copy(recordX = placed.recordX + pan.x, recordY = placed.recordY + pan.y), runnerName)
                edit(draft.copy(recordX = fitted.recordX, recordY = fitted.recordY))
            } else if (tool == 2 && draft.showAvatar && avatarImage != null && rendered?.input?.avatar === avatarImage && content != null) {
                val placed = RunShareCardRenderer.constrainAvatar(content, draft, avatarImage, runnerName)
                val moved = placed.copy(avatarX = placed.avatarX + pan.x, avatarY = placed.avatarY + pan.y,
                    avatarScale = (placed.avatarScale * zoom).coerceIn(.65f, 1.5f))
                val fitted = RunShareCardRenderer.constrainAvatar(content, moved, avatarImage, runnerName)
                edit(draft.copy(avatarX = fitted.avatarX, avatarY = fitted.avatarY, avatarScale = fitted.avatarScale))
            }
        }, onSave = { export(true) }, onShare = { export(false) }, onBack = onBack,
        previewDescription = preview?.input?.let { frame ->
            val run = frame.content
            listOf("공유 이미지 미리보기", if (run.timeOnly) (if (run.indoor && !run.watchElapsed) "실내 러닝 " else "${run.timeLabel} ") + run.duration else "거리 ${run.distance} km, ${run.timeLabel} ${run.duration}, 평균 페이스 ${run.pace} /km",
                run.date.takeIf { frame.draft.showDate }, frame.name.takeIf { it.isNotBlank() },
                "경로 윤곽 포함".takeIf { frame.route != null },
                frame.draft.caption.takeIf { it.isNotBlank() })
                .filterNotNull().joinToString(". ")
        } ?: "공유 이미지 미리보기",
        photoClearable = savedPhotoUri != null || requestedPhotoUri != null || photo != null,
        previewDraft = preview?.input?.draft ?: draft,
        exportError = operationError,
        exportDestination = exportDestination,
        lookPicker = { LookPicker(record, session, it) },
        protection = preparedRoute, radius = radius, onRadius = { next ->
            if (exportDestination == null && alive && available) {
                editRevision++
                unprotected = next == 0; if (next > 0) session.radius.intValue = next
                if (next == 0) draft = draft.copy(showRoute = false)
                operationError = null
                message = null
            }
        },
        photoTransformReady = displayedPhoto != null, routeAvailable = outline != null, routePreparing = preparedRoute == null,
        onOpenVideo = onOpenVideo?.let { open -> { if (alive && available && exportDestination == null && authorize()) open() } })
}

/** Controls and preview share one draft; Native layout tests inject only the already-rendered bitmap. */
@Composable
internal fun RunShareEditorUi(draft: RunShareDraft, tool: Int, bitmap: Bitmap?, photoPresent: Boolean,
    ready: Boolean, busy: Boolean, editable: Boolean, error: String?, message: String?,
    onDraft: (RunShareDraft) -> Unit, onTool: (Int) -> Unit, onPickPhoto: () -> Unit, onRemovePhoto: () -> Unit,
    onTransform: (Offset, Offset, Float) -> Unit, onSave: () -> Unit, onShare: () -> Unit, onBack: () -> Unit,
    previewDescription: String = "공유 이미지 미리보기", photoClearable: Boolean = photoPresent,
    previewDraft: RunShareDraft = draft, exportError: String? = null, exportDestination: ShareExportDestination? = null,
    photoTransformReady: Boolean = photoPresent, routeAvailable: Boolean = false, routePreparing: Boolean = false,
    onOpenVideo: (() -> Unit)? = null, protection: ProtectedCourse? = null,
    radius: Int = RoutePrivacy.DEFAULT, onRadius: ((Int) -> Unit)? = null, lookPicker: @Composable (Boolean) -> Unit = {}) {
    BackHandler(onBack = onBack)
    val scroll = rememberScrollState()
    val latestTransform by rememberUpdatedState(onTransform)
    var photoPositionExpanded by rememberSaveable { mutableStateOf(false) }
    // API29 adds only residual occlusion after classic fitting, never raw IME twice.
    val contentInsets = legacyEditablePageWindowPolicy()
        ?: WindowInsets.safeDrawing.union(WindowInsets.ime)
    Surface(Modifier.fillMaxSize().testTag("run_share_page"), color = RunmoniColors.Cream) {
        BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(contentInsets)
            .testTag("run_share_safe_content")) {
          // IME and short windows can leave less room than the two export actions.
          // Keep Back fixed and let those actions join the single body scroll.
          val scrollFooter = maxHeight < 280.dp || LocalDensity.current.fontScale >= 1.3f && maxHeight < 420.dp
          val routeIncluded = routeAvailable && draft.showRoute
          Column(Modifier.fillMaxSize()) {
            ShareFormatBar(false, editable, onBack, onOpenVideo)
            HorizontalDivider(color = RunmoniColors.Line)
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                val compact = scrollFooter || LocalDensity.current.fontScale >= 1.3f || maxWidth < 360.dp
                val previewHeight = if (compact) (maxHeight - 112.dp).coerceIn(88.dp, 200.dp)
                    else minOf(maxHeight * .54f, 330.dp)
                val gutter = pageGutter()
                val frameInset = RunmoniLayout.TightGap
                val previewWidth = minOf((maxWidth - (gutter + frameInset) * 2).coerceAtLeast(1.dp),
                    previewHeight * previewDraft.ratio.aspectRatio)
                val matte = MaterialTheme.colorScheme.surfaceContainerHighest
                val increasedContrast = rememberIncreasedContrast()
                val solidShelf = compact || !ready || busy || increasedContrast
                // Keep the same scroll owner when IME or the available height changes.
                Column(Modifier.fillMaxSize().verticalScroll(scroll).testTag("run_share_editor_scroll"),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Column(Modifier.widthIn(max = RunmoniLayout.ContentWidth).fillMaxWidth()
                        .padding(start = gutter, end = gutter, top = frameInset, bottom = frameInset)
                        .clip(RunmoniShapes.Surface)
                        .then(if (solidShelf) Modifier.background(matte)
                            else Modifier.background(Brush.horizontalGradient(listOf(matte, RunmoniTrack.Stage))))
                        .padding(frameInset),
                        verticalArrangement = Arrangement.spacedBy(frameInset), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.fillMaxWidth().heightIn(min = previewHeight), contentAlignment = Alignment.Center) {
                            if (bitmap != null || error == null) Box(Modifier.width(previewWidth).aspectRatio(previewDraft.ratio.aspectRatio)
                                .background(RunmoniColors.Paper).border(1.dp, RunmoniColors.Outline)
                                .testTag("run_share_preview")
                                .pointerInput(tool, editable, photoTransformReady, draft.showAvatar, draft.ratio == previewDraft.ratio) {
                                    if (editable && draft.ratio == previewDraft.ratio &&
                                        (tool == 0 && photoTransformReady || tool == 1 || tool == 2 && draft.showAvatar)) detectTransformGestures { centroid, pan, zoom, _ ->
                                        if (size.width > 0 && size.height > 0) latestTransform(
                                            Offset(centroid.x / size.width, centroid.y / size.height),
                                            Offset(pan.x / size.width, pan.y / size.height), zoom)
                                    }
                                }, contentAlignment = Alignment.Center) {
                                if (bitmap != null) Image(bitmap.asImageBitmap(),
                                    "$previewDescription. ${previewDraft.ratio.label}, ${if (previewDraft.showAvatar) "미니미 포함" else "미니미 숨김"}",
                                    Modifier.fillMaxSize())
                                else if (rememberPageAnimationsEnabled()) CircularProgressIndicator(
                                    Modifier.size(32.dp).testTag("run_share_preview_progress"))
                            }
                            if (error != null || !ready && !busy) Surface(
                                color = if (error != null) RunmoniColors.CoralWash else RunmoniColors.Paper,
                                contentColor = if (error != null) RunmoniColors.CoralInk else RunmoniColors.Muted,
                                shape = RunmoniShapes.Action,
                                modifier = Modifier.align(if (bitmap == null && error != null) Alignment.Center else Alignment.BottomCenter)
                                    .fillMaxWidth(),
                            ) {
                                val status = error ?: if (bitmap == null) "이미지 준비 중…" else "미리보기 갱신 중…"
                                Text(status, style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(frameInset).testTag(if (error != null) "run_share_error" else "run_share_loading")
                                        .semantics { liveRegion = LiveRegionMode.Polite })
                            }
                        }
                        Surface(Modifier.fillMaxWidth().testTag(if (solidShelf) "run_share_shelf_solid" else "run_share_shelf_tint"),
                            shape = RunmoniShapes.Action,
                            color = if (solidShelf) RunmoniColors.Paper else RunmoniColors.Paper.copy(alpha = .92f),
                            border = BorderStroke(1.dp, RunmoniColors.Line)) {
                            SharePhotoButton(photoPresent, editable, onPickPhoto)
                        }
                    }
                    Column(Modifier.widthIn(max = RunmoniLayout.ContentWidth).fillMaxWidth()
                        .padding(start = gutter, end = gutter, top = frameInset, bottom = RunmoniLayout.ContentGap),
                        verticalArrangement = Arrangement.spacedBy(frameInset)) {
                        ShareToolTabs(tool, !busy, onTool)
                        ShareRail("이미지 비율", "ratio", RunShareRatio.entries.map { it.label }, draft.ratio.ordinal, editable) {
                            onDraft(draft.copy(ratio = RunShareRatio.entries[it]))
                        }
                        ShareRail("스타일", "style", RunShareStyle.entries.map { it.label }, draft.style.ordinal, editable) {
                            onDraft(draft.copy(style = RunShareStyle.entries[it]))
                        }
                        if (draft.style == RunShareStyle.PERSONAL_BEST || draft.style == RunShareStyle.FINISHER)
                            SmallNote("직접 선택한 기념 문구예요. 개인 최고 기록이나 대회 완주 여부를 확인하고 공유해 주세요.")
                        ShareSettingsRow("포함 정보", "run_share_inclusion") {
                            ShareField("날짜", "date", draft.showDate, editable) { onDraft(draft.copy(showDate = it)) }
                            ShareField("닉네임", "name", draft.showName, editable) { onDraft(draft.copy(showName = it)) }
                            ShareField("코스", "route", routeIncluded, editable && routeAvailable) {
                                onDraft(draft.copy(showRoute = it))
                            }
                        }
                        if (draft.showAvatar) lookPicker(editable)
                        if ((routeIncluded || !routeAvailable) && onRadius != null && protection?.originalAvailable == true) {
                            RoutePrivacyControl(radius, protection, editable, choose = onRadius)
                        } else Text(when {
                            !routeIncluded && routeAvailable && radius == 0 ->
                                "코스를 제외하고 공유해요. 코스를 다시 켜면 출발·도착 지점이 보여요."
                            !routeIncluded && routeAvailable -> "코스를 제외하고 공유해요."
                            routeAvailable -> "코스 모양으로 위치를 알아볼 수 있어요."
                            routePreparing -> "저장된 코스를 확인하고 있어요."
                            else -> "저장된 코스가 없어 코스 표시는 꺼져 있어요."
                        }, style = MaterialTheme.typography.bodySmall, color = RunmoniColors.Muted)
                        if (routeIncluded) {
                            TransparencyControl("코스", draft.routeTransparency, editable, "share_route_transparency") {
                                onDraft(draft.copy(routeTransparency = it))
                            }
                        }
                        Text(when (tool) {
                            0 -> if (photoPresent) "사진을 끌거나 두 손가락으로 확대해 보세요." else "사진 위에 나의 기록과 미니미를 담아 보세요."
                            1 -> "기록을 끌어 사진에 어울리는 위치를 찾아보세요."
                            else -> if (draft.showAvatar) "미니미를 끌거나 두 손가락으로 크기를 바꿔 보세요." else "미니미를 켜면 지금의 옷차림을 넣을 수 있어요."
                        }, style = MaterialTheme.typography.bodySmall, color = RunmoniColors.Muted,
                            modifier = Modifier.testTag("run_share_canvas_hint"))
                    }
                    HorizontalDivider(color = RunmoniColors.Line)
                    Column(Modifier.widthIn(max = RunmoniLayout.ContentWidth).fillMaxWidth()
                        .background(RunmoniColors.Paper)
                        .padding(horizontal = gutter, vertical = RunmoniLayout.TopInset),
                        verticalArrangement = Arrangement.spacedBy(RunmoniLayout.ContentGap)) {
                        when (tool) {
                            0 -> {
                                if (photoPresent || photoClearable) {
                                    if (photoPresent) {
                                        SharePropertyHeading("확대", "${(draft.photoZoom.coerceIn(1f, 3f) * 100).toInt()}%")
                                        Slider(value = draft.photoZoom.coerceIn(1f, 3f), onValueChange = {
                                            latestTransform(Offset(.5f, .5f), Offset.Zero, it / draft.photoZoom)
                                        },
                                            valueRange = 1f..3f, enabled = editable && photoTransformReady,
                                            modifier = Modifier.testTag("run_share_photo_zoom").semantics { contentDescription = "사진 확대" })
                                        TextButton(onClick = { photoPositionExpanded = !photoPositionExpanded }, enabled = editable,
                                            modifier = Modifier.heightIn(min = 48.dp).testTag("run_share_photo_position")) {
                                            Text(if (photoPositionExpanded) "위치 버튼 접기" else "버튼으로 위치 맞추기")
                                        }
                                        if (photoPositionExpanded) ShareNudgeControls("사진", "photo", editable && ready) {
                                            latestTransform(Offset(.5f, .5f), it, 1f)
                                        }
                                    }
                                    AdaptiveActions(first = { m ->
                                        TextButton(onClick = { onDraft(draft.copy(photoZoom = 1f, photoX = 0f, photoY = 0f)) },
                                            enabled = editable, modifier = m.heightIn(min = 48.dp).testTag("run_share_photo_reset")) { Text("위치 초기화") }
                                    }, second = { m ->
                                        TextButton(onClick = onRemovePhoto, enabled = editable,
                                            modifier = m.heightIn(min = 48.dp).testTag("run_share_photo_remove")) { Text("사진 빼기") }
                                    })
                                }
                            }
                            1 -> {
                                TransparencyControl("기록", draft.recordTransparency, editable, "share_record_transparency") {
                                    onDraft(draft.copy(recordTransparency = it))
                                }
                                Text("글씨", style = MaterialTheme.typography.titleSmall,
                                    modifier = Modifier.semantics { heading() })
                                ShareToneChoices(draft.textTone, editable) { onDraft(draft.copy(textTone = it)) }
                                HorizontalDivider(color = RunmoniColors.Line)
                                Text("기록 위치", style = MaterialTheme.typography.titleSmall,
                                    modifier = Modifier.semantics { heading() })
                                Text("위치를 고르거나 방향 버튼으로 조금씩 맞춰 보세요.",
                                    style = MaterialTheme.typography.bodyMedium, color = RunmoniColors.Muted)
                                val recordY = draft.normalized().recordY
                                val currentPosition = if (recordY < .34f) "위쪽" else if (recordY > .66f) "아래쪽" else "가운데"
                                ShareChoices(listOf("위쪽", "가운데", "아래쪽"), currentPosition, { it }, editable, "placement") {
                                    onDraft(draft.copy(recordY = when (it) { "위쪽" -> .22f; "아래쪽" -> .80f; else -> .5f },
                                        placement = if (it == "위쪽") RunSharePlacement.TOP else RunSharePlacement.BOTTOM))
                                }
                                ShareNudgeControls("기록", "record", editable && ready) {
                                    latestTransform(Offset(.5f, .5f), it, 1f)
                                }
                                TextField(draft.caption, { onDraft(draft.copy(caption = RunShareText.takeCodePoints(it, 60))) },
                                    label = { Text("한 줄 기록") }, placeholder = { Text("남기고 싶은 말이 있나요?") },
                                    singleLine = true,
                                    supportingText = { Text("${draft.caption.codePointCount(0, draft.caption.length)} / 60") },
                                    enabled = editable, modifier = Modifier.fillMaxWidth().testTag("run_share_caption"))
                            }
                            else -> {
                                ToggleRow("내 미니미", "선택한 옷차림을 넣어요.", draft.showAvatar,
                                    { onDraft(draft.copy(showAvatar = it)) }, editable, "run_share_avatar")
                                if (draft.showAvatar) {
                                    SharePropertyHeading("크기", "${(draft.avatarScale.coerceIn(.65f, 1.5f) * 100).toInt()}%")
                                    Slider(value = draft.avatarScale.coerceIn(.65f, 1.5f), onValueChange = { onDraft(draft.copy(avatarScale = it)) },
                                        valueRange = .65f..1.5f, enabled = editable,
                                        modifier = Modifier.testTag("run_share_avatar_scale").semantics { contentDescription = "미니미 크기" })
                                    ShareChoices(listOf("왼쪽", "오른쪽"), if (draft.avatarX < .5f) "왼쪽" else "오른쪽", { it }, editable, "avatar_side") {
                                        onDraft(draft.copy(avatarX = if (it == "왼쪽") .25f else .76f, avatarY = .5f))
                                    }
                                    ShareNudgeControls("미니미", "avatar", editable && ready) {
                                        latestTransform(Offset(.5f, .5f), it, 1f)
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    if (scrollFooter) RunShareExportActions(ready, busy, message, exportError, exportDestination, onSave, onShare)
                }
            }
            if (!scrollFooter) RunShareExportActions(ready, busy, message, exportError, exportDestination, onSave, onShare)
          }
        }
    }

}

@Composable
private fun rememberIncreasedContrast(): Boolean {
    if (Build.VERSION.SDK_INT < 34) return false
    val context = LocalContext.current
    val highContrastText = if (Build.VERSION.SDK_INT >= 36) rememberHighContrastText() else false
    val manager = remember(context) { context.getSystemService(UiModeManager::class.java) } ?: return highContrastText
    var increased by remember(manager) { mutableStateOf(manager.contrast > 0f) }
    DisposableEffect(manager) {
        val listener = UiModeManager.ContrastChangeListener { increased = it > 0f }
        manager.addContrastChangeListener(context.mainExecutor, listener)
        increased = manager.contrast > 0f
        onDispose { manager.removeContrastChangeListener(listener) }
    }
    return increased || highContrastText
}

@RequiresApi(36)
@Composable
private fun rememberHighContrastText(): Boolean {
    val context = LocalContext.current
    val manager = remember(context) { context.getSystemService(AccessibilityManager::class.java) } ?: return false
    var enabled by remember(manager) { mutableStateOf(manager.isHighContrastTextEnabled) }
    DisposableEffect(manager) {
        val listener = AccessibilityManager.HighContrastTextStateChangeListener { enabled = it }
        manager.addHighContrastTextStateChangeListener(context.mainExecutor, listener)
        enabled = manager.isHighContrastTextEnabled
        onDispose { manager.removeHighContrastTextStateChangeListener(listener) }
    }
    return enabled
}

@Composable
private fun ShareToolTabs(tool: Int, enabled: Boolean, onTool: (Int) -> Unit) {
    val labels = listOf("배경", "기록", "미니미")
    val icons = listOf(Icons.Outlined.Image, Icons.Outlined.TextFields, Icons.Outlined.DirectionsRun)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup()
        .testTag("run_share_tools"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        labels.forEachIndexed { index, label ->
            val selected = tool == index
            val color = if (selected) RunmoniColors.Primary else RunmoniColors.Muted
            Row(Modifier.heightIn(min = 48.dp)
                .background(if (selected) RunmoniColors.PrimarySoft else Color.Transparent, RunmoniShapes.Action)
                .selectable(selected, enabled, Role.Tab) { onTool(index) }
                .testTag("run_share_tool_$index").padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(icons[index], null, Modifier.size(20.dp), tint = color)
                Text(label, style = MaterialTheme.typography.titleSmall, color = color)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TransparencyControl(subject: String, percent: Int, enabled: Boolean, tag: String,
    onChange: (Int) -> Unit,
) {
    val label = "$subject 배경 투명도"
    val interactions = remember { MutableInteractionSource() }
    Column(Modifier.fillMaxWidth()) {
        SharePropertyHeading(label, "$percent%")
        Slider(value = percent.toFloat(), valueRange = 0f..100f, steps = 19, enabled = enabled,
            onValueChange = { value ->
                val next = kotlin.math.round(value / 5f).toInt() * 5
                if (next != percent) onChange(next)
            },
            interactionSource = interactions,
            thumb = {
                SliderDefaults.Thumb(interactionSource = interactions, enabled = enabled,
                    thumbSize = DpSize(6.dp, 48.dp))
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag(tag).semantics {
                contentDescription = label
                stateDescription = "$percent%"
            })
    }
}

@Composable
private fun SharePropertyHeading(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium, color = RunmoniColors.Muted)
    }
}

@Composable
private fun ShareSettingsRow(title: String, tag: String, content: @Composable RowScope.() -> Unit) {
    val label = @Composable {
        Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
    }
    Column(Modifier.fillMaxWidth().testTag(tag)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth < 330.dp || (tag == "run_share_style_choices" && maxWidth < 430.dp) || LocalDensity.current.fontScale > 1.12f) {
                Column {
                    label()
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, content = content)
                }
            } else Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(88.dp)) { label() }
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, content = content)
            }
        }
        HorizontalDivider(color = RunmoniColors.Line)
    }
}

@Composable
private fun RowScope.ShareField(title: String, tag: String, checked: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
    Column(Modifier.weight(1f).heightIn(min = 48.dp).testTag("run_share_$tag")
        .toggleable(checked, enabled, Role.Checkbox, change), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        Checkbox(checked, onCheckedChange = null, enabled = enabled, modifier = Modifier.size(20.dp))
        Text(title, style = MaterialTheme.typography.labelMedium,
            color = if (enabled && checked) RunmoniColors.Ink else RunmoniColors.Muted)
    }
}

@Composable
private fun ShareRail(title: String, tag: String, labels: List<String>, selected: Int, enabled: Boolean, select: (Int) -> Unit) {
    val threshold = with(LocalDensity.current) { 28.dp.toPx() }
    var travel by remember { mutableFloatStateOf(0f) }
    ShareSettingsRow(title, "run_share_${tag}_choices") {
        Column(Modifier.fillMaxWidth().selectableGroup().draggable(
            state = rememberDraggableState { travel += it }, orientation = Orientation.Horizontal, enabled = enabled,
            onDragStarted = { travel = 0f },
            onDragStopped = {
                val next = when {
                    travel > threshold -> selected - 1
                    travel < -threshold -> selected + 1
                    else -> selected
                }
                if (next in labels.indices && next != selected) select(next)
            }
        ), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            labels.indices.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    row.forEach { index ->
                        val label = labels[index]
                        val active = index == selected
                        val ink = if (active) RunmoniColors.Ink else RunmoniColors.Muted
                        Column(Modifier.weight(1f).heightIn(min = 48.dp)
                            .selectable(active, enabled, Role.RadioButton) { if (!active) select(index) }
                            .testTag("run_share_${tag}_$index"), horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically)) {
                            Canvas(Modifier.size(28.dp, 18.dp)) {
                                if (tag == "ratio") {
                                    val w = size.height * RunShareRatio.entries[index].aspectRatio
                                    drawRect(ink, Offset((size.width - w) / 2, 0f), androidx.compose.ui.geometry.Size(w, size.height),
                                        style = Stroke(if (active) 2.dp.toPx() else 1.dp.toPx()))
                                } else {
                                    // Mirror the hierarchy of the exported type layouts.
                                    fun line(start: Float, end: Float, y: Float, weight: Float) {
                                        drawLine(ink, Offset(size.width * start, size.height * y),
                                            Offset(size.width * end, size.height * y), weight.dp.toPx())
                                    }
                                    val style = RunShareStyle.entries[index]
                                    val stamp = style == RunShareStyle.STAMP || style == RunShareStyle.FINISHER
                                    line(if (stamp) .3f else .08f, if (stamp) .7f else if (style == RunShareStyle.MAGAZINE) .95f else .48f,
                                        .12f, if (style == RunShareStyle.MAGAZINE) 3f else 1f)
                                    line(.08f, if (style == RunShareStyle.CLEAN) .72f else .92f, .49f, when (style) {
                                        RunShareStyle.MINIMAL -> 2f
                                        RunShareStyle.TYPOGRAPHY -> 8f
                                        else -> 5f
                                    })
                                    if (style == RunShareStyle.PERSONAL_BEST) line(.08f, .86f, .85f, 4f)
                                    else if (style == RunShareStyle.FINISHER) repeat(5) { n -> line(n*.2f, n*.2f+.1f, .85f, 2f) }
                                    else if (style == RunShareStyle.RECORD || style == RunShareStyle.MAGAZINE) {
                                        line(.08f, .44f, .85f, 2f)
                                        line(.56f, .92f, .85f, 2f)
                                    } else line(if (stamp) .24f else .08f, if (stamp) .76f else .89f, .85f, 1f)
                                }
                            }
                            Text(label, color = ink, style = MaterialTheme.typography.labelMedium,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                            Spacer(Modifier.size(24.dp, 2.dp).background(if (active) ink else Color.Transparent))
                        }
                    }
                }
            }
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun ShareToneChoices(selected: RunShareTextTone, enabled: Boolean, onSelect: (RunShareTextTone) -> Unit) {
    FlowRow(Modifier.fillMaxWidth().selectableGroup().testTag("run_share_tone_choices"),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        RunShareTextTone.entries.forEachIndexed { index, tone ->
            Row(Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                .selectable(selected == tone, enabled, Role.RadioButton) { onSelect(tone) }
                .testTag("run_share_tone_$index").padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(32.dp).background(if (tone == RunShareTextTone.LIGHT) Color(0xFF24343D) else Color(0xFFF1F5F6),
                    RunmoniShapes.Status).clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.TextFields, null, Modifier.size(20.dp),
                        tint = if (tone == RunShareTextTone.LIGHT) Color.White else Color(0xFF24343D))
                }
                Text(tone.label, style = MaterialTheme.typography.bodyMedium)
                if (selected == tone) Icon(Icons.Outlined.Check, null, Modifier.size(18.dp), tint = RunmoniColors.Primary)
            }
        }
    }
}

@Composable
private fun SharePhotoButton(present: Boolean, enabled: Boolean, onClick: () -> Unit) {
    TextButton(onClick = onClick, enabled = enabled, shape = RunmoniShapes.Action,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("run_share_photo")) {
        Icon(Icons.Outlined.AddPhotoAlternate, null); Spacer(Modifier.width(8.dp))
        Text(if (present) "사진 바꾸기" else "사진 추가")
    }
}

@Composable
private fun ShareNudgeControls(label: String, tag: String, enabled: Boolean, onMove: (Offset) -> Unit) {
    var expanded by rememberSaveable(tag) { mutableStateOf(false) }
    if (tag != "photo") {
        ValueRow("$label 미세 조정", if (expanded) "접기" else "펼치기", "fine_$tag") { expanded = !expanded }
        if (!expanded) return
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        val moves = listOf(
            Triple("왼쪽", Icons.Outlined.KeyboardArrowLeft, Offset(-.04f, 0f)),
            Triple("위로", Icons.Outlined.KeyboardArrowUp, Offset(0f, -.04f)),
            Triple("아래로", Icons.Outlined.KeyboardArrowDown, Offset(0f, .04f)),
            Triple("오른쪽", Icons.Outlined.KeyboardArrowRight, Offset(.04f, 0f)),
        )
        moves.forEachIndexed { index, (direction, icon, offset) ->
            IconButton(onClick = { onMove(offset) }, enabled = enabled,
                modifier = Modifier.size(48.dp).testTag("run_share_nudge_${tag}_$index")) {
                Icon(icon, "$label $direction 이동")
            }
        }
    }
}

@Composable
private fun RunShareExportActions(ready: Boolean, busy: Boolean, message: String?, error: String?,
    destination: ShareExportDestination?,
    onSave: () -> Unit, onShare: () -> Unit) {
    HorizontalDivider(color = RunmoniColors.Line)
    Box(Modifier.fillMaxWidth().background(RunmoniColors.Paper)
        .padding(horizontal = pageGutter(), vertical = 12.dp), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = RunmoniLayout.ContentWidth).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val status = error ?: message
            if (status != null) Text(status,
                color = if (error != null) RunmoniColors.CoralInk else RunmoniColors.Primary,
                modifier = Modifier.testTag(if (error != null) "run_share_export_error" else "run_share_message")
                    .semantics { liveRegion = LiveRegionMode.Polite })
            AdaptiveActions(first = { m ->
                val saving = destination == ShareExportDestination.Gallery
                OutlinedButton(onClick = onSave, enabled = ready && !busy, shape = RunmoniShapes.Action,
                    modifier = m.heightIn(min = 48.dp).testTag("save_run_share").recordActionSnapshot(onSave)
                        .semantics { if (saving) liveRegion = LiveRegionMode.Polite }) {
                    Icon(Icons.Outlined.SaveAlt, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (saving) "저장 중…" else "이미지 저장")
                }
            }, second = { m ->
                val preparing = destination == ShareExportDestination.Chooser
                Button(onClick = onShare, enabled = ready && !busy, shape = RunmoniShapes.Action,
                    modifier = m.heightIn(min = 48.dp).testTag("send_run_share").recordActionSnapshot(onShare)
                        .semantics { if (preparing) liveRegion = LiveRegionMode.Polite }) {
                    Icon(Icons.Outlined.Share, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (preparing) "공유 준비 중…" else "공유하기")
                }
            })
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun <T> ShareChoices(options: List<T>, selected: T, label: (T) -> String,
    enabled: Boolean, tag: String, onSelect: (T) -> Unit) {
    FlowRow(Modifier.fillMaxWidth().selectableGroup()
        .testTag("run_share_${tag}_choices"),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEachIndexed { index, option ->
            InlineChoice(label(option), selected == option, "run_share_${tag}_$index", enabled) { onSelect(option) }
        }
    }
}

@Composable
internal fun ShareFormatBar(video: Boolean, enabled: Boolean, onBack: () -> Unit, onSwitch: (() -> Unit)?,
) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Row(Modifier.widthIn(max = RunmoniLayout.ContentWidth).fillMaxWidth().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)
                .testTag(if (video) "close_run_video" else "close_run_share")) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, "뒤로 가기", tint = RunmoniColors.Ink)
            }
            Row(Modifier.weight(1f).padding(horizontal = 4.dp).clip(RunmoniShapes.Action)
                .background(RunmoniColors.Line).selectableGroup()) {
                for (isVideo in listOf(false, true)) {
                    val active = video == isVideo
                    Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(RunmoniShapes.Action)
                        .then(if (active) Modifier.background(RunmoniColors.Ink) else Modifier)
                        .testTag(if (!isVideo) "share_photo_tab" else if (active) "share_video_tab" else "make_video_from_image")
                        .selectable(active, enabled = active || enabled && onSwitch != null, role = Role.Tab) {
                            if (!active) onSwitch?.invoke()
                        }, contentAlignment = Alignment.Center) {
                        Text(if (isVideo) "영상" else "사진", style = MaterialTheme.typography.titleSmall,
                            color = if (active) RunmoniColors.Cream else RunmoniColors.Ink)
                    }
                }
            }
            Spacer(Modifier.size(48.dp))
        }
    }
}
