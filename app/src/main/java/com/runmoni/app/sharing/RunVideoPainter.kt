package com.runmoni.app.sharing

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Shader
import androidx.compose.ui.graphics.toArgb
import com.runmoni.app.ui.RunmoniTrack
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import com.runmoni.app.avatar.Stride
import com.runmoni.app.domain.RunShareContent
import com.runmoni.app.domain.GhostReplay
import com.runmoni.app.domain.RunVideoMode
import com.runmoni.app.domain.RunVideoMonth
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** A painter belongs to one sequential export or preview worker. */
internal class RunVideoPainter(
    private val content: RunShareContent,
    private val map: RunVideoMap?,
    avatarFrames: List<Bitmap>,
    private val brandMark: Bitmap? = null,
    private val transparency: Int = 0,
    private val replay: GhostReplay.Window? = null,
    private val previousFrames: List<Bitmap> = emptyList(),
    private val placement: FootagePlacement? = null,
    private val month: RunVideoMonth? = null,
) {
    private val frames = avatarFrames.toList()
    private val trace = map?.let(::RunVideoCourseTrace)
    private val monthTrace = month?.outline?.let { RunVideoCourseTrace(it.segments, 400, 400) }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pixel = Paint()
    private val filtered = Paint(Paint.FILTER_BITMAP_FLAG)
    private val target = RectF()
    private val cardShade = Paint().apply {
        shader = LinearGradient(0f,0f,0f,440f,
            intArrayOf(VideoBoard, 0xe6101010.toInt(), 0x00101010),
            floatArrayOf(0f,.30f,1f), Shader.TileMode.CLAMP)
    }
    private val stripe = Path()
    private val courseHalo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xfffff5dc.toInt()
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val courseLine = Paint(courseHalo).apply { color = 0xffbe4e2d.toInt() }

    fun draw(canvas: Canvas, mode: RunVideoMode, timeMs: Long, durationMs: Long, overlayRight: Boolean = true) {
        val duration = durationMs.coerceAtLeast(1)
        val time = timeMs.coerceIn(0, duration)
        val state = canvas.save()
        try {
            if (mode == RunVideoMode.FOOTAGE) {
                val scale = min(canvas.width, canvas.height) / 720f
                if (scale <= 0f) return
                canvas.scale(scale, scale)
                drawFootage(canvas, canvas.width / scale, canvas.height / scale, time, overlayRight)
                return
            }
            val scale = min(canvas.width / VideoWidth, canvas.height / VideoHeight)
            if (scale <= 0f) return
            canvas.drawColor(VideoBoard)
            canvas.translate((canvas.width - VideoWidth * scale) / 2, (canvas.height - VideoHeight * scale) / 2)
            canvas.scale(scale, scale)
            canvas.clipRect(0f, 0f, VideoWidth, VideoHeight)
            val fraction = (time.toDouble() / duration).toFloat()
            when (mode) {
                RunVideoMode.MONTH -> drawMonth(canvas, requireNotNull(month), time, fraction)
                RunVideoMode.CARD -> drawCard(canvas, time, duration, fraction)
                RunVideoMode.COURSE -> drawCourse(canvas, time, duration, fraction)
                RunVideoMode.FOOTAGE -> Unit
            }
        } finally {
            canvas.restoreToCount(state)
        }
    }

    private fun drawMonth(canvas: Canvas, summary: RunVideoMonth, time: Long, fraction: Float) {
        val coral = 0xffff937f.toInt()
        val rule = 0xff434346.toInt()
        brand(canvas, 52f, 59f)
        text(canvas, "MONTHLY   /   RECAP", 666f, 93f, 23f, coral, Strong, alignRight = true)
        rectangle(canvas, 54f, 125f, 666f, 127f, rule)
        text(canvas, "${summary.title}   /   월간 결산", 54f, 185f, 32f, LightInk, Strong)
        val distance = summary.kilometers
        metricValue(canvas, distance ?: summary.runs.toString(), if (distance == null) "회" else "km",
            48f, 333f, 162f, 616f, LightInk, Black)
        val twoClocks = summary.activeTime != null && summary.watchElapsed != null
        val headline = if (distance == null) "월간 러닝 횟수" else "러닝 ${summary.runs}회"
        text(canvas, if (twoClocks) "$headline    ·    달린 날 ${summary.days}일" else headline,
            54f, 397f, 32f, coral, Strong)
        val progress = (fraction / .86f).coerceIn(0f, 1f)
        val motionTime = min(time, 8600L)
        val route = monthTrace
        if (route != null) {
            val state = canvas.save()
            canvas.translate(160f, 580f)
            courseLine.color = rule
            courseLine.strokeWidth = 11f
            canvas.drawPath(route.pathThrough(1f), courseLine)
            courseLine.color = coral
            canvas.drawPath(route.pathThrough(progress), courseLine)
            val marker = route.position(progress)
            if (!marker.betweenSegments) {
                circle(canvas, marker.x, marker.y, 12f, LightInk)
                avatar(canvas, marker.x - 53f, marker.y - 155f, 106f, motionTime, marker.facingLeft)
            }
            canvas.restoreToCount(state)
        } else {
            // A straight progress bar, never a fictional route.
            val x = mix(152f, 568f, progress)
            for (i in 0..4) {
                val y = 806f + i * 17f
                rectangle(canvas, 54f, y, 666f, y + 3f, rule)
                rectangle(canvas, 54f, y, x, y + 3f, coral)
            }
            avatar(canvas, x - 100f, 536f, 200f, motionTime)
        }
        rectangle(canvas, 54f, 1020f, 666f, 1022f, rule)
        fun stat(x: Float, label: String, value: String) {
            text(canvas, label, x, 1082f, 26f, SoftInk, Strong)
            metricValue(canvas, value, "", x, 1152f, 57f, 292f, LightInk, Condensed)
        }
        summary.activeTime?.let { stat(54f, "러닝 시간", it) }
        summary.watchElapsed?.let { stat(if (summary.activeTime == null) 54f else 370f, "워치 전체 경과", it) }
        if (!twoClocks) stat(if (summary.activeTime == null && summary.watchElapsed == null) 54f else 370f,
            "달린 날", "${summary.days}일")
        text(canvas, if (route == null) "MONTH IN MOTION" else "대표 코스  /  보호 구간 제외", 54f, 1218f, 22f, SoftInk)
        if (summary.interrupted) text(canvas, "중단 기록 포함", 666f, 1218f, 22f, SoftInk, alignRight = true)
    }

    private fun drawCard(canvas: Canvas, time: Long, duration: Long, fraction: Float) {
        val travel = (fraction / .8f).coerceAtMost(1f)
        val motionTime = min(time, (duration * .8).toLong())
        target.set(0f, 0f, VideoWidth, 960f)
        canvas.drawBitmap(RunVideoBackdrops.waterfront, null, target, pixel)
        drawWaterfrontForeground(canvas, travel)
        canvas.drawRect(0f,0f,VideoWidth,440f,cardShade)
        brand(canvas, 52f, 59f)
        text(canvas, if (content.indoor) "실내 러닝" else "러닝 하이라이트", 665f, 93f, 23f, SoftInk, alignRight = true)
        rectangle(canvas, 54f, 125f, 666f, 126f, 0xff525252.toInt())
        text(canvas, if (content.timeOnly) content.timeLabel else DistanceLabel, 52f, 177f, 27f, LightInk, Strong)
        metricValue(canvas, if (content.timeOnly) content.duration else content.distance, if (content.timeOnly) "" else "km", 45f, 320f, 154f, 605f, LightInk, Black)
        val runnerX = 80f + travel * 347f
        if (frames.isNotEmpty()) {
            oval(canvas, runnerX + 36, 831f, runnerX + 204, 851f, 0xff344747.toInt())
            avatar(canvas, runnerX, 520f, 220f, motionTime)
        }
        rectangle(canvas, 0f, 955f, VideoWidth, 960f, LightInk)
        if (content.timeOnly) {
            text(canvas, if (content.indoor) "실내 러닝 완료" else "러닝 완료", 54f, 1084f, 45f, LightInk, Strong)
            return
        }
        text(canvas, content.timeLabel, 54f, 1036f, 25f, SoftInk)
        text(canvas, "평균 페이스", 385f, 1036f, 25f, SoftInk)
        metricValue(canvas, content.duration, "", 51f, 1124f, 74f, 311f, LightInk, Condensed)
        metricValue(canvas, content.pace, paceSuffix(), 383f, 1124f, 74f, 280f, LightInk, Condensed)
        rectangle(canvas, 54f, 1168f, 666f, 1169f, 0xff404040.toInt())
        text(canvas, if (content.interrupted) "중단 구간 포함" else "러닝 기록", 54f, 1220f, 25f, LightInk, Strong)
    }

    private fun drawWaterfrontForeground(canvas: Canvas, travel: Float) {
        val terrain = canvas.save()
        canvas.scale(3f, 3f)
        for (index in 0 until 24) {
            val x = ((index * 83 + (3 * sin(travel * 7.1 + index)).roundToInt()) % 265).toFloat() - 13f
            val y = 216f + (index * 11 % 24)
            rectangle(canvas, x, y, x + 4 + (index * 7 % 12), y + 1f, 0xffa8a09a.toInt(), pixel)
        }
        val railingOffset = (travel * 104).roundToInt() % 40
        for (x in -40..280 step 40) {
            val left = (x - railingOffset).toFloat()
            rectangle(canvas, left, 234f, left + 2f, 249f, 0xff445f60.toInt(), pixel)
        }
        rectangle(canvas, 0f, 233f, 240f, 234f, 0xffacaaa0.toInt(), pixel)
        rectangle(canvas, 0f, 234f, 240f, 235f, 0xff607879.toInt(), pixel)
        val laneOffset = (travel * 229).roundToInt() % 66
        for (x in -66..306 step 66) {
            val start = (x - laneOffset).toFloat()
            rectangle(canvas, start, 292f, start + 26f, 294f, 0xffd3c7a0.toInt(), pixel)
        }
        val finish = (410 - travel * 232).roundToInt()
        if (finish <= 267) {
            for (row in 0 until 15) {
                val y = 251f + row * 4f
                val x = finish - row * 1.4f
                for (column in 0..1) {
                    val left = x + column * 4
                    stripe.rewind()
                    stripe.moveTo(left, y)
                    stripe.lineTo(left + 4, y)
                    stripe.lineTo(left + 3, y + 4)
                    stripe.lineTo(left - 1, y + 4)
                    stripe.close()
                    pixel.color = if ((row + column) % 2 == 0) 0xffe5ddc2.toInt() else 0xff35474a.toInt()
                    canvas.drawPath(stripe, pixel)
                }
            }
        }
        canvas.restoreToCount(terrain)
    }

    private fun drawCourse(canvas: Canvas, time: Long, duration: Long, fraction: Float) {
        val routeTrace = requireNotNull(trace) { "재생할 러닝 경로가 없어요." }
        val snapshot = requireNotNull(map)
        brand(canvas, 47f, 32f)
        text(canvas, if (replay == null) "코스 드론뷰" else "고스트 러너 · 위치 보간", 46f, 142f, 55f, LightInk, Black)
        metricValue(canvas, snapshot.attribution, "", 46f, 185f, 21f, 630f, SoftInk, Regular)
        val progress = smooth((fraction - .024f) / .745f)
        val wide = smooth((fraction - .67f) / .175f)
        val current = routeTrace.position(progress)
        val mapWidth = snapshot.bitmap.width.toFloat()
        val mapHeight = snapshot.bitmap.height.toFloat()
        val boardHeight = 849f
        val cover = maxOf(VideoWidth / mapWidth, boardHeight / mapHeight)
        val overview = min(548f / routeTrace.width.coerceAtLeast(1f), 648f / routeTrace.height.coerceAtLeast(1f))
            .coerceIn(cover, maxOf(cover, 1.1f))
        val zoom = mix(maxOf(1.49f, overview * 1.7f), overview, wide)
        val halfWidth = (VideoWidth / (2 * zoom)).coerceAtMost(mapWidth / 2)
        val halfHeight = (boardHeight / (2 * zoom)).coerceAtMost(mapHeight / 2)
        // Ease the camera through corners without smoothing or bridging the GPS track.
        val before = routeTrace.position(progress - .009f)
        val after = routeTrace.position(progress + .009f)
        val focusX = (before.x + 2*current.x + after.x) * .25f
        val focusY = (before.y + 2*current.y + after.y) * .25f
        val cameraX = mix(focusX, routeTrace.centerX, wide).coerceIn(halfWidth, mapWidth - halfWidth)
        val cameraY = mix(focusY, routeTrace.centerY - 21f, wide).coerceIn(halfHeight, mapHeight - halfHeight)
        val board = canvas.save()
        canvas.clipRect(0f, 204f, VideoWidth, 1053f)
        canvas.translate(VideoWidth / 2, 628.5f)
        canvas.scale(zoom, zoom)
        canvas.translate(-cameraX, -cameraY)
        target.set(0f, 0f, mapWidth, mapHeight)
        canvas.drawBitmap(snapshot.bitmap, null, target, filtered)
        courseHalo.strokeWidth = 12f / zoom
        courseLine.strokeWidth = 7f / zoom
        val traveled = routeTrace.pathThrough(progress)
        canvas.drawPath(traveled, courseHalo)
        canvas.drawPath(traveled, courseLine)
        circle(canvas, routeTrace.start.x, routeTrace.start.y, 9f / zoom, 0xfffff6dc.toInt())
        circle(canvas, routeTrace.start.x, routeTrace.start.y, 6f / zoom, 0xff163e3e.toInt())
        val clock = replay?.frameAt(progress)
        if (clock != null) {
            val prior = replay.previousPosition(clock)?.let { routeTrace.position(it) }
            if (prior != null && !prior.betweenSegments) {
                val width = 57f / zoom
                filtered.alpha = 158
                avatar(canvas, prior.x - width, prior.y - width * 1.6f, width, min(time, (duration * .78).toLong()),
                    prior.facingLeft, previousFrames)
                filtered.alpha = 255
            }
        }
        // The camera crosses gaps alone; only the recorded trace carries a runner.
        if (!current.betweenSegments) {
            if (frames.isEmpty()) {
                circle(canvas, current.x, current.y, 8f / zoom, VideoBoard)
            } else {
                val runnerWidth = 57f / zoom
                oval(canvas, current.x - 13f / zoom, current.y - 3f / zoom, current.x + 13f / zoom,
                    current.y + 6f / zoom, 0xff4e6e60.toInt())
                avatar(canvas, current.x - runnerWidth / 2, current.y - runnerWidth * 1.5f + 3f / zoom, runnerWidth,
                    min(time, (duration * .78).toLong()), current.facingLeft)
            }
        }
        canvas.restoreToCount(board)

        roundRectangle(canvas, 28f, 229f, 266f, 287f, 27f, VideoBoard)
        val progressLabel = when {
            replay != null && progress >= 1f -> "완주 · ${replay.finish.leadLabel}"
            clock != null -> clock.leadLabel
            progress >= 1f -> "재생 완료"
            current.betweenSegments -> "다음 기록 구간"
            else -> "경로 재생 " + (progress * 100).toInt() + "%"
        }
        metricValue(canvas, progressLabel, "", 52f, 267f, 25f, 196f, LightInk, Strong)
        rectangle(canvas, 0f, 1050f, VideoWidth, 1055f, 0xff404040.toInt())
        rectangle(canvas, 0f, 1050f, VideoWidth * progress, 1055f, LightInk)
        text(canvas, DistanceLabel, 48f, 1128f, 23f, SoftInk)
        text(canvas, content.timeLabel, 321f, 1128f, 23f, SoftInk)
        text(canvas, "평균 페이스", 516f, 1128f, 23f, SoftInk)
        metricValue(canvas, content.distance, "km", 45f, 1207f, 76f, 260f, LightInk, Black)
        metricValue(canvas, content.duration, "", 320f, 1207f, 55f, 185f, LightInk, Condensed)
        metricValue(canvas, content.pace, paceSuffix(), 515f, 1207f, 55f, 157f, LightInk, Condensed)
        // Standalone exports cannot rely on a clickable description. Keep the
        // providers by the map and fade in the licence URL in the end credits.
        val visibility = smooth((fraction-.68f)/.02f)
        if (visibility > 0f) {
            val credit = (SoftInk and 0xffffff) or ((visibility*255).roundToInt() shl 24)
            text(canvas, "openstreetmap.org/copyright", 48f, 1256f, 22f, credit)
        }
    }

    fun drawFootage(canvas: Canvas, width: Float, height: Float, time: Long,
                    overlayRight: Boolean, layout: FootagePlacement = placement ?: FootagePlacement.preset(overlayRight)) {
        val panel = FootageLayer.METRICS
        val panelWidth = panel.width
        val x = panel.left(layout, width)
        val y = panel.top(layout, height)
        // Only the plate behind the metrics is adjustable. Leave the source pixels intact at 100%.
        if (transparency < 100) {
            roundRectangle(canvas, x, y, x + panelWidth, y + 200, 19f, backgroundColor(0xff101010.toInt(), transparency))
        }
        ink.setShadowLayer(3f, 0f, 1f, 0xff000000.toInt())
        if (content.timeOnly) {
            text(canvas, if (content.indoor && !content.watchElapsed) "실내 러닝" else content.timeLabel, x + 21, y + 45, 24f, SoftInk)
            metricValue(canvas, content.duration, "", x + 20, y + 143, 78f, panelWidth - 39, LightInk, Black)
        } else {
            text(canvas, if (content.indoor) "실내 거리" else DistanceLabel, x + 21, y + 36, 24f, SoftInk)
            metricValue(canvas, content.distance, "km", x + 20, y + 100, 64f, panelWidth - 39, LimeInk, Black)
            text(canvas, content.timeLabel, x + 21, y + 137, 19f, SoftInk)
            text(canvas, "평균 페이스", x + 154, y + 137, 19f, SoftInk)
            metricValue(canvas, content.duration, "", x + 21, y + 177, 34f, 126f, LightInk, Condensed)
            metricValue(canvas, content.pace, paceSuffix(), x + 154, y + 177, 34f, 135f, LightInk, Condensed)
        }
        ink.clearShadowLayer()
        if (frames.isNotEmpty()) {
            val runner = FootageLayer.RUNNER
            val runnerWidth = runner.width
            val left = runner.left(layout, width)
            val ground = runner.top(layout, height) + runner.height
            oval(canvas, left + 27f, ground - 8f, left + runnerWidth - 21f, ground + 7f, 0x70243936)
            avatar(canvas, left, ground - runnerWidth * 1.5f, runnerWidth, time, mirror = overlayRight)
        }
    }

    private fun brand(canvas: Canvas, x: Float, top: Float) {
        val logo = brandMark?.takeUnless { it.isRecycled }
        if (logo != null) {
            target.set(x, top, x + 44, top + 44)
            canvas.drawBitmap(logo, null, target, filtered)
        }
        text(canvas, "runmoni", x + if (logo == null) 0f else 55f, top + 34f, 32f, LightInk, Black)
    }

    private fun avatar(canvas: Canvas, x: Float, y: Float, width: Float, time: Long, mirror: Boolean = false, poses: List<Bitmap> = frames) {
        val bitmap = poses.getOrNull(Stride.index(time, poses.size)) ?: return
        if (bitmap.isRecycled) return
        target.set(x, y, 0f, 0f)
        target.right = target.left + width
        target.bottom = target.top + width * bitmap.height / bitmap.width
        val state = canvas.save()
        if (mirror) canvas.scale(-1f, 1f, target.centerX(), target.centerY())
        canvas.drawBitmap(bitmap, null, target, filtered)
        canvas.restoreToCount(state)
    }

    private fun metricValue(canvas: Canvas, value: String, suffix: String, x: Float, baseline: Float,
                            size: Float, maxWidth: Float, color: Int, face: Typeface) {
        val suffixSize = (size * .36f).coerceIn(15f, 46f)
        ink.typeface = Strong
        ink.textSize = suffixSize
        val suffixWidth = if (suffix.isEmpty()) 0f else ink.measureText(suffix) + 10
        ink.typeface = face
        ink.textSize = size
        val measured = ink.measureText(value).coerceAtLeast(1f)
        val fitted = min(size, size * ((maxWidth - suffixWidth).coerceAtLeast(1f) / measured))
        text(canvas, value, x, baseline, fitted, color, face)
        if (suffix.isNotEmpty()) {
            val suffixX = x + ink.measureText(value) + 10
            text(canvas, suffix, suffixX, baseline, suffixSize, if (color == LimeInk) LimeInk else SoftInk, Strong)
        }
    }

    private fun text(canvas: Canvas, value: String, x: Float, baseline: Float, size: Float, color: Int,
                     font: Typeface = Regular, alignRight: Boolean = false) {
        ink.color = color
        ink.typeface = font
        ink.textSize = size
        ink.textAlign = if (alignRight) Paint.Align.RIGHT else Paint.Align.LEFT
        canvas.drawText(value, x, baseline, ink)
    }

    private fun rectangle(canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float, color: Int, paint: Paint = ink) {
        paint.color = color
        canvas.drawRect(left, top, right, bottom, paint)
    }

    private fun roundRectangle(canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float, radius: Float, color: Int) {
        ink.color = color
        canvas.drawRoundRect(left, top, right, bottom, radius, radius, ink)
    }

    private fun circle(canvas: Canvas, x: Float, y: Float, radius: Float, color: Int) {
        ink.color = color
        canvas.drawCircle(x, y, radius, ink)
    }

    private fun oval(canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float, color: Int) {
        ink.color = color
        canvas.drawOval(left, top, right, bottom, ink)
    }

    private fun paceSuffix(): String = if (content.pace == "—") "" else "/km"

    private companion object {
        const val DistanceLabel = "러닝 거리"
        const val VideoWidth = 720f
        const val VideoHeight = 1280f
        val VideoBoard = RunmoniTrack.Board.toArgb()
        val LightInk = RunmoniTrack.OnBoard.toArgb()
        val SoftInk = RunmoniTrack.Detail.toArgb()
        val LimeInk = 0xffe1ff94.toInt()
        val Regular: Typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        val Strong: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val Black: Typeface = Typeface.create("sans-serif-black", Typeface.NORMAL)
        val Condensed: Typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)

        fun mix(from: Float, to: Float, fraction: Float): Float = from + (to - from) * fraction
        fun smooth(value: Float): Float {
            val t = value.coerceIn(0f, 1f)
            return t * t * (3 - 2 * t)
        }
    }
}
