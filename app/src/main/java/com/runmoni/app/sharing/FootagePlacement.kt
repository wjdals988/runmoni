package com.runmoni.app.sharing

/** Fractions of the travel available to each layer. Preview and export use the same 720-unit short edge. */
internal data class LayerPosition(val x: Float, val y: Float) {
    init { require(x in 0f..1f && y in 0f..1f) }
    fun shift(dx: Float, dy: Float) = LayerPosition((x + dx).coerceIn(0f, 1f), (y + dy).coerceIn(0f, 1f))
}

internal data class FootagePlacement(val metrics: LayerPosition, val runner: LayerPosition) {
    companion object {
        fun preset(right: Boolean) = FootagePlacement(
            LayerPosition(if (right) 0f else 1f, 0f), LayerPosition(if (right) 1f else 0f, 1f))
    }
}

internal enum class FootageLayer(val width: Float, val height: Float) {
    METRICS(310f, 200f), RUNNER(172f, 258f);

    fun travelX(frameWidth: Float) = frameWidth - width - 80f
    fun travelY(frameHeight: Float) = frameHeight - height - 80f
    fun pick(layout: FootagePlacement) = if (this == RUNNER) layout.runner else layout.metrics
    fun left(layout: FootagePlacement, frameWidth: Float) = 40f + travelX(frameWidth) * pick(layout).x
    fun top(layout: FootagePlacement, frameHeight: Float) = 40f + travelY(frameHeight) * pick(layout).y
    fun shift(layout: FootagePlacement, dx: Float, dy: Float): FootagePlacement {
        val position = pick(layout).shift(dx, dy)
        return if (this == RUNNER) layout.copy(runner = position) else layout.copy(metrics = position)
    }
}

/** The encoder emits frame n at floor(n * 1_000_000 / fps), strictly before the end. */
internal fun reviewTimeUs(durationMs: Long, fps: Int, moment: Int): Long {
    require(durationMs in 1..30_000 && fps in setOf(24, 30) && moment in 0..2)
    val frameCount = (durationMs * fps + 999L) / 1000L
    val index = when (moment) {
        0 -> 0L
        1 -> frameCount / 2
        else -> frameCount - 1
    }
    return index * 1_000_000L / fps
}
