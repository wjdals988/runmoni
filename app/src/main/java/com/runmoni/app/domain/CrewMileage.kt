package com.runmoni.app.domain

import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.util.UUID

/** Opt-in, informal tally of summaries visible in one conversation. Never a reward ledger. */
internal object CrewMileage {
    private val summary = Regex("""러닝 인증 · (\d{1,6})m · (\d{1,5})초 · #([0-9a-f]{12})""")
    fun message(room: String, record: RunRecord): String? {
        if (room.isBlank() || record.id.isBlank() || record.watchSource != null || record.interrupted ||
            record.finishedAtMillis <= record.startedAtMillis || record.distanceMeters !in 1.0..300000.0 ||
            record.activeDurationMillis !in 1000L..86400000L) return null
        val tag = UUID.nameUUIDFromBytes("$room|${record.id}".toByteArray()).toString().replace("-","").take(12)
        return "러닝 인증 · ${record.distanceMeters.toInt()}m · ${record.activeDurationMillis/1000}초 · #$tag"
    }
    fun month(millis: Long, zone: ZoneId) = YearMonth.from(Instant.ofEpochMilli(millis).atZone(zone))
    fun total(messages: List<ChatMessage>, room: String, period: YearMonth, zone: ZoneId): Long {
        val seen = mutableSetOf<String>()
        return messages.sumOf { post ->
            val values = summary.matchEntire(post.body)?.groupValues
            if (post.roomId != room || values == null || month(post.createdAtMillis,zone) != period ||
                values[1].toInt() !in 1..300000 || values[2].toInt() !in 1..86400 ||
                !seen.add(values[3])) 0L else values[1].toLong()
        }
    }
}
