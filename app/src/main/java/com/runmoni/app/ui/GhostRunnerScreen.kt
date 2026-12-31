package com.runmoni.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.runmoni.app.domain.*
import com.runmoni.app.sharing.RunVideoMap
import com.runmoni.app.sharing.RunVideoMapLoader
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

@Composable
internal fun GhostRunnerScreen(record: RunRecord, replay: GhostReplay, avatar: AvatarStyle,
    session: ShareSession, ghosts: List<GhostReplay>, select: (String) -> Unit, share: () -> Unit, back: () -> Unit) {
    BackHandler(onBack = back)
    val radius = session.radius.intValue
    val protected = protectedCourse(record, radius, replay.previous)
    val window = remember(replay, protected) { protected?.let { replay.window(it.segments) } }
    var playing by remember(replay) { mutableStateOf(false) }
    var preview by remember(replay,radius) { mutableStateOf(true) }
    val context = LocalContext.current.applicationContext
    val turn = remember(record.id, record.distanceMeters) {
        com.runmoni.app.data.TurnStore(context).mark(record.id)?.meters
            ?.takeIf { it > 0 && it < record.distanceMeters }
            ?.let { (it / record.distanceMeters).toFloat() }
    }
    var progress by remember(replay, radius) { mutableFloatStateOf(turn ?: .5f) }
    LaunchedEffect(playing, radius, replay) {
        if (playing) {
            var last = withFrameNanos { it }
            while (progress < 1f) {
                val t = withFrameNanos { it }
                progress = (progress + (t-last).coerceAtMost(100_000_000L) / 10_000_000_000f).coerceAtMost(1f)
                last = t
            }
            playing = false
        }
    }
    val frame = replay.frame(progress)
    val width = pageGutter()
    val pastColor = Color(0xffb6adff)
    Surface(Modifier.fillMaxSize().testTag("ghost_runner"), color = RunmoniColors.Cream, contentColor = RunmoniColors.Ink) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Box(Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                IconButton(onClick = back, modifier = Modifier.align(Alignment.CenterStart)) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, "러닝 결과로")
                }
                Text("고스트 러너", Modifier.align(Alignment.Center), style = MaterialTheme.typography.titleMedium)
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                if (window != null && protected != null) {
                    GhostMap(protected, window.visible(progress), window.previousPosition(frame),
                        if (session.original.value) record.finishLook ?: avatar else avatar,
                        replay.previous.finishLook ?: avatar, playing)
                }
                Column(Modifier.fillMaxWidth().padding(horizontal = width, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (window == null) {
                        Text(if (protected == null) "보호 구간 확인 중…" else
                            "보호 구간을 뺀 연속 경로가 없어 시간 차이만 비교해요.", color = RunmoniColors.Muted)
                    }
                    var menu by remember { mutableStateOf(false) }
                    Box {
                        val priorDate = dateTime(replay.previous.startedAtMillis)
                        if (ghosts.size > 1) TextButton({ menu = true }) {
                            Text("같은 코스 · $priorDate  ▾")
                        } else Text("같은 코스 · ${priorDate}와 비교", style = MaterialTheme.typography.titleMedium)
                        DropdownMenu(expanded=menu,onDismissRequest={menu=false}) {
                            ghosts.forEach { choice ->
                                DropdownMenuItem(text={Text("${dateTime(choice.previous.startedAtMillis)} · ${duration(choice.previous.activeDurationMillis)}")},
                                    onClick={playing=false;menu=false;select(choice.previous.id)})
                            }
                        }
                    }
                    val leg = when {
                        turn == null -> "비교 지점"
                        abs(progress - turn) * record.distanceMeters < 5 -> "반환점"
                        progress < turn -> "가는 길"
                        else -> "오는 길"
                    }
                    Text("$leg · ${distance(record.distanceMeters * progress)} km", style=MaterialTheme.typography.labelMedium)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(abs(frame.gapSeconds).toString(), color = if (frame.gapSeconds >= 0) RunCoral else RunmoniColors.Ink,
                            fontFamily = RunNumberFont, fontSize = 50.sp)
                        Text(when {
                            frame.gapSeconds > 0 -> if (progress == 1f) " 초 단축" else " 초 앞서고 있어요"
                            frame.gapSeconds < 0 -> " 초 뒤처져 있어요"
                            else -> " 초 · 나란히"
                        }, style = MaterialTheme.typography.titleMedium)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        for (prior in listOf(false, true)) Column(Modifier.weight(1f)) {
                            Text(if (prior) "지난 러닝" else "이번 러닝", style = MaterialTheme.typography.labelMedium,
                                color = if (prior) RunmoniColors.Muted else RunmoniColors.Coral)
                            Text(duration(if (prior) frame.previousMillis else frame.currentMillis),
                                fontFamily = RunNumberFont, fontSize = 29.sp)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = {
                            if (preview || progress >= 1f) progress = 0f
                            preview = false
                            playing = !playing
                        }) { Icon(if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, if (playing) "멈춤" else "재생") }
                        Column(Modifier.weight(1f)) {
                            Box(Modifier.fillMaxWidth()) {
                                Slider(progress, { preview = false; playing = false; progress = it },
                                    Modifier.fillMaxWidth().testTag("ghost_distance").semantics {
                                        contentDescription = "비교 거리, $leg, ${distance(record.distanceMeters * progress)} km"
                                    },
                                    colors = SliderDefaults.colors(thumbColor = RunCoral, activeTrackColor = RunCoral))
                                if (turn != null) Canvas(Modifier.matchParentSize()) {
                                    val x = 5.dp.toPx() + (size.width - 10.dp.toPx()) * turn
                                    drawLine(pastColor, Offset(x, 3.dp.toPx()), Offset(x, 14.dp.toPx()), 3.dp.toPx(), StrokeCap.Round)
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("출발", style = MaterialTheme.typography.labelSmall)
                                if (turn != null) Text("반환 ${distance(record.distanceMeters * turn)}", style = MaterialTheme.typography.labelSmall)
                                Text("${distance(record.distanceMeters)} km", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        TextButton(onClick = { playing = false; progress = 0f }) { Text("처음") }
                    }
                    HorizontalDivider(color = RunmoniColors.Line)
                    Text("같은 진행률에서 GPS 시각을 보간한 비교예요. 지난 나의 위치는 이번 경로에 맞춰 표시해요. 보호 반경 ${radius}m 안에선 미니미를 숨겨요.",
                        style = MaterialTheme.typography.bodySmall, color = RunmoniColors.Muted)
                    LookPicker(record, session, true)
                }
            }
            Button(onClick = share, modifier = Modifier.padding(horizontal = width, vertical = 8.dp)
                .fillMaxWidth().heightIn(min = 52.dp), shape = RunmoniShapes.Action,
                colors = ButtonDefaults.buttonColors(containerColor = RunCoral, contentColor = Color.Black)) {
                Icon(Icons.Outlined.Share, null)
                Spacer(Modifier.width(10.dp))
                Text(if (window == null) "영상 편집 열기" else "리플레이 공유")
            }
        }
    }
}

@Composable
private fun GhostMap(course: ProtectedCourse, progress: Float?, previous: Float?, currentLook: AvatarStyle,
    previousLook: AvatarStyle, playing: Boolean) {
    val context = LocalContext.current.applicationContext
    val offline = LocalMapTileSource.current != null
    val snapshot = key(course) {
        produceState<RunVideoMap?>(null) {
            if (!offline) try { value = RunVideoMapLoader(context).load(course.segments) }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { /* retain the protected offline outline */ }
        }.value
    }
    val line = (snapshot?.segments ?: course.outline?.segments)?.singleOrNull() ?: return
    val cumulative = remember(line) {
        FloatArray(line.size).also { values ->
            for (i in 1..line.lastIndex) values[i] = values[i-1] + hypot(line[i].x-line[i-1].x, line[i].y-line[i-1].y)
        }
    }
    Box(Modifier.fillMaxWidth().background(Color(0xff1b1e23)), contentAlignment = Alignment.Center) {
    BoxWithConstraints(Modifier.widthIn(max = 380.dp).fillMaxWidth().aspectRatio(1f).clipToBounds()) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        if (snapshot != null) Image(snapshot.bitmap.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
        fun position(i: Int): Offset {
            val scale = if (snapshot != null) 1f else .72f
            return Offset(w*(.5f + scale*(line[i].x-.5f)), h*(.5f + scale*(line[i].y-.5f)))
        }
        fun indexAt(fraction: Float): Int {
            val found = cumulative.binarySearch(fraction*cumulative.last())
            return (if (found < 0) -found-1 else found).coerceIn(1, line.lastIndex)
        }
        fun at(fraction: Float): Offset {
            val i = indexAt(fraction)
            val k = ((fraction*cumulative.last() - cumulative[i-1]) / (cumulative[i]-cumulative[i-1]).coerceAtLeast(1e-9f)).coerceIn(0f,1f)
            return position(i-1) + (position(i) - position(i-1)) * k
        }
        Canvas(Modifier.fillMaxSize()) {
            for (i in 1..line.lastIndex) drawLine(Color(0xff747680), position(i-1), position(i), 5.dp.toPx(), StrokeCap.Round)
            if (progress != null) {
                val last = indexAt(progress)
                for (i in 1..last) drawLine(RunCoral, position(i-1), if (i == last) at(progress) else position(i), 5.dp.toPx(), StrokeCap.Round)
            }
        }
        Text("● 이번 러닝   ◌ 지난 러닝", Modifier.align(Alignment.TopStart).padding(12.dp)
            .background(Color.Black.copy(alpha = .72f), RunmoniShapes.Action)
            .padding(horizontal = 12.dp, vertical = 8.dp), style = MaterialTheme.typography.labelMedium, color = Color.White)
        for (prior in listOf(true, false)) {
            val fraction = (if (prior) previous else progress) ?: continue
            val point = at(fraction)
            val i = indexAt(fraction)
            MiniMi(if (prior) previousLook else currentLook,
                Modifier.offset {
                    IntOffset((point.x - 28.dp.toPx() + (if (prior) -14 else 14).dp.toPx()).roundToInt().coerceIn(0, (w-56.dp.toPx()).toInt().coerceAtLeast(0)),
                        (point.y-77.dp.toPx()).roundToInt().coerceAtLeast(0))
                }.size(56.dp,84.dp).graphicsLayer {
                    alpha = if (prior) .57f else 1f
                    scaleX = if (line[i].x < line[i-1].x) -1f else 1f
                }, running = true, frameOverride = if (playing) null else 0, description = if (prior) "지난 코디" else "이번 코디")
        }
        Text(snapshot?.let { it.attribution + " · openstreetmap.org/copyright" } ?: "보호된 코스 윤곽",
            Modifier.align(Alignment.BottomStart).background(Color.Black.copy(alpha = .7f)).padding(4.dp),
            style = MaterialTheme.typography.labelSmall, color = Color.White)
    }
}
}
