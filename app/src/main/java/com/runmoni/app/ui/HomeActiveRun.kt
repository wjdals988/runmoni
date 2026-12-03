package com.runmoni.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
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
    val statusInk = if (storageIssue || run.phase == RunPhase.RECOVERY) RunmoniTrack.Attention else RunmoniTrack.OnBoard
    val distanceValue = run.distanceMeters.takeIf { it.isFinite() && it >= 0 }
        ?.let { "${distance(it)} km" } ?: "—"
    val activeTime = duration(run.activeDurationMillis)
    val largeText = LocalDensity.current.fontScale >= 1.3f
    RunningMetricPanel(contentPadding = PaddingValues(if (largeText) 12.dp else 16.dp),
        spacing = if (largeText) RunmoniLayout.TightGap else RunmoniLayout.ContentGap,
        modifier = Modifier.testTag("home_active_run")) {
        Text(status, style = MaterialTheme.typography.titleMedium, color = statusInk,
            modifier = Modifier.testTag("home_active_run_status").semantics {
                heading()
                liveRegion = LiveRegionMode.Polite
            })
        if (largeText) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                HomeRunMetricRow("거리", distanceValue, "home_active_run_distance")
                HomeRunMetricRow("러닝 시간", activeTime, "home_active_run_time")
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(RunmoniLayout.TightGap)) {
                HomeRunMetric("거리", distanceValue, "home_active_run_distance",
                    MaterialTheme.typography.headlineLarge, Modifier.weight(1f).alignBy(LastBaseline), primary = true)
                HomeRunMetric("러닝 시간", activeTime, "home_active_run_time",
                    MaterialTheme.typography.headlineMedium, Modifier.weight(1f).alignBy(LastBaseline))
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val compactAction = largeText && maxWidth < 300.dp
            val action = when {
                storageIssue || persistence.finishing -> "러닝 저장 상태 보기"
                run.phase == RunPhase.RECOVERY -> "중단된 러닝 보기"
                compactAction -> "러닝 보기"
                else -> "러닝으로 돌아가기"
            }
            Button(onClick = onOpen, shape = RunmoniShapes.Action,
                contentPadding = if (compactAction) PaddingValues(horizontal = 12.dp, vertical = 8.dp) else ButtonDefaults.ContentPadding,
                colors = ButtonDefaults.buttonColors(containerColor = RunmoniTrack.Recovery, contentColor = RunmoniTrack.Board),
                modifier = Modifier.fillMaxWidth().heightIn(min = RunmoniLayout.ActionHeight).testTag("home_start_run")) {
                Text(action, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun HomeRunMetric(label: String, value: String, tag: String, valueStyle: TextStyle,
    modifier: Modifier, primary: Boolean = false) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, color = RunmoniTrack.Detail, style = MaterialTheme.typography.labelSmall)
        Text(value, color = if (primary) RunmoniTrack.Highlight else RunmoniTrack.OnBoard,
            style = valueStyle.copy(fontFeatureSettings = "tnum"), modifier = Modifier.testTag(tag))
    }
}

@Composable
private fun HomeRunMetricRow(label: String, value: String, tag: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, color = RunmoniTrack.Detail, style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.alignByBaseline())
        Text(value, color = RunmoniTrack.OnBoard, textAlign = TextAlign.End,
            style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
            modifier = Modifier.weight(1f).alignByBaseline().testTag(tag))
    }
}
