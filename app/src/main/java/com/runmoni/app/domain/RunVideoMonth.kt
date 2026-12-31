package com.runmoni.app.domain

import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale

/** Only month-level totals. Never give the painter the history, exact dates or raw route. */
internal data class RunVideoMonth private constructor(
    val title: String, val runs: Int, val days: Int, val kilometers: String?,
    val activeTime: String?, val watchElapsed: String?, val interrupted: Boolean,
    val outline: RunShareRoute?,
) {
    companion object {
        fun from(anchor: RunRecord, history: List<RunRecord>, zone: ZoneId, protectedOutline: RunShareRoute? = null): RunVideoMonth? {
            val month = YearMonth.from(Instant.ofEpochMilli(anchor.startedAtMillis).atZone(zone))
            val from = month.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val end = month.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val rows = history.filter { r ->
                r.id.isNotBlank() && r.startedAtMillis > 0 && r.startedAtMillis in from until end &&
                    r.finishedAtMillis >= r.startedAtMillis && r.distanceMeters.isFinite() && r.distanceMeters >= 0 &&
                    r.activeDurationMillis in 0..604_800_000L &&
                    (r.watchSource == null || r.elapsedDurationMillis in 0..604_800_000L)
            }.distinctBy { it.id }
            if (rows.none { it.id == anchor.id && it.startedAtMillis == anchor.startedAtMillis }) return null
            val meters = rows.sumOf { it.distanceMeters }
            if (!meters.isFinite()) return null
            val distance = if (meters > 0) String.format(Locale.ROOT, "%.2f", meters / 1000) else null
            if (distance != null && distance.length > 18) return null
            val days = rows.map { Instant.ofEpochMilli(it.startedAtMillis).atZone(zone).dayOfMonth }.distinct().size
            val active = rows.filter { it.watchSource == null }.sumOf { it.activeDurationMillis }
            val elapsed = rows.filter { it.watchSource != null }.sumOf {
                it.elapsedDurationMillis.takeIf { duration -> duration > 0 } ?: it.activeDurationMillis
            }
            return RunVideoMonth("${month.year}년 ${month.monthValue}월", rows.size, days, distance, time(active),
                time(elapsed), rows.any { it.interrupted }, protectedOutline)
        }

        private fun time(ms: Long): String? {
            val s = ms / 1000
            return if (ms <= 0L) null else String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
        }
    }
}
