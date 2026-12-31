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
internal fun CrewChallenge(state: AppState, onDraft: (String) -> Unit, close: () -> Unit,
                           delivery: ChatDelivery? = null) {
    val room = state.openedRoomId
    val zone = ZoneId.systemDefault()
    val month = YearMonth.now(zone)
    val party = state.parties.firstOrNull { "party:${it.id}" == room && (it.joined || it.isOrganizer) && !it.cancelled }
    var archive by remember(room, month, zone) { mutableStateOf<List<ChatMessage>?>(null) }
    var loading by remember(room, month, zone) { mutableStateOf(delivery != null) }
    LaunchedEffect(delivery, room, month, zone) {
        archive = delivery?.challengePosts(room, state.communityUid, state.communityBackend,
            month.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli(),
            month.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli())
        loading = false
    }
    val summaries = remember(archive, state.messages) { (archive.orEmpty() + state.messages).distinctBy { it.id } }
    val aliases = remember(state.records, room, month, zone) {
        CrewMileage.aliases(room, state.records.filter { CrewMileage.month(it.finishedAtMillis,zone) == month })
    }
    val active = remember(summaries, room, month, zone, aliases) { CrewMileage.active(summaries, room, month, zone, aliases) }
    val total = remember(active) { CrewMileage.meters(active) }
    val removable = active.values.filter { CrewMileage.withdraw(it) != null }.reversed()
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
                Text(when {
                    loading -> "이번 달 인증을 확인하고 있어요."
                    archive == null -> "월간 합계를 확인하지 못해 최근 대화 속 인증만 표시해요."
                    else -> "${month.monthValue}월에 공유한 인증 · 중복 제외"
                }, color = RunmoniColors.Muted, style = MaterialTheme.typography.bodySmall)
                Text("인증할 기록을 선택하면 거리·시간과 중복 확인 번호가 입력돼요. 위치는 포함하지 않아요.",
                    style=MaterialTheme.typography.bodyMedium)
            }
            if (joined && removable.isNotEmpty()) {
                item {
                    Text("내 인증", style = MaterialTheme.typography.titleMedium)
                    Text("합계 제외 메시지를 보내면 챌린지에서 빠져요. 이전 대화는 그대로 남아요.",
                        style = MaterialTheme.typography.bodySmall, color = RunmoniColors.Muted)
                }
                items(removable, key = { "withdraw:${it.id}" }) { post ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(dateTime(post.createdAtMillis) + " · " + post.body.substringAfter(" · ").substringBefore(" · "),
                            Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = { CrewMileage.withdraw(post)?.let { onDraft(it); close() } },
                            enabled = !state.busy && !loading) { Text("합계 제외") }
                    }
                }
                item { Text("인증할 기록", style = MaterialTheme.typography.titleMedium) }
            }
            if (!joined) item { Text("참가한 멤버가 기록을 제출할 수 있어요.") }
            else if (options.isEmpty()) item { Text("제출할 수 있는 이번 달 러닝이 없어요.") }
            else items(options,key = { it.first.id }) { (record,body) ->
                val submitted = CrewMileage.tag(body)?.let { it in active } == true
                TextButton({ onDraft(body); close() },enabled = !submitted && !state.busy && !loading,modifier = Modifier.fillMaxWidth()) {
                    Text(dateTime(record.startedAtMillis)+" · ${distance(record.distanceMeters)} km · ${duration(record.activeDurationMillis)}" +
                        if (submitted) " · 제출됨" else "")
                }
            }
        } }, confirmButton = { TextButton(close) { Text("닫기") } })
}
