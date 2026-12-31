package com.runmoni.app.ui

import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Watch
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.runmoni.app.RunmoniApplication
import com.runmoni.app.data.HealthRuns
import com.runmoni.app.domain.RunRecord
import com.runmoni.app.domain.WatchWorkout
import com.runmoni.app.domain.OverlapDecision
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun WatchImportEntry(records: List<RunRecord>) {
    var open by remember { mutableStateOf(false) }
    DestinationRow("워치 운동 가져오기", "Health Connect · 기기에만 저장", Icons.Outlined.Watch, { open = true })
    if (!open) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val permissions = arrayOf("android.permission.health.READ_EXERCISE","android.permission.health.READ_DISTANCE")
    var workouts by remember { mutableStateOf<List<WatchWorkout>?>(null) }
    var selection by remember { mutableStateOf(setOf<String>()) }
    var loading by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    val supported = Build.VERSION.SDK_INT >= 34
    fun granted() = permissions.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
    fun read() {
        if (Build.VERSION.SDK_INT < 34 || loading) return
        if (!granted()) { status = "운동과 거리 읽기 권한이 필요해요. 설정의 Health Connect에서 확인해 주세요."; return }
        loading = true
        status = ""
        scope.launch {
            try {
                workouts = HealthRuns.recent(context)
                if (workouts.isNullOrEmpty()) status = "최근 30일 동안 가져올 러닝이 없어요."
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { status = "Health Connect를 열 수 없어요. 연결과 권한을 확인하고 다시 시도해 주세요." }
            finally { loading = false }
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { read() }
    val repo = (context.applicationContext as? RunmoniApplication)?.runs ?: return
    val hidden by remember { repo.dao.hiddenIds() }.collectAsState(initial = emptyList())
    val duplicates = remember(records,hidden) { records.mapTo(mutableSetOf()) { it.id } + hidden }
    val chosen = workouts.orEmpty().filter { it.id in selection && it.id !in duplicates }
    var decisions by remember { mutableStateOf(emptyMap<String,OverlapDecision>()) }
    var review by remember { mutableStateOf<WatchWorkout?>(null) }
    fun matches(row: WatchWorkout) = records.filter { row.overlaps(it.startedAtMillis,it.finishedAtMillis) }
    AlertDialog(onDismissRequest = { if (!loading) open = false },
        title = { Text("워치 운동 가져오기") },
        text = { LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Text(if (!supported) "Android 14 이상에서 Health Connect에 연결한 운동을 가져올 수 있어요."
                    else "최근 30일의 러닝 최대 30건을 확인해요. 선택한 운동의 경과 시간과 거리만 저장해요. 경로와 심박수는 요청하지 않아요. 시간이 겹치는 운동은 값을 비교하고 선택하세요.")
            }
            if (loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            if (status.isNotEmpty()) item { Text(status,color = RunmoniColors.Coral) }
            items(workouts.orEmpty(),key = { it.id }) { row ->
                val duplicate = row.id in duplicates || chosen.any { it != row && it.overlaps(row.start,row.finish) }
                val checked = !duplicate && row.id in selection
                val overlap = matches(row).isNotEmpty()
                Surface(onClick = {
                    if (checked) {
                        selection = selection - row.id
                        decisions = decisions - row.id
                    } else if (overlap) review = row else selection = selection + row.id
                },
                    enabled = !duplicate && !loading,shape = RunmoniShapes.Surface,color = RunmoniColors.Chalk) {
                    Row(Modifier.fillMaxWidth().padding(12.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(dateTime(row.start),style = MaterialTheme.typography.titleSmall)
                            Text((if (row.treadmill) "실내" else "야외") + " · " + duration(row.elapsed) +
                                (row.meters?.let { " · " + distance(it) + " km" } ?: " · 시간만 기록"))
                            when {
                                row.id in duplicates -> Text("이미 가져온 기록",color = RunmoniColors.Muted)
                                duplicate -> Text("선택한 운동과 겹쳐요 · 따로 가져오기",color = RunmoniColors.Muted)
                                overlap -> Text(if (checked) "비교 완료" else "겹치는 운동 비교",color = RunmoniColors.Coral)
                            }
                        }
                        Checkbox(checked,null,enabled = !duplicate)
                    }
                }
            }
        } },
        confirmButton = {
            if (supported && workouts.isNullOrEmpty()) TextButton({
                if (granted()) read() else permission.launch(permissions)
            },enabled = !loading) { Text("운동 불러오기") }
            else if (supported) TextButton({
                loading = true
                scope.launch {
                    try {
                        check(granted())
                        val count = repo.importWatch(chosen, decisions)
                        decisions = emptyMap()
                        selection = emptySet()
                        status = if (count == chosen.size) "${count}건 처리했어요." else "${count}건 처리 · 바뀐 기록은 다시 확인하세요."
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { status = "권한과 기기 저장 공간을 확인하고 다시 시도해 주세요." }
                    finally { loading = false }
                }
            },enabled = chosen.isNotEmpty() && !loading) { Text("${chosen.size}건 가져오기") }
        }, dismissButton = { TextButton({ open = false },enabled = !loading) { Text("닫기") } })
    review?.let { row ->
        val peers = matches(row)
        if (peers.isEmpty()) LaunchedEffect(row) { review = null }
        else OverlapReview(peers, "워치", row.meters ?: 0.0, row.elapsed, true, { review = null }) {
            decisions = decisions + (row.id to it)
            selection = selection + row.id
            review = null
        }
    }
}
