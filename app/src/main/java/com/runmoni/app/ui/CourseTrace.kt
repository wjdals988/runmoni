package com.runmoni.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.runmoni.app.RunmoniApplication
import com.runmoni.app.data.TurnStore
import com.runmoni.app.domain.*
import kotlinx.coroutines.*
import kotlin.math.*

/** Offline, north-up trace. Progress interpolation uses the route distance array so a
 * sparse GPX and a dense GPS recording play at the same speed along the path. */
@Composable
private fun CourseTrace(route: TurnRoute, avatar: AvatarStyle, progress: Float, playing: Boolean,
                        live: Boolean = false, fix: TrackPoint? = null) {
    var bounds by remember { mutableStateOf(IntSize.Zero) }
    val line = remember(route) { RouteGeometry.from(route.points).points }
    val dark = Color(0xff121318)
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    Box(Modifier.fillMaxWidth().height(if (live) 144.dp else 208.dp)
        .clip(RoundedCornerShape(18.dp)).background(dark)
        .onSizeChanged { bounds = it }.testTag("course_trace")
        .semantics { contentDescription = "북쪽이 위인 코스 · ${(progress*100).roundToInt()}%" }) {
        if (bounds.width == 0 || bounds.height == 0 || line.size != route.points.size) return@Box
        val view = remember(line,bounds,density) {
            RouteViewport.fit(line,bounds.width.toDouble(),bounds.height.toDouble(),34.0*density)
        } ?: return@Box
        fun xy(x: Double,y: Double): Offset {
            val pt = view.screen(x,y,bounds.width.toDouble(),bounds.height.toDouble())
            return Offset(pt.x.toFloat(),pt.y.toFloat())
        }
        val coords = remember(view,line,bounds) { line.map { xy(it.x,it.y) } }
        val path = remember(coords) { Path().apply {
            moveTo(coords.first().x,coords.first().y)
            for (i in 1..coords.lastIndex) lineTo(coords[i].x,coords[i].y)
        } }
        val meters = route.progress.last()*progress
        val index = route.progress.binarySearch(meters).let { if (it < 0) -it-1 else it }.coerceIn(1,coords.lastIndex)
        val from = coords[index-1]
        val to = coords[index]
        val t = ((meters-route.progress[index-1])/max(.001,route.progress[index]-route.progress[index-1])).toFloat().coerceIn(0f,1f)
        val marker = from + (to-from)*t
        val location = fix?.let { xy(Mercator.x(it.longitude), Mercator.y(it.latitude)) }
        Canvas(Modifier.fillMaxSize()) {
            drawPath(path,Color(0xff474b55),style=Stroke(5.dp.toPx(),cap=StrokeCap.Round,join=StrokeJoin.Round))
            val played = Path().apply {
                moveTo(coords.first().x,coords.first().y)
                for (i in 1 until index) lineTo(coords[i].x,coords[i].y)
                lineTo(marker.x,marker.y)
            }
            drawPath(played,RunCoral,style=Stroke(3.dp.toPx(),cap=StrokeCap.Round,join=StrokeJoin.Round))
            drawCircle(Color.White,5.dp.toPx(),coords.first())
            drawCircle(RunCoral,5.dp.toPx(),coords.last())
            drawCircle(dark,2.dp.toPx(),coords.last())
            if (location != null) {
                drawCircle(Color.White,7.dp.toPx(),location)
                drawCircle(Color(0xff3388ff),5.dp.toPx(),location)
            }
        }
        if (!live) AvatarMini(avatar, Modifier.offset {
            IntOffset(marker.x.roundToInt()-16.dp.roundToPx(),marker.y.roundToInt()-37.dp.roundToPx())
        }.size(32.dp,40.dp).scale(if (to.x < from.x) -1f else 1f,1f),running=playing,decorative=true)
        Text("N ↑",Modifier.align(Alignment.TopEnd).padding(8.dp),color=Color.LightGray,
            style=MaterialTheme.typography.labelSmall)
        if (location != null && (location.x !in 0f..bounds.width.toFloat() || location.y !in 0f..bounds.height.toFloat())) {
            Text("현재 위치가 화면 밖에 있어요",Modifier.align(Alignment.BottomCenter).padding(6.dp),
                color=Color.White,style=MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
internal fun CourseReplay(route: TurnRoute, avatar: AvatarStyle) = key(route) {
    val time = remember { Animatable(0f) }
    var playing by remember { mutableStateOf(false) }
    LaunchedEffect(playing) {
        if (playing) {
            if (time.value >= 1f) time.snapTo(0f)
            time.animateTo(1f,tween(((1-time.value)*10000).roundToInt(),easing=LinearEasing))
            playing=false
        }
    }
    CourseTrace(route,avatar,time.value,playing)
    ValueRow(if (playing) "재생 일시정지" else if (time.value == 1f) "다시 재생" else "미니미로 미리 보기",
        TurnPlan.km(time.value*route.progress.last()),"course_play") { playing=!playing }
}

@Composable
internal fun CourseLive(run: ActiveRun, plan: TurnPlan, status: TurnStatus, avatar: AvatarStyle, store: TurnStore) {
    val app = LocalContext.current.applicationContext as? RunmoniApplication
    val route by produceState<TurnRoute?>(null,run.id,plan) {
        value = try {
            withContext(Dispatchers.IO) { store.resolve(plan) { app?.runs?.record(it) } }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { null }
    }
    val now = System.currentTimeMillis()
    val fix = if (CourseFollower.usable(run,now)) run.points.last() else null
    Text(status.compact,color=RunCoral,fontWeight=FontWeight.Bold,style=MaterialTheme.typography.titleLarge)
    Text(status.detail,color=RunmoniTrack.OnBoard,style=MaterialTheme.typography.bodyMedium)
    route?.let { path ->
        CourseTrace(path,avatar,status.fraction,false,live=true,fix=fix)
        val legend = if (fix != null && status.stage == 5) {
            "출발점까지 직선 ${TurnPlan.km(TurnRoute.gap(fix,path.points.first()))}"
        } else if (fix != null) "파랑 · 내 위치   흰색 · 출발   주황 · 도착" else "흰색 · 출발   주황 · 도착"
        Text(legend,color=RunmoniTrack.Detail,style=MaterialTheme.typography.labelMedium)
    }
}
