package com.runmoni.app.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.runmoni.app.domain.ActiveRun
import com.runmoni.app.domain.PauseReason
import com.runmoni.app.domain.RunPersistenceIssue
import com.runmoni.app.domain.RunPersistenceState
import com.runmoni.app.domain.RunPhase

/** A shortcut to the existing recorder, with only the metrics already recorded. */
@Composable
internal fun HomeActiveRun(run: ActiveRun, persistence: RunPersistenceState, onOpen: () -> Unit) {
    val storageIssue = persistence.issue == RunPersistenceIssue.CHECKPOINT || persistence.issue == RunPersistenceIssue.FINISH
    val status = when {
        persistence.finishing && persistence.saving -> "러닝 기록 저장 중"
        storageIssue -> "러닝 저장 확인 필요"
        persistence.finishing -> "러닝 기록 저장 중"
        run.phase == RunPhase.RECOVERY -> "중단된 러닝"
        run.pauseReason == PauseReason.AUTOMATIC && run.phase == RunPhase.PAUSED -> "자동 일시정지 중"
        run.phase == RunPhase.PAUSED -> "일시정지 중"
        else -> "러닝 기록 중"
    }
    val action = when {
        storageIssue || persistence.finishing -> "러닝 저장 상태 보기"
        run.phase == RunPhase.RECOVERY -> "중단된 러닝 보기"
        else -> "러닝으로 돌아가기"
    }
    val statusInk = if (storageIssue || run.phase == RunPhase.RECOVERY) RunmoniTrack.Attention else RunmoniTrack.OnBoard
    val distanceValue = run.distanceMeters.takeIf { it.isFinite() && it >= 0 }
        ?.let { "${distance(it)} km" } ?: "—"
    RunningMetricPanel(contentPadding = PaddingValues(16.dp), spacing = RunmoniLayout.ContentGap,
        modifier = Modifier.testTag("home_active_run")) {
        Text(status, style = MaterialTheme.typography.titleMedium, color = statusInk,
            modifier = Modifier.testTag("home_active_run_status").semantics {
                heading()
                liveRegion = LiveRegionMode.Polite
            })
        MetricGroup(listOf(
            UiMetric("거리", distanceValue, tag = "home_active_run_distance"),
            UiMetric("러닝 시간", duration(run.activeDurationMillis), tag = "home_active_run_time"),
        ), onDark = true, compact = true)
        Button(onClick = onOpen, shape = RunmoniShapes.Action,
            colors = ButtonDefaults.buttonColors(containerColor = RunmoniTrack.Recovery, contentColor = RunmoniTrack.Board),
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("home_start_run")) {
            Text(action, style = MaterialTheme.typography.titleMedium)
        }
    }
}
