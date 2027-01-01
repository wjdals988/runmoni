package com.runmoni.app.ui

import android.content.ContentResolver
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.runmoni.app.data.LocalCourses
import com.runmoni.app.data.TurnStore
import com.runmoni.app.data.coach
import com.runmoni.app.domain.*
import kotlinx.coroutines.*
import kotlin.math.roundToInt

private enum class Source(val label: String) { LIBRARY("내 코스"), DRAW("직접 그리기"), FILE("GPX") }

@Composable
internal fun CourseSheet(state: AppState, actions: AppActions, store: TurnStore, initial: TurnPlan?,
                         roundTrip: () -> Unit, close: () -> Unit) {
    val context = LocalContext.current
    val files = remember(context) { LocalCourses(context.applicationContext) }
    val journal = rememberJournal()
    val scope = rememberCoroutineScope()
    val saved = remember(state.records,journal) {
        state.records.filter { it.hasRoute && it.indoor == null && !it.interrupted }
            .sortedByDescending { journal.prefs.getBoolean("savedCourse.${it.id}",false) }
    }
    var revision by remember { mutableIntStateOf(0) }
    val local by produceState(emptyList<LocalCourses.Entry>(),revision) {
        value = withContext(Dispatchers.IO) { files.entries() }
    }
    var mode by remember { mutableStateOf(Source.LIBRARY) }
    var selected by remember { mutableStateOf(initial?.source.orEmpty()) }
    var draft by remember { mutableStateOf(emptyList<TrackPoint>()) }
    var sections by remember { mutableStateOf(emptyList<TurnRoute>()) }
    var imported by remember { mutableStateOf<TurnRoute?>(null) }
    var reversed by remember { mutableStateOf(initial?.kind == TurnKind.REVERSE) }
    var warn by remember { mutableStateOf(initial?.preview ?: true) }
    var save by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var alignGoal by remember { mutableStateOf(false) }
    var speak by remember { mutableStateOf(journal.prefs.coach().speakTurn) }
    var voice by remember { mutableStateOf(state.voiceGuidance) }
    var vibrate by remember { mutableStateOf(state.lapVibration) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var delete by remember { mutableStateOf(false) }
    var map by remember { mutableStateOf(false) }
    var recenter by remember { mutableStateOf<MapRecenterRequest?>(null) }
    var locating by remember { mutableStateOf(false) }
    val areaTime = state.currentArea.checkedAtMillis
    val center = state.discoveryCenter?.takeIf {
        it.valid() && state.currentArea.isRecent(System.currentTimeMillis()) &&
            state.currentArea.location == WeatherLocation.approximate(it.latitude,it.longitude)
    }
    LaunchedEffect(areaTime,center) {
        if (locating && center != null) {
            recenter=MapRecenterRequest(center)
            locating=false
        }
    }
    LaunchedEffect(state.exploreLocationFailureSerial) {
        if (locating) {
            locating=false
            error="위치를 확인할 수 없어요. 지도를 직접 이동하세요."
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !busy) {
            imported = null
            sections = emptyList()
            error = null
            busy = true
            scope.launch {
                try {
                    sections = withContext(Dispatchers.IO) {
                        require(uri.scheme == ContentResolver.SCHEME_CONTENT)
                        requireNotNull(context.contentResolver.openInputStream(uri)).use { CourseGpx.sections(it) }
                    }
                    imported = sections.singleOrNull()
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { error = "파일을 읽지 못했어요. 100 m 이상 구간이 있는 UTF-8 GPX인지 확인하세요." }
                finally { busy=false }
            }
        }
    }
    val existing by produceState<TurnRoute?>(null,selected,mode) {
        value = null
        if (selected.isEmpty() || mode != Source.LIBRARY) return@produceState
        val id = selected
        try {
            value = withContext(Dispatchers.IO) {
                if (LocalCourses.owns(id)) files.load(id)
                else actions.turnRoute(id)?.let { TurnRoute.from(it) }
            }
            if (value == null) error = "연속된 GPS 경로를 읽을 수 없어요. 다른 코스를 선택하세요."
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { error = "코스를 불러오지 못했어요." }
    }
    val path = when (mode) {
        Source.LIBRARY -> existing?.takeIf { it.record.id == selected }
        Source.DRAW -> remember(draft) { TurnRoute.planned("",draft) }
        Source.FILE -> imported
    }
    val preview = remember(path,reversed) { path?.forDirection(reversed) }
    val building = mode != Source.LIBRARY
    val fallback = if (mode == Source.FILE) "GPX 코스" else "직접 그린 코스"
    val title = when {
        building -> name.ifBlank { fallback }
        LocalCourses.owns(selected) -> local.find { it.id == selected }?.name ?: "나의 코스"
        else -> saved.find { it.id == selected }?.let { dateTime(it.startedAtMillis) } ?: "달렸던 코스"
    }
    val chosen = preview?.let {
        TurnPlan(if (reversed) TurnKind.REVERSE else TurnKind.FOLLOW,
            it.progress.last().roundToInt(),warn,selected,it.points.lastIndex)
    }
    val matchingGoal = if (!building && chosen != null && state.trainingDraft == null)
        RunGoal.kilometers(chosen.target / 1000.0) else null
    val canApply = !busy && path != null && if (building) local.size < LocalCourses.LIMIT else chosen?.valid() == true
    fun choose(id: String) {
        selected = id
        name = ""
        error = null
        map = false
        reversed = false
        alignGoal = false
        mode = Source.LIBRARY
    }
    fun remove(id: String) {
        busy = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    check(files.delete(id))
                    store.forget(id)
                }
                if (state.turnPlan?.source == id) actions.planTurn(null)
                revision++
                choose("")
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = "삭제할 수 없어요. 다시 시도하세요." }
            finally { busy = false }
        }
    }
    TrainingSheet("코스 따라 달리기",close,footer = {
        Button({
            if (building && path != null) {
                busy = true
                scope.launch {
                    try {
                        val id = withContext(Dispatchers.IO) { files.save(path,title) }
                        revision++
                        choose(id)
                        draft = emptyList()
                        imported = null
                        sections = emptyList()
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { error = "기기 저장 공간과 코스 수를 확인하세요." }
                    finally { busy = false }
                }
            } else if (chosen != null && chosen.valid()) {
                if (save) store.save(chosen,title)
                if(speak!=journal.prefs.coach().speakTurn) journal.prefs.edit().putString("coach.",journal.prefs.coach().copy(speakTurn=speak).encode()).apply()
                if (voice != state.voiceGuidance) actions.setVoiceGuidance(voice)
                if (vibrate != state.lapVibration) actions.setLapVibration(vibrate)
                if (alignGoal && matchingGoal != null) actions.setRunGoal(matchingGoal)
                actions.planTurn(chosen)
                close()
            }
        },Modifier.fillMaxWidth().heightIn(min=52.dp).testTag("course_apply"),enabled=canApply,
            colors=ButtonDefaults.buttonColors(containerColor=RunCoral,contentColor=Color.Black)) {
            Text(if (building) "이 기기에 코스 저장" else "이 코스로 달리기 준비",fontWeight=FontWeight.Bold)
        }
    }) {
        ValueRow("왕복 러닝","반환 알림 설정","course_return") { if (!busy) roundTrip() }
        if (state.turnPlan != null) ValueRow("자유 코스로 변경","코스 해제","course_clear") {
            actions.planTurn(null)
            close()
        }
        DestinationTabs(Source.entries.map { it.label },mode.ordinal,{
            if (!busy && mode.ordinal != it) {
                mode = Source.entries[it]
                error = null
                map = false
                name = ""
                reversed = false
            }
        },"course_source")
        if (busy || !building && selected.isNotEmpty() && path == null && error == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        error?.let { Text(it,Modifier.padding(vertical=8.dp),color=MaterialTheme.colorScheme.error) }
        if (mode == Source.LIBRARY && selected.isEmpty()) {
            Text("저장한 코스와 달렸던 야외 기록을 골라 보세요.",style=MaterialTheme.typography.bodyMedium,
                modifier=Modifier.padding(vertical=8.dp))
            if (saved.isEmpty() && local.isEmpty()) Text("직접 그리거나 GPX를 가져와 첫 코스를 만들어요.",color=RunmoniColors.Muted)
            else LazyColumn(Modifier.fillMaxWidth().heightIn(max=304.dp)) {
                items(local.size) { i ->
                    val item = local[i]
                    ValueRow(item.name,TurnPlan.km(item.meters.toDouble()),"course_local_$i") { choose(item.id) }
                }
                items(saved.size) { i ->
                    val record = saved[i]
                    val star = if (journal.prefs.getBoolean("savedCourse.${record.id}",false)) "★ " else ""
                    ValueRow(star + dateTime(record.startedAtMillis),TurnPlan.km(record.distanceMeters),"course_record_$i") {
                        choose(record.id)
                    }
                }
            }
        }
        if (mode == Source.DRAW) {
            val measured = remember(draft) { draft.zipWithNext { a,b -> TurnRoute.gap(a,b) }.sum() }
            ValueRow("내 위치 주변 보기",if (locating) "위치 확인 중" else "지도 이동","course_locate") {
                error=null
                if (center != null) recenter=MapRecenterRequest(center)
                else { locating=true; actions.locateExplore() }
            }
            Text("지도를 눌러 출발점부터 차례로 이어요. 도로와 무관한 직선 거리예요.",
                style=MaterialTheme.typography.bodyMedium)
            RouteTileMap(draft,emptyList(),Modifier.fillMaxWidth().height(284.dp).clip(RoundedCornerShape(18.dp)),
                fitRoute=false,interactiveMap=true,followCenter=center,recenterRequest=recenter,
                onRecenterApplied={ recenter=null },onWaypoint={ p ->
                    error = when {
                        !p.validForMap() -> "지도 범위 안에 지점을 찍어 주세요."
                        draft.size >= 300 -> "직접 찍는 지점은 300개까지 가능해요."
                        draft.isNotEmpty() && TurnRoute.gap(draft.last(),p) > 5000 -> "한 구간은 5 km 이내로 나눠 주세요."
                        draft.isNotEmpty() && TurnRoute.gap(draft.last(),p) < 3 -> "3 m 이상 떨어진 지점을 선택하세요."
                        measured + (draft.lastOrNull()?.let { TurnRoute.gap(it,p) } ?: 0.0) > 200000 -> "최대 200 km까지 그릴 수 있어요."
                        busy -> null
                        else -> { draft = draft + p; null }
                    }
                })
            if (draft.isNotEmpty()) ValueRow("${draft.size}개 · ${TurnPlan.km(measured)}","한 지점 취소","course_undo") {
                if (!busy) { draft=draft.dropLast(1); error=null }
            }
        }
        if (mode == Source.FILE) {
            ValueRow("GPX 가져오기","파일 선택","course_import") {
                if (!busy) try { picker.launch(arrayOf("*/*")) }
                catch (_: android.content.ActivityNotFoundException) { error="파일을 선택할 앱이 없어요." }
            }
            if (sections.size > 1) {
                Text("사용 가능한 ${sections.size}개 구간 중 하나를 선택하세요.", style = MaterialTheme.typography.titleMedium)
                SmallNote("중단되거나 가려진 구간은 이어 붙이지 않아요.")
                sections.forEachIndexed { index, path ->
                    ValueRow("${index + 1}구간 · ${distance(path.progress.last())} km",
                        if (imported === path) "선택됨" else "미리보기", "gpx_section_$index") {
                        if (!busy) imported = path
                    }
                }
            }
            Text("UTF-8 · 최대 2 MB · 12,000점 · 트랙 하나에서 최대 128구간 또는 경로 하나. 지점 간격은 최대 5 km예요.",
                style=MaterialTheme.typography.bodyMedium,color=RunmoniColors.Muted)
        }
        if (building) {
            Text("100 m~200 km · 좌표만 기기에 보관해요. 배경 지도에는 연결이 필요해요.",
                style=MaterialTheme.typography.bodySmall,color=RunmoniColors.Muted,modifier=Modifier.padding(vertical=8.dp))
            if (local.size >= LocalCourses.LIMIT) Text("코스가 40개예요. 내 코스에서 기존 항목을 삭제하세요.")
            if (preview != null) TextField(name,{ name=it.take(24) },Modifier.fillMaxWidth(),singleLine=true,
                label={ Text("코스 이름") },placeholder={ Text(fallback) })
        } else if (selected.isNotEmpty()) {
            ValueRow(title,"다른 코스 선택","course_change") { if (!busy) choose("") }
            if (preview != null && chosen?.valid() == false) Text("100 m~200 km 코스를 선택하세요.")
            if (preview != null) DestinationTabs(listOf("정방향","역방향"),if (reversed) 1 else 0,
                { reversed=it==1 },"course_direction")
        }
        if (preview != null) {
            Text(TurnPlan.km(preview.progress.last()),Modifier.padding(vertical=8.dp),
                style=MaterialTheme.typography.headlineMedium,fontFamily=RunNumberFont)
            if (mode != Source.DRAW) {
                if (map) key(preview) {
                    RouteTileMap(preview.points,emptyList(),Modifier.fillMaxWidth().height(284.dp).clip(RoundedCornerShape(18.dp)),true)
                } else CourseReplay(preview,state.profile.avatar)
                ValueRow("보기 방식",if (map) "미니미로 전환" else "지도에서 보기","course_map") { map=!map }
            }
            if (!building) {
                Text("흰색 출발점 35 m 안에서 시작하세요. 실제 통행 가능 여부를 직접 확인하세요.",
                    style=MaterialTheme.typography.bodyMedium)
                if (matchingGoal != null && state.plannedRunGoal != matchingGoal)
                    ToggleRow("러닝 목표도 맞추기",if (alignGoal) "${matchingGoal.label}로 설정" else "기존 러닝 목표 유지",alignGoal,{alignGoal=it})
                Text("코스 안내  ·  "+turnOutput(voice,speak,vibrate))
                ToggleRow("이탈·방향 알림","50 m 초과 이탈 또는 지속적인 역방향 이동",warn,{warn=it})
                ToggleRow("음성 안내","러닝 전체에 적용",voice,{voice=it})
                ToggleRow("반환 음성","왕복과 코스 안내에 적용",speak,{speak=it},voice)
                ToggleRow("진동","랩과 코스에 적용",vibrate,{vibrate=it})
                ToggleRow("홈과 위젯에 저장",store.favorite()?.let { "‘${store.alias()}’ 설정 교체" } ?: "저장 코스로 빠르게 준비",save,{save=it})
                if (store.favorite()?.source == selected) TextButton({store.save(null,"")}) { Text("홈과 위젯에서 해제") }
                Text("좌표는 오프라인에서도 보이며 자동 길찾기는 지원하지 않아요.",
                    style=MaterialTheme.typography.bodySmall,color=RunmoniColors.Muted)
            }
        }
        if (!building && LocalCourses.owns(selected)) TextButton({delete=true},enabled=!busy) { Text("기기에서 코스 삭제") }
    }
    if (delete) AlertDialog(onDismissRequest={delete=false},title={Text("코스를 삭제할까요?")},
        text={ Text("기기에 저장한 좌표와 연결된 코스 설정을 지워요. 실제 러닝 기록은 남아요.") },
        confirmButton={ TextButton({delete=false;remove(selected)}) { Text("삭제") } },
        dismissButton={ TextButton({delete=false}) { Text("취소") } })
}
