package com.runmoni.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.platform.LocalDensity
import com.runmoni.app.avatar.Stride
import com.runmoni.app.sharing.reviewTimeUs
import com.runmoni.app.sharing.FootagePlacement
import com.runmoni.app.sharing.FootageLayer
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.runmoni.app.domain.AvatarStyle
import com.runmoni.app.domain.RunRecord
import com.runmoni.app.domain.RunShareContent
import com.runmoni.app.sharing.RunVideoPainter
import com.runmoni.app.sharing.footageStartFrame
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Local edit preview. Selecting an overlay never seeks or encodes the source again. */
@Composable
internal fun FootageDraftPreview(uri: Uri, aspect: Float, startMs: Long, overlayRight: Boolean,
                                record: RunRecord, avatar: AvatarStyle, transparency: Int = 0,
                                clipLengthMs: Long = 1L,
                                placement: FootagePlacement = FootagePlacement.preset(overlayRight),
                                highRate: Boolean = false, gear: com.runmoni.app.avatar.RaceFinish = com.runmoni.app.avatar.RaceFinish(),
                                onPlace: ((FootagePlacement) -> Unit)? = null) {
    var moment by remember(uri) { mutableIntStateOf(0) }
    val timeUs = reviewTimeUs(clipLengthMs, if (highRate) 30 else 24, moment)
    val offset = timeUs / 1000L
    val seek = startMs + offset
    val fraction = timeUs % 1000L
    val context = LocalContext.current.applicationContext
    val content = remember(record) { RunShareContent.from(record) } ?: return
    val width = (640f * minOf(1f, aspect)).roundToInt().coerceAtLeast(1)
    val height = (width / aspect).roundToInt().coerceAtLeast(1)
    var frame by remember(uri, seek, fraction) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(uri, seek, fraction) { mutableStateOf(false) }
    LaunchedEffect(uri, seek, fraction, aspect) {
        delay(140) // A dragged trim slider should only decode the settled position.
        frame = try {
            footageStartFrame(context, uri, seek, width, height, fraction)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        failed = frame == null
    }
    var runner by remember(avatar, offset, gear) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(avatar, offset, gear) {
        runner = withContext(Dispatchers.Default) { strideBitmap(context, avatar, Stride.index(offset), gear) }
    }
    val overlay = remember(content, runner, transparency) {
        runner?.let { RunVideoPainter(content, null, listOf(it), transparency = transparency) }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (onPlace == null) {
            Text("시작 장면 미리보기", style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() })
        } else {
            DestinationTabs(listOf("시작", "중간", "끝"), moment, { moment = it }, "video_check")
            Text("기록과 미니미를 끌어 위치를 조절하세요.", style = MaterialTheme.typography.bodySmall,
                color = RunmoniColors.Muted)
        }
        val still = frame
        if (failed) {
            Text("선택한 장면을 미리 볼 수 없어요. 다른 지점을 선택해 주세요.",
                style = MaterialTheme.typography.bodyMedium, color = RunmoniColors.Muted,
                modifier = Modifier.testTag("run_video_draft_unavailable"))
        } else BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            val displayWidth = minOf(maxWidth, (if (onPlace == null) 200.dp else 360.dp) * aspect)
            val displayHeight = displayWidth / aspect
            val dpScale = minOf(displayWidth, displayHeight).value / 720f
            val logicalWidth = displayWidth.value / dpScale
            val logicalHeight = displayHeight.value / dpScale
            Box(Modifier.size(displayWidth, displayHeight).clip(RunmoniShapes.Surface)
                .background(RunmoniTrack.Board), contentAlignment = Alignment.Center) {
                if (still != null && overlay != null) {
                    Image(still.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    Canvas(Modifier.fillMaxSize().testTag("run_video_draft_frame")) {
                        drawIntoCanvas { target ->
                            val canvas = target.nativeCanvas
                            val token = canvas.save()
                            try {
                                canvas.scale(size.width / logicalWidth, size.height / logicalHeight)
                                overlay.drawFootage(canvas, logicalWidth, logicalHeight, offset, overlayRight, placement)
                            } finally { canvas.restoreToCount(token) }
                        }
                    }
                    if (onPlace != null) Box(Modifier.fillMaxSize()) {
                        FootageLayer.entries.forEach { layer ->
                            LayerHandle(layer, logicalWidth, logicalHeight, dpScale, placement, onPlace)
                        }
                    }
                } else Text("장면 불러오는 중…", style = MaterialTheme.typography.bodySmall, color = RunmoniTrack.OnBoard)
            }
        }
    }
}

@Composable
private fun LayerHandle(layer: FootageLayer, width: Float, height: Float, dpScale: Float,
                        placement: FootagePlacement, onPlace: (FootagePlacement) -> Unit) {
    val scale = LocalDensity.current.density * dpScale
    val current by rememberUpdatedState(placement)
    val move by rememberUpdatedState(onPlace)
    val position = layer.pick(placement)
    val name = if (layer == FootageLayer.METRICS) "러닝 기록" else "미니미"
    fun step(label: String, dx: Float, dy: Float) = CustomAccessibilityAction(label) {
        move(layer.shift(current, dx, dy))
        true
    }
    Box(Modifier.absoluteOffset {
        IntOffset((layer.left(placement, width) * scale).roundToInt(), (layer.top(placement, height) * scale).roundToInt())
    }.size((layer.width * dpScale).dp, (layer.height * dpScale).dp)
        .testTag("video_drag_${layer.name}").semantics {
            contentDescription = "$name 위치"
            stateDescription = "가로 ${(position.x * 100).roundToInt()}%, 세로 ${(position.y * 100).roundToInt()}%"
            customActions = listOf(step("왼쪽", -.05f, 0f), step("오른쪽", .05f, 0f),
                step("위로", 0f, -.05f), step("아래로", 0f, .05f))
        }.pointerInput(layer, width, height, scale) {
            var drag = current
            detectDragGestures(onDragStart = { drag = current }) { change, delta ->
                change.consume()
                drag = layer.shift(drag, delta.x / (scale * layer.travelX(width)), delta.y / (scale * layer.travelY(height)))
                move(drag)
            }
        })
}
