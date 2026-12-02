package com.runmoni.app.sharing

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** Static artwork has no location input. The illustration is composited below the separate route trace. */
internal object RunVideoBackdrops {
    val waterfront by lazy(::waterfrontBitmap)
    val course by lazy(::courseBitmap)
    val courseBounds = RectF(-220f, -220f, 2268f, 2268f)

    private fun waterfrontBitmap(): Bitmap {
        val bitmap = Bitmap.createBitmap(240, 320, Bitmap.Config.ARGB_8888)
        val art = Art(Canvas(bitmap), smooth = false)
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

    private fun courseBitmap(): Bitmap {
        val bitmap = Bitmap.createBitmap(1440, 1440, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(0xffd4dcc9.toInt())
        canvas.scale(bitmap.width / courseBounds.width(), bitmap.height / courseBounds.height())
        canvas.translate(-courseBounds.left, -courseBounds.top)
        val art = Art(canvas)
        val random = Random(912)
        val plots = intArrayOf(0xffd7dbcb.toInt(), 0xffd8decc.toInt(), 0xffd5dbcd.toInt(), 0xffd2d9ca.toInt())
        val road = 0xfff4f2e5.toInt()
        for (y in -1900..1900 step 100) for (x in -2000..2000 step 125)
            art.land(x + 5f, y + 6f, 114f, 89f, plots[random.nextInt(plots.size)])
        for (x in -2000..2000 step 125) art.planLine(x.toFloat(), -1900f, x.toFloat(), 1900f, 10f, road)
        for (y in -1900..1900 step 100) art.planLine(-2000f, y.toFloat(), 2000f, y.toFloat(), 10f, road)

        fun river(x: Int) = 454f + 76f * sin((x - 350f) / 265f)
        val riverColors = intArrayOf(0xffb4c8a8.toInt(), 0xff9dbfa9.toInt(), 0xff91b8b4.toInt(), 0xff87b0b2.toInt())
        for ((index, color) in riverColors.withIndex()) {
            val offset = index * 13f
            val upper = (-2060..2060 step 20).map { x -> courseProjection(x.toFloat(), river(x) + offset) }
            val lower = (2060 downTo -2060 step 20).map { x -> courseProjection(x.toFloat(), river(x) + 263f - offset) }
            art.polygon(upper + lower, color)
        }
        repeat(620) {
            val x = random.nextInt(-2000, 2000)
            val y = river(x) + random.nextInt(52, 216)
            art.planLine(x.toFloat(), y, x + random.nextInt(5, 36).toFloat(), y, 1f, 0xffa2c0bb.toInt())
        }

        val park = 0xffb4cba5.toInt()
        val bank = (520 downTo -540 step 20).map { x -> courseProjection(x.toFloat(), river(x) - 8f) }
        art.polygon(listOf(courseProjection(-540f, -470f), courseProjection(520f, -470f)) + bank, park)
        val walk = 0xffeee5c9.toInt()
        art.planLine(-530f, -290f, 470f, 190f, 8f, walk)
        art.planLine(-510f, 235f, 510f, -200f, 7f, walk)
        art.planLine(-350f, -460f, 210f, 368f, 6f, walk)

        val roofs = intArrayOf(0xffeff0de.toInt(), 0xffe9ecdc.toInt(), 0xffe5e9d7.toInt())
        for (y in -1500..1500 step 100) for (x in -1500..1500 step 125) {
            if (y > river(x) - 78 && y < river(x) + 294 || x in -650..540 && y in -500..465) continue
            for (index in 0..1) {
                art.building(x + index * 52f + 13f, y + random.nextInt(9, 22).toFloat(),
                    random.nextInt(23, 42).toFloat(), random.nextInt(23, 48).toFloat(),
                    random.nextInt(8, 24).toFloat(), roofs[random.nextInt(roofs.size)])
            }
        }
        for (x in listOf(-735, 640)) {
            val y = river(x)
            art.planLine(x.toFloat(), y - 130, x.toFloat(), y + 350, 21f, 0xff708e91.toInt())
            art.planLine(x.toFloat(), y - 130, x.toFloat(), y + 350, 13f, 0xffede5ce.toInt())
        }
        val trees = intArrayOf(0xff81a380.toInt(), 0xff8eab83.toInt(), 0xff9eb68b.toInt())
        repeat(420) {
            val x = random.nextInt(-530, 510)
            val y = random.nextInt(-460, 462)
            if (y < river(x) - 20 && kotlin.math.abs(y - (-290 + (x + 530) * .48f)) > 12 &&
                kotlin.math.abs(y - (235 - (x + 510) * .43f)) > 12 &&
                kotlin.math.abs(x - (-350 + (y + 460) * .68f)) > 12) {
                val p = courseProjection(x.toFloat(), y.toFloat())
                val radius = random.nextInt(2, 7).toFloat()
                art.oval(p.x - radius, p.y - radius + 2, p.x + radius + 2, p.y + 3, 0xff98b295.toInt())
                art.oval(p.x - radius, p.y - radius * 2, p.x + radius, p.y, trees[random.nextInt(trees.size)])
            }
        }
        return bitmap
    }

    private fun blend(a: Int, b: Int, t: Float): Int {
        fun mix(from: Int, to: Int) = (from + (to - from) * t).roundToInt()
        return Color.rgb(mix(Color.red(a), Color.red(b)), mix(Color.green(a), Color.green(b)), mix(Color.blue(a), Color.blue(b)))
    }

    private class Art(private val canvas: Canvas, smooth: Boolean = true) {
        private val paint = Paint(if (smooth) Paint.ANTI_ALIAS_FLAG else 0)
        private val path = Path()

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

        fun oval(l: Float, t: Float, r: Float, b: Float, color: Int) {
            paint.color = color
            canvas.drawOval(l, t, r, b, paint)
        }

        fun polygon(points: List<RunVideoCourseTrace.Position>, color: Int) {
            path.rewind()
            path.moveTo(points.first().x, points.first().y)
            for (index in 1 until points.size) path.lineTo(points[index].x, points[index].y)
            path.close()
            paint.color = color
            canvas.drawPath(path, paint)
        }

        fun land(x: Float, y: Float, w: Float, h: Float, color: Int) = polygon(
            listOf(courseProjection(x, y), courseProjection(x + w, y), courseProjection(x + w, y + h),
                courseProjection(x, y + h)), color)

        fun planLine(x: Float, y: Float, x2: Float, y2: Float, width: Float, color: Int) {
            val a = courseProjection(x, y)
            val b = courseProjection(x2, y2)
            line(a.x, a.y, b.x, b.y, width, color)
        }

        fun building(x: Float, y: Float, w: Float, h: Float, z: Float, roof: Int) {
            val top = listOf(courseProjection(x, y, z), courseProjection(x + w, y, z),
                courseProjection(x + w, y + h, z), courseProjection(x, y + h, z))
            val corner = courseProjection(x + w, y + h)
            polygon(listOf(courseProjection(x + w, y), corner, top[2], top[1]), 0xffa3b2a9.toInt())
            polygon(listOf(courseProjection(x, y + h), corner, top[2], top[3]), 0xffb3c0b3.toInt())
            polygon(top, roof)
        }
    }
}
