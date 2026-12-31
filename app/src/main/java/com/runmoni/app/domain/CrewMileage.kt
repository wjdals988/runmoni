package com.runmoni.app.domain

import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.util.UUID

/** Opt-in, informal tally of summaries visible in one conversation. Never a reward ledger. */
internal object CrewMileage {
    private val summary = Regex("""러닝 인증 · (\d{1,6})m · (\d{1,5})초 · #([0-9a-f]{12})""")
    private fun recordTag(room: String, id: String) =
        UUID.nameUUIDFromBytes("$room|$id".toByteArray()).toString().replace("-","").take(12)

    // Old clients submitted the imported id. For records known locally, fold both
    // tags and their withdrawals into the canonical original without changing chat.
    fun aliases(room: String, records: List<RunRecord>): Map<String, String> = buildMap {
        for (record in records) {
            if (record.watchSource != null) continue
            val id = record.id.removePrefix("restored-")
            put(recordTag(room,"restored-$id"), recordTag(room,id))
        }
    }
    fun message(room: String, record: RunRecord): String? {
        if (room.isBlank() || record.id.isBlank() || record.watchSource != null || record.interrupted ||
            record.finishedAtMillis <= record.startedAtMillis || record.distanceMeters !in 1.0..300000.0 ||
            record.activeDurationMillis !in 1000L..86400000L) return null
        val tag = recordTag(room, record.id.removePrefix("restored-"))
        return "러닝 인증 · ${record.distanceMeters.toInt()}m · ${record.activeDurationMillis/1000}초 · #$tag"
    }
    fun month(millis: Long, zone: ZoneId) = YearMonth.from(Instant.ofEpochMilli(millis).atZone(zone))
    private val withdrawal = Regex("""러닝 인증 · 합계 제외 · #([0-9a-f]{12})""")
    fun tag(body: String) = summary.matchEntire(body)?.groupValues?.get(3)
    fun withdraw(post: ChatMessage): String? = tag(post.body)
        ?.takeIf { post.mine && !post.senderId.isNullOrBlank() }?.let { "러닝 인증 · 합계 제외 · #$it" }

    /** Firebase messages are immutable. Only an authenticated author can withdraw their own
     * tag from the tally. A display name is not evidence of authorship. */
    fun active(messages: List<ChatMessage>, room: String, period: YearMonth, zone: ZoneId,
        aliases: Map<String,String> = emptyMap()): Map<String, ChatMessage> {
        val active = linkedMapOf<String, ChatMessage>()
        val owners = mutableMapOf<String, String?>()
        val events = messages.filter { it.roomId == room && month(it.createdAtMillis, zone) == period }
            .sortedWith(compareBy<ChatMessage> { it.createdAtMillis }.thenBy { it.id })
        for (post in events) {
            val withdrawn = withdrawal.matchEntire(post.body)?.groupValues?.get(1)?.let { aliases[it] ?: it }
            if (withdrawn != null) {
                if (!post.senderId.isNullOrBlank() && owners[withdrawn] == post.senderId) active.remove(withdrawn)
                continue
            }
            val values = summary.matchEntire(post.body)?.groupValues ?: continue
            if (values[1].toInt() !in 1..300000 || values[2].toInt() !in 1..86400) continue
            val tag = aliases[values[3]] ?: values[3]
            if (tag !in owners) owners[tag] = post.senderId
            if (owners[tag] == post.senderId && tag !in active) active[tag] = post
        }
        return active
    }

    fun total(messages: List<ChatMessage>, room: String, period: YearMonth, zone: ZoneId): Long =
        meters(active(messages, room, period, zone))

    fun meters(posts: Map<String, ChatMessage>): Long =
        posts.values.sumOf { summary.matchEntire(it.body)!!.groupValues[1].toLong() }
}
