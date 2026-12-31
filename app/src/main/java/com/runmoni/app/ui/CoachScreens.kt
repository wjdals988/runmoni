package com.runmoni.app.ui

import android.media.AudioManager
import android.view.KeyEvent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.*
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.runmoni.app.domain.*
import com.runmoni.app.data.*
import kotlinx.coroutines.delay
import kotlin.math.*

@Composable
internal fun CoachRow(conflict:Boolean) {
    val prefs=rememberJournal().prefs
    val current=prefs.coach()
    var open by remember { mutableStateOf(false) }
    ValueRow("러닝 코치", when {
        current.custom && !conflict -> "혼합 인터벌 × ${current.sets}"
        current.pace>0 -> "${pace(current.pace)} / km"
        else -> "페이스 · 랩 · 화면"
    },"coach_setup") { open=true }
    if (!open) return
    var c by remember { mutableStateOf(current) }
    var page by remember { mutableIntStateOf(0) }
    val view=LocalView.current
    val close={open=false}
    TrainingSheet("러닝 코치", close, footer={
        Button({
            prefs.edit().putString("coach.",c.encode()).apply()
            view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
            close()
        },Modifier.fillMaxWidth().heightIn(min=52.dp).testTag("coach_apply"),shape=RunmoniShapes.Action) { Text("다음 러닝부터 적용") }
    }) {
        DestinationTabs(listOf("페이스","인터벌","화면","시작·랩"),page,{page=it},"coach_tab")
        Spacer(Modifier.height(12.dp))
        when(page) {
            0 -> {
                ToggleRow("목표 페이스","현재 페이스와 차이를 초 단위로 표시해요",c.pace>0,{c=c.copy(pace=if(it) 360 else 0)})
                if (c.pace>0) {
                    Text("${pace(c.pace)} / km",style=MaterialTheme.typography.displayMedium)
                    CoachSlider(c.pace,150,900,5,"목표 페이스"){c=c.copy(pace=it)}
                    ToggleRow("네거티브 스플릿","목표까지 점점 빠르게 · 목표가 없으면 5 km 기준",c.progressive,{c=c.copy(progressive=it)})
                    if(c.progressive) Text("출발 ${pace(c.pace+10)}   →   도착 ${pace(c.pace-10)}")
                }
                SmallNote("200 m부터 평균 페이스로 5 km, 10 km, 하프 예상 기록을 계산해요. 화면 탭에서 켤 수 있어요.")
            }
            1 -> {
                ToggleRow("혼합 인터벌","일반 야외 러닝에 적용 · 자동 일시정지 제외",c.custom,{c=c.copy(custom=it)})
                if(conflict) SmallNote("오늘 선택한 훈련이나 코스가 우선이에요. 혼합 인터벌은 이번에 쉬어요.")
                if(c.custom) {
                    CoachStep("달리기",c.work){c=c.copy(work=it)}
                    CoachStep("회복",c.rest){c=c.copy(rest=it)}
                    Text("반복   ${c.sets}세트",style=MaterialTheme.typography.titleMedium)
                    CoachSlider(c.sets,2,20,1,"반복 횟수"){c=c.copy(sets=it)}
                    SmallNote("매 세트 회복까지 진행해요. 거리 단계는 GPS가 안정되면 전환돼요.")
                }
            }
            2 -> {
                SmallNote("선택한 순서로 두 칸씩 배치해요. 다시 누르면 제외돼요.")
                val all=c.metrics + CoachMetric.entries.filterNot(c.metrics::contains)
                all.forEach { metric ->
                    val i=c.metrics.indexOf(metric)
                    Row(Modifier.fillMaxWidth().clickable { c=c.copy(metrics=if(i<0)c.metrics+metric else c.metrics-metric) }
                        .heightIn(min=48.dp).padding(horizontal=6.dp),verticalAlignment=Alignment.CenterVertically) {
                        Text(metric.title,Modifier.weight(1f))
                        Text(if(i<0) "추가" else "${i+1}  ✓",color=if(i<0)RunmoniColors.Muted else RunmoniColors.Ink)
                    }
                }
                ToggleRow("음악 제어","현재 미디어 앱에 이전·재생·다음 요청",c.media,{c=c.copy(media=it)})
            }
            else -> {
                Text("앱에서 야외 러닝 시작 전",style=MaterialTheme.typography.titleMedium)
                DestinationTabs(listOf("바로","3초","5초","10초"),CoachConfig.starts.indexOf(c.countdown),
                    {c=c.copy(countdown=CoachConfig.starts[it])},"coach_start")
                Spacer(Modifier.height(16.dp))
                Text("자동 랩",style=MaterialTheme.typography.titleMedium)
                DestinationTabs(listOf("400 m","500 m","1 km","2 km"),CoachConfig.laps.indexOf(c.lap),
                    {c=c.copy(lap=CoachConfig.laps[it])},"coach_lap")
                SmallNote("음성과 진동은 설정에서 변경해요. 기본 1 km 구간 기록은 유지돼요.")
            }
        }
    }
}

@Composable
private fun CoachStep(title:String,s:StepTarget,change:(StepTarget)->Unit) {
    Row(verticalAlignment=Alignment.CenterVertically) {
        Text("$title   ${s.label}",Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
        InlineChoice("거리",s.meters,"${title}_m"){change(StepTarget(true,400))}
        InlineChoice("시간",!s.meters,"${title}_s"){change(StepTarget(false,60))}
    }
    if (s.meters) CoachSlider(s.amount,50,950,50,title){change(s.copy(amount=it))}
    else CoachSlider(s.amount,10,600,5,title){change(s.copy(amount=it))}
}

@Composable
private fun CoachSlider(value:Int,lo:Int,hi:Int,step:Int,name:String,change:(Int)->Unit) {
    Slider(value.toFloat(),{change((it/step).roundToInt()*step)},Modifier.semantics { contentDescription=name },
        valueRange=lo.toFloat()..hi.toFloat(),steps=(hi-lo)/step-1)
}

@Composable
internal fun VoiceRows(enabled:Boolean) {
    val prefs=rememberJournal().prefs
    val c=prefs.coach()
    fun save(next:CoachConfig) { prefs.edit().putString("coach.",next.encode()).apply() }
    ToggleRow("누적 거리","자동 랩마다 달린 거리",c.speakDistance,{save(c.copy(speakDistance=it))},enabled)
    ToggleRow("운동 시간","자동 랩마다 일시정지를 뺀 시간",c.speakTime,{save(c.copy(speakTime=it))},enabled)
    ToggleRow("반환 안내","왕복 러닝과 코스 안내",c.speakTurn,{save(c.copy(speakTurn=it))},enabled)
}

@Composable
internal fun CoachLive(run:ActiveRun,locked:Boolean,avatar:AvatarStyle) {
    val p=rememberJournal().prefs
    val c=p.coach(run.id)
    val live=run.phase==RunPhase.RUNNING && !run.alternativeFix && (run.accuracyMeters ?: 999f)<=30
    val current=run.currentPaceSecondsPerKm?.takeIf { live }
    val white=Color.White
    val context=LocalContext.current
    if(c.custom || c.pace>0 || c.metrics.isNotEmpty() || c.media || c.lap!=1000) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                c.target(run)?.let { target ->
                    val delta=current?.minus(target)
                    val label=when {
                        delta==null -> "측정 대기"
                        abs(delta)<=3 -> "목표 유지"
                        delta>0 -> "${delta}초 느림"
                        else -> "${-delta}초 빠름"
                    }
                    Text("목표 ${pace(target)}  ·  $label",color=white,style=MaterialTheme.typography.titleMedium)
                }
                if(c.custom) {
                    val stage=p.stage(run.id)
                    val remaining=ceil(stage.remaining(c,run)).toInt().coerceAtLeast(0)
                    Text(stage.label(c)+when {
                        stage.index>=2*c.sets -> ""
                        stage.step(c).meters && !live -> " · GPS 대기"
                        else -> " · $remaining"+(if(stage.step(c).meters)" m" else "초")+" 남음"
                    },color=white)
                }
                if(c.lap!=1000) Text("자동 랩  ${c.lap} m",color=white)
                if(c.pace==0 && !c.custom && c.lap==1000) Text("나의 러닝",color=white)
            }
            PersonalRunner(avatar,Modifier.size(60.dp),moving=run.phase==RunPhase.RUNNING,seconds=current)
        }
    }
    c.metrics.chunked(2).forEach { pair ->
        Row(Modifier.fillMaxWidth()) {
            pair.forEach { metric ->
                Column(Modifier.weight(1f)) {
                    Text(metric.title,color=RunmoniTrack.Detail,style=MaterialTheme.typography.labelMedium)
                    Text(when(metric) {
                        CoachMetric.AVG -> averagePace(run.distanceMeters,run.activeDurationMillis)
                        CoachMetric.SPEED -> run.currentSpeedMetersPerSecond?.takeIf { live }?.let { "%.1f km/h".format(it*3.6) } ?: "—"
                        CoachMetric.CLOCK -> clock(System.currentTimeMillis())
                        CoachMetric.LAP -> "${ceil(c.lap-run.distanceMeters%c.lap).toInt()} m"
                        CoachMetric.GPS -> run.accuracyMeters?.takeIf { !run.alternativeFix }?.let { "±${it.toInt()} m" } ?: "—"
                        CoachMetric.CADENCE_TIME -> duration(run.elapsedDurationMillis)
                        else -> run.finishEstimate(when(metric){CoachMetric.FIVE->5.0;CoachMetric.TEN->10.0;else->21.0975})?.let(::duration) ?: "—"
                    },style=MaterialTheme.typography.titleLarge,color=white)
                }
            }
        }
    }
    if(c.media && !locked) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
        listOf(Triple(KeyEvent.KEYCODE_MEDIA_PREVIOUS,"이전 곡",Icons.Outlined.SkipPrevious),
            Triple(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,"재생 또는 일시정지",Icons.Outlined.PlayCircle),
            Triple(KeyEvent.KEYCODE_MEDIA_NEXT,"다음 곡",Icons.Outlined.SkipNext)).forEach { (code,label,icon) ->
            IconButton({
                val manager=context.getSystemService(AudioManager::class.java)
                try {
                    listOf(KeyEvent.ACTION_DOWN,KeyEvent.ACTION_UP).forEach { manager?.dispatchMediaKeyEvent(KeyEvent(it,code)) }
                } catch (_:SecurityException) {
                    android.widget.Toast.makeText(context,"기기에서 음악 제어를 허용하지 않아요",android.widget.Toast.LENGTH_SHORT).show()
                }
            }) { Icon(icon,label,tint=white) }
        }
    }
}

@Composable
internal fun CoachSummary(record:RunRecord) {
    val prefs=rememberJournal().prefs
    val c=prefs.coach(record.id)
    val times=prefs.autoTimes(record.id)
    if (c.custom) {
        val done=(prefs.stage(record.id).index/2).coerceAtMost(c.sets)
        Text("혼합 인터벌  ·  $done / ${c.sets}세트",style=MaterialTheme.typography.titleMedium)
        SmallNote("달리기 ${c.work.label}  /  회복 ${c.rest.label} · 회복까지 끝낸 세트 기준")
    }
    if (times.isEmpty() || c.lap==1000) return
    var show by remember(record.id){mutableStateOf(false)}
    ValueRow("자동 랩 · ${c.lap} m","${times.size}구간","coach_laps"){show=!show}
    if (show) times.forEachIndexed { i,t ->
        val prev=times.getOrNull(i-1) ?: 0
        if(t>prev && (prev>0 || i==0)) Text("${i+1}    ${duration(t-prev)}    ${pace(((t-prev)/c.lap).toInt())} / km")
    }
}

@Composable
internal fun CountdownStarter(enabled:Boolean,start:()->Unit,content:@Composable (()->Unit)->Unit) {
    val prefs=rememberJournal().prefs
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    var count by remember { mutableIntStateOf(0) }
    val latest by rememberUpdatedState(start)
    content {
        count=prefs.coach().countdown
        if(count==0) latest()
    }
    if(count==0) return
    DisposableEffect(lifecycle) {
        val obs=LifecycleEventObserver { _,e -> if(e==Lifecycle.Event.ON_PAUSE) count=0 }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }
    LaunchedEffect(enabled) {
        if(enabled) while(count>0) {
            delay(1000)
            if(count==1 && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) latest()
            count=(count-1).coerceAtLeast(0)
        } else count=0
    }
    Dialog({count=0}) {
        Surface(shape=RunmoniShapes.Action) {
            Column(Modifier.padding(32.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                Text("출발까지",style=MaterialTheme.typography.titleMedium)
                Text(count.toString(),style=MaterialTheme.typography.displayLarge)
                TextButton({count=0}) { Text("취소") }
            }
        }
    }
}

@Composable
internal fun SlideToUnlock(unlock:()->Unit,ask:()->Unit) {
    var x by remember { mutableFloatStateOf(0f) }
    BoxWithConstraints(Modifier.fillMaxWidth().height(60.dp).background(RunmoniColors.Line,CircleShape)
        .semantics { onClick("잠금 해제"){ask();true} },contentAlignment=Alignment.Center) {
        val travel=with(LocalDensity.current){(maxWidth-56.dp).toPx().coerceAtLeast(1f)}
        Text("밀어서 잠금 해제",modifier=Modifier.padding(horizontal=52.dp),style=MaterialTheme.typography.labelMedium)
        Box(Modifier.align(Alignment.CenterStart).offset { androidx.compose.ui.unit.IntOffset(x.roundToInt(),0) }.size(56.dp)
            .background(RunCoral,CircleShape).testTag("unlock_handle").draggable(rememberDraggableState { x=(x+it).coerceIn(0f,travel) },
                Orientation.Horizontal,onDragStopped={ if(x>=travel*.88f) unlock(); x=0f }),contentAlignment=Alignment.Center) {
            Icon(Icons.Outlined.Lock,null,tint=Color.Black)
        }
    }
}
