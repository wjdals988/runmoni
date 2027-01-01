package com.runmoni.app.domain

import java.util.Locale

enum class IndoorSource(val label: String) { TIMER("타이머"), PHOTO("사진 인식"), MANUAL("직접 입력"), WATCH("워치") }

data class IndoorMetrics(
    val source: IndoorSource,
    val calories: Int? = null,
    val heartRate: Int? = null,
    val incline: Double? = null,
    val originalMillis: Long? = null,
    val originalMeters: Double? = null,
    val editedAt: Long? = null,
) {
    fun valid() = (calories == null || calories in 0..20000) &&
        (heartRate == null || heartRate in 25..250) && (incline == null || incline in -20.0..50.0)
}

data class IndoorTimer(
    val id: String, val started: Long, val accumulated: Long, val since: Long?, val boot: Int,
    val goal: RunGoal?, val interval: RunIntervalPlan?,
) {
    fun active(now: Long, currentBoot: Int) = accumulated +
        (since?.takeIf { boot == currentBoot }?.let { (now - it).coerceAtLeast(0) } ?: 0)
}

sealed interface IndoorCommand {
    data class Start(val goal: RunGoal?, val interval: RunIntervalPlan?) : IndoorCommand
    data class Toggle(val timer: IndoorTimer) : IndoorCommand
    data class Discard(val timer: IndoorTimer) : IndoorCommand
    data class Correct(val id: String, val expectedEditedAt: Long?, val millis: Long, val meters: Double,
        val decision: OverlapDecision? = null) : IndoorCommand {
        fun valid() = id.isNotBlank() && millis in 1000L..86_400_000L && meters in 0.0..300_000.0 &&
            meters * 3600 / millis <= 45
    }
    data class Save(val id: String, val timer: IndoorTimer?, val finished: Long, val millis: Long,
        val meters: Double, val metrics: IndoorMetrics, val decision: OverlapDecision? = null) : IndoorCommand {
        fun valid() = millis in 1000L..86_400_000L && finished > millis && meters in 0.0..300_000.0 &&
            meters * 3600 / millis <= 45 && metrics.valid() &&
            (timer == null || (timer.id == id && timer.since == null))
    }
}

internal object Treadmill {
    fun seconds(value: String): Long? {
        if (!Regex("""\d{1,3}:\d{2}(:\d{2})?""").matches(value)) return null
        val parts = value.split(':').map { it.toLong() }
        if (parts.drop(1).any { it >= 60 }) return null
        return parts.fold(0L) { total, n -> total * 60 + n }.takeIf { it in 1..86400 }
    }

    fun time(seconds: Long) = String.format(Locale.ROOT,"%02d:%02d:%02d",seconds/3600,seconds/60%60,seconds%60)

    data class Reading(val time: String? = null, val distance: String? = null, val miles: Boolean = false,
        val calories: String? = null, val heart: String? = null, val incline: String? = null,
        val confirmUnit: Boolean = false) {
        val count get() = listOfNotNull(time,distance,calories,heart,incline).size
        fun fillBlanks(next: Reading) = Reading(
            time = time ?: next.time,
            distance = distance ?: next.distance,
            miles = if (distance != null) miles else next.miles,
            calories = calories ?: next.calories,
            heart = heart ?: next.heart,
            incline = incline ?: next.incline,
            confirmUnit = if (distance != null) confirmUnit else next.confirmUnit,
        )
    }

    // Retain only unambiguous evidence. If two passes disagree on a field
    // leave it blank, even when one image yielded more unrelated fields.
    fun reconcile(first: Reading, second: Reading): Reading {
        fun agreed(a: String?, b: String?) = when {
            a == null -> b
            b == null || a == b -> a
            else -> null
        }
        val both = first.distance != null && second.distance != null
        val conflict = both && !first.confirmUnit && !second.confirmUnit && first.miles != second.miles
        // One display digit can be interpreted as an incline on the original
        // and a distance on the enhanced pass if a heading disappeared. Only
        // retain two equal fields when a single pass actually saw both.
        val row1 = listOf(first.distance, first.incline, first.calories, first.heart)
        val row2 = listOf(second.distance, second.incline, second.calories, second.heart)
        fun consistent(index: Int): String? {
            val merged = agreed(row1[index], row2[index]) ?: return null
            if (row1[index] != null && row2[index] != null) return merged
            val other = if (row1[index] == null) row1 else row2
            return merged.takeUnless { value ->
                other.filterNotNull().any { it.toDoubleOrNull() == value.toDoubleOrNull() }
            }
        }
        val distance = consistent(0).takeUnless { conflict }
        val unit = if (first.distance == null || first.confirmUnit && both) second else first
        return Reading(agreed(first.time, second.time), distance, distance != null && unit.miles,
            consistent(2), consistent(3), consistent(1), distance != null && unit.confirmUnit)
    }

    // Associate labels with their own values, or the aligned row immediately below.
    private val labels = Regex("""\b(TIME|DURATION|DISTANCE|DIST|KM|MILES?|MI|CALORIES|KCAL|CALS?|AVGHR|BPM|HR|PULSE|INCLINE|GRADE|SPEED|PACE|MPH|KPH)\b|운동시간|시간|거리|칼로리|심박수|경사|속도|페이스""")
    private val number = Regex("""(?<![\d.:])-?\d{1,5}(?::\d{2}){1,2}(?![\d:])|(?<![\d.:])-?\d{1,5}(?:\.\d{1,3})?(?![\d.:])""")
    private val durationUnits = Regex("""(?<![\d:])(?:(\d{1,3})\s*(?:시간|시)\s*)?(\d{1,3})\s*분\s*(\d{1,2})\s*초""")
    private val durationClock = Regex("""(?<![\d:])\d{1,3}:\d{2}(?::\d{2})?(?![\d:])""")
    private fun normalizedTime(m: MatchResult): String {
        val (h, min, sec) = m.destructured
        return if (h.isEmpty()) min + ":" + sec.padStart(2,'0')
            else h + ":" + min.padStart(2,'0') + ":" + sec.padStart(2,'0')
    }
    fun sourceTime(lines: List<String>, time: String?): String? {
        val expected = time?.let(::seconds) ?: return null
        return lines.flatMap { line ->
            durationUnits.findAll(line).filter { seconds(normalizedTime(it)) == expected }.map { it.value }.toList() +
                durationClock.findAll(line).filter { seconds(it.value) == expected }.map { it.value }.toList()
        }.distinct().singleOrNull()
    }
    fun read(lines: List<String>): Reading {
        val inputs = lines.joinToString("\n").replace(Regex("""(\d\s*(?:시간|시))\s*\n\s*(?=\d+\s*분)"""), "$1 ").lines()
        val rows = inputs.map { it.uppercase(Locale.ROOT).replace(',', '.')
            .replace(durationUnits, ::normalizedTime)
            .replace(Regex("""(\d)([A-Z])"""),"$1 $2")
            .replace(Regex("([^0-9\\s]):"),"$1 ").replace(Regex("""\s*:\s*"""),":")
            .replace(Regex("""\b(?:AVG|AVERAGE)\.?\s*(?:HEART\s*RATE|HR|BPM|PULSE)\b|평균\s*심박수?"""),"AVGHR ")
            .replace(Regex("""\bKM(?:\s*/\s*|\s+)HR?\b"""),"KPH")
            .replace(Regex("""\bMI(?:\s*/\s*|\s+)HR?\b"""),"MPH")
            .replace(Regex("""/\s*(?:KM|MILES?|MI)\b""")," PACE") }
        val times = mutableSetOf<Long>()
        val values = mutableMapOf<String, MutableSet<String>>()
        fun add(key: String, raw: String) {
            val field = when (key) {
                "DIST","DISTANCE","거리","KM","MI","MILE","MILES" -> "distance"
                "CALORIES","KCAL","CAL","CALS","칼로리" -> "cal"
                "AVGHR" -> "heart"
                "TIME","DURATION","운동시간","시간" -> {
                    seconds(raw)?.let { times.add(it) }
                    return
                }
                "INCLINE","GRADE","경사" -> "incline"
                else -> return
            }
            if (raw.toDoubleOrNull() != null) values.getOrPut(field) { mutableSetOf() }.add(raw)
        }
        var consumed = -1
        rows.forEachIndexed { index, row ->
            if (index == consumed) return@forEachIndexed
            val keys = labels.findAll(row).toList()
            val nums = number.findAll(row).toList()
            val next = rows.getOrNull(index+1).orEmpty()
            if (nums.isEmpty() && keys.isNotEmpty() && !labels.containsMatchIn(next)) {
                val below = number.findAll(next).toList()
                if (below.size == keys.size) {
                    keys.zip(below).forEach { (k,n) -> add(k.value,n.value) }
                    consumed = index + 1
                }
            } else {
                // A unit belongs to the number on its left. A title belongs to the
                // next number only when there is no intervening title or number.
                val units = setOf("KM", "MILES", "MILE", "MI", "KCAL", "CAL", "CALS", "BPM", "KPH", "MPH")
                val blocked = setOf("SPEED", "속도", "PACE", "페이스", "KPH", "MPH")
                val timeLabels = setOf("TIME", "DURATION", "운동시간", "시간")
                nums.forEachIndexed { i, n ->
                    val start = nums.getOrNull(i-1)?.range?.last ?: -1
                    val end = nums.getOrNull(i+1)?.range?.first ?: row.length
                    val before = keys.lastOrNull { it.range.first > start && it.range.last < n.range.first }?.value
                    val after = keys.firstOrNull { it.range.first > n.range.last && it.range.last < end }?.value
                    val prefix = before?.takeUnless { i > 0 && it in units }
                    when {
                        prefix in blocked || after in blocked && after in units -> Unit
                        ':' in n.value -> {
                            if (prefix in timeLabels || after in timeLabels ||
                                keys.none { it.value in blocked || it.value in timeLabels })
                                seconds(n.value)?.let { times.add(it) }
                        }
                        after == "BPM" -> if (prefix == "AVGHR") add(prefix,n.value)
                        after in setOf("KM", "MILES", "MILE", "MI") -> {
                            if (prefix == null || prefix in setOf("DISTANCE", "DIST", "거리") ||
                                prefix in timeLabels && i > 0) add("DISTANCE",n.value)
                        }
                        after != null && after in units -> add(after,n.value)
                        prefix != null -> add(prefix,n.value)
                    }
                }
            }
        }
        fun field(name: String) = values[name]?.singleOrNull()
        val mi = rows.any { Regex("""\b(MI|MILES?)\b""").containsMatchIn(it) }
        val km = rows.any { Regex("""\bKM\b""").containsMatchIn(it) }
        return Reading(times.singleOrNull()?.let(::time),field("distance")?.takeIf { !(mi && km) && it.toDouble() in 0.001..300.0 },
            mi && !km,field("cal")?.takeIf { it.toIntOrNull() in 0..20000 },
            field("heart")?.takeIf { it.toIntOrNull() in 25..250 },
            field("incline")?.takeIf { it.toDouble() in -20.0..50.0 },
            confirmUnit = !mi && !km && field("distance") != null)
    }
}
