package com.runmoni.app.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.unit.dp

@Composable
internal fun Modifier.glassRail():Modifier = background(Brush.verticalGradient(listOf(
    MaterialTheme.colorScheme.surfaceVariant.copy(alpha=.62f),
    RunmoniColors.Paper.copy(alpha=.94f)
)))

@Composable
internal fun Modifier.metricChange(text:String):Modifier {
    if (!rememberPageAnimationsEnabled()) return this
    val pulse = remember { Animatable(1f) }
    var initial by remember { mutableStateOf(true) }
    LaunchedEffect(text) {
        if (!initial) {
            pulse.snapTo(.976f)
            pulse.animateTo(1f,tween(185))
        }
        initial=false
    }
    return graphicsLayer { scaleX=pulse.value;scaleY=pulse.value }
}

@Composable
internal fun LoadingTrack() {
    val t=if(rememberPageAnimationsEnabled()) rememberInfiniteTransition(label="기록 준비")
        .animateFloat(.35f,.85f,infiniteRepeatable(tween(700),RepeatMode.Reverse),label="밝기") else null
    Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        repeat(3){ i ->
            Spacer(Modifier.fillMaxWidth(if(i==1).68f else .9f).height(12.dp)
                .graphicsLayer { alpha=t?.value ?: .7f }.background(RunmoniColors.Line,RunmoniShapes.Action))
        }
    }
}
