package com.runmoni.app.avatar

import kotlin.math.roundToInt

/** The original eight poses still define a 720 ms stride. */
internal object Stride {
    const val STEPS = 6
    const val COUNT = ApprovedAvatarRenderer.FRAMES * STEPS
    const val PERIOD = ApprovedAvatarRenderer.FRAMES * ApprovedAvatarRenderer.MILLIS
    fun index(timeMs: Long, count: Int = COUNT) =
        ((timeMs.coerceAtLeast(0) % PERIOD) * count / PERIOD).toInt()

    // Periodic cubic Hermite interpolation. Limit tangents at reversals so a
    // planted foot or the top of the head never overshoots its key positions.
    fun sample(frame: Int, value: (Int) -> Int): Int {
        val i = frame / STEPS
        val t = frame % STEPS / STEPS.toFloat()
        val a = value(i)
        if (t == 0f) return a
        val b = value((i+1)%8)
        fun tangent(x: Int, y: Int) = if (x*y <= 0) 0f else 2f*x*y/(x+y)
        val start = tangent(a-value((i+7)%8), b-a)
        val end = tangent(b-a, value((i+2)%8)-b)
        return (a + (b-a)*t*t*(3-2*t) + t*(1-t)*((1-t)*start-t*end)).roundToInt()
    }
}
