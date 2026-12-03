package com.runmoni.app.sharing

import android.graphics.Bitmap
import com.runmoni.app.domain.RunShareRoute
import com.runmoni.app.domain.RunShareRoutePoint

/** Deterministic projection fixture for Canvas and codec tests. Live provider coverage has its own test. */
internal fun videoTestMap(route: RunShareRoute): RunVideoMap {
    val bitmap = Bitmap.createBitmap(768, 768, Bitmap.Config.ARGB_8888)
    bitmap.eraseColor(0xff668897.toInt())
    return RunVideoMap(bitmap, "검사용 좌표 배경", route.segments.map { segment ->
        segment.map { RunShareRoutePoint(.25f + it.x * .5f, .25f + it.y * .5f) }
    })
}
