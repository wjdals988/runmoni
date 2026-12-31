package com.runmoni.app.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.runmoni.app.RunmoniApplication
import com.runmoni.app.data.*
import com.runmoni.app.domain.RunRecord
import kotlinx.coroutines.*

@Composable
internal fun DeviceTransfer(records: List<RunRecord>) {
    var opened by remember { mutableStateOf(false) }
    ValueRow("기기 변경 · 기록 옮기기", "암호화 파일", "device_transfer") { opened = true }
    if (!opened) return
    val context = LocalContext.current
    val repository = (context.applicationContext as? RunmoniApplication)?.runs ?: return
    val scope = rememberCoroutineScope()
    var exporting by remember { mutableStateOf(true) }
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var includeRoutes by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var preview by remember { mutableStateOf<TransferPreview?>(null) }
    val hidden by remember { repository.dao.hiddenIds() }.collectAsState(initial = emptyList())
    val ids = remember(records,hidden) { records.mapTo(mutableSetOf()) { it.id } + hidden }
    val archive = preview
    val fresh = remember(archive,ids) { archive?.fresh(ids).orEmpty() }
    val missing = remember(archive, records) { archive?.missingRoutes(records).orEmpty() }
    val supplemental = if (includeRoutes) missing else emptySet()
    val count = records.count { it.watchSource == null && it.activeDurationMillis > 0 }
    fun clearSecrets() {
        password = ""
        confirm = ""
    }
    fun perform(error: String, work: suspend () -> String) {
        busy = true
        status = ""
        scope.launch {
            try { status = work() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { status = error }
            finally { busy = false }
        }
    }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri: Uri? ->
        if (uri != null && password.length >= 12 && password == confirm && exporting) {
            val key = password.toCharArray()
            val routes = includeRoutes
            clearSecrets()
            perform("저장하지 못했어요. 공간과 기록 수를 확인하고 경로를 빼고 다시 시도하세요.") {
                withContext(Dispatchers.IO) {
                    try {
                        var remainingPoints = 300000
                        val snapshot = if (!routes) records else records.map { row ->
                            if (row.watchSource != null || row.indoor != null) row else {
                                if (row.routePending) require(repository.dao.pointCount(row.id) <= remainingPoints)
                                repository.hydrate(row).also { remainingPoints -= it.points.size; require(remainingPoints >= 0) }
                            }
                        }
                        val bytes = RunTransfer.encode(snapshot, TrainingJournal(context).prefs.all, routes)
                        try {
                            requireNotNull(context.contentResolver.openOutputStream(uri,"wt")).use { TransferCipher.write(it, bytes, key) }
                        } finally { bytes.fill(0) }
                        "러닝 ${count}건을 암호화했어요. 새 기기에서 이 파일과 비밀번호로 복원하세요."
                    } finally { key.fill(' ') }
                }
            }
        }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && password.length >= 12 && !exporting) {
            val key = password.toCharArray()
            clearSecrets()
            perform("파일 또는 비밀번호를 확인하세요. 현재 기록은 바뀌지 않았어요.") {
                preview = withContext(Dispatchers.IO) {
                    try {
                        val bytes = requireNotNull(context.contentResolver.openInputStream(uri)).use { TransferCipher.read(it,key) }
                        try { RunTransfer.decode(bytes,System.currentTimeMillis()) }
                        finally { bytes.fill(0) }
                    } finally { key.fill(' ') }
                }
                ""
            }
        }
    }
    TrainingSheet("기기 변경 · 기록 옮기기", { if (!busy) opened = false }, footer = {
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (status.isNotEmpty()) Text(status, Modifier.padding(vertical = 8.dp))
        Button({
            when {
                archive != null -> perform("복원하지 못했어요. 운동을 마친 뒤 파일을 다시 확인하세요.") {
                    val n = repository.restoreArchive(context,archive,fresh.map { it.run.id }.toSet(),includeRoutes, supplemental)
                    preview = null
                    includeRoutes = false
                    if (supplemental.isEmpty()) "기록 ${n}건을 추가했어요. 기존 기록은 유지했어요."
                    else "새 운동 ${n}건 · 기존 운동에 경로 ${supplemental.size}건을 추가했어요."
                }
                exporting -> create.launch("runmoni.rmove")
                else -> open.launch(arrayOf("*/*"))
            }
        }, Modifier.fillMaxWidth().heightIn(min = 56.dp),
            enabled = !busy && if (archive != null) fresh.isNotEmpty() || supplemental.isNotEmpty()
            else password.length >= 12 && (!exporting || password == confirm && count > 0)) {
            Text(when {
                archive != null && supplemental.isNotEmpty() -> "운동 ${fresh.size}건 복원 · 경로 ${supplemental.size}건 추가"
                archive != null -> "${fresh.size}건 복원"
                exporting -> "저장 위치 선택"
                else -> "파일 열고 미리보기"
            })
        }
    }) {
        DestinationTabs(listOf("내보내기","복원"), if (exporting) 0 else 1, {
            if (!busy) {
                exporting = it == 0
                clearSecrets()
                includeRoutes = false
                preview = null
                status = ""
            }
        }, "device_transfer_mode")
        Spacer(Modifier.height(14.dp))
        if (archive != null) {
            Text("복원 전 확인",style = MaterialTheme.typography.titleLarge)
            SmallNote("파일 ${archive.rows.size}건 중 ${archive.rows.size - fresh.size}건 중복 · 같은 기록은 덮어쓰지 않아요.")
            Text("${fresh.size}회 · ${distance(fresh.sumOf { it.run.distanceMeters })} km",style = MaterialTheme.typography.headlineMedium)
            SmallNote("세트 기록 ${fresh.count { it.steps.isNotEmpty() }}건 · 사용한 신발 ${fresh.map { it.shoe }.filter { it > 0 }.distinct().size}켤레")
            fresh.take(3).forEach { Text("${dateTime(it.run.startedAtMillis)} · ${duration(it.run.activeDurationMillis)}") }
            if (fresh.any { it.points.isNotEmpty() } || missing.isNotEmpty()) {
                ToggleRow("GPS 경로 복원", "위치 정보는 이 기기에만 저장해요.", includeRoutes, { includeRoutes = it }, !busy)
                if (missing.isNotEmpty()) SmallNote("경로 없이 옮겼던 운동 ${missing.size}건에 GPS만 추가할 수 있어요. 거리·시간과 합계는 유지돼요.")
            }
            SmallNote("이미 운동이나 신발이 있으면 가져온 신발은 보관함에서 확인하세요. 복원 기록에는 포인트를 지급하지 않아요.")
        } else {
            if (exporting) {
                Text("옮길 수 있는 러닝 ${count}건",style = MaterialTheme.typography.titleLarge)
                SmallNote("야외·실내 시간과 거리, 구간, 수동 랩, 세트 기록과 러닝화를 옮겨요. 워치와 합계에서 제외한 원본, 메모, 생체 정보, 계정, 포인트, 코디는 제외해요.")
                ToggleRow("GPS 경로 포함", "집과 직장 등 민감한 위치가 담길 수 있어요.", includeRoutes, { includeRoutes = it }, !busy)
            }
            SmallNote(if (exporting) "12자 이상으로 설정하세요. 잊어버리면 복구할 수 없어요. 파일과 비밀번호는 따로 보관하세요."
                else "이전 기기에서 설정한 비밀번호를 입력하고 .rmove 파일을 선택하세요. CSV와 Google 요약은 복원할 수 없어요.")
            TextField(password, { password = it.take(128) }, Modifier.fillMaxWidth().padding(top = 12.dp),
                enabled = !busy, singleLine = true, label = { Text("파일 비밀번호") },
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            if (exporting) TextField(confirm, { confirm = it.take(128) }, Modifier.fillMaxWidth().padding(top = 8.dp),
                enabled = !busy, singleLine = true, label = { Text("비밀번호 확인") },
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            SmallNote("최대 5,000건 · GPS 지점 30만 개 · 16MB")
        }
    }
}
