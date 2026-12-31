package com.runmoni.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.runmoni.app.RunmoniApplication
import com.runmoni.app.domain.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun OverlapReview(peers: List<RunRecord>, incoming: String, meters: Double, millis: Long,
    incomingWatch: Boolean, close: () -> Unit, beforeMeters: Double? = null, onDecision: (OverlapDecision) -> Unit) {
    val peer = peers.first()
    val multiple = peers.size > 1
    val other = if (peer.watchSource != null) "워치" else peer.indoor?.source?.label ?: "야외"
    val canReplace = !multiple && (peer.watchSource != null || peer.indoor != null)
    var selection by remember(peers, meters, millis) { mutableStateOf<OverlapChoice?>(null) }
    TrainingSheet("기록 확인", close, footer = {
        Button({
            val choice = selection ?: return@Button
            onDecision(OverlapDecision(peer.id, peer.startedAtMillis, peer.finishedAtMillis, peer.activeDurationMillis,
                peer.distanceMeters, choice, peers.drop(1).map { it.id }.toSet()))
        }, Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = selection != null) {
            Text(if (selection == OverlapChoice.SEPARATE) "별도 기록으로 추가" else "선택한 기록 적용")
        }
    }) {
        Text("같은 운동인가요?", style = MaterialTheme.typography.headlineSmall)
        SmallNote(if (multiple) "기록 ${peers.size}건과 시간이 겹쳐요. 다른 운동일 때만 추가하세요."
            else "${dateTime(peer.startedAtMillis)}에 시작한 기록과 시간이 겹쳐요.")
        Spacer(Modifier.height(18.dp))
        if (multiple) peers.forEach {
            Text("${dateTime(it.startedAtMillis)} · ${duration(it.activeDurationMillis)} · ${distance(it.distanceMeters)} km")
        } else {
            CompareLine("비교 항목", other, incoming)
            CompareLine("거리", kmOrNone(peer.distanceMeters), kmOrNone(meters))
            CompareLine("시간", duration(peer.activeDurationMillis), duration(millis))
            CompareLine("기준", if (peer.watchSource != null) "전체 경과" else "운동 시간",
                if (incomingWatch) "전체 경과" else "운동 시간")
        }
        Spacer(Modifier.height(16.dp))
        if (beforeMeters != null) SmallNote("수정 전 합계  ${peers.size + 1}회 · ${kmOrNone(beforeMeters)}")
        Text("남길 기록", style = MaterialTheme.typography.titleLarge)
        Column(Modifier.selectableGroup()) {
            val choices = buildList {
                if (canReplace) add(OverlapChoice.KEEP_INCOMING to "$incoming 값으로 한 건만 기록")
                if (!multiple) add(OverlapChoice.KEEP_EXISTING to "$other 기록 유지")
                add(OverlapChoice.SEPARATE to "서로 다른 운동이에요")
            }
            choices.forEach { (choice, label) ->
                Row(Modifier.fillMaxWidth().heightIn(min = 58.dp).selectable(selection == choice,
                    role = Role.RadioButton, onClick = { selection = choice }), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selection == choice, null)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(label,style = MaterialTheme.typography.titleMedium)
                        SmallNote(if (choice == OverlapChoice.SEPARATE) "각각 합산해요." else "다른 값은 결과에서 다시 분리할 수 있어요.")
                    }
                }
                HorizontalDivider()
            }
        }
        val total = when (selection) {
            OverlapChoice.KEEP_INCOMING -> meters
            OverlapChoice.KEEP_EXISTING -> peer.distanceMeters
            OverlapChoice.SEPARATE -> peers.sumOf { it.distanceMeters } + meters
            null -> null
        }
        if (total != null) Surface(Modifier.padding(top = 14.dp), shape = RunmoniShapes.Surface, color = RunmoniColors.Chalk) {
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("저장 후 합계")
                Text("${if (selection == OverlapChoice.SEPARATE) peers.size+1 else 1}회 · ${kmOrNone(total)}",
                    style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

private fun kmOrNone(value: Double) = if (value > 0) "${distance(value)} km" else "거리 없음"

@Composable
private fun CompareLine(label: String, first: String, second: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 11.dp)) {
        Text(label, Modifier.weight(1f), color = RunmoniColors.Muted)
        Text(first, Modifier.weight(1f), textAlign = TextAlign.End)
        Text(second, Modifier.weight(1f), textAlign = TextAlign.End, style = MaterialTheme.typography.titleMedium)
    }
    HorizontalDivider()
}

@Composable
internal fun MergedOriginals(id: String) {
    val repository = (LocalContext.current.applicationContext as? RunmoniApplication)?.runs ?: return
    val rows by remember(id) { repository.dao.alternatives(id) }.collectAsState(initial = emptyList())
    if (rows.isEmpty()) return
    val scope = rememberCoroutineScope()
    var review by remember(id) { mutableStateOf(false) }
    var error by remember(id) { mutableStateOf(false) }
    ValueRow("합계에서 제외한 기록", "${rows.size}건", "merged_originals") { review = true }
    if (review) TrainingSheet("보관한 원본", { review = false }, footer = {
        Button({
            scope.launch {
                try { repository.separate(id); review = false }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { error = true }
            }
        }, Modifier.fillMaxWidth()) { Text("모두 별도 운동으로 분리") }
    }) {
        rows.forEach { row ->
            Text(if (row.watchSource != null) "워치 · 전체 경과" else "실내 · 운동 시간")
            SmallNote("${dateTime(row.startedAtMillis)} · ${duration(row.activeDurationMillis)} · ${kmOrNone(row.distanceMeters)}")
        }
        Text("분리하면 원본도 합계에 포함돼요. 현재 기록을 삭제해도 원본은 다시 표시돼요.")
        if (error) Text("원본을 분리하지 못했어요.", color = MaterialTheme.colorScheme.error)
    }
}
