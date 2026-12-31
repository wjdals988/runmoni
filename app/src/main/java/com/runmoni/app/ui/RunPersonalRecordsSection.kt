package com.runmoni.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.Brush
import com.runmoni.app.domain.continuousTiming
import com.runmoni.app.domain.RunPersonalRecords
import com.runmoni.app.domain.RunRecord
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun RunPersonalRecordsSection(records: List<RunRecord>, throughMillis: Long, zone: ZoneId, cached: Boolean,
    onRecord: (RunRecord) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().testTag("history_personal_records")) {
        TextButton(onClick = { expanded = !expanded }, shape = RunmoniShapes.Action,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("history_personal_toggle")
                .semantics { stateDescription = if (expanded) "펼쳐짐" else "접힘" },
            contentPadding = PaddingValues(vertical = 8.dp)) {
            Text("개인 기록 · 전체 기간", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, Modifier.size(24.dp))
        }
        if (expanded) {
            var personal by remember(records, throughMillis) { mutableStateOf<RunPersonalRecords?>(null) }
            LaunchedEffect(records, throughMillis) {
                personal = withContext(Dispatchers.Default) { RunPersonalRecords.from(records, throughMillis) }
            }
            val result = personal
            Text(if (cached) "마지막으로 불러온 전체 기록 기준" else "야외 기록은 중단·수동 입력·워치 가져오기를 제외해요. 5km와 10km는 정지 없이 달린 첫 구간 기준이에요.",
                style = MaterialTheme.typography.bodySmall, color = RunmoniColors.Muted,
                modifier = Modifier.padding(bottom = 8.dp).testTag("history_personal_scope"))
            if (result == null) {
                Text("개인 기록을 확인하는 중…", style = MaterialTheme.typography.bodyMedium,
                    color = RunmoniColors.Muted, modifier = Modifier.padding(vertical = 16.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite })
            } else Surface(shape = RunmoniShapes.Surface, color = RunmoniColors.Paper) {
                Column(Modifier.fillMaxWidth().testTag("history_personal_marks")) {
                    PersonalRecordRow("최장 거리", result.longest, result.longest?.let { "${distance(it.distanceMeters)} km" },
                        result.longest?.let { markDate(it, zone) }, "완료한 러닝 기록이 필요해요.", "history_personal_longest", onRecord)
                    HorizontalDivider(color = RunmoniColors.Line)
                    val quickest = result.quickestKilometer
                    PersonalRecordRow("가장 빠른 1km", quickest?.record, quickest?.let { "${formatResultPace(it.paceSeconds)} /km" },
                        quickest?.let { "${markDate(it.record, zone)} · ${it.kilometer - 1}–${it.kilometer} km" },
                        "측정된 1km 구간이 없어요.", "history_personal_quickest", onRecord)
                    RaceLedger(records, result, throughMillis, zone, onRecord)
                    val indoor = records.filter { it.indoor != null && it.watchSource == null && it.finishedAtMillis in 1..throughMillis && it.activeDurationMillis > 0 }
                    indoor.maxByOrNull { it.activeDurationMillis }?.let { best ->
                        HorizontalDivider(color = RunmoniColors.Line)
                        PersonalRecordRow("실내 최장 시간", best, duration(best.activeDurationMillis),
                            "누적 ${duration(indoor.sumOf { it.activeDurationMillis })} · ${indoor.size}회", "", "personal_indoor", onRecord)
                    }
                }
            }
        }
    }
}

@Composable
private fun PersonalRecordRow(title: String, record: RunRecord?, value: String?, detail: String?, absent: String,
    tag: String, onRecord: (RunRecord) -> Unit) {
    if (record == null || value == null) {
        Column(Modifier.fillMaxWidth().padding(16.dp).testTag("${tag}_empty"),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
            Text(absent, style = MaterialTheme.typography.bodyMedium, color = RunmoniColors.Muted)
        }
        return
    }
    Surface(onClick = { onRecord(record) }, color = RunmoniColors.Paper,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag(tag)) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
            val text: @Composable (Modifier) -> Unit = { modifier ->
                Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title, style = MaterialTheme.typography.titleSmall)
                    if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = RunmoniColors.Muted)
                }
            }
            val valueText: @Composable () -> Unit = {
                Text(value, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
                    color = RunmoniColors.Ink)
            }
            val arrow: @Composable () -> Unit = {
                Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.size(20.dp), tint = RunmoniColors.Primary)
            }
            if (maxWidth < 255.dp || LocalDensity.current.fontScale >= 1.3f) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    text(Modifier.fillMaxWidth())
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { valueText() }
                        arrow()
                    }
                }
            } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                text(Modifier.weight(1f))
                valueText()
                arrow()
            }
        }
    }
}

private val MarkDate = DateTimeFormatter.ofPattern("yyyy. M. d.")

private fun markDate(record: RunRecord, zone: ZoneId) = Instant.ofEpochMilli(record.startedAtMillis).atZone(zone).format(MarkDate)

@Composable
private fun RaceLedger(records: List<RunRecord>, result: RunPersonalRecords, through: Long, zone: ZoneId,
    onRecord: (RunRecord) -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val km = if (tab == 0) 5 else 10
    val best = result.races[km]
    val candidates = remember(records,km,through) {
        records.filter { it.distanceMeters >= km * 1000 && it.finishedAtMillis in 1..through }
            .sortedByDescending { it.startedAtMillis }
    }
    if (records.none { it.distanceMeters>=5000 }) return
    val counts = remember(records) { records.groupingBy { it.id }.eachCount() }
    var limit by remember(tab) { mutableIntStateOf(4) }
    Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        DestinationTabs(listOf("5 km","10 km"),tab,{ tab=it },"race_distance")
        if (best != null) {
            val avatar = best.record.finishLook
            Row(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(Color(0xFF181A23),Color(0xFF4D3443))),
                RunmoniShapes.Surface).testTag("personal_${km}km").clickable { onRecord(best.record) }.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("$km km 최고 기록", color=Color(0xFFFFB598))
                    Text(duration(best.durationMillis),color=Color.White,fontFamily=RunNumberFont,fontSize=42.sp,lineHeight=50.sp)
                    Text(dateTime(best.record.startedAtMillis), color=Color.White)
                }
                if (avatar != null && LocalDensity.current.fontScale <= 1.2f)
                    AvatarMini(avatar,Modifier.size(61.dp,92.dp), decorative=true)
            }
        }
        Text("기록 판정", style=MaterialTheme.typography.titleMedium)
        if (candidates.isEmpty()) Text("아직 ${km}km를 달린 기록이 없어요.")
        candidates.take(limit).forEach { record ->
            val mark = remember(record, through, km) {
                RunPersonalRecords.from(listOf(record), through).races[km]?.durationMillis
            }
            val reason = when {
                record.id == best?.record?.id -> "최고 기록"
                record.id.startsWith("restored-") -> "비교 제외 · 복원한 기록"
                record.watchSource!=null -> "비교 제외 · 워치"
                record.indoor!=null -> "비교 제외 · 실내"
                record.interrupted -> "비교 제외 · 중단 후 복구"
                record.timingEvidence=="paused" -> "비교 제외 · 일시정지"
                record.timingEvidence=="gap" -> "비교 제외 · 측정 단절"
                !record.continuousTiming() -> "연속 측정 확인 불가"
                counts[record.id] != 1 -> "비교 제외 · 중복 기록"
                mark == null -> "구간 기록 확인 불가"
                else -> "비교 가능"
            }
            val stamp = Instant.ofEpochMilli(record.startedAtMillis).atZone(zone)
                .format(DateTimeFormatter.ofPattern("yyyy. M. d. HH:mm"))
            Column(Modifier.fillMaxWidth().clickable { onRecord(record) }.heightIn(min = 56.dp)
                .padding(vertical = 8.dp).testTag("race_reason_${record.id}")) {
                Text("$stamp · ${distance(record.distanceMeters)} km", style = MaterialTheme.typography.titleSmall)
                Text(if (mark != null && counts[record.id] == 1) "첫 ${km}km ${duration(mark)} · $reason" else reason,
                    style = MaterialTheme.typography.bodyMedium, color = RunmoniColors.Muted)
            }
            HorizontalDivider(color = RunmoniColors.Line)
        }
        if (candidates.size > limit) TextButton({limit+=10}) { Text("이전 판정 보기") }
    }
}
