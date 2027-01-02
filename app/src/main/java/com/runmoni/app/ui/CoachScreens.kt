package com.runmoni.app.ui

import android.media.AudioManager
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import android.view.KeyEvent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectable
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
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.*
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.runmoni.app.domain.*
import com.runmoni.app.data.*
import kotlinx.coroutines.delay
import kotlin.math.*

@Composable
internal fun CoachRow(conflict:Boolean, goal: RunGoal? = null, avatar: AvatarStyle = AvatarStyle(),
    setGoal: (RunGoal?) -> Unit = {}, records: List<RunRecord> = emptyList()) {
    val prefs=rememberJournal().prefs
    val current=prefs.coach()
    var open by remember { mutableStateOf(false) }
    ValueRow("러닝 코치", when {
        current.custom && current.beginner && !conflict -> "걷기·달리기 28분"
        current.custom && !conflict -> "혼합 인터벌 × ${current.sets}"
        current.pace>0 -> "${pace(current.pace)} / km"
        else -> "페이스 · 랩 · 화면"
    },"coach_setup") { open=true }
    if (!open) return
    var c by remember { mutableStateOf(current) }
    var page by remember { mutableIntStateOf(0) }
    var primary by remember { mutableIntStateOf(prefs.getInt("focusPrimary",0).coerceIn(0,3)) }
    var scale by remember { mutableIntStateOf(prefs.getInt("focusScale",1).coerceIn(0,2)) }
    var ghost by remember { mutableStateOf(prefs.getBoolean("raceGhost",false)) }
    var addGoal by remember(goal, conflict) { mutableStateOf(false) }
    val view=LocalView.current
    val close={open=false}
    TrainingSheet("러닝 코치", close, footer={
        Button({
            if (addGoal && !conflict && goal == null && c.pace > 0 && !c.custom)
                setGoal(RunGoal.kilometers(5.0))
            prefs.edit().putString("coach.",c.encode()).putBoolean("raceGhost",ghost)
                .putInt("focusPrimary",primary).putInt("focusScale",scale).apply()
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
                    val meters = goal.finishMeters() ?: 5000
                    val rows = remember(c.pace, c.progressive, meters) { c.passages(meters) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            SmallNote("${goal?.takeIf { it.distanceBased }?.label ?: "5 km 예시"}  ·  목표 기록")
                            Text(duration(rows.last().seconds * 1000L), style = MaterialTheme.typography.displayMedium)
                            Text("평균 ${pace(c.pace)} / km", style = MaterialTheme.typography.titleMedium)
                        }
                        PersonalRunner(avatar, Modifier.size(84.dp, 106.dp))
                    }
                    CoachSlider(c.pace,150,900,1,"목표 페이스"){c=c.copy(pace=it)}
                    ToggleRow("페이스 이탈 알림","좋은 GPS에서만 · 회복과 일시정지 중 제외",c.tolerance>0,
                        {c=c.copy(tolerance=if(it) 10 else 0)})
                    if(c.tolerance>0) {
                        Text("허용 범위  ±${c.tolerance}초/km")
                        CoachSlider(c.tolerance,5,60,5,"페이스 허용 범위"){c=c.copy(tolerance=it)}
                        Text("${c.alertSeconds}초 연속 이탈하면 한 번 안내")
                        CoachSlider(c.alertSeconds,10,120,5,"이탈 유지 시간"){c=c.copy(alertSeconds=it)}
                        SmallNote("음성 또는 랩 진동이 켜져 있어야 알려드려요.")
                    }
                    ToggleRow("네거티브 스플릿","목표까지 점점 빠르게 · 목표가 없으면 5 km 기준",c.progressive,{c=c.copy(progressive=it)})
                    if (goal == null && !conflict && !c.custom)
                        ToggleRow("5 km 목표도 설정", "집중 화면에 남은 구간 목표를 표시해요", addGoal, { addGoal = it })
                    else if (goal?.distanceBased != true)
                        SmallNote("거리 목표를 선택하면 해당 거리의 통과표를 볼 수 있어요.")
                    PassageTable(rows)
                }
                PersonalChallenge(records, goal, ghost) { ghost = it }
                SmallNote("200 m부터 평균 페이스로 5 km, 10 km, 하프 예상 기록을 계산해요. 화면 탭에서 켤 수 있어요.")
            }
            1 -> {
                ToggleRow("혼합 인터벌","일반 야외 러닝에 적용 · 자동 일시정지 제외",c.custom,{c=c.copy(custom=it,beginner=false)})
                if(conflict) SmallNote("오늘 선택한 훈련이나 코스가 우선이에요. 혼합 인터벌은 이번에 쉬어요.")
                ToggleRow("걷기·달리기 28분","준비 5분 → 달리기 2분·걷기 1분 × 6 → 정리 5분",c.beginner,{
                    c=if(it) c.copy(custom=true,beginner=true,work=StepTarget(false,120),rest=StepTarget(false,60),sets=6)
                        else c.copy(beginner=false,custom=false)
                })
                if (c.custom) SessionPreview(c)
                if(c.custom && !c.beginner) {
                    CoachStep("달리기",c.work){c=c.copy(work=it)}
                    CoachStep("회복",c.rest){c=c.copy(rest=it)}
                    Text("반복   ${c.sets}세트",style=MaterialTheme.typography.titleMedium)
                    CoachSlider(c.sets,2,20,1,"반복 횟수"){c=c.copy(sets=it)}
                    SmallNote("매 세트 회복까지 진행해요. 거리 단계는 GPS가 안정되면 전환돼요.")
                }
            }
            2 -> {
                Text("야외 집중 화면", style = MaterialTheme.typography.titleMedium)
                DestinationTabs(listOf("자동","거리","시간","페이스"),primary,{primary=it},"focus_order")
                val sample = listOf("5′54″", "3.00", "18:12", "6′04″")[primary]
                Column(Modifier.fillMaxWidth().padding(vertical=10.dp)
                    .background(Color(0xff17181b),RoundedCornerShape(20.dp)).padding(16.dp)) {
                    Text(if (primary == 0) "남은 구간 목표 예시" else "강조 지표 미리보기", color = RunCoral)
                    DistanceNumber(sample, Color.White, maxSize = 48f+16*scale,
                        unit = listOf("/km","km",null,"/km")[primary])
                }
                DestinationTabs(listOf("작게","기본","크게"),scale,{scale=it},"focus_size")
                SmallNote("자동은 남은 구간 목표를 먼저 보여줘요. 인터벌과 코스 안내는 항상 우선해요.")
                Spacer(Modifier.height(16.dp))
                Text("보조 지표", style = MaterialTheme.typography.titleMedium)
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
                        abs(delta)<=(c.tolerance.takeIf { it>0 } ?: 3) -> "목표 유지"
                        delta>0 -> "${delta}초 느림"
                        else -> "${-delta}초 빠름"
                    }
                    Text("목표 ${pace(target)}  ·  $label",color=white,style=MaterialTheme.typography.titleMedium)
                }
                if(c.custom) {
                    val stage=p.stage(run.id)
                    val remaining=ceil(stage.remaining(c,run)).toInt().coerceAtLeast(0)
                    val step = stage.step(c)
                    val paused = run.phase == RunPhase.PAUSED
                    val tone = if (paused) white else if (stage.index % 2 == 0 && stage.index < c.sets*2) RunCoral else RunmoniTrack.Recovery
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text((if (paused) "일시정지 · " else "") + stage.label(c), color = tone,
                            style = MaterialTheme.typography.titleMedium)
                        if (!stage.complete(c)) {
                            if (!paused && step.meters && !live) Text("GPS 대기", color = white)
                            else Row(verticalAlignment = Alignment.Bottom) {
                                Text(remaining.toString(), color = white, fontSize = 68.sp, lineHeight = 72.sp,
                                    fontFamily = RunNumberFont, modifier = Modifier.alignByBaseline())
                                Text(if (step.meters) " m 남음" else " 초 남음", color = white,
                                    modifier = Modifier.alignByBaseline())
                            }
                            RunnerLane(avatar, 1f - remaining.toFloat()/step.amount, run.phase==RunPhase.RUNNING, ink = tone)
                            if(stage.index + 1 < c.sets * 2) Text("다음  " + stage.copy(index=stage.index+1).label(c),
                                color = RunmoniTrack.Detail, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    if(c.beginner && !locked && !stage.complete(c) && run.phase==RunPhase.RUNNING)
                        TextButton({p.edit().putInt("skip.${run.id}",stage.index).apply()},
                            enabled=!p.contains("skip.${run.id}")) { Text("이 단계 건너뛰기",color=RunCoral) }
                }
                if(c.lap!=1000) Text("자동 랩  ${c.lap} m",color=white)
                if(c.pace==0 && !c.custom && c.lap==1000) Text("나의 러닝",color=white)
            }

        }
    }
    val pages=c.metrics.chunked(2)
    val total=pages.size+if(c.media && !locked) 1 else 0
    if(total==0) return
    val pager=rememberPagerState(pageCount={total})
    if(total>1) Text("보조 지표  ${pager.currentPage+1} / $total   ·   옆으로 넘기기",
        style=MaterialTheme.typography.labelSmall,color=RunmoniTrack.Detail)
    HorizontalPager(state=pager,modifier=Modifier.fillMaxWidth().testTag("coach_pages")) { page ->
        val pair=pages.getOrNull(page)
        if(pair!=null) {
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
                        CoachMetric.ROLLING -> run.rollingPaceSeconds?.takeIf { live }?.let { "${pace(it)} /km" } ?: "측정 대기"
                        CoachMetric.CADENCE_TIME -> duration(run.elapsedDurationMillis)
                        else -> run.finishEstimate(when(metric){CoachMetric.FIVE->5.0;CoachMetric.TEN->10.0;else->21.0975})?.let(::duration) ?: "—"
                    },style=MaterialTheme.typography.titleLarge,color=white)
                }
            }
        }
    }
    else if(c.media && !locked) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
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
}

@Composable
private fun StageChart(coach: CoachConfig, stages: Map<Int, CoachStageRecord>, restName: String, comparisons: List<MixedComparison>) {
    val sets = stages.keys.map { it / 2 }.distinct().sorted().filter { it in 0 until coach.sets }
    if (sets.isEmpty()) return
    var selected by remember(stages) { mutableIntStateOf(sets.first()) }
    var priorIndex by remember(comparisons) { mutableIntStateOf(0) }
    val prior = comparisons.getOrNull(priorIndex)
    if (prior != null) {
        val gain = prior.averageGain(coach.work.meters)
        val line = if (coach.work.meters) "%.1f초".format(abs(gain)) else "%.2f m/s".format(abs(gain))
        val threshold = if (coach.work.meters) .05 else .005
        Text(if (abs(gain) < threshold) "평균 차이 없음" else "평균 $line " +
            if (gain > 0) "더 빠름" else "더 느림", style = MaterialTheme.typography.headlineSmall)
        if (comparisons.size > 1) DestinationTabs(listOf("직전 훈련", "두 번 전", "세 번 전").take(comparisons.size),
            priorIndex, { priorIndex = it }, "mixed_compare")
        SmallNote("${dateTime(prior.started)}  ·  공통 완료 ${prior.common.size}세트  ·  왼쪽이 이전 기록")
    }
    val bars = stages.values.filter { it.index % 2 == 0 } +
        prior?.common.orEmpty().mapNotNull { prior?.previous?.get(it) }
    val fastestSpeed = bars.maxOfOrNull { it.meters / it.millis } ?: 0.0
    val slowestSpeed = bars.minOfOrNull { it.meters / it.millis } ?: 0.0
    fun heightOf(stage: CoachStageRecord?): Float {
        if (stage == null || stage.meters == 0.0) return 2f
        val range = maxOf(fastestSpeed - slowestSpeed, fastestSpeed * .05)
        return (48 + 60 * (stage.meters / stage.millis - slowestSpeed) / range).toFloat()
    }
    Text("달리기 시간 · 회복 제외", style = MaterialTheme.typography.titleMedium)
    SmallNote("높을수록 빠름  ·  실측 거리와 시간 기준")
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).testTag("coach_stage_results"),
        verticalAlignment = Alignment.Bottom) {
        sets.forEach { set ->
            val work = stages[set * 2]
            val active = selected == set
            Column(Modifier.widthIn(min = 48.dp).selectable(selected = active, onClick = { selected = set })
                .padding(vertical = 6.dp, horizontal = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text(work?.let { duration(it.millis) } ?: "—", style = MaterialTheme.typography.labelSmall)
                Row(Modifier.padding(vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.Bottom) {
                    val cap = RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)
                    if (prior != null && set in prior.common) {
                        Box(Modifier.width(15.dp).height(heightOf(prior.previous[set]).dp)
                            .background(RunmoniColors.Muted.copy(alpha = .35f), cap))
                    }
                    Box(Modifier.width(if (prior == null) 26.dp else 15.dp).height(heightOf(work).dp)
                        .background(if (active) RunCoral else RunmoniColors.Ink, cap))
                }
                Text("${set + 1}", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
    Surface(color = RunmoniColors.Paper, shape = RunmoniShapes.Surface, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("${selected + 1}세트", style = MaterialTheme.typography.titleMedium)
            stages[selected * 2]?.let {
                Text("달리기   ${duration(it.millis)}   ·   ${it.meters.roundToInt()} m   ·   ${averagePace(it.meters,it.millis)} /km")
            }
            if (prior != null && selected in prior.common) {
                val before = prior.previous.getValue(selected)
                SmallNote("이전   ${duration(before.millis)}   ·   ${before.meters.roundToInt()} m   ·   ${averagePace(before.meters,before.millis)} /km")
            }
            stages[selected * 2 + 1]?.let { SmallNote("$restName   ${duration(it.millis)}   ·   ${it.meters.roundToInt()} m") }
        }
    }
    SmallNote("완료한 단계만 표시해요. 막대를 누르면 해당 세트를 볼 수 있어요." +
        if (coach.work.meters) " 목표 거리 초과분이 5% 이내인 달리기만 비교해요." else "")
}

@Composable
internal fun CoachSummary(record:RunRecord, history: List<RunRecord>) {
    val prefs=rememberJournal().prefs
    val c=prefs.coach(record.id)
    val times=prefs.autoTimes(record.id)
    if (c.custom) {
        val done=if(c.beginner) prefs.coachStages(record.id).groupBy { it.index/2 }.count { it.value.size==2 }
            else (prefs.stage(record.id).index/2).coerceAtMost(c.sets)
        Text("혼합 인터벌  ·  $done / ${c.sets}세트",style=MaterialTheme.typography.titleMedium)
        val restName = if (c.beginner) "걷기" else "회복"
        SmallNote("달리기 ${c.work.label}  /  $restName ${c.rest.label} · ${restName}까지 끝낸 세트 기준")
        val stages = remember(record.id, c) { prefs.coachStages(record.id).associateBy { it.index } }
        if (stages.isNotEmpty()) {
            val efforts = stages.values.filter { it.index % 2 == 0 && c.work.meters &&
                it.meters >= c.work.amount && it.meters <= c.work.amount * 1.05 }
            val fastest = if (efforts.size >= 2) efforts.minBy { it.millis / it.meters } else null
            if (fastest != null) {
                SmallNote("달리기 ${c.work.label} 중 ${fastest.index / 2 + 1}세트가 가장 빨랐어요  ·  ${averagePace(fastest.meters,fastest.millis)} /km")
            }
            val comparisons by produceState<List<MixedComparison>>(emptyList(), record.id, history, c) {
                value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    val current = c.completeEfforts(prefs.coachStages(record.id))
                    if (current.isEmpty() || record.interrupted) return@withContext emptyList()
                    history.asSequence().filter { it.id.isNotBlank() && it.id != record.id && !it.interrupted &&
                        it.startedAtMillis < record.startedAtMillis && it.finishedAtMillis > it.startedAtMillis }
                        .sortedByDescending { it.startedAtMillis }.distinctBy { it.id }
                        .filter { c.matchesMixed(prefs.coach(it.id)) }
                        .map { MixedComparison(it.startedAtMillis, c.completeEfforts(prefs.coachStages(it.id)), current) }
                        .filter { it.common.isNotEmpty() }.take(3).toList()
                }
            }
            StageChart(c, stages, restName, comparisons)
        } else SmallNote("완료한 단계별 측정값이 없어 세트 비교를 생략했어요.")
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
internal fun StartCountdown(enabled:Boolean,cancel:()->Unit,start:()->Unit) {
    val lifecycle=LocalLifecycleOwner.current.lifecycle
    val prefs=rememberJournal().prefs
    var count by remember { mutableIntStateOf(prefs.coach().countdown) }
    val latest by rememberUpdatedState(start)
    DisposableEffect(lifecycle) {
        val observer=LifecycleEventObserver { _,e -> if(e==Lifecycle.Event.ON_PAUSE) cancel() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(enabled) {
        if(!enabled) { cancel(); return@LaunchedEffect }
        lifecycle.withResumed { }
        while(count>0) { delay(1000); count-- }
        if(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) latest() else cancel()
    }
    if(count>0) Dialog(cancel) {
        Surface(shape=RunmoniShapes.Action) {
            Column(Modifier.padding(32.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                Text("출발까지",style=MaterialTheme.typography.titleMedium)
                Text(count.toString(),style=MaterialTheme.typography.displayLarge)
                TextButton(cancel) { Text("취소") }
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

@Composable
private fun PassageTable(rows: List<Passage>) {
    var all by remember(rows.size) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().testTag("finish_passages")) {
        @Composable fun line(a: String, b: String, c: String, last: Boolean = false) {
            Row(Modifier.fillMaxWidth().padding(vertical = 9.dp)) {
                Text(a, Modifier.weight(1f))
                Text(b, Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.End)
                Text(c, Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.End,
                    color = if (last) RunmoniColors.CoralInk else LocalContentColor.current)
            }
        }
        line("거리", "구간 페이스", "누적 시간")
        val condensed = rows.size > 6 && !all
        rows.forEachIndexed { i, row ->
            if (condensed && i in 4 until rows.lastIndex) {
                if (i == 4) SmallNote("···")
            } else {
                HorizontalDivider(color = RunmoniColors.Line)
                line(RunGoal.kilometers(row.meters / 1000.0)!!.label, pace(row.pace),
                    duration(row.seconds * 1000L), i == rows.lastIndex)
            }
        }
        if (rows.size > 6) TextButton({ all = !all }) { Text(if (all) "접기" else "전 구간 보기") }
    }
}
