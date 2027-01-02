package com.runmoni.app.avatar

import kotlin.math.roundToInt

/** Running keeps the original 720 ms cadence and public eight-pose timebase.
 * The procedural renderer has an extra authored pose between each pair. */
internal object Stride {
    const val STEPS = 6
    const val COUNT = ApprovedAvatarRenderer.FRAMES * STEPS
    const val PERIOD = ApprovedAvatarRenderer.FRAMES * ApprovedAvatarRenderer.MILLIS
    const val KEY_COUNT = 16
    fun index(timeMs: Long, count: Int = COUNT) =
        ((timeMs.coerceAtLeast(0) % PERIOD) * count / PERIOD).toInt()

    fun sample(frame: Int, value: (Int) -> Int) = interpolate(frame, ApprovedAvatarRenderer.FRAMES, value)
    fun pose(frame: Int, value: (Int) -> Int) = interpolate(frame, KEY_COUNT, value)

    // Periodic cubic Hermite interpolation with limited tangents at reversals.
    private fun interpolate(frame: Int, keys: Int, value: (Int) -> Int): Int {
        val steps = COUNT / keys
        val i = frame / steps
        val t = frame % steps / steps.toFloat()
        val a = value(i)
        if (t == 0f) return a
        val b = value((i+1)%keys)
        fun tangent(x: Int, y: Int) = if (x*y <= 0) 0f else 2f*x*y/(x+y)
        val start = tangent(a-value((i+keys-1)%keys), b-a)
        val end = tangent(b-a, value((i+2)%keys)-b)
        return (a + (b-a)*t*t*(3-2*t) + t*(1-t)*((1-t)*start-t*end)).roundToInt()
    }
}

/** Hold the relaxed and planted poses longer than the shoe check and blinks. */
internal object IdleMotion {
    private val ends = IntArray(Stride.COUNT).also { ends ->
        var millis = 0
        for (i in ends.indices) {
            millis += when (i) {
                8, 37 -> 105
                in 14..29 -> 66
                else -> 160
            }
            ends[i] = millis
        }
    }
    val period get() = ends.last()
    fun index(timeMs: Long): Int {
        val at = (timeMs.coerceAtLeast(0) % period).toInt()
        val slot = ends.binarySearch(at + 1)
        return if (slot >= 0) slot else slot.inv()
    }
}
