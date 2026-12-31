package com.runmoni.app.data

import com.runmoni.app.domain.IndoorCommand

/** Guard the write as well as the sheet. A stale editor must never recreate a
 * deleted record, replace newer input, or change an imported/outdoor workout. */
internal fun StoredRun.corrected(change: IndoorCommand.Correct, wall: Long): StoredRun? {
    if (id != change.id || indoorEditedAt != change.expectedEditedAt || indoorSource == null ||
        watchSource != null || finishedAtMillis <= 0 || indoorSince != null || synced || mileage != 0 ||
        !change.valid() || change.millis == activeDurationMillis && change.meters == distanceMeters) return null
    // The console form uses finish time. Preserve it and any elapsed rest when correcting duration.
    val rest = (elapsedDurationMillis - activeDurationMillis).coerceAtLeast(0)
    val elapsed = change.millis + rest
    if (finishedAtMillis <= elapsed || finishedAtMillis > wall + 1000) return null
    return copy(
        distanceMeters = change.meters, activeDurationMillis = change.millis,
        elapsedDurationMillis = elapsed, startedAtMillis = finishedAtMillis - elapsed,
        originalIndoorMillis = originalIndoorMillis ?: activeDurationMillis,
        originalIndoorMeters = originalIndoorMeters ?: distanceMeters,
        indoorEditedAt = maxOf(wall, (indoorEditedAt ?: 0) + 1)
    )
}
