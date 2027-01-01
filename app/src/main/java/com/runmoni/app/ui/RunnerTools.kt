package com.runmoni.app.ui

import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.runmoni.app.domain.*
import com.runmoni.app.widget.RunWidgetLook
import com.runmoni.app.widget.WidgetLooks
import kotlinx.coroutines.delay

/** Only precision and freshness are kept while the preparation screen is resumed. */
@Suppress("MissingPermission")
@Composable
internal fun rememberFixLabel(ready: Boolean): String {
    val owner = LocalLifecycleOwner.current
    val context = LocalContext.current
    var label by remember(ready) { mutableStateOf("GPS 찾는 중 · 시간부터 시작할 수 있어요") }
    LaunchedEffect(owner,ready) {
        if (!ready) return@LaunchedEffect
        val manager = context.getSystemService(LocationManager::class.java) ?: return@LaunchedEffect
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var last: Long? = null
            val listener = object : LocationListener {
                override fun onLocationChanged(fix: Location) {
                    val measured = fix.elapsedRealtimeNanos / 1000000
                    if (SystemClock.elapsedRealtime()-measured !in 0..10000 || !fix.hasAccuracy() || !fix.accuracy.isFinite()) return
                    last = measured
                    label = if (fix.accuracy in 0f..30f) "GPS 수신 · 정확도 약 ${fix.accuracy.toInt()}m" else "GPS 불안정 · 시간부터 시작 가능"
                }
                @Deprecated("Legacy listener") override fun onStatusChanged(p: String?, s: Int, extras: android.os.Bundle?) = Unit
                override fun onProviderEnabled(provider: String) = Unit
                override fun onProviderDisabled(provider: String) { last = null }
            }
            try {
                manager.requestLocationUpdates(LocationManager.GPS_PROVIDER,1500L,0f,listener,android.os.Looper.getMainLooper())
                while (true) {
                    if (last?.let { SystemClock.elapsedRealtime()-it in 0..10000 } != true)
                        label = "GPS 찾는 중 · 시간부터 시작 가능"
                    delay(1000)
                }
            } catch (_: SecurityException) { label = "위치 권한을 확인해 주세요" }
              catch (_: IllegalArgumentException) { label = "GPS를 사용할 수 없어요" }
            finally { runCatching { manager.removeUpdates(listener) } }
        }
    }
    return label
}

@Composable
internal fun LiveStage(stage: TrainingStage, avatar: AvatarStyle, running: Boolean) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stage.title, color = RunCoral, style = MaterialTheme.typography.titleMedium)
        Text(stage.value, fontSize = if (stage.value.length > 4) 60.sp else 88.sp,
            lineHeight = if (stage.value.length > 4) 70.sp else 98.sp,
            fontFamily = RunNumberFont, color = Color.White, maxLines = 1)
        if (stage.unit.isNotEmpty()) Text(stage.unit,color=RunmoniTrack.Detail)
        BoxWithConstraints(Modifier.fillMaxWidth().height(82.dp),contentAlignment=Alignment.BottomStart) {
            val target = stage.fraction.coerceIn(0f,1f)
            val x by androidx.compose.animation.core.animateFloatAsState(target,
                animationSpec=androidx.compose.animation.core.tween(if (rememberPageAnimationsEnabled() && running) 290 else 0),label="훈련 진행")
            Box(Modifier.fillMaxWidth().height(8.dp).background(Color(0xFF40424A),CircleShape))
            Box(Modifier.fillMaxWidth(x).height(8.dp).background(RunCoral,CircleShape))
            AvatarMini(avatar,Modifier.offset(x=(maxWidth-52.dp)*x,y=(-6).dp).size(52.dp,78.dp),
                running=running,decorative=true)
        }
        Text(stage.next, color=Color.White, style=MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun ReminderSettings() {
    val prefs = rememberJournal().prefs
    val minutes = prefs.getInt("fuelMinutes",0)
    val snack = prefs.getBoolean("fuelSnack",false)
    var open by remember { mutableStateOf(false) }
    ValueRow("야외 보급 알림", if (minutes == 0) "꺼짐" else "${if (snack) "간식" else "물"} · ${minutes}분마다", "fuel_settings") { open=true }
    if (open) {
        var value by remember { mutableFloatStateOf(if (minutes == 0) 30f else minutes.toFloat()) }
        var type by remember { mutableIntStateOf(if (minutes == 0) 0 else if (snack) 2 else 1) }
        AlertDialog(onDismissRequest={open=false},title={Text("보급 알림")},text={
            Column(verticalArrangement=Arrangement.spacedBy(14.dp)) {
                DestinationTabs(listOf("꺼짐","물","간식"),type,{type=it},"fuel_type")
                if (type>0) {
                    Text("운동 시간 ${value.toInt()}분마다")
                    Slider(value,{value=it},valueRange=5f..120f,steps=22)
                    Text("일시정지한 시간은 제외해요. 음성 또는 구간 진동을 켜 주세요.")
                }
            }
        },confirmButton={ TextButton({ prefs.edit().putInt("fuelMinutes",if(type==0) 0 else value.toInt()).putBoolean("fuelSnack",type==2).apply();open=false }) {Text("저장")} })
    }
}

@Composable
internal fun LapButton(run: ActiveRun) {
    val prefs = rememberJournal().prefs
    val key = "laps.${run.id}"
    val previous = prefs.getString(key,"").orEmpty()
    val last = previous.substringAfterLast(';').substringBefore(',').toLongOrNull() ?: 0L
    val count = if (previous.isEmpty()) 0 else 1 + previous.count { it == ';' }
    TextButton(enabled=run.phase==RunPhase.RUNNING && run.activeDurationMillis-last>=3000 && count<500,
        onClick={
            val mark = "${run.activeDurationMillis},${run.distanceMeters}"
            if (prefs.getString(key,"") == previous) prefs.edit().putString(key, if(count==0) mark else "$previous;$mark").apply()
        }) { Text(if (count==0) "랩 기록" else "랩 ${count+1}  ·  ${duration(run.activeDurationMillis-last)}") }
}

@Composable
internal fun ManualLapSummary(record: RunRecord) {
    val raw = rememberJournal().prefs.getString("laps.${record.id}",null) ?: return
    val laps = remember(raw) { raw.split(';').mapNotNull {
        val millis = it.substringBefore(',').toLongOrNull() ?: return@mapNotNull null
        val meters = it.substringAfter(',').toDoubleOrNull() ?: return@mapNotNull null
        millis to meters
    } }
    var expanded by remember { mutableStateOf(false) }
    ValueRow("수동 랩", "${laps.size}개 · ${if(expanded) "접기" else "보기"}","manual_laps") {expanded=!expanded}
    if (expanded) laps.forEachIndexed { index, (time, meters) ->
        val before = laps.getOrNull(index-1) ?: (0L to 0.0)
        Text("랩 ${index+1}    ${duration(time-before.first)}   ·   ${distance(meters-before.second)} km    ${averagePace(meters-before.second,time-before.first)} /km")
    }
}

@Composable
internal fun WidgetSchedules() {
    val context = LocalContext.current
    val publisher = com.runmoni.app.widget.RunWidgetPublisher
    val ids = remember(context) { android.appwidget.AppWidgetManager.getInstance(context).getAppWidgetIds(
        android.content.ComponentName(context,com.runmoni.app.widget.RunWidgetProvider::class.java)) }
    val store = com.runmoni.app.data.TurnStore(context)
    val preset = rememberJournal().let { store.favorite() }
    if (ids.isEmpty()) {
        Text("홈 화면에 런모니 위젯을 추가하면 모양과 시작할 러닝을 따로 설정할 수 있어요.",
            style = MaterialTheme.typography.bodySmall, color = RunmoniColors.Muted)
    }
    if (ids.isEmpty()) return
    var expanded by remember { mutableStateOf(false) }
    ValueRow("러닝 위젯 관리", "${ids.size}개 · 모양과 시작 방식", "widget_settings") { expanded = true }
    if (expanded) TrainingSheet("러닝 위젯 관리", { expanded = false }, footer = {}) {
        SmallNote("야외 기록 중 왼쪽은 일시정지와 재개, 오른쪽 ■는 종료예요. 종료 후 ✓를 누르면 저장하고 ×를 누르면 돌아가요.")
        ids.forEachIndexed { i, id -> key(id) { WidgetConfiguration(id, i, preset?.summary) } }
    }
}

@Composable
private fun WidgetConfiguration(id: Int, i: Int, summary: String?) {
    val context = LocalContext.current
    val publisher = com.runmoni.app.widget.RunWidgetPublisher
    val store = com.runmoni.app.data.TurnStore(context)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        var selected by remember(id) { mutableIntStateOf(when {
            store.widget(id) -> 2
            publisher.configured(context,id) -> 1
            else -> 0
        }) }
        Text("위젯 ${i+1} · 시작할 러닝",style = MaterialTheme.typography.titleSmall)
        DestinationTabs(listOf("자유 러닝","오늘 훈련","저장 코스"),selected,{
            selected = it
            store.widget(id,it == 2)
            publisher.configure(context,id,it == 1)
        },"widget_mode_$id")
        Text(when(selected) {
            2 -> summary?.let { "${store.alias()} · $it" } ?: "야외 러닝의 코스에서 설정을 먼저 저장하세요"
            1 -> "오늘 일정이 없으면 앱에서 준비해요"
            else -> "자유 러닝을 시작해요"
        },style=MaterialTheme.typography.bodySmall,color=RunmoniColors.Muted)
        WidgetLookPicker(id, selected)
    }
}

@Composable
private fun WidgetLookPicker(id: Int, mode: Int) {
    val context = LocalContext.current
    var look by remember(id) { mutableStateOf(WidgetLooks.selected(context, id)) }
    val preview = remember(id, look, mode) {
        val host = android.appwidget.AppWidgetManager.getInstance(context).getAppWidgetOptions(id)
        val width = host.getInt(android.appwidget.AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 160).coerceIn(96, 360)
        val height = host.getInt(android.appwidget.AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 72).coerceIn(48, 160)
        val view = com.runmoni.app.widget.RunWidgetViews.forSize(context, null, false, width, height,
            RunWidgetActions(start = "preview", training = listOf(null, "preview", "preview|turn|")[mode]),
            com.runmoni.app.widget.WidgetLooks.face(context, id))
        Triple(view, width, height)
    }
    key(preview) {
        androidx.compose.ui.viewinterop.AndroidView(factory = { ctx ->
            object : android.widget.FrameLayout(ctx) {
                override fun onInterceptTouchEvent(event: android.view.MotionEvent) = true
            }.apply {
                importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
                addView(preview.first.apply(ctx, this))
            }
        }, modifier = Modifier.width(preview.second.dp).height(preview.third.dp))
    }
    Text("대기 화면", style = MaterialTheme.typography.titleSmall)
    DestinationTabs(RunWidgetLook.entries.map { it.title }, look.ordinal, { choice ->
        look = RunWidgetLook.entries[choice]
        val app = context.applicationContext as com.runmoni.app.RunmoniApplication
        com.runmoni.app.widget.RunWidgetPublisher.configureLook(context, id, look, app.runs.records.value)
    }, "widget_look_$id")
    Text(when (look) {
        RunWidgetLook.RUNNER -> "기기에 저장한 미니미를 시작 버튼 옆에 표시해요."
        RunWidgetLook.WEEK -> "이번 주 거리나 러닝 횟수가 홈 화면에 보여요."
        RunWidgetLook.MINIMAL -> "시작 동작만 크게 표시해요."
    }, style = MaterialTheme.typography.bodySmall, color = RunmoniColors.Muted)
}
