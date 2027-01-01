package com.runmoni.app.domain

internal data class ShoeMileage(val shoe: Int, val before: Double, val after: Double)

internal fun shoeMileageChanges(totals: Map<Int, Double>, distance: Double, old: Int, next: Int): List<ShoeMileage> {
    if (old == next || !distance.isFinite() || distance <= 0) return emptyList()
    return listOf(old, next).filter { it > 0 }.map { shoe ->
        val total = totals[shoe] ?: 0.0
        ShoeMileage(shoe, total, if (shoe == old) (total - distance).coerceAtLeast(0.0) else total + distance)
    }
}
