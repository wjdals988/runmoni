package com.runmoni.app.domain

import java.util.Locale

enum class IndoorSource(val label: String) { TIMER("타이머"), PHOTO("사진 인식"), MANUAL("직접 입력") }

data class IndoorMetrics(
    val source: IndoorSource,
    val calories: Int? = null,
    val heartRate: Int? = null,
    val incline: Double? = null,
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
    data class Save(val id: String, val timer: IndoorTimer?, val finished: Long, val millis: Long,
        val meters: Double, val metrics: IndoorMetrics) : IndoorCommand {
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
    }

    // Associate labels with their own values, or the aligned row immediately below.
    private val labels = Regex("""\b(TIME|DURATION|DISTANCE|DIST|KM|MILES?|MI|CALORIES|KCAL|CALS?|AVGHR|BPM|HR|PULSE|INCLINE|GRADE|SPEED|PACE|MPH|KPH)\b|운동시간|시간|거리|칼로리|심박수|경사|속도|페이스""")
    private val number = Regex("""(?<![\d.:])-?\d{1,5}(?::\d{2}){1,2}(?![\d:])|(?<![\d.:])-?\d{1,5}(?:\.\d{1,3})?(?![\d.:])""")
    fun read(lines: List<String>): Reading {
        val rows = lines.map { it.uppercase(Locale.ROOT).replace(',', '.')
            .replace(Regex("""(\d)([A-Z])"""),"$1 $2")
            .replace(Regex("([^0-9\\s]):"),"$1 ").replace(Regex("""\s*:\s*"""),":")
            .replace(Regex("""\b(?:AVG|AVERAGE)\.?\s*(?:HEART\s*RATE|HR|BPM|PULSE)\b|평균\s*심박수?"""),"AVGHR ")
            .replace(Regex("""\bKM\s*/\s*HR?\b"""),"KPH")
            .replace(Regex("""\bMI\s*/\s*HR?\b"""),"MPH")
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
            if (keys.none { it.value in listOf("TIME","DURATION","시간","운동시간","PACE","페이스","SPEED","속도") })
                nums.mapNotNullTo(times) { seconds(it.value) }
            val next = rows.getOrNull(index+1).orEmpty()
            if (nums.isEmpty() && keys.isNotEmpty() && !labels.containsMatchIn(next)) {
                val below = number.findAll(next).toList()
                if (below.size == keys.size) {
                    keys.zip(below).forEach { (k,n) -> add(k.value,n.value) }
                    consumed = index + 1
                }
            } else if (keys.size > nums.size && nums.size > 1) {
                nums.forEach { n ->
                    val preceding = keys.lastOrNull { it.range.last < n.range.first }
                    if (preceding != null) add(preceding.value,n.value)
                }
            } else if (keys.size == nums.size) {
                keys.zip(nums).forEach { (k,n) -> add(k.value,n.value) }
            } else if (nums.size == 1 && keys.none { it.value in listOf("SPEED","PACE","속도","페이스","KPH","MPH") }) {
                keys.forEach { add(it.value,nums.single().value) }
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
