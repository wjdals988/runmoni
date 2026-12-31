package com.runmoni.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.runmoni.app.domain.*
import java.time.YearMonth
import java.time.ZoneId

@Composable
internal fun CrewUniform(crew: Crew, avatar: AvatarStyle, actions: AppActions) {
    val set = remember(crew.id) {
        val kits = listOf(RunningSet.CLUB, RunningSet.RACE, RunningSet.BOLT, RunningSet.NIGHT, RunningSet.TRAIL)
        kits[Math.floorMod(crew.id.hashCode(),kits.size)]
    }
    var preview by remember(crew.id) { mutableStateOf(false) }
    TextButton({ preview = true }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text("크루 유니폼 · ${set.label} 입어 보기")
    }
    if (preview) AlertDialog(onDismissRequest = { preview = false }, title = { Text(crew.name) }, text = {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            MiniMi(avatar.copy(costume = set.costume), Modifier.fillMaxWidth().height(200.dp),
                description = set.label, running = rememberPageAnimationsEnabled())
            Text("멤버에게 같은 세트를 추천해요. 내 모자와 고글은 그대로 유지해요.")
        }
    },confirmButton = { TextButton({ actions.equipOutfit(set.costume,avatar.runningHeadwear.id,avatar.goggles.id); preview=false }) { Text("착용하기") } },
        dismissButton = { TextButton({ preview=false }) { Text("닫기") } })
}

@Composable
internal fun CrewChallenge(state: AppState, onDraft: (String) -> Unit, close: () -> Unit) {
    val room = state.openedRoomId
    val zone = ZoneId.systemDefault()
    val month = YearMonth.now(zone)
    val party = state.parties.firstOrNull { "party:${it.id}" == room && (it.joined || it.isOrganizer) && !it.cancelled }
    val total = remember(state.messages,room,month) { CrewMileage.total(state.messages,room,month,zone) }
    val options = state.records.mapNotNull { record ->
        if (CrewMileage.month(record.finishedAtMillis,zone) != month || party != null &&
            record.startedAtMillis !in (party.startsAtMillis-3600000)..(party.startsAtMillis+86400000)) return@mapNotNull null
        CrewMileage.message(room,record)?.let { record to it }
    }
    val joined = party != null || state.crews.any { "crew:${it.id}" == room && it.joined }
    AlertDialog(onDismissRequest = close,title = { Text(if (party != null) "파티 러닝 인증" else "${month.monthValue}월 크루 챌린지") },
        text = { LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Text("${distance(total.toDouble())} / 500 km", style=MaterialTheme.typography.headlineMedium)
                LinearProgressIndicator(progress = { (total / 500000f).coerceIn(0f,1f) },
                    modifier = Modifier.fillMaxWidth().padding(vertical=12.dp), color=RunmoniColors.Coral)
                Text("불러온 이번 달 대화 속 인증 합계예요. 기록을 선택하면 거리·시간과 중복 확인 번호가 입력돼요. 보내기 전 내용을 확인하세요. 위치는 포함하지 않아요.",
                    style=MaterialTheme.typography.bodyMedium)
            }
            if (!joined) item { Text("참가한 멤버가 기록을 제출할 수 있어요.") }
            else if (options.isEmpty()) item { Text("제출할 수 있는 이번 달 러닝이 없어요.") }
            else items(options,key = { it.first.id }) { (record,body) ->
                val submitted = state.messages.any { it.roomId == room && it.body == body }
                TextButton({ onDraft(body); close() },enabled = !submitted && !state.busy,modifier = Modifier.fillMaxWidth()) {
                    Text(dateTime(record.startedAtMillis)+" · ${distance(record.distanceMeters)} km · ${duration(record.activeDurationMillis)}" +
                        if (submitted) " · 제출됨" else "")
                }
            }
        } }, confirmButton = { TextButton(close) { Text("닫기") } })
}
