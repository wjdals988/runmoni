package com.runmoni.app.sharing

import org.junit.Assert.*
import org.junit.Test

class FootagePlacementTest {
    @Test fun bothLayersHaveIndependentPositionsAndStayWithinTheFrame() {
        val original = FootagePlacement.preset(true)
        val moved = FootageLayer.METRICS.shift(original, .35f, .72f)
        assertEquals(original.runner, moved.runner)
        val adjusted = FootageLayer.RUNNER.shift(moved, -4f, -.8f)
        assertEquals(moved.metrics, adjusted.metrics)
        for (width in listOf(720f, 1280f, 2880f)) for (height in listOf(720f, 1280f, 2880f)) {
            for (item in FootageLayer.entries) {
                for (position in listOf(original, moved, adjusted, item.shift(adjusted, 8f, 8f))) {
                    assertTrue(item.left(position, width) >= 40f)
                    assertTrue(item.top(position, height) >= 40f)
                    assertTrue(item.left(position, width) + item.width <= width - 40f)
                    assertTrue(item.top(position, height) + item.height <= height - 40f)
                }
            }
        }
    }

    @Test fun presetKeepsTheOldExportCorners() {
        val right = FootagePlacement.preset(true)
        assertEquals(40f, FootageLayer.METRICS.left(right, 720f), 0f)
        assertEquals(508f, FootageLayer.RUNNER.left(right, 720f), 0f)
        assertEquals(982f, FootageLayer.RUNNER.top(right, 1280f), 0f)
        assertEquals(40f, FootageLayer.RUNNER.left(FootagePlacement.preset(false), 720f), 0f)
    }

    @Test fun checkpointsUseActualEncodedFramesAtBothFrameRates() {
        for (fps in listOf(24, 30)) for (length in listOf(1L, 1752L, 5000L, 10000L, 30000L)) {
            val times = generateSequence(0L) { it + 1 }.map { it * 1_000_000 / fps }
                .takeWhile { it < length * 1000 }.toList()
            assertEquals(listOf(times.first(), times[times.size / 2], times.last()),
                (0..2).map { reviewTimeUs(length, fps, it) })
        }
    }
}
