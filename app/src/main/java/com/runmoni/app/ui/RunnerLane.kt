package com.runmoni.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.scale
import androidx.compose.ui.unit.dp
import com.runmoni.app.domain.AvatarStyle

@Composable
internal fun RunnerLane(avatar: AvatarStyle, progress: Float, moving: Boolean,
                        reverse: Boolean = false, ink: Color = RunCoral) {
    val f = progress.coerceIn(0f, 1f)
    BoxWithConstraints(Modifier.fillMaxWidth().height(68.dp)) {
        Canvas(Modifier.fillMaxWidth().height(18.dp).align(Alignment.BottomCenter)) {
            val x = size.width * f
            repeat(4) { i ->
                val y = (i + .5f) * size.height / 4
                drawLine(Color.White.copy(alpha = .18f), Offset(0f,y), Offset(size.width,y), 1.dp.toPx())
                drawLine(ink, Offset(if (reverse) size.width else 0f,y), Offset(x,y), 1.dp.toPx())
                val finish = if (reverse) 1.dp.toPx() else size.width - 1.dp.toPx()
                drawLine(Color.White, Offset(finish,y), Offset(finish,y + 2.dp.toPx()), 2.dp.toPx())
            }
        }
        AvatarMini(avatar, Modifier.offset(x = (maxWidth - 44.dp) * f).size(44.dp,64.dp)
            .scale(if (reverse) -1f else 1f,1f), running = moving, decorative = true)
    }
}
