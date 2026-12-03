package com.runmoni.app.sharing

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** Illustrated backdrop for the finish card. */
internal object RunVideoBackdrops {
    val waterfront by lazy(::waterfrontBitmap)

    private fun waterfrontBitmap(): Bitmap {
        val bitmap = Bitmap.createBitmap(240, 320, Bitmap.Config.ARGB_8888)
        val art = Art(Canvas(bitmap))
        val random = Random(520)
        val sky = listOf(0 to 0xff0f242e.toInt(), 72 to 0xff16303f.toInt(), 105 to 0xff2c4356.toInt(),
            142 to 0xff816d7a.toInt(), 170 to 0xffe59c84.toInt(), 202 to 0xffffc693.toInt(), 231 to 0xffca9f8d.toInt())
        for ((a, b) in sky.zipWithNext()) for (y in a.first..b.first) {
            art.rect(0, y, 240, y + 1, blend(a.second, b.second, (y - a.first).toFloat() / (b.first - a.first)))
        }
        repeat(80) {
            val y = random.nextInt(124)
            art.dot(random.nextInt(240), y, Color.rgb(96 + y / 5, 119 + y / 8, 132 + y / 6))
        }
        for (y in 117..190) {
            if (y > 163 && y % 5 == 1) continue
            val radius = sqrt((37 * 37 - (y - 154) * (y - 154)).coerceAtLeast(0).toFloat()).roundToInt()
            art.rect(176 - radius, y, 177 + radius, y + 1, Color.rgb(253, 218 - ((y - 117) * .23).toInt(), 153))
        }
        for ((x, y, width) in listOf(Triple(59, 128, 19), Triple(84, 142, 11), Triple(151, 135, 12),
            Triple(168, 149, 18), Triple(218, 145, 15), Triple(6, 141, 21))) {
            art.rect(x, y, x + width, y + 1, 0xffc69798.toInt())
            art.rect(x + 3, y - 1, x + width - 3, y, 0xffbb8e94.toInt())
        }
        for ((index, color) in listOf(0xffa8898b.toInt(), 0xff897e89.toInt()).withIndex()) {
            for (x in 0 until 240) {
                val y = (183 + index * 13 + 7 * sin(x / 28.0 + 3 + index * 5)
                    + 3 * sin(x / 12.0 - 3 - index * 5) + 1.6 * sin(x / 4.0)).roundToInt()
                art.rect(x, y, x + 1, 212, color)
            }
        }
        for (x in -3..244 step 4) {
            val y = random.nextInt(186, 203)
            art.rect(x, y, x + random.nextInt(3, 7), 209, 0xff6c7480.toInt())
            if (x % 3 == 0) art.rect(x + 1, y + 2, x + 2, y + 5, 0xffbd9d8e.toInt())
        }
        art.rect(0, 209, 240, 249, 0xff818887.toInt())
        for (y in 210..248) {
            val shade = Color.rgb(153 - (y - 210), 147 - (y - 210), 140 - (y - 210) / 2)
            repeat(4) {
                val x = random.nextInt(-10, 238)
                art.rect(x, y, x + random.nextInt(4, 23), y + 1, shade)
            }
            val x = (178 + 6 * sin(y * 1.4)).roundToInt()
            val width = (30 - (y - 210) * .59).toInt()
            art.rect(x - width, y, x + width, y + 1, if (y % 3 == 0) 0xffbda293.toInt() else 0xffe5b798.toInt())
        }
        for (x in -30..250 step 33) {
            art.line(x.toFloat(), 206f, x + 16f, 199f, 1f, 0xff6a666e.toInt())
            art.line(x + 16f, 199f, x + 33f, 206f, 1f, 0xff6a666e.toInt())
            art.rect(x + 1, 208, x + 4, 216, 0xff5d686d.toInt())
        }
        art.rect(0, 206, 240, 208, 0xff59696b.toInt())
        art.rect(0, 248, 240, 320, 0xff405251.toInt())
        art.rect(0, 248, 240, 250, 0xffd8b393.toInt())
        for (y in listOf(259, 260, 280, 281, 309))
            art.rect(0, y, 240, y + 1, if (y == 259 || y == 280) 0xff76817a.toInt() else 0xff4d605c.toInt())
        val asphalt = intArrayOf(0xff4b605a.toInt(), 0xff354946.toInt(), 0xff57645f.toInt())
        repeat(340) { art.dot(random.nextInt(240), random.nextInt(251, 320), asphalt[random.nextInt(asphalt.size)]) }
        return bitmap
    }

    private fun blend(a: Int, b: Int, t: Float): Int {
        fun mix(from: Int, to: Int) = (from + (to - from) * t).roundToInt()
        return Color.rgb(mix(Color.red(a), Color.red(b)), mix(Color.green(a), Color.green(b)), mix(Color.blue(a), Color.blue(b)))
    }

    private class Art(private val canvas: Canvas) {
        private val paint = Paint(0)

        fun rect(l: Int, t: Int, r: Int, b: Int, color: Int) {
            paint.color = color
            canvas.drawRect(l.toFloat(), t.toFloat(), r.toFloat(), b.toFloat(), paint)
        }

        fun dot(x: Int, y: Int, color: Int) = rect(x, y, x + 1, y + 1, color)

        fun line(x: Float, y: Float, x2: Float, y2: Float, width: Float, color: Int) {
            paint.color = color
            paint.strokeWidth = width
            canvas.drawLine(x, y, x2, y2, paint)
        }
    }
}
