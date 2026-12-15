package com.runmoni.app.sharing

import android.graphics.Color

internal fun backgroundColor(color: Int, transparency: Int): Int {
    val alpha = (Color.alpha(color) * (100 - transparency.coerceIn(0, 100)) + 50) / 100
    return (alpha shl 24) or (color and 0x00ffffff)
}
