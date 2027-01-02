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
import com.runmoni.app.data.fuel
import com.runmoni.app.data.coach
import kotlin.math.roundToInt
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
    val journal = rememberJournal()
    var open by remember { mutableStateOf(false) }
    val water = journal.fuel("water").minutes
    val food = journal.fuel("food").minutes
    val summary = listOfNotNull(if(water>0) "물 ${water}분" else null, if(food>0) "간식 ${food}분" else null)
    ValueRow("야외 보급 알림",summary.joinToString(" · ").ifEmpty { "꺼짐" },"fuel_settings") { open=true }
    if (!open) return
    var drink by remember { mutableIntStateOf(water) }
    var snack by remember { mutableIntStateOf(food) }
    TrainingSheet("보급 일정",{open=false},footer={
        Button({
            journal.prefs.edit().putInt("fuel.water",drink).putInt("fuel.food",snack).apply()
            open=false
        },Modifier.fillMaxWidth().heightIn(min=52.dp),shape=RunmoniShapes.Action) { Text("일정 저장") }
    }) {
        FuelPeriod("물",drink,20) { drink=it }
        HorizontalDivider()
        FuelPeriod("간식 · 에너지젤",snack,45) { snack=it }
        SmallNote("운동 시간 기준으로 일시정지를 제외해요. 겹치면 한 번만 알려요. 음성 또는 구간 진동을 켜 주세요.")
    }
}

@Composable
private fun FuelPeriod(label:String,minutes:Int,initial:Int,set:(Int)->Unit) {
    ToggleRow(label,if(minutes>0) "운동 시간 ${minutes}분마다" else "알림 꺼짐",minutes>0,{set(if(it) initial else 0)})
    if(minutes>0) Slider(minutes.toFloat(),{ set((it/5).roundToInt()*5) },valueRange=5f..120f,steps=22)
}

@Composable
internal fun FuelLive(run:ActiveRun,locked:Boolean) {
    if(run.phase!=RunPhase.RUNNING || run.id.isBlank()) return
    val journal=rememberJournal()
    val now=run.activeDurationMillis
    val rows=listOf("water" to "물","food" to "간식").mapNotNull { (key,label) ->
        val timer=journal.fuel(key,run.id)
        if(!timer.enabled) null else Triple(key,label,timer)
    }.sortedBy { (_,_,t) -> t.schedule(t.occurrence(now)) }
    if(rows.isEmpty()) return
    val first=rows.first().third.let { it.schedule(it.occurrence(now)) }
    val next=rows.filter { (_,_,t) -> t.schedule(t.occurrence(now))==first }.joinToString(" + ") { it.second }
    var expanded by remember(run.id) { mutableStateOf(false) }
    Surface(shape=RunmoniShapes.Action,color=Color(0xFF202125),contentColor=Color.White) {
        Column(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=8.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("다음 보급  ·  $next",color=RunCoral,style=MaterialTheme.typography.labelLarge)
                    Text(if(first<=now) "지금" else duration(first-now+999),style=MaterialTheme.typography.headlineMedium,
                        fontFamily=if(first<=now) null else RunNumberFont)
                }
                if(!locked) TextButton({expanded=!expanded}) { Text(if(expanded) "접기" else "일정 보기",color=Color.White) }
            }
            if(!locked && (expanded || now>=first)) rows.forEach { (key,label,timer) ->
                val at=timer.occurrence(now)
                val scheduled=timer.schedule(at)
                val saved=timer.changed>0 && timer.schedule(timer.changed)>=now-120_000L
                fun update(time:Long) {
                    val history = "supply.$key.${run.id}"
                    val due = if (time == 0L) timer.changed else at
                    val log = SupplyMark.changed(journal.prefs.getString(history, null), due, now.takeIf { time > 0 })
                    journal.prefs.edit().putLong("$key.${run.id}",time).putString(history, log).apply()
                }
                HorizontalDivider(color=Color.White.copy(alpha=.2f))
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text("$label  ${duration(scheduled)}",Modifier.weight(1f))
                    if(saved) TextButton({ update(0) }) { Text(if(timer.snoozed) "원래 일정" else "완료 취소",color=Color.White) }
                    else TextButton({ update(-at) }) { Text("5분 미루기",color=Color.White) }
                    if(!saved || timer.snoozed) TextButton({ update(at) }) { Text("완료",color=RunCoral) }
                }
            }
        }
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
    val journal = rememberJournal()
    val records by (context.applicationContext as com.runmoni.app.RunmoniApplication).runs.records.collectAsState()
    var picking by remember(id) { mutableStateOf(false) }
    var ticket by remember(id,records) { mutableStateOf(publisher.scheduled(context,id)) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        var selected by remember(id) { mutableIntStateOf(when {
            publisher.pinnedMode(context,id) -> 3
            store.widget(id) -> 2
            publisher.configured(context,id) -> 1
            else -> 0
        }) }
        Text("위젯 ${i+1} · 시작할 러닝",style = MaterialTheme.typography.titleSmall)
        DestinationTabs(listOf("자유 러닝","오늘 훈련","저장 코스","단골 훈련"),selected,{
            if (it == 3) picking = true else {
                selected = it
                store.widget(id,it == 2)
                publisher.configure(context,id,it == 1)
                ticket = null
            }
        },"widget_mode_$id")
        if (selected == 3) ValueRow(publisher.favoriteTitle(ticket) ?: "단골 훈련 다시 선택", "변경", "widget_change_$id") { picking = true }
        if (picking) {
            val choices = records.sortedByDescending { it.startedAtMillis }
                .mapNotNull { run -> journal.lesson(run.id)?.let { it to run.id } }
                .distinctBy { it.first.summary() to (it.first.bookends to it.first.skipLast) }.take(5)
            fun pin(plan: OutdoorTraining?, source: String?, mixed: CoachConfig? = null) {
                store.widget(id,false)
                publisher.configure(context,id,false,plan,source,mixed)
                selected = 3
                ticket = publisher.scheduled(context,id)
                picking = false
            }
            TrainingSheet("단골 훈련 고정", { picking = false }, footer = {}) {
                SmallNote("혼자 달리는 훈련만 고정해요. 위치 공개가 켜져 있으면 앱에서 먼저 확인해요.")
                val mixed = (listOf(journal.prefs.coach() to null) +
                    records.sortedByDescending { it.startedAtMillis }.map { journal.prefs.coach(it.id) to it.id })
                    .filter { it.first.custom }.distinctBy { (c, _) -> listOf(c.work,c.rest,c.sets,c.beginner) }.take(5)
                if (mixed.isNotEmpty()) Text("내 혼합 인터벌", style = MaterialTheme.typography.titleMedium)
                mixed.forEachIndexed { n, (c, source) ->
                    val title = if (c.beginner) "걷기·달리기 28분" else "${c.work.label} × ${c.sets}회 · 회복 ${c.rest.label}"
                    ValueRow(title, "고정", "widget_pin_mixed_$n") { pin(null, source, c) }
                }
                Text("추천", style = MaterialTheme.typography.titleMedium)
                OutdoorLesson.entries.forEach { kind ->
                    val plan = OutdoorTraining(kind, 3, journal.prefs.getInt("target", 26).coerceIn(15,90))
                    ValueRow(plan.summary(), "고정", "widget_pin_$kind") { pin(plan,null) }
                }
                if (choices.isNotEmpty()) Text("최근 훈련", style = MaterialTheme.typography.titleMedium)
                choices.forEachIndexed { n, (plan,source) ->
                    val detail = listOfNotNull("준비·정리".takeIf { plan.bookends }, "마지막 회복 생략".takeIf { plan.skipLast })
                    ValueRow((listOf(plan.summary()) + detail).joinToString(" · "), "고정", "widget_recent_$n") { pin(plan,source) }
                }
            }
        }
        Text(when(selected) {
            3 -> if (publisher.sharingConflict(context)) "위치 공개를 끈 뒤 시작해 주세요" else "위치 공개 안 함 · 파티 없이 시작"
            2 -> summary?.let { "${store.alias()} · $it" } ?: "야외 러닝의 코스에서 설정을 먼저 저장하세요"
            1 -> "오늘 일정이 없으면 앱에서 준비해요"
            else -> "자유 러닝을 시작해요"
        },style=MaterialTheme.typography.bodySmall,color=RunmoniColors.Muted)
        WidgetLookPicker(id, selected, ticket)
    }
}

@Composable
private fun WidgetLookPicker(id: Int, mode: Int, ticket: String?) {
    val context = LocalContext.current
    var look by remember(id) { mutableStateOf(WidgetLooks.selected(context, id)) }
    val preview = remember(id, look, mode, ticket) {
        val host = android.appwidget.AppWidgetManager.getInstance(context).getAppWidgetOptions(id)
        val width = host.getInt(android.appwidget.AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 160).coerceIn(96, 360)
        val height = host.getInt(android.appwidget.AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 72).coerceIn(48, 160)
        val view = com.runmoni.app.widget.RunWidgetViews.forSize(context, null, false, width, height,
            RunWidgetActions(start = "preview", training = listOf(null, "preview", "preview|turn|", ticket)[mode]),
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
