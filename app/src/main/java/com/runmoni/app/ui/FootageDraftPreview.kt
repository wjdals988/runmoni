package com.runmoni.app.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.MediaMetadataRetriever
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
import com.runmoni.app.domain.RunVideoMode
import com.runmoni.app.sharing.RunVideoPainter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Local edit preview. Selecting an overlay never seeks or encodes the source again. */
@Composable
internal fun FootageDraftPreview(uri: Uri, aspect: Float, startMs: Long, overlayRight: Boolean,
                                record: RunRecord, avatar: AvatarStyle) {
    val context = LocalContext.current.applicationContext
    val content = remember(record) { RunShareContent.from(record) } ?: return
    val width = (640f * minOf(1f, aspect)).roundToInt().coerceAtLeast(1)
    val height = (width / aspect).roundToInt().coerceAtLeast(1)
    var frame by remember(uri, startMs) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(uri, startMs) { mutableStateOf(false) }
    LaunchedEffect(uri, startMs, aspect) {
        delay(140) // A dragged trim slider should only decode the settled position.
        frame = withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                retriever.getScaledFrameAtTime(startMs * 1_000, MediaMetadataRetriever.OPTION_CLOSEST, 640, 640)
            } catch (_: RuntimeException) {
                null
            } finally { runCatching { retriever.release() } }
        }
        failed = frame == null
    }
    var runner by remember(avatar) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(avatar) {
        runner = withContext(Dispatchers.Default) { avatarBitmap(context, avatar, frame = 0, running = true) }
    }
    val overlay = remember(content, runner, overlayRight, width, height) {
        runner?.let {
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { bitmap ->
                RunVideoPainter(content, null, listOf(it)).draw(Canvas(bitmap), RunVideoMode.FOOTAGE, 0, 1, overlayRight)
            }.asImageBitmap()
        }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("시작 장면 미리보기", style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
        val still = frame
        if (failed) {
            Text("이 영상은 시작 장면을 미리 볼 수 없어요. 구간을 선택해 영상을 만들 수 있어요.",
                style = MaterialTheme.typography.bodyMedium, color = RunmoniColors.Muted,
                modifier = Modifier.testTag("run_video_draft_unavailable"))
        } else BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            val displayWidth = minOf(maxWidth, 200.dp * aspect)
            Box(Modifier.size(displayWidth, displayWidth / aspect).clip(RunmoniShapes.Surface)
                .background(RunmoniTrack.Board), contentAlignment = Alignment.Center) {
                if (still != null && overlay != null) {
                    Image(still.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    Image(overlay, if (overlayRight) "왼쪽 위 러닝 기록, 오른쪽 아래 미니미" else "오른쪽 위 러닝 기록, 왼쪽 아래 미니미",
                        Modifier.fillMaxSize().testTag("run_video_draft_frame"), contentScale = ContentScale.FillBounds)
                } else Text("장면 불러오는 중…", style = MaterialTheme.typography.bodySmall, color = RunmoniTrack.OnBoard)
            }
        }
    }
}
