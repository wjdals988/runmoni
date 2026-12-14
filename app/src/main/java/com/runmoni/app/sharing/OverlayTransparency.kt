package com.runmoni.app.sharing

import android.graphics.Canvas

/** Blend a finished overlay once so its outline never shows through its fill. */
internal inline fun Canvas.drawOverlay(
    transparency: Int,
    left: Float = 0f,
    top: Float = 0f,
    right: Float = 0f,
    bottom: Float = 0f,
    draw: () -> Unit,
) {
    if (transparency <= 0) return draw()
    if (transparency >= 100) return
    val alpha = ((100 - transparency) * 255 + 50) / 100
    val saved = if (right > left && bottom > top) {
        saveLayerAlpha(left, top, right, bottom, alpha)
    } else {
        saveLayerAlpha(null, alpha)
    }
    try {
        draw()
    } finally {
        restoreToCount(saved)
    }
}
