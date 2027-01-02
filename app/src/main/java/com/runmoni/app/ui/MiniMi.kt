package com.runmoni.app.ui

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.runmoni.app.avatar.ApprovedAvatarRenderer
import com.runmoni.app.domain.AvatarStyle
import com.runmoni.app.avatar.Stride
import kotlinx.coroutines.isActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import kotlin.math.roundToInt

/** Approved whole-frame sprites shared by the app; no reconstructed body parts. */
@Composable
internal fun MiniMi(
    avatar: AvatarStyle,
    modifier: Modifier = Modifier,
    running: Boolean = false,
    description: String? = "러닝 미니미",
    frameOverride: Int? = null,
    // Optional draw observer: fixed previews can prioritize their first real frame.
    onFrameRendered: ((Int) -> Unit)? = null,
    portrait: Boolean = false,
    showCrown: Boolean = false,
    // Controlled I/O for loading/retry verification; production uses the approved asset.
    finish: com.runmoni.app.avatar.RaceFinish = com.runmoni.app.avatar.RaceFinish(),
    frameLoader: (suspend (Int, Boolean) -> Bitmap)? = null,
) {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val motionAllowed = rememberPageAnimationsEnabled()
    val loopEnabled = running && motionAllowed && frameOverride == null
    val fixedFrame = if (running && frameOverride != null) Math.floorMod(frameOverride, ApprovedAvatarRenderer.FRAMES) else 0
    var attempt by remember(context, avatar, running) { mutableIntStateOf(0) }
    // The first pose has its own request lifetime. A change in motion settings
    // can cancel the additional frames without removing the visible still.
    key(context, avatar, running, attempt, frameLoader, finish) {
        suspend fun loadFrames(indices: List<Int>): MiniMiFrames = try {
            withContext(Dispatchers.Default) {
                MiniMiFrames(indices.associateWith { index ->
                    ensureActive()
                    (frameLoader?.invoke(index, running) ?: if (finish != com.runmoni.app.avatar.RaceFinish()) AvatarArtRuntime.renderer(context).renderStride(index,avatar,finish) else if (loopEnabled && index != 0)
                        strideBitmap(context, avatar, index) else avatarBitmap(context, avatar, index, running)).asImageBitmap()
                })
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            MiniMiFrames(failed = true)
        }

        val still by produceState(MiniMiFrames()) { value = loadFrames(listOf(0)) }
        val additionalIndices = remember(loopEnabled, fixedFrame) {
            when {
                loopEnabled -> (1 until Stride.COUNT).toList()
                fixedFrame != 0 -> listOf(fixedFrame)
                else -> emptyList()
            }
        }
        val additional = if (still.frames.isNotEmpty() && additionalIndices.isNotEmpty()) key(additionalIndices) {
            val prepared by produceState(MiniMiFrames()) { value = loadFrames(additionalIndices) }
            prepared
        } else MiniMiFrames()
        val failed = still.failed || additional.failed
        var frame by remember { mutableIntStateOf(0) }
        val playing = loopEnabled && !failed && additional.frames.size == Stride.COUNT - 1
        LaunchedEffect(playing, lifecycle) {
            frame = 0
            if (playing) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (isActive) withFrameNanos { now ->
                    // Compare both outfits at the same phase even if assets finish loading separately.
                    frame = if (finish.idle > 0) com.runmoni.app.avatar.IdleMotion.index(now / 1_000_000L)
                        else Stride.index((now / 1_000_000L) * when(finish.gait){0->62L;1->85L;3->119L;else->100L} / 100)
                }
            }
        }
        val fallback = still.frames[0]
        val accessible = if (description == null) Modifier.clearAndSetSemantics { } else Modifier.semantics { contentDescription = description }
        BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
            val showStatusText = maxWidth >= 100.dp && maxHeight >= 112.dp
            if (!failed && fallback != null) {
                Canvas(Modifier.fillMaxSize().then(accessible)) {
                    // Read the clock only during drawing, without recomposing the layout.
                    val requested = if (playing) frame else fixedFrame
                    val renderedFrame = requested.takeIf(additional.frames::containsKey) ?: 0
                    val image = additional.frames[renderedFrame] ?: fallback
                    val source = if (showCrown) IntSize(234, 198) else if (portrait) IntSize(174, 124) else IntSize(image.width, image.height)
                    val offset = if (showCrown) IntOffset(12, 4) else if (portrait) IntOffset(65, 72) else IntOffset.Zero
                    val scale = minOf(size.width / source.width, size.height / source.height)
                    val width = (source.width * scale).roundToInt().coerceAtLeast(1)
                    val height = (source.height * scale).roundToInt().coerceAtLeast(1)
                    drawImage(image, srcOffset = offset, srcSize = source,
                        dstOffset = IntOffset(((size.width - width) / 2).roundToInt(), ((size.height - height) / 2).roundToInt()),
                        dstSize = IntSize(width, height), filterQuality = FilterQuality.Low)
                    onFrameRendered?.invoke(renderedFrame)
                }
            } else if (failed) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (showStatusText) {
                        Text("불러오기 실패", style = MaterialTheme.typography.labelSmall)
                    }
                    IconButton(onClick = { attempt++ }, modifier = Modifier.size(48.dp).testTag("minimi_retry")) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "미니미 다시 불러오기")
                    }
                }
            } else {
                if (showStatusText) {
                    Column(horizontalAlignment=Alignment.CenterHorizontally) {
                        LoadingTrack()
                        Text("준비 중", style = MaterialTheme.typography.labelSmall, modifier = Modifier.testTag("minimi_loading"))
                    }
                } else {
                    Icon(Icons.Outlined.HourglassEmpty, contentDescription = "미니미 준비 중",
                        modifier = Modifier.size(24.dp).testTag("minimi_loading"))
                }
            }
        }
    }
}

private data class MiniMiFrames(
    val frames: Map<Int, ImageBitmap> = emptyMap(),
    val failed: Boolean = false,
)

/** Same approved base in Compose and map markers. Saved equipment is never rewritten. */
internal fun avatarBitmap(context: Context, avatar: AvatarStyle, frame: Int = 0, running: Boolean = false): Bitmap =
    AvatarArtRuntime.renderer(context).renderForDisplay(frame, running, avatar)

internal fun strideBitmap(context: Context, avatar: AvatarStyle, index: Int,
    gear: com.runmoni.app.avatar.RaceFinish = com.runmoni.app.avatar.RaceFinish()) =
    AvatarArtRuntime.renderer(context).renderStride(index, avatar, gear)

/** One application asset repository/cache shared by Compose and map markers. */
private object AvatarArtRuntime {
    @Volatile private var shared: ApprovedAvatarRenderer? = null
    fun renderer(context: Context): ApprovedAvatarRenderer = shared ?: synchronized(this) {
        shared ?: ApprovedAvatarRenderer(context.applicationContext).also { shared = it }
    }
}

// Historical records only store the base set. Do not paint a current club kit
// over a saved outfit, and never include a runner's private bib on export.
internal fun com.runmoni.app.avatar.RaceFinish.forExport(original: Boolean) =
    if (original) com.runmoni.app.avatar.RaceFinish(slim = slim) else copy(bib = "")
