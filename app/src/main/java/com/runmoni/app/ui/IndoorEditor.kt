package com.runmoni.app.ui

import android.Manifest
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Rect
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.runmoni.app.data.TreadmillReader
import com.runmoni.app.domain.*
import kotlinx.coroutines.*
import java.io.File
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.UUID

private data class Scan(val picture: Bitmap, val result: Treadmill.Reading, val taken: Long?,
    val regions: Map<String, Rect>, val rawTime: String? = null)

@Composable
internal fun IndoorEditor(timer: IndoorTimer?, photo: Boolean, busy: Boolean, error: Boolean,
    close: () -> Unit, save: (IndoorCommand.Save) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val id = rememberSaveable { timer?.id ?: UUID.randomUUID().toString() }
    val originalFinish = rememberSaveable { System.currentTimeMillis() }
    val originalTime = rememberSaveable { timer?.let { Treadmill.time(it.accumulated/1000) }.orEmpty() }
    var finish by rememberSaveable { mutableLongStateOf(originalFinish) }
    var rawTime by rememberSaveable { mutableStateOf(originalTime) }
    var distance by rememberSaveable { mutableStateOf("") }
    var miles by rememberSaveable { mutableStateOf(false) }
    var confirmUnit by rememberSaveable { mutableStateOf(false) }
    var review by remember { mutableStateOf<Scan?>(null) }
    var kcal by rememberSaveable { mutableStateOf("") }
    var heart by rememberSaveable { mutableStateOf("") }
    var incline by rememberSaveable { mutableStateOf("") }
    var extra by rememberSaveable { mutableStateOf(false) }
    var accepted by remember { mutableStateOf<Scan?>(null) }
    val picture = accepted?.picture
    var zoom by remember { mutableStateOf(false) }
    var recognized by rememberSaveable { mutableStateOf(false) }
    var reading by remember { mutableStateOf(false) }
    var message by rememberSaveable { mutableStateOf("") }
    var pending by rememberSaveable { mutableStateOf("") }
    var dateSet by rememberSaveable { mutableStateOf(false) }
    var discard by remember { mutableStateOf(false) }
    val folder = File(context.cacheDir,"exports")
    val zone = ZoneId.systemDefault()
    val date = Instant.ofEpochMilli(finish).atZone(zone)
    val numeric = rawTime.trim()
    val normalized = if (numeric.length in 3..6 && numeric.all(Char::isDigit)) {
        val digits = numeric.padStart(6,'0')
        digits.chunked(2).joinToString(":")
    } else numeric
    val millis = (Treadmill.seconds(normalized) ?: 0L)*1000
    val meters = if (distance.isBlank()) 0.0 else (distance.toDoubleOrNull() ?: -1.0) * if (miles) 1609.344 else 1000.0
    val metrics = IndoorMetrics(when {
        recognized -> IndoorSource.PHOTO
        timer != null -> IndoorSource.TIMER
        else -> IndoorSource.MANUAL
    }, kcal.toIntOrNull(),heart.toIntOrNull(),incline.toDoubleOrNull())
    val command = IndoorCommand.Save(id,timer,finish,millis,meters,metrics)
    val enabled = !busy && !reading && review == null
    val valid = command.valid() && (distance.isBlank() || (meters > 0 && !confirmUnit)) && (kcal.isBlank() || metrics.calories != null) &&
        (heart.isBlank() || metrics.heartRate != null) && (incline.isBlank() || metrics.incline != null)
    fun back() {
        if (busy) return
        if (finish != originalFinish || rawTime != originalTime || distance.isNotBlank() ||
            kcal.isNotBlank() || heart.isNotBlank() || incline.isNotBlank()) discard = true else close()
    }
    BackHandler { back() }
    fun inputs() = Treadmill.Reading(rawTime.ifBlank { null }, distance.ifBlank { null }, miles,
        kcal.ifBlank { null }, heart.ifBlank { null }, incline.ifBlank { null }, confirmUnit)
    fun applyScan(scan: Scan, fill: Boolean = false) {
        val result = if (fill) inputs().fillBlanks(scan.result) else scan.result
        accepted = scan
        recognized = true
        if (!fill && timer == null) {
            finish = scan.taken ?: originalFinish
            dateSet = false
        }
        rawTime = result.time ?: originalTime
        distance = result.distance.orEmpty()
        miles = result.miles
        confirmUnit = result.confirmUnit
        kcal = result.calories.orEmpty()
        heart = result.heart.orEmpty()
        incline = result.incline.orEmpty()
        extra = kcal.isNotEmpty() || heart.isNotEmpty() || incline.isNotEmpty()
        message = if (fill) "입력한 값과 종료 시각을 유지하고 빈칸만 채웠어요."
            else "인식한 ${result.count}개 값과 단위, 소수점을 확인하세요." +
                if (scan.taken == null && timer == null) " 촬영 시각이 없어 종료 시각을 확인해 주세요." else ""
        review = null
    }
    fun scan(uri: Uri, temp: File? = null) {
        if (reading) return
        reading = true
        message = ""
        scope.launch {
            try {
                val photoDate = if (temp != null) System.currentTimeMillis() else {
                    val taken = withContext(Dispatchers.IO) {
                        runCatching {
                            val key = android.provider.MediaStore.Images.Media.DATE_TAKEN
                            context.contentResolver.query(uri,arrayOf(key),null,null,null)?.use {
                                if (it.moveToFirst()) it.getLong(it.getColumnIndexOrThrow(key)) else null
                            }
                        }.getOrNull()
                    }
                    taken?.takeIf { it in 1..System.currentTimeMillis() }
                }
                val bitmap = TreadmillReader.load(context,uri)
                val detection = TreadmillReader.detect(bitmap)
                val result = detection.result
                if (result.count > 0) {
                    val hasInput = dateSet || timer != null || recognized || rawTime.isNotBlank() || distance.isNotBlank() ||
                        kcal.isNotBlank() || heart.isNotBlank() || incline.isNotBlank()
                    val scan = Scan(bitmap, result, photoDate, detection.regions, detection.rawTime)
                    if (hasInput) review = scan else applyScan(scan)
                } else message = "숫자를 구분하지 못했어요. 입력값을 유지했어요. 직접 입력하거나 다시 촬영하세요."
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { message = "사진을 읽지 못했어요. 직접 입력하거나 다른 사진을 선택하세요." }
            finally { temp?.delete(); reading = false }
        }
    }
    fun photoUri(file: File) = FileProvider.getUriForFile(context, "${context.packageName}.files",file)
    val camera = rememberLauncherForActivityResult(TakePicture()) { ok ->
        if (pending.isNotEmpty()) {
            val file = File(folder,pending)
            pending = ""
            if (ok && file.length() > 0) scan(photoUri(file),file) else file.delete()
        }
    }
    fun capture() {
        try {
            folder.mkdirs()
            folder.listFiles()?.filter { it.name.startsWith("treadmill-") &&
                it.lastModified() < System.currentTimeMillis() - 86400000 }?.forEach { it.delete() }
            val file = File.createTempFile("treadmill-", ".jpg", folder)
            pending = file.name
            camera.launch(photoUri(file))
        } catch (_: Exception) {
            if (pending.isNotEmpty()) File(folder,pending).delete()
            pending = ""
            message = "카메라를 열지 못했어요. 갤러리를 이용하세요."
        }
    }
    val permission = rememberLauncherForActivityResult(RequestPermission()) { granted ->
        if (granted) capture() else message = "카메라 권한이 없어요. 갤러리 선택과 직접 입력은 가능해요."
    }
    val gallery = rememberLauncherForActivityResult(PickVisualMedia()) { uri -> uri?.let { scan(it) } }
    Column(Modifier.fillMaxSize().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp),verticalAlignment = Alignment.CenterVertically) {
            IconButton({ back() }) { Icon(Icons.Outlined.Close,"닫기") }
            Text("실내 기록 확인",style = MaterialTheme.typography.titleLarge)
        }
        Box(Modifier.weight(1f)) {
            ScreenContent(spacing = 12.dp,topPadding = 8.dp) {
                if (photo) {
                    picture?.let {
                        val title = when {
                            rawTime.isNotBlank() && distance.isBlank() -> "거리만 확인해 주세요"
                            else -> "인식한 기록을 확인해 주세요"
                        }
                        Text(title, style = MaterialTheme.typography.headlineSmall)
                        Image(it.asImageBitmap(), "러닝머신 사진 확대", Modifier.fillMaxWidth().heightIn(max = 188.dp)
                            .clickable { zoom = true })
                    }
                    if (picture == null) SmallNote("시간과 거리, 단위가 함께 보이게 촬영하세요. 사진은 기기에서만 분석해요.")
                    Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton({
                            if (context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) capture()
                            else permission.launch(Manifest.permission.CAMERA)
                        },Modifier.weight(1f).heightIn(min = 52.dp).testTag("indoor_camera"),enabled = enabled) {
                            Icon(Icons.Outlined.PhotoCamera,null); Spacer(Modifier.width(6.dp)); Text("촬영")
                        }
                        TextButton({
                            try { gallery.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }
                            catch (_: Exception) { message = "갤러리를 열지 못했어요. 직접 입력해 주세요." }
                        },Modifier.weight(1f).heightIn(min = 52.dp).testTag("indoor_gallery"),enabled = enabled) {
                            Icon(Icons.Outlined.Image,null); Spacer(Modifier.width(6.dp)); Text("갤러리")
                        }
                    }
                    if (reading) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text("시간과 거리를 읽고 있어요")
                    }
                    if (message.isNotEmpty()) SmallNote(message)
                    timer?.let { SmallNote("앱 측정 시간  ${duration(it.accumulated)}") }
                }
                if (timer == null) ValueRow("운동 종료",date.format(DateTimeFormatter.ofPattern("yyyy.MM.dd  HH:mm")),"indoor_date") {
                    if (enabled) DatePickerDialog(context,{ _,y,m,d ->
                        TimePickerDialog(context,{ _,h,min ->
                            dateSet = true
                            val picked = LocalDate.of(y,m+1,d).atTime(h,min)
                            val initial = Instant.ofEpochMilli(originalFinish).atZone(zone).toLocalDateTime().withSecond(0).withNano(0)
                            finish = if (picked == initial) originalFinish else picked.atZone(zone).toInstant().toEpochMilli()
                        },date.hour,date.minute,true).show()
                    },date.year,date.monthValue-1,date.dayOfMonth).apply {
                        datePicker.maxDate = System.currentTimeMillis()
                    }.show()
                }
                if (finish > System.currentTimeMillis()) SmallNote("현재보다 이른 시간을 선택하세요.")
                accepted?.let { scan ->
                    scan.result.time?.let { parsed ->
                        val original = scan.rawTime ?: parsed
                        SmallNote(if (rawTime == parsed) "사진 판독  $original  →  $parsed" else "사진 참고  $parsed  ·  입력 시간  $rawTime")
                    } ?: SmallNote("사진에서 시간을 확정하지 못했어요. 운동 시간을 직접 확인해 주세요.")
                }
                ScanDetail(accepted, accepted?.result?.time, "시간")
                IndoorField("운동 시간",rawTime,"indoor_time",enabled,KeyboardType.Number,
                    if (millis > 0) duration(millis) else "예시  3024 → 30분 24초",rawTime.isNotBlank() && millis == 0L) {
                    if (it.length <= 8 && it.all { c -> c.isDigit() || c == ':' }) rawTime = it
                }
                ScanDetail(accepted, accepted?.result?.distance, "거리")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        IndoorField("거리 (선택)",distance,"indoor_distance",enabled,KeyboardType.Decimal,
                            if (confirmUnit && distance.isNotBlank()) "단위를 선택하세요" else if (meters > 0) "${"%.2f".format(meters/1000)} km" else "비우면 시간만 저장",distance.isNotBlank() && meters <= 0) {
                            if (it.length <= 7) distance = it
                        }
                    }
                    InlineChoice("km",!confirmUnit && !miles,"indoor_km",enabled) { miles = false; confirmUnit = false }
                    InlineChoice("mi",!confirmUnit && miles,"indoor_mi",enabled) { miles = true; confirmUnit = false }
                }
                if (!confirmUnit && millis > 0 && meters > 0) {
                    if (meters * 3600 / millis > 45 || meters > 300000) Text("거리와 시간, 단위를 다시 확인하세요.",color = MaterialTheme.colorScheme.error)
                    else Text("${averagePace(meters, millis)} /km     ·     ${"%.2f".format(meters*3600/millis)} km/h",
                        style = MaterialTheme.typography.titleLarge)
                }
                if (distance.isBlank() && millis > 0) SmallNote("거리는 나중에 추가할 수 있어요. 지금은 시간만 기록해요.")
                ValueRow("칼로리 · 평균 심박 · 경사",if (extra) "접기" else "선택","indoor_extra") { extra = !extra }
                if (extra) {
                    ScanDetail(accepted, accepted?.result?.calories, "칼로리")
                    IndoorField("칼로리",kcal,"indoor_kcal",enabled,KeyboardType.Number,"0~20,000 kcal",
                        kcal.isNotEmpty() && kcal.toIntOrNull() !in 0..20000) { kcal = it.take(5) }
                    ScanDetail(accepted, accepted?.result?.heart, "평균 심박수")
                    IndoorField("평균 심박수",heart,"indoor_heart",enabled,KeyboardType.Number,"25~250 bpm",
                        heart.isNotEmpty() && heart.toIntOrNull() !in 25..250) { heart = it.take(3) }
                    ScanDetail(accepted, accepted?.result?.incline, "경사도")
                    IndoorField("경사도",incline,"indoor_incline",enabled,KeyboardType.Text,"−20~50 %",
                        incline.isNotEmpty() && (incline.toDoubleOrNull() ?: 100.0) !in -20.0..50.0) { incline = it.take(6) }
                }
                SmallNote("이 기기에만 저장돼요. 야외 최고 기록과 마일리지에는 포함되지 않아요.")
            }
        }
        if (error) Text("저장하지 못했어요. 입력값과 진행 중인 운동을 확인하세요.",color = MaterialTheme.colorScheme.error)
        Button({ save(command) },Modifier.fillMaxWidth().padding(16.dp).heightIn(min = 56.dp).testTag("indoor_save"),
            enabled = enabled && valid && finish <= System.currentTimeMillis(),shape = RunmoniShapes.Action) {
            Text(when { busy -> "저장 중"; distance.isBlank() -> "시간만 저장"; else -> "기록 저장" })
        }
    }
    if (zoom && picture != null) androidx.compose.ui.window.Dialog(onDismissRequest = { zoom = false },
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        var scale by remember { mutableFloatStateOf(1f) }
        var offset by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
        val transform = rememberTransformableState { factor, delta, _ ->
            scale = (scale * factor).coerceIn(1f, 5f)
            offset = if (scale == 1f) androidx.compose.ui.geometry.Offset.Zero else offset + delta
        }
        Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black)) {
            Image(picture.asImageBitmap(), "러닝머신 사진", Modifier.fillMaxSize().graphicsLayer(
                scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y
            ).transformable(transform))
            FilledTonalButton({ zoom = false }, Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(12.dp)) { Text("닫기") }
        }
    }
    review?.let { scan ->
        val result = scan.result
        val before = inputs()
        val merged = before.fillBlanks(result)
        val canFill = merged != before
        DismissibleAlertDialog({ review = null }, title = { Text("사진의 기록을 확인해 주세요") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SmallNote("사진 판독  ·  ${result.time ?: "시간 미확인"}  /  ${result.distanceLabel()}")
                    ScanProjection("빈칸만 채우기", merged, before, dateTime(finish), millis)
                    if (timer == null) {
                        HorizontalDivider()
                        ScanProjection("새 기록으로 교체", result, null, dateTime(scan.taken ?: originalFinish), 0)
                        SmallNote("교체하면 사진에 없는 값은 비워요.")
                    }
                }
            },
            confirmButton = {
                if (timer == null) TextButton({ applyScan(scan) }, Modifier.testTag("ocr_replace")) { Text("새 기록으로 교체") }
            },
            dismissButton = {
                TextButton({ review = null }) { Text("취소") }
                TextButton({ applyScan(scan, true) }, Modifier.testTag("ocr_fill"), enabled = canFill) { Text("빈칸만 채우기") }
            })
    }
    if (discard) DismissibleAlertDialog({ discard = false },title = { Text("입력을 취소할까요?") },
        text = { Text(if (timer == null) "작성 중인 기록이 사라져요." else "입력값을 지우고 일시정지 화면으로 돌아가요.") },
        confirmButton = { TextButton({ discard = false; close() }) { Text("입력 취소") } },
        dismissButton = { TextButton({ discard = false }) { Text("계속 작성") } })
}

@Composable
private fun IndoorField(label: String, value: String, tag: String, enabled: Boolean, type: KeyboardType,
    help: String, invalid: Boolean, update: (String) -> Unit) {
    TextField(value,{ update(it.trim().replace(',','.')) }, Modifier.fillMaxWidth().testTag(tag),enabled = enabled,
        singleLine = true,label = { Text(label) }, supportingText = { Text(help) },isError = invalid,
        keyboardOptions = KeyboardOptions(keyboardType = type))
}

@Composable
internal fun IndoorCorrectionRow(
    record: RunRecord, history: List<RunRecord>, actions: AppActions, enabled: Boolean,
) {
    val info = record.indoor ?: return
    var editing by rememberSaveable(record.id, info.editedAt) { mutableStateOf(false) }
    if (info.editedAt != null) {
        val original = info.originalMeters?.takeIf { it > 0 }?.let { distance(it) + " km" } ?: "거리 없음"
        SmallNote("첫 기록  ${duration(info.originalMillis ?: 0)} · $original\n마지막 수정  ${dateTime(info.editedAt)}")
    }
    ValueRow("시간과 거리 수정", "", "indoor_correct") { if (enabled) editing = true }
    if (!editing) return
    val old = Treadmill.time(record.activeDurationMillis / 1000)
    val initial = if (record.distanceMeters > 0) "%.6f".format(java.util.Locale.ROOT,record.distanceMeters / 1000).trimEnd('0').trimEnd('.') else ""
    var time by rememberSaveable { mutableStateOf(old) }
    var input by rememberSaveable { mutableStateOf(initial) }
    var miles by rememberSaveable { mutableStateOf(false) }
    var discard by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val entered = if (time.length in 3..6 && time.all(Char::isDigit)) time.padStart(6,'0').chunked(2).joinToString(":") else time
    val millis = if (time == old) record.activeDurationMillis else (Treadmill.seconds(entered) ?: 0) * 1000
    val meters = when {
        input.isBlank() -> 0.0
        !miles && input == initial -> record.distanceMeters
        else -> (input.toDoubleOrNull()?.takeIf { it > 0 } ?: -1.0) * if (miles) 1609.344 else 1000.0
    }
    val edit = IndoorCommand.Correct(record.id, info.editedAt, millis, meters)
    var reviewing by remember(edit) { mutableStateOf(false) }
    val start = record.finishedAtMillis - millis - (record.elapsedDurationMillis - record.activeDurationMillis).coerceAtLeast(0)
    val valid = edit.valid() && start > 0
    val changed = millis != record.activeDurationMillis || meters != record.distanceMeters
    val month = remember(start) { YearMonth.from(Instant.ofEpochMilli(start).atZone(ZoneId.systemDefault())) }
    val peers = remember(history, record.id, month) { history.filter {
        it.id != record.id && YearMonth.from(Instant.ofEpochMilli(it.startedAtMillis).atZone(ZoneId.systemDefault())) == month
    } }
    fun close() {
        if (!busy) {
            if (changed) discard = true else editing = false
        }
    }
    val overlaps = history.filter { it.watchSource != null && sessionsOverlap(
        start, record.finishedAtMillis, it.startedAtMillis, it.finishedAtMillis) }
    fun applyCorrection(decision: OverlapDecision?) {
        if (busy) return
        busy = true
        reviewing = false
        scope.launch {
            try {
                failed = !actions.indoor(edit.copy(decision = decision))
                if (!failed) editing = false
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { failed = true }
            finally { busy = false }
        }
    }
    TrainingSheet("실내 기록 수정", ::close, footer = {
        if (failed) Text("저장하지 못했어요. 진행 중인 운동이나 변경된 기록이 있는지 확인하세요.",color = MaterialTheme.colorScheme.error)
        Button({
            if (overlaps.isEmpty()) applyCorrection(null) else reviewing = true
        }, Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("indoor_correct_save"), enabled = changed && valid && enabled && !busy) {
            Text(if (busy) "저장 중" else if (overlaps.isNotEmpty()) "겹치는 워치 기록 확인" else "수정 적용")
        }
    }) {
        val before = if (record.distanceMeters > 0) "${distance(record.distanceMeters)} km" else "거리 없음"
        SmallNote("기존 기록  ${duration(record.activeDurationMillis)} · $before")
        Spacer(Modifier.height(12.dp))
        IndoorField("운동 시간",time,"indoor_correct_time",!busy,KeyboardType.Number,
            if (millis > 0) duration(millis) else "예시 3024 → 30분 24초",millis == 0L) {
            if (it.length <= 8 && it.all { c -> c.isDigit() || c == ':' }) time = it
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                IndoorField("거리", input, "indoor_correct_distance", !busy, KeyboardType.Decimal,
                    "비우면 시간만 저장",meters < 0) { if (it.length <= 10) input = it }
            }
            InlineChoice("km", !miles, "edit_km", !busy) { miles = false }
            InlineChoice("mi", miles, "edit_mi", !busy) { miles = true }
        }
        if (valid) {
            Text(if (meters > 0) "${distance(meters)} km · ${averagePace(meters, millis)} /km" else "시간만 기록",
                style = MaterialTheme.typography.titleLarge)
            if (overlaps.isNotEmpty()) {
                SmallNote("워치 ${overlaps.size}건과 겹쳐요. 저장 전에 합산할 기록을 선택하세요.")
            } else {
                val total = peers.sumOf { it.distanceMeters } + meters
                val active = peers.filter { it.watchSource == null }.sumOf { it.activeDurationMillis } + millis
                SmallNote("${month.monthValue}월 수정 후  ${distance(total)} km · 운동 ${duration(active)}")
            }
        } else SmallNote("거리와 시간, 단위를 다시 확인하세요.")
        if (valid && start != record.startedAtMillis)
            SmallNote("종료 시각을 유지하고 시작 시각을 ${dateTime(start)}로 조정해요.")
        SmallNote("최초 시간과 거리는 이 기기에 남아요.")
    }
    if (reviewing && overlaps.isNotEmpty()) {
        OverlapReview(overlaps, "수정한 실내", meters, millis, false, { reviewing = false },
            beforeMeters = record.distanceMeters + overlaps.sumOf { it.distanceMeters }, onDecision = ::applyCorrection)
    }
    if (discard) DismissibleAlertDialog({ discard = false }, title = { Text("수정을 취소할까요?") },
        text = { Text("기존 기록을 그대로 유지해요.") },
        confirmButton = { TextButton({ editing = false }) { Text("수정 취소") } },
        dismissButton = { TextButton({ discard = false }) { Text("계속 수정") } })
}

@Composable
private fun ScanDetail(scan: Scan?, value: String?, label: String) {
    if (scan == null || value == null) return
    val region = scan.regions[value] ?: return
    val crop = remember(scan, value) {
        val source = scan.picture
        val bounds = Rect(region).apply { inset(-height()/2, -height()/4) }
        if (bounds.intersect(0,0,source.width,source.height))
            Bitmap.createBitmap(source, bounds.left, bounds.top, bounds.width(), bounds.height())
        else null
    } ?: return
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Image(crop.asImageBitmap(), "사진 속 $label", Modifier.widthIn(max = 150.dp).height(44.dp))
        SmallNote("사진에서 읽은 $label")
    }
}

private fun Treadmill.Reading.distanceLabel() = distance?.let {
    "$it " + when { confirmUnit -> "단위 미정"; miles -> "mi"; else -> "km" }
} ?: "거리 미확인"

@Composable
private fun ScanProjection(title: String, reading: Treadmill.Reading, old: Treadmill.Reading?, finish: String, millis: Long) {
    val ms = if (old?.time != null) millis else (reading.time?.let { Treadmill.seconds(it) } ?: 0L) * 1000
    val meters = (reading.distance?.toDoubleOrNull() ?: 0.0) * if (reading.miles) 1609.344 else 1000.0
    Text(title, style = MaterialTheme.typography.titleMedium)
    SmallNote("종료  $finish")
    @Composable fun field(name: String, value: String?, prior: String?) {
        if (value == null) return
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(name, Modifier.weight(1f))
            Text(value + if (prior != null) " 유지" else if (old != null) " 추가" else "",
                color = if (old != null && prior == null) RunmoniColors.CoralInk else LocalContentColor.current)
        }
    }
    field("시간", if (ms > 0) duration(ms) else reading.time, old?.time)
    field("거리", reading.distanceLabel(), old?.distance)
    field("칼로리", reading.calories, old?.calories)
    field("평균 심박수", reading.heart, old?.heart)
    field("경사도", reading.incline, old?.incline)
    if (!reading.confirmUnit && ms > 0 && meters >= 10)
        Text("저장 페이스  ${averagePace(meters, ms)} /km", style = MaterialTheme.typography.titleLarge)
}
