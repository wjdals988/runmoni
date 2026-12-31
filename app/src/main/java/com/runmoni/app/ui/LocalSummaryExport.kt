package com.runmoni.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.runmoni.app.domain.RunRecord
import kotlinx.coroutines.*
import java.time.Instant
import java.time.ZoneId

/** Explicit allowlist. No route, account, note, identifiers or external health data. */
internal fun summaryRows(records: List<RunRecord>,zone: ZoneId) = records.asSequence()
    .filter { it.watchSource == null && it.finishedAtMillis > it.startedAtMillis && it.activeDurationMillis > 0 }
    .map {
        val date = Instant.ofEpochMilli(it.startedAtMillis).atZone(zone).toLocalDate()
        val kind = if (it.indoor != null) "indoor" else "outdoor"
        val meters = it.distanceMeters.takeIf { d -> d.isFinite() && d > 0 }?.toString().orEmpty()
        "$date,$kind,${it.activeDurationMillis/1000},$meters"
    }.toList()

@Composable
internal fun LocalSummaryExport(records: List<RunRecord>) {
    var preview by remember { mutableStateOf<List<String>?>(null) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    val current by rememberUpdatedState(records)
    var reviewed by remember { mutableStateOf<List<RunRecord>?>(null) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        val rows = preview
        preview = null
        if (uri != null && rows != null && reviewed == current) {
            busy = true
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        checkNotNull(resolver.openOutputStream(uri,"wt")).bufferedWriter().use { out ->
                            out.appendLine("date,environment,seconds,meters")
                            rows.forEach { out.appendLine(it) }
                        }
                    }
                    message = "운동 요약 ${rows.size}건을 저장했어요."
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { message = "파일을 저장하지 못했어요. 저장 위치를 확인해 주세요." }
                finally { busy = false }
            }
        } else if (uri != null) message = "기록이 달라졌어요. 다시 확인해 주세요."
        reviewed = null
    }
    TextButton({
        reviewed = records
        preview = summaryRows(records,ZoneId.systemDefault())
    },enabled = !busy && records.any { it.watchSource == null }) { Text("이 기기의 러닝 요약 내보내기") }
    if (message.isNotBlank()) Text(message)
    preview?.let { rows ->
        AlertDialog(onDismissRequest = { preview = null }, title = { Text("요약 ${rows.size}건 · CSV") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("날짜, 실내·야외, 시간(초), 거리(m)만 저장해요. 경로와 메모, 워치 기록은 제외해요.")
                rows.take(3).forEach { Text(it,style = MaterialTheme.typography.bodySmall) }
                Text("선택한 저장 위치에 암호화되지 않은 파일로 저장돼요. 앱 복원용 파일이 아니에요.")
            } },
            confirmButton = { TextButton({ export.launch("runmoni.csv") },enabled = rows.isNotEmpty()) { Text("저장 위치 선택") } },
            dismissButton = { TextButton({ preview = null }) { Text("취소") } })
    }
}
