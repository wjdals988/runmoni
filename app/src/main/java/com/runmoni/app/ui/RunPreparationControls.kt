package com.runmoni.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.LocationOff
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.runmoni.app.domain.AppActions
import com.runmoni.app.domain.AppState
import com.runmoni.app.domain.AvatarStyle
import com.runmoni.app.domain.LocationAccess
import com.runmoni.app.domain.RunTrainingPreset

@Composable
internal fun RunPreparationArtwork(avatar: AvatarStyle, lesson: com.runmoni.app.domain.OutdoorTraining? = null) {
    if (lesson?.lesson == com.runmoni.app.domain.OutdoorLesson.REPEATS) {
        Column(Modifier.fillMaxWidth().testTag("run_preparation_artwork"),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("5 km 도전  ·  ${lesson.week}주차", color = RunmoniColors.Muted, style = MaterialTheme.typography.labelLarge)
            Text("400m × ${lesson.repeats} 인터벌", style = MaterialTheme.typography.headlineMedium)
            val recoveryCount = if (lesson.skipLast) lesson.repeats - 1 else lesson.repeats
            if (lesson.bookends) TrainingStep("준비 운동", "5분", "가볍게 달리기")
            TrainingStep("빠르게", "400m × ${lesson.repeats}", "총 ${distance(lesson.repeats * 400.0)} km", true)
            TrainingStep("회복", "90초 × $recoveryCount", if (lesson.skipLast) "마지막 회복 생략" else "매 세트 후 회복")
            if (lesson.bookends) TrainingStep("정리 운동", "5분", "가볍게 걷기")
        }
        return
    }
    RunningMetricPanel(contentPadding = PaddingValues(16.dp), spacing = 8.dp,
        modifier = Modifier.testTag("run_preparation_artwork")) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val showAvatar = maxWidth >= 234.dp && LocalDensity.current.fontScale < 1.3f
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(lesson?.lesson?.title ?: "화면을 꺼도 기록해요", color = RunmoniTrack.OnBoard, style = MaterialTheme.typography.titleLarge)
                    Text(lesson?.summary() ?: "거리 · 시간 · GPS 경로", color = if (lesson != null) RunCoral else RunmoniTrack.Detail, style = MaterialTheme.typography.bodyMedium)
                    Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Outlined.PhoneAndroid, null, tint = RunmoniTrack.Recovery,
                            modifier = Modifier.size(16.dp))
                        Text("이 기기에 저장", color = RunmoniTrack.Recovery, style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (showAvatar) PersonalRunner(avatar, Modifier.width(72.dp).height(108.dp),moving=true,mood=1)
            }
        }
    }
}

@Composable
private fun TrainingStep(title: String, metric: String, detail: String, highlighted: Boolean = false) {
    Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Spacer(Modifier.size(6.dp, 36.dp).background(if (highlighted) RunCoral else RunmoniColors.Line, RunmoniShapes.Action))
        Text(title, Modifier.weight(.9f), style = MaterialTheme.typography.titleSmall)
        Text(metric, Modifier.weight(1.2f), style = MaterialTheme.typography.titleSmall)
        Text(detail, Modifier.weight(1.4f), color = RunmoniColors.Muted,
            style = MaterialTheme.typography.bodySmall, textAlign = androidx.compose.ui.text.style.TextAlign.End)
    }
}

@Composable
internal fun RunStartLocation(access: LocationAccess, actions: AppActions, modifier: Modifier = Modifier) {
    val permissionMissing = access.precisePermissionGranted == false
    val gpsOff = access.gpsEnabled == false
    val needsAction = permissionMissing || gpsOff
    val ready = access.precisePermissionGranted == true && access.gpsEnabled == true
    val fix = rememberFixLabel(ready)
    val color = when {
        needsAction -> RunmoniColors.EnvironmentCaution
        ready && fix.startsWith("GPS 수신") -> RunmoniColors.Green
        else -> RunmoniColors.Muted
    }
    Row(modifier.fillMaxWidth().testTag("start_location_readiness"), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(if (needsAction) Icons.Outlined.LocationOff else Icons.Outlined.MyLocation, null,
            tint = color, modifier = Modifier.size(20.dp))
        Text(when {
            permissionMissing -> "정확한 위치 권한 필요"
            gpsOff -> "GPS 꺼짐"
            ready -> fix
            else -> "위치 상태 확인 중"
        }, color = color, style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f).testTag("gps_status").semantics { liveRegion = LiveRegionMode.Polite })
        if (needsAction) {
            TextButton(
                onClick = if (permissionMissing) actions::openAppPermissionSettings else actions::openLocationSettings,
                modifier = Modifier.heightIn(min = 48.dp).testTag(if (permissionMissing) "app_permission_settings" else "location_settings"),
                shape = RunmoniShapes.Action,
            ) { Text(if (permissionMissing) "권한 설정" else "위치 설정") }
        }
    }
}

@Composable
internal fun RunTrainingPresets(state: AppState, actions: AppActions) {
    val draft = RunTrainingPreset.fromDraft(state)
    val presets = state.savedRunTrainings
    if (draft == null && presets.isEmpty()) return
    val motion = rememberPageAnimationsEnabled()
    var removal by remember { mutableStateOf<RunTrainingPreset?>(null) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (presets.isNotEmpty()) {
            Text("저장한 훈련", style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() })
            Surface(Modifier.fillMaxWidth(), shape = RunmoniShapes.Surface, color = RunmoniColors.Paper) {
                Column(Modifier.selectableGroup().testTag("saved_run_trainings")) {
                    presets.forEachIndexed { index, preset ->
                        key(preset) {
                            if (index > 0) HorizontalDivider(color = RunmoniColors.Line)
                            TrainingPresetRow(preset, index, preset == draft, motion,
                                onSelect = { actions.loadRunTraining(preset) }, onRemove = { removal = preset })
                        }
                    }
                }
            }
        }
        if (draft != null && draft !in presets) {
            if (presets.size < RunTrainingPreset.Limit) {
                TextButton(onClick = { actions.saveRunTraining(draft) }, shape = RunmoniShapes.Action,
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("save_run_training")) {
                    Icon(Icons.Outlined.BookmarkAdd, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("이 훈련 저장")
                }
            } else {
                SmallNote("훈련을 더 저장하려면 목록에서 하나를 삭제하세요.")
            }
        }
    }
    removal?.takeIf { it in presets }?.let { preset ->
        DismissibleAlertDialog(
            onDismissRequest = { removal = null },
            title = { Text("저장한 훈련을 삭제할까요?") },
            text = { Text(preset.description()) },
            confirmButton = {
                TextButton(shape = RunmoniShapes.Action, onClick = {
                    actions.removeRunTraining(preset)
                    removal = null
                }, modifier = Modifier.heightIn(min = 48.dp).testTag("confirm_remove_run_training")) { Text("삭제") }
            },
            dismissButton = {
                TextButton(shape = RunmoniShapes.Action, onClick = { removal = null },
                    modifier = Modifier.heightIn(min = 48.dp)) { Text("취소") }
            },
        )
    }
}

@Composable
private fun TrainingPresetRow(preset: RunTrainingPreset, index: Int, selected: Boolean, motion: Boolean,
    onSelect: () -> Unit, onRemove: () -> Unit) {
    val color by animateColorAsState(if (selected) RunmoniColors.PrimarySoft else RunmoniColors.Paper,
        animationSpec = if (motion) tween(150) else snap(), label = "saved training selection")
    val title = preset.title()
    val interval = preset.interval
    Row(Modifier.fillMaxWidth().background(color), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).heightIn(min = 60.dp)
            .selectable(selected, role = Role.RadioButton, onClick = onSelect).testTag("load_run_training_$index")
            .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(when {
                selected -> Icons.Outlined.CheckCircle
                interval != null -> Icons.Outlined.Timer
                else -> Icons.Outlined.Flag
            }, null, tint = RunmoniColors.Primary, modifier = Modifier.size(20.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, color = RunmoniColors.Ink, style = MaterialTheme.typography.titleSmall)
                if (interval != null) {
                    Text(runIntervalDescription(interval), color = RunmoniColors.Muted,
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"))
                    if (interval.vibration) Text("단계 진동 켜짐", color = RunmoniColors.Muted,
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        IconButton(onClick = onRemove, modifier = Modifier.size(48.dp).testTag("remove_run_training_$index")) {
            Icon(Icons.Outlined.Close, "${preset.description()} 삭제", tint = RunmoniColors.Muted)
        }
    }
}

private fun RunTrainingPreset.title() = goal?.let { "${it.label} 목표" } ?: "시간 인터벌"

private fun RunTrainingPreset.description() = buildString {
    append(title())
    interval?.let {
        append(" · ").append(runIntervalDescription(it))
        if (it.vibration) append(" · 단계 진동 켜짐")
    }
}
