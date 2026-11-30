package com.runmoni.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.runmoni.app.domain.ActiveRun
import com.runmoni.app.domain.PauseReason
import com.runmoni.app.domain.RunPhase

@Composable
internal fun RunFinishConfirmation(run: ActiveRun, canSave: Boolean, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    val currentDistance = run.distanceMeters.takeIf { it.isFinite() && it >= 0 }?.let { "${distance(it)} km" } ?: "—"
    val status = when (run.phase) {
        RunPhase.RUNNING -> "이 화면을 보는 동안에도 기록하고 있어요."
        RunPhase.PAUSED -> if (run.pauseReason == PauseReason.AUTOMATIC) {
            "자동 일시정지 중이에요. 움직임이 확인되면 다시 기록해요."
        } else {
            "취소해도 일시정지 상태가 유지돼요."
        }
        RunPhase.RECOVERY -> "중단되기 전 저장한 거리와 시간을 기기에 남겨요."
        RunPhase.IDLE -> return
    }
    DismissibleAlertDialog(onDismissRequest = onDismiss, title = { Text("오늘의 러닝을 마칠까요?") },
        text = {
            Surface(color = RunmoniColors.Cream, shape = RunmoniShapes.Action, modifier = Modifier.fillMaxWidth()) {
                Box(Modifier.padding(12.dp)) {
                    MetricGroup(listOf(
                        UiMetric("거리", currentDistance, tag = "finish_run_distance"),
                        UiMetric("러닝 시간", duration(run.activeDurationMillis), tag = "finish_run_time"),
                    ), compact = true)
                }
            }
            Text(status, color = RunmoniColors.Muted, style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.testTag("finish_run_status").semantics { liveRegion = LiveRegionMode.Polite })
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shape = RunmoniShapes.Action,
                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).testTag("cancel_finish_run")) {
                Text("취소")
            }
        },
        confirmButton = {
            Button(onClick = { onSave(run.id) }, enabled = canSave, shape = RunmoniShapes.Action,
                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).testTag("confirm_finish_run")) {
                Text("저장하고 마치기")
            }
        })
}
