package com.runmoni.app.ui

import android.Manifest
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.Image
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
import kotlin.math.roundToInt

private data class Scan(val picture: Bitmap, val result: Treadmill.Reading, val taken: Long?)

@Composable
internal fun IndoorEditor(timer: IndoorTimer?, photo: Boolean, busy: Boolean, error: Boolean,
    close: () -> Unit, save: (IndoorCommand.Save) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val id = rememberSaveable { timer?.id ?: UUID.randomUUID().toString() }
    var finish by rememberSaveable { mutableLongStateOf(System.currentTimeMillis()) }
    var rawTime by rememberSaveable { mutableStateOf(timer?.let { Treadmill.time(it.accumulated/1000) }.orEmpty()) }
    var distance by rememberSaveable { mutableStateOf("") }
    var miles by rememberSaveable { mutableStateOf(false) }
    var confirmUnit by rememberSaveable { mutableStateOf(false) }
    var review by remember { mutableStateOf<Scan?>(null) }
    var kcal by rememberSaveable { mutableStateOf("") }
    var heart by rememberSaveable { mutableStateOf("") }
    var incline by rememberSaveable { mutableStateOf("") }
    var extra by rememberSaveable { mutableStateOf(false) }
    var picture by remember { mutableStateOf<Bitmap?>(null) }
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
        if (recognized || distance.isNotBlank() || timer == null && rawTime.isNotBlank() ||
            kcal.isNotBlank() || heart.isNotBlank() || incline.isNotBlank()) discard = true else close()
    }
    BackHandler { back() }
    fun applyScan(scan: Scan) {
        val result = scan.result
        picture = scan.picture
        recognized = true
        scan.taken?.let { finish = it }
        result.time?.let { rawTime = it }
        result.distance?.let {
            distance = it
            miles = result.miles
            confirmUnit = result.confirmUnit
        }
        result.calories?.let { kcal = it }
        result.heart?.let { heart = it }
        result.incline?.let { incline = it }
        extra = kcal.isNotEmpty() || heart.isNotEmpty() || incline.isNotEmpty()
        message = "인식한 ${result.count}개 값과 단위, 소수점을 확인하세요." +
            if (review != null) " 사진에서 읽지 못한 항목은 이전 입력값을 유지했어요." else ""
        review = null
    }
    fun scan(uri: Uri, temp: File? = null) {
        if (reading) return
        reading = true
        message = ""
        scope.launch {
            try {
                val photoDate = if (timer == null && temp == null && !dateSet && !recognized) {
                    val taken = withContext(Dispatchers.IO) {
                        runCatching {
                            val key = android.provider.MediaStore.Images.Media.DATE_TAKEN
                            context.contentResolver.query(uri,arrayOf(key),null,null,null)?.use {
                                if (it.moveToFirst()) it.getLong(it.getColumnIndexOrThrow(key)) else null
                            }
                        }.getOrNull()
                    }
                    taken?.takeIf { it in 1..System.currentTimeMillis() }
                } else null
                val bitmap = TreadmillReader.load(context,uri)
                val result = TreadmillReader.recognize(bitmap)
                if (result.count > 0) {
                    val hasInput = recognized || rawTime.isNotBlank() || distance.isNotBlank() ||
                        kcal.isNotBlank() || heart.isNotBlank() || incline.isNotBlank()
                    val scan = Scan(bitmap, result, if (hasInput) null else photoDate)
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
                    picture?.let { Image(it.asImageBitmap(),"러닝머신 화면",Modifier.fillMaxWidth().heightIn(max = 188.dp)) }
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
                            finish = LocalDate.of(y,m+1,d).atTime(h,min).atZone(zone).toInstant().toEpochMilli()
                        },date.hour,date.minute,true).show()
                    },date.year,date.monthValue-1,date.dayOfMonth).apply {
                        datePicker.maxDate = System.currentTimeMillis()
                    }.show()
                }
                if (finish > System.currentTimeMillis()) SmallNote("현재보다 이른 시간을 선택하세요.")
                IndoorField("운동 시간",rawTime,"indoor_time",enabled,KeyboardType.Number,
                    if (millis > 0) duration(millis) else "예시  3024 → 30분 24초",rawTime.isNotBlank() && millis == 0L) {
                    if (it.length <= 8 && it.all { c -> c.isDigit() || c == ':' }) rawTime = it
                }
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
                    else Text("${pace((millis/meters).roundToInt())} /km     ·     ${"%.2f".format(meters*3600/millis)} km/h",
                        style = MaterialTheme.typography.titleLarge)
                }
                ValueRow("칼로리 · 평균 심박 · 경사",if (extra) "접기" else "선택","indoor_extra") { extra = !extra }
                if (extra) {
                    IndoorField("칼로리",kcal,"indoor_kcal",enabled,KeyboardType.Number,"0~20,000 kcal",
                        kcal.isNotEmpty() && kcal.toIntOrNull() !in 0..20000) { kcal = it.take(5) }
                    IndoorField("평균 심박수",heart,"indoor_heart",enabled,KeyboardType.Number,"25~250 bpm",
                        heart.isNotEmpty() && heart.toIntOrNull() !in 25..250) { heart = it.take(3) }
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
    review?.let { scan ->
        val result = scan.result
        fun change(label: String, old: String, value: String) =
            if (old.isBlank() || old == value) "$label  $value" else "$label  $old → $value"
        val changes = listOfNotNull(
            result.time?.let { change("시간", rawTime, it) },
            result.distance?.let {
                val old = if (distance.isBlank()) "" else "$distance " + when {
                    confirmUnit -> "단위 미정"; miles -> "mi"; else -> "km"
                }
                change("거리", old, "$it " + when {
                    result.confirmUnit -> "단위 미정"; result.miles -> "mi"; else -> "km"
                })
            },
            result.calories?.let { change("칼로리", kcal, it) },
            result.heart?.let { change("평균 심박수", heart, it) },
            result.incline?.let { change("경사도", incline, it) },
        )
        DismissibleAlertDialog({ review = null }, title = { Text("같은 운동의 사진인가요?") },
            text = { Text(changes.joinToString("\n") + "\n\n위 항목만 사진 값으로 바꿔요. 종료 시각과 나머지 입력값은 그대로 유지해요.") },
            confirmButton = { TextButton({ applyScan(scan) }) { Text("사진 값 적용") } },
            dismissButton = { TextButton({ review = null }) { Text("기존 값 유지") } })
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
