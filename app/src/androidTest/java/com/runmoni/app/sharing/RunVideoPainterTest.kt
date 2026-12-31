package com.runmoni.app.sharing

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.PathMeasure
import androidx.core.graphics.drawable.toBitmap
import androidx.test.platform.app.InstrumentationRegistry
import com.runmoni.app.R
import com.runmoni.app.avatar.ApprovedAvatarRenderer
import com.runmoni.app.domain.AvatarStyle
import com.runmoni.app.domain.RunRecord
import com.runmoni.app.domain.RunShareContent
import com.runmoni.app.domain.RunShareRoute
import com.runmoni.app.domain.RunVideoMode
import com.runmoni.app.domain.RoutePrivacy
import com.runmoni.app.domain.RunVideoMonth
import com.runmoni.app.domain.TrackPoint
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class RunVideoPainterTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val start = 1_800_000_000_000L
    private val content = requireNotNull(RunShareContent.from(
        RunRecord("video-painter-fixture", start, start + 1_635_000, 5_000.0, 1_635_000),
    ))

    @Test fun monthlyOutlineAnimatesWithoutJoiningHiddenSegments() {
        val points = (0..40).filterNot { it in 16..24 }.map {
            TrackPoint(it, 37.0, 127.0 + it*.001, 4f, start + it * 20_000L, segment = if (it < 20) 0 else 1)
        }
        val record = RunRecord("month", start, start + 800_000, 3500.0, 800_000, points = points)
        val safe = RoutePrivacy.checkedSegments(points, 200, emptyList())
        val outline = requireNotNull(RunShareRoute.outlineOf(safe))
        assertEquals(2, outline.segments.size)
        val summary = requireNotNull(RunVideoMonth.from(record, listOf(record), java.time.ZoneOffset.UTC, outline))
        val painter = RunVideoPainter(requireNotNull(RunShareContent.from(record)), null, emptyList(), month = summary)
        val frame = Bitmap.createBitmap(720, 1280, Bitmap.Config.ARGB_8888)
        try {
            painter.draw(Canvas(frame), RunVideoMode.MONTH, 0, 10_000)
            val pending = frame.getPixel(190, 780)
            painter.draw(Canvas(frame), RunVideoMode.MONTH, 9000, 10_000)
            assertNotEquals(pending, frame.getPixel(190, 780))
            assertEquals(frame.getPixel(190, 780), frame.getPixel(510, 780))
            assertEquals(frame.getPixel(0, 0), frame.getPixel(360, 780))
        } finally { frame.recycle() }
    }

    @Test fun footageTransparencyKeepsTheNumbersOpaque() {
        val frame = Bitmap.createBitmap(720, 1280, Bitmap.Config.ARGB_8888)
        try {
            fun alphaAt(percent: Int): Int {
                frame.eraseColor(0)
                RunVideoPainter(content, null, emptyList(), transparency = percent)
                    .draw(Canvas(frame), RunVideoMode.FOOTAGE, 0, 1000)
                assertTrue((80..138).any { y -> (60..320).any { x -> android.graphics.Color.alpha(frame.getPixel(x, y)) == 255 } })
                return android.graphics.Color.alpha(frame.getPixel(290, 60))
            }
            assertEquals(255, alphaAt(0))
            assertTrue(alphaAt(50) in 127..128)
            assertEquals(0, alphaAt(100))
            capture(frame, "video-record-cutout")
        } finally {
            frame.recycle()
        }
    }

    @Test fun completedTraceContainsSeparateContoursAndHidesTheGapMarker() {
        val route = requireNotNull(RunShareRoute.from(listOf(
            TrackPoint(0, 37.0, 127.000, 5f, start),
            TrackPoint(1, 37.0, 127.001, 5f, start + 30_000),
            TrackPoint(2, 37.0, 127.003, 5f, start + 60_000, segment = 1),
            TrackPoint(3, 37.0, 127.004, 5f, start + 90_000, segment = 1),
        )))
        val trace = RunVideoCourseTrace(videoTestMap(route))
        val gap = trace.position(.5f)
        assertTrue(gap.betweenSegments)
        assertFalse(trace.position(.25f).betweenSegments)
        assertFalse(trace.position(.75f).betweenSegments)

        val preceding = PathMeasure(trace.pathThrough(.5f), false)
        assertTrue(preceding.length > 0)
        assertFalse(preceding.nextContour())

        val completed = PathMeasure(trace.pathThrough(1f), false)
        assertTrue(completed.length > 0)
        assertTrue(completed.nextContour())
        assertTrue(completed.length > 0)
        assertFalse(completed.nextContour())
    }

    @Test fun threeVideoFormatsUseTheirOwnCanvasAndTheCardAndCourseHoldTheirEnd() {
        val route = requireNotNull(RunShareRoute.from(listOf(
            TrackPoint(0, 37.0000, 127.0000, 5f, start),
            TrackPoint(1, 37.0011, 127.0002, 5f, start + 30_000),
            TrackPoint(2, 37.0014, 127.0013, 5f, start + 60_000),
            TrackPoint(3, 37.0008, 127.0022, 5f, start + 90_000),
            TrackPoint(4, 37.0003, 127.0021, 5f, start + 120_000, segment = 1),
            TrackPoint(5, 36.9998, 127.0010, 5f, start + 150_000, segment = 1),
            TrackPoint(6, 37.0000, 127.0000, 5f, start + 180_000, segment = 1),
        )))
        val renderer = ApprovedAvatarRenderer(context)
        val outfit = AvatarStyle(top = 1)
        val frames = List(ApprovedAvatarRenderer.FRAMES) { renderer.renderForDisplay(it, running = true, style = outfit) }
        val mark = context.getDrawable(R.mipmap.ic_launcher_round)?.toBitmap(72, 72)
        val map = videoTestMap(route).copy(attribution = "OpenFreeMap · © OpenMapTiles · © OpenStreetMap contributors")
        val painter = RunVideoPainter(content, map, frames, mark)
        val first = Bitmap.createBitmap(360, 640, Bitmap.Config.ARGB_8888)
        val second = Bitmap.createBitmap(360, 640, Bitmap.Config.ARGB_8888)
        try {
            fun draw(bitmap: Bitmap, mode: RunVideoMode, time: Long, duration: Long, right: Boolean = true) {
                painter.draw(Canvas(bitmap), mode, time, duration, right)
            }
            draw(first, RunVideoMode.CARD, 0, 5_000)
            draw(second, RunVideoMode.CARD, 4_180, 5_000)
            assertFalse(first.sameAs(second))
            draw(first, RunVideoMode.CARD, 4_900, 5_000)
            assertTrue(first.sameAs(second))
            val board = 0xff101010.toInt()
            assertEquals(board, second.getPixel(10, 615))
            capture(second, "video-card-5s-end")

            draw(first, RunVideoMode.COURSE, 3_500, 10_000)
            assertEquals(board, first.getPixel(350, 20))
            fun hasCredit(bitmap: Bitmap) = (615..634).any { y ->
                (20..210).any { x -> bitmap.getPixel(x, y) != board }
            }
            assertFalse(hasCredit(first))
            capture(first, "video-course-10s-tracking")
            draw(second, RunVideoMode.COURSE, 8_900, 10_000)
            assertFalse(first.sameAs(second))
            draw(first, RunVideoMode.COURSE, 9_900, 10_000)
            assertTrue(first.sameAs(second))
            assertTrue(hasCredit(second))
            capture(second, "video-course-10s-end")
            RunVideoPainter(content, map, frames, mark, transparency = 50)
                .draw(Canvas(first), RunVideoMode.COURSE, 9_900, 10_000)
            assertTrue(first.sameAs(second))
            RunVideoPainter(content, map, frames, mark, transparency = 100)
                .draw(Canvas(first), RunVideoMode.COURSE, 9_900, 10_000)
            assertTrue((150 until 510).any { y -> (0 until first.width).any { x -> first.getPixel(x, y) == 0xffbe4e2d.toInt() } })
            assertTrue(first.sameAs(second))
            capture(first, "video-course-opaque")

            val backdrop = 0xff467894.toInt()
            first.eraseColor(backdrop)
            draw(first, RunVideoMode.FOOTAGE, 200, 2_000)
            assertEquals(backdrop, first.getPixel(180, 320))
            assertNotEquals(backdrop, first.getPixel(26, 34))
            assertEquals(backdrop, first.getPixel(332, 34))
            first.eraseColor(backdrop)
            draw(first, RunVideoMode.FOOTAGE, 200, 2_000, right = false)
            assertEquals(backdrop, first.getPixel(180, 320))
            assertEquals(backdrop, first.getPixel(26, 34))
            assertNotEquals(backdrop, first.getPixel(332, 34))
        } finally {
            first.recycle()
            second.recycle()
            mark?.recycle()
        }
    }

    private fun capture(bitmap: Bitmap, name: String) {
        val directory = File(context.cacheDir, "design-review").apply { mkdirs() }
        File(directory, name + ".png").outputStream().use {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }
}
