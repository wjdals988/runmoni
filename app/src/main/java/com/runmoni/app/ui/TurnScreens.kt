package com.runmoni.app.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.runmoni.app.data.TurnStore
import com.runmoni.app.data.coach
import com.runmoni.app.domain.*
import kotlinx.coroutines.*
import java.time.*
import java.time.format.DateTimeFormatter
import kotlin.math.*

@Composable
private fun rememberTurns(): TurnStore {
    val context = LocalContext.current
    return remember(rememberJournal()) { TurnStore(context) }
}

@Composable
internal fun TurnHome(state: AppState, actions: AppActions, onRun: () -> Unit) {
    val store = rememberTurns()
    val plan = store.favorite() ?: return
    if (state.indoorTimer == null) ValueRow(store.alias(),if (plan.follows) plan.summary else "왕복 · ${plan.summary}","home_turn") {
        actions.planTurn(plan)
        onRun()
    }
}

@Composable
internal fun TurnSetupRow(state: AppState, actions: AppActions) {
    var editing by remember { mutableStateOf(false) }
    ValueRow("코스",state.turnPlan?.let { if (it.follows) it.summary else "왕복 · ${it.summary}" } ?: "자유 코스","choose_turn") { editing=true }
    if(state.turnPlan!=null) SmallNote("안내 · "+turnOutput(state.voiceGuidance,rememberJournal().prefs.coach().speakTurn,state.lapVibration))
    if (editing) TurnSheet(state,actions) { editing=false }
}

@Composable
internal fun TurnSheet(state: AppState, actions: AppActions, close: () -> Unit) {
    val store = rememberTurns()
    val favorite = store.favorite()
    var original by remember { mutableStateOf(state.turnPlan) }
    var following by remember { mutableStateOf(original?.follows == true) }
    if (following) {
        CourseSheet(state,actions,store,original?.takeIf { it.follows },{
            if (original?.follows == true) original=null
            following=false
        },close)
        return
    }
    key(original) {
        val value = original
        val goal = state.plannedRunGoal
        var kind by remember { mutableStateOf(value?.kind ?: if (goal?.distanceBased == false) TurnKind.TIME else TurnKind.DISTANCE) }
        var distance by remember { mutableStateOf(value?.takeIf { it.kind == TurnKind.DISTANCE }?.target?.let { (it/1000.0).toString() }
            ?: goal?.takeIf { it.distanceBased }?.distanceLabel ?: "10") }
        var minutes by remember { mutableStateOf(value?.takeIf { it.kind == TurnKind.TIME }?.target?.toString()
            ?: goal?.takeUnless { it.distanceBased }?.target?.toString() ?: "40") }
        var clock by remember { mutableIntStateOf(value?.takeIf { it.kind == TurnKind.DEADLINE }?.target
            ?: LocalTime.now().plusHours(1).toSecondOfDay()/60) }
        val today = remember { LocalDate.now() }
        var day by remember { mutableIntStateOf(if (value?.kind == TurnKind.DEADLINE &&
            Instant.ofEpochMilli(value.arrivalMillis).atZone(ZoneId.systemDefault()).toLocalDate()==today.plusDays(1)) 1 else 0) }
        val now by produceState(System.currentTimeMillis(),kind) {
            while (kind==TurnKind.DEADLINE) { this.value=System.currentTimeMillis();delay(1000) }
        }
        var margin by remember { mutableIntStateOf(value?.margin ?: 5) }
        var preview by remember { mutableStateOf(value?.preview ?: true) }
        var voice by remember { mutableStateOf(state.voiceGuidance) }
        var vibrate by remember { mutableStateOf(state.lapVibration) }
        val prefs=rememberJournal().prefs
        var speak by remember { mutableStateOf(prefs.coach().speakTurn) }
        var lead by remember { mutableIntStateOf(value?.lead ?: 1) }
        var audio by remember { mutableStateOf(false) }
        var save by remember { mutableStateOf(false) }
        var name by remember { mutableStateOf(if (value!=null && favorite==value) store.alias() else "") }
        var alignGoal by remember { mutableStateOf(false) }
        var different by remember { mutableStateOf((value?.tail ?: 0)>0) }
        val point = kind == TurnKind.POINT
        val useRoute = point || kind == TurnKind.DISTANCE && different
        var source by remember { mutableStateOf(value?.source.orEmpty()) }
        var index by remember { mutableIntStateOf(value?.index ?: -1) }
        var checking by remember { mutableStateOf(false) }
        var picking by remember { mutableStateOf(false) }
        val route by produceState<TurnRoute?>(null,source,useRoute) {
            this.value = null
            if (source.isNotBlank() && useRoute) {
                val id = source
                checking=true
                val r = try {
                    withContext(Dispatchers.IO) { actions.turnRoute(id)?.let { TurnRoute.from(it) } }
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { null }
                checking=false
                this.value = r
                if (index < 0 && !point && r!=null) index = r.points.lastIndex
            }
        }
        val length = route?.progress?.getOrNull(index)?.roundToInt() ?: 0
        val target = when(kind) {
            TurnKind.DISTANCE -> ((distance.toDoubleOrNull() ?: 0.0)*1000).roundToInt()
            TurnKind.TIME -> minutes.toIntOrNull() ?: 0
            TurnKind.DEADLINE -> clock
            TurnKind.POINT -> length
            TurnKind.FOLLOW, TurnKind.REVERSE -> 0
        }
        val plan = TurnPlan(kind,target,preview,if(useRoute) source else "", if (useRoute) index else -1,
            if (useRoute && !point) length else 0,margin,lead,
            if (kind == TurnKind.DEADLINE) today.plusDays(day.toLong()).atTime(clock/60,clock%60)
                .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() else 0L)
        val valid = plan.valid() && (!useRoute || route?.accepts(plan)==true) &&
            plan.ready(now)
        val context = LocalContext.current
        val timed = kind==TurnKind.TIME || kind==TurnKind.DEADLINE
        val matchingGoal = if (kind == TurnKind.DISTANCE && state.trainingDraft == null)
            RunGoal.kilometers(target/1000.0) else null
        TrainingSheet("코스 설정",close,footer={
            Button({
                if (save) store.save(plan,name)
                if(speak!=prefs.coach().speakTurn) prefs.edit().putString("coach.",prefs.coach().copy(speakTurn=speak).encode()).apply()
                if (voice!=state.voiceGuidance) actions.setVoiceGuidance(voice)
                if (vibrate!=state.lapVibration) actions.setLapVibration(vibrate)
                if (alignGoal && matchingGoal != null) actions.setRunGoal(matchingGoal)
                actions.planTurn(plan)
                close()
            }, Modifier.fillMaxWidth().heightIn(min=52.dp).testTag("turn_apply"), enabled=valid,
                colors=ButtonDefaults.buttonColors(containerColor=RunCoral,contentColor=Color.Black)) {
                Text(if(kind==TurnKind.DEADLINE) "귀가 시간 적용" else "반환 알림 적용",fontWeight=FontWeight.Bold)
            }
        }) {
            ValueRow("코스 따라 달리기","저장 · 그리기 · GPX","course_follow") { following=true }
            if (state.turnPlan!=null) ValueRow("자유 코스로 변경","알림 끄기","turn_remove") { actions.planTurn(null);close() }
            if (favorite!=null) {
                ValueRow(store.alias(),"${favorite.summary} 불러오기","turn_load") { original=favorite; following=favorite.follows }
            }
            Text("왕복 러닝",Modifier.padding(top=10.dp),style=MaterialTheme.typography.titleMedium)
            DestinationTabs(TurnKind.entries.take(4).map { it.label },kind.ordinal,{
                kind=TurnKind.entries[it]; picking=false
            },"turn_kind")
            if (kind==TurnKind.DISTANCE) {
                ValueRow("도착",if (different) "출발점 경유 후 다른 곳" else "출발점으로 복귀","turn_destination") {
                    different=!different; picking=different && source.isEmpty()
                }
            }
            if (useRoute) {
                val records = remember(state.records) { state.records.filter { it.hasRoute && it.indoor==null && !it.interrupted } }
                ValueRow("달렸던 코스",if (picking) "접기" else "경로 선택","turn_course") { picking=!picking }
                if (records.isEmpty()) Text("연속된 야외 경로가 필요해요. 먼저 거리나 시간으로 설정해 보세요.")
                else if (picking || source.isBlank()) {
                    Box(Modifier.heightIn(max=184.dp)) {
                        androidx.compose.foundation.lazy.LazyColumn {
                            items(records.size) { i ->
                                val r=records[i]
                                val date = Instant.ofEpochMilli(r.startedAtMillis).atZone(ZoneId.systemDefault())
                                ValueRow(date.format(DateTimeFormatter.ofPattern("yy.MM.dd  HH:mm")),TurnPlan.km(r.distanceMeters),"turn_route_$i") {
                                    index=if (!point && source==r.id) route?.points?.lastIndex ?: -1 else -1
                                    source=r.id; picking=false
                                }
                            }
                        }
                    }
                }
                route?.let { path ->
                    RouteTileMap(path.points, emptyList(), Modifier.fillMaxWidth().height(204.dp).clip(RoundedCornerShape(18.dp)),
                        true,coursePin=path.points.getOrNull(index),selectPin={ index=path.points.indexOf(it) })
                    Text(if (point) "경로 위 반환 지점을 길게 누르세요" else "출발점 복귀 후 이동할 곳을 길게 누르세요",
                        style=MaterialTheme.typography.bodyMedium)
                    Slider(index.coerceAtLeast(0).toFloat(),{index=it.roundToInt()},valueRange=0f..path.points.lastIndex.toFloat(),
                        modifier=Modifier.testTag("turn_pin"))
                    Text("기존 출발점부터 ${TurnPlan.km(length.toDouble())} · 같은 경로 기준",color=RunmoniColors.Muted)
                } ?: if (source.isNotEmpty()) Text(if (checking) "경로 확인 중" else "연속된 경로가 필요해요. 다른 기록을 선택해 주세요.") else Unit
            }
            when(kind) {
                TurnKind.DISTANCE -> NumberEntry("목표 총거리",distance,"km",target in 500..200000,"turn_value") { distance=it }
                TurnKind.TIME -> NumberEntry("운동 시간",minutes,"분",valid,"turn_value") { minutes=it }
                TurnKind.DEADLINE -> {
                    if (value?.kind == TurnKind.DEADLINE && !value.ready(now)) {
                        val current = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault())
                        val fmt = DateTimeFormatter.ofPattern("HH:mm")
                        Surface(color=Color(0xFF202125),shape=RunmoniShapes.Action) {
                            Column(Modifier.fillMaxWidth().padding(18.dp)) {
                                Text("귀가 시간을 다시 확인해 주세요",color=RunCoral,style=MaterialTheme.typography.titleMedium)
                                Text(current.format(fmt),color=Color.White,fontFamily=RunNumberFont,
                                    fontSize=48.sp,lineHeight=56.sp)
                                Text("기존 ${value.summary}  ·  날짜를 직접 선택해 주세요",color=RunmoniTrack.Detail)
                            }
                        }
                        listOf(40L,60L).forEach { extra ->
                            val suggested=current.plusMinutes(extra).withSecond(0).withNano(0)
                            val offset=if(suggested.toLocalDate()==today) 0 else 1
                            ValueRow((if(offset==0) "오늘 " else "내일 ")+suggested.format(fmt),
                                "약 ${extra}분 뒤","turn_later_$extra") {
                                day=offset
                                clock=suggested.toLocalTime().toSecondOfDay()/60
                            }
                        }
                    }
                    DestinationTabs(listOf("오늘","내일").mapIndexed { i,label ->
                        val date = today.plusDays(i.toLong())
                        "$label  ${date.monthValue}.${date.dayOfMonth}"
                    },day,{day=it},"turn_day")
                    ValueRow("귀가 시각",plan.summary,"turn_clock") {
                        android.app.TimePickerDialog(context,{ _,h,m -> clock=h*60+m },clock/60,clock%60,true).show()
                    }
                    Text("여유 시간  ${margin}분")
                    Slider(margin.toFloat(),{margin=it.roundToInt()},valueRange=0f..30f,steps=5)
                }
                else -> Unit
            }
            val note = when {
                point && length>0 && !plan.ready(now) -> "방향 확인을 위해 ${lead*100 + 40} m 이상의 지점을 고르거나 미리 알림 거리를 줄여 주세요"
                !valid && useRoute -> if (!point && length>0) "총거리는 마지막 이동 구간보다 400m 이상 길어야 해요" else "코스와 지점을 확인해 주세요"
                !valid && kind==TurnKind.DEADLINE -> "귀가 전 여유 시간을 줄이거나 귀가 시각을 늦춰 주세요"
                !valid -> if (timed) "4~720분까지 설정할 수 있어요" else "0.5~200 km까지 설정할 수 있어요"
                point -> "기존 출발점에서 같은 방향으로 달리세요. 위치와 진행 방향이 맞을 때 알려요."
                kind == TurnKind.DISTANCE -> "${TurnPlan.km(plan.meters)}에서 반환" + if (different) " · 왕복 후 ${TurnPlan.km(length.toDouble())} 이동" else " · 같은 길로 복귀"
                kind == TurnKind.TIME -> "운동 ${duration(target*30000L)}에 반환 · 일시정지 제외"
                else -> (if (day==1) "내일 " else "오늘 ") + "${plan.summary} · 일시정지 중에도 시계는 흘러요. 최근 페이스에 따른 예상으로 도착을 보장하지 않아요."
            }
            Text(note,Modifier.padding(vertical=8.dp),style=MaterialTheme.typography.titleSmall)
            if (matchingGoal != null && matchingGoal != goal) {
                ToggleRow("러닝 목표도 맞추기",if (alignGoal) "${matchingGoal.label}로 설정" else
                    goal?.let { "기존 목표 ${it.label} 유지" } ?: "왕복 안내만 사용",alignGoal,{alignGoal=it})
            } else if (goal!=null) Text("훈련 목표 ${goal.label}는 그대로 유지돼요",color=RunmoniColors.Muted)
            ToggleRow("미리 알림",if (timed) "반환 ${lead}분 전" else "반환 ${lead*100} m 전",preview,{ preview=it })
            if(preview) DestinationTabs((1..3).map { if(timed) "${it}분" else "${it*100} m" },lead-1,{lead=it+1},"turn_lead")
            ValueRow("반환 알림",turnOutput(voice,speak,vibrate),"turn_alert") { audio=!audio }
            if (audio) {
                ToggleRow("음성 안내","러닝 전체에 적용",voice,{voice=it})
                ToggleRow("반환 음성","왕복과 코스 안내에 적용",speak,{speak=it},voice)
                ToggleRow("진동","랩과 반환에 적용 · 반환 때 길게 두 번",vibrate,{vibrate=it})
            }
            ToggleRow("왕복 설정 저장",if (favorite==null) "홈과 위젯에서 다시 사용" else "기존 ‘${store.alias()}’ 설정을 교체해요",save,{ save=it })
            if (save) TextField(name,{name=it.take(16)},Modifier.fillMaxWidth(),label={Text("별칭")},singleLine=true)
            if (favorite!=null) TextButton({ store.save(null,"") }) { Text("저장한 설정 삭제") }
            Text("반환은 안내만 해요. 안전한 지점에서 직접 돌아선 뒤 표시해 주세요.",
                style=MaterialTheme.typography.bodySmall,color=RunmoniColors.Muted)
        }
    }
}

@Composable
internal fun TurnLive(run: ActiveRun, avatar: AvatarStyle, locked: Boolean = false) {
    val store = rememberTurns()
    val now = System.currentTimeMillis()
    val bearing = homeBearing(run,now)
    val status = store.status(run,now)
    if (status == null) {
        if (bearing != null && run.distanceMeters >= 100) Text(bearing,
            modifier=Modifier.testTag("home_bearing"),color=RunmoniTrack.Detail,style=MaterialTheme.typography.labelMedium)
        return
    }
    val plan = store.plan(run.id) ?: return
    val back = status.stage==3
    val due = status.stage==2
    Column(Modifier.fillMaxWidth().animateContentSize().testTag("turn_live"),
        horizontalAlignment=Alignment.CenterHorizontally) {
        if (plan.follows) {
            CourseLive(run,plan,status,avatar,store)
            if (bearing != null) Text(bearing,color=RunmoniTrack.Detail,style=MaterialTheme.typography.labelMedium)
            return@Column
        }
        Text(if (due) "반환 시점에 도착했어요" else status.compact.substringBefore(" "),
            color=RunCoral,style=MaterialTheme.typography.titleMedium)
        if (due) Canvas(Modifier.size(100.dp).padding(12.dp)) {
            val w=size.width
            val arrow=Path().apply {
                moveTo(.92f*w,.90f*w)
                lineTo(.92f*w,.44f*w)
                cubicTo(.92f*w,-.05f*w,.25f*w,-.05f*w,.25f*w,.44f*w)
                lineTo(.25f*w,.82f*w)
                moveTo(.04f*w,.61f*w)
                lineTo(.25f*w,.82f*w)
                lineTo(.46f*w,.61f*w)
            }
            drawPath(arrow,RunCoral,style=Stroke(w*.1f,cap=StrokeCap.Round,join=StrokeJoin.Round))
        } else Text(status.compact.substringAfter(" "),color=Color.White,
            fontSize=when(status.stage) { -1 -> 26.sp; 3,4 -> 42.sp; else -> 68.sp },
            lineHeight=72.sp,fontFamily=RunNumberFont)
        Text(status.detail,color=RunmoniTrack.OnBoard,style=MaterialTheme.typography.bodyMedium)
        if (bearing != null && run.distanceMeters >= 100) Text(bearing,color=RunmoniTrack.Detail,
            style=MaterialTheme.typography.labelMedium,modifier=Modifier.testTag("home_bearing"))
        if(!back && status.stage in 0..1 && run.distanceMeters>0 && TurnLogic.reliable(run,now))
            Text("지금 반환 시 총 ${TurnPlan.km(run.distanceMeters*2+plan.tail)} 예상",color=RunCoral,
                style=MaterialTheme.typography.labelMedium)
        if (!due && status.stage >= 0) RunnerLane(avatar, if (back) 1-status.fraction else status.fraction,
            run.phase == RunPhase.RUNNING, back)
        if (!locked && run.phase==RunPhase.RUNNING && run.activeDurationMillis>0) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Button({ store.confirm(run,undo=back) },modifier=Modifier.heightIn(min=48.dp).testTag("turn_mark"),
                    colors=ButtonDefaults.buttonColors(containerColor=if (due) RunCoral else Color.Transparent,
                        contentColor=if (due) Color.Black else RunCoral)) {
                    Text(if (back) "반환 표시 취소" else "지금 반환 표시",fontWeight=FontWeight.Bold)
                }
                if (due && TurnLogic.reliable(run,System.currentTimeMillis())) TextButton({store.again(run)},
                    modifier=Modifier.testTag("turn_again")) {
                    Text("80 m 뒤 다시",color=Color.White)
                }
            }
        }
    }
}

@Composable
internal fun TurnReview(record: RunRecord) {
    val store = rememberTurns()
    val plan=store.plan(record.id)
    val mark=store.mark(record.id)
    if (mark==null && plan==null) return
    if (plan != null && plan.follows) {
        Text("코스 따라 달리기",style=MaterialTheme.typography.titleMedium)
        Text("${plan.summary} · 실제 ${TurnPlan.km(record.distanceMeters)}")
        return
    }
    Text("왕복 분석",style=MaterialTheme.typography.titleMedium)
    if (mark==null) {
        Text("실제 반환 표시가 없어 구간 비교를 보류했어요")
        return
    }
    val back=record.distanceMeters-mark.meters
    val elapsed=record.activeDurationMillis-mark.millis
    val tail=plan?.tail ?: 0
    if (back<=0 || mark.meters<=0 || elapsed<=0 || mark.millis<=0) {
        Text("반환 후 거리와 시간이 더 필요해요")
        return
    }
    Row(Modifier.fillMaxWidth()) {
        listOf(Triple("갈 때",mark.meters,mark.millis), Triple(if(tail>0) "반환 후 · 이동 포함" else "올 때",back,elapsed)).forEach { (label,d,t) ->
            Column(Modifier.weight(1f)) {
                Text("$label  ${TurnPlan.km(d)}",style=MaterialTheme.typography.labelSmall)
                Text(duration(t),fontFamily=RunNumberFont,fontSize=34.sp)
                Text("${pace((t/d).roundToInt())} /km",color=RunmoniColors.Muted)
            }
        }
    }
    val diff=(mark.millis-elapsed)/1000
    Text(when {
        tail>0 || abs(mark.meters-back)>max(20.0,mark.meters*.02) -> "구간 거리가 달라 페이스만 비교해요"
        diff==0L -> "두 구간의 시간이 같아요"
        else -> "올 때 ${abs(diff)}초 ${if (diff>0) "빨랐어요" else "느렸어요"}"
    },style=MaterialTheme.typography.titleSmall)
}
