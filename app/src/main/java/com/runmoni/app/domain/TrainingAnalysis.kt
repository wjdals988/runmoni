package com.runmoni.app.domain

import java.time.LocalDate

/** A slot belongs to a plan week even if the runner moves it across a calendar boundary. */
internal data class TrainingSlot(val key: Int, val date: LocalDate, val plan: OutdoorTraining) {
    val recurring get() = key >= 100
}

internal data class WeeklyRepeat(val start: LocalDate, val mask: Int, val plan: OutdoorTraining) {
    fun slots(exceptions: Map<Int,Int>): List<TrainingSlot> = (0..41).mapNotNull { day ->
        val original = start.plusDays(day.toLong())
        if (mask and (1 shl (original.dayOfWeek.value - 1)) == 0) return@mapNotNull null
        val offset = exceptions[100 + day] ?: day
        if (offset !in 0..41) return@mapNotNull null
        TrainingSlot(100 + day, start.plusDays(offset.toLong()), plan)
    }
}

internal class TrainingCalendar(
    val start: LocalDate,
    first: OutdoorLesson,
    target: Int,
    moved: Map<Int, Int> = emptyMap(),
    val weekly: WeeklyRepeat? = null,
    val hasBase: Boolean = true,
) {
    private val lessons = listOf(first) + OutdoorLesson.entries.filterNot { it == first }
    private val base = (if (hasBase) 0 until 18 else IntRange.EMPTY).map { key ->
        val week = key / 3
        val offset = moved[key]?.takeIf { it in 0..41 } ?: (week * 7 + listOf(0, 2, 5)[key % 3])
        val lesson = lessons[key % 3]
        TrainingSlot(key, start.plusDays(offset.toLong()), OutdoorTraining(lesson, week + 1,
            target.coerceIn(15, 90), bookends = lesson == OutdoorLesson.REPEATS, skipLast = lesson == OutdoorLesson.REPEATS))
    }.sortedBy { it.date }

    val slots = (base + weekly?.slots(moved).orEmpty()).distinctBy { it.date }.sortedBy { it.date }
    fun origin(slot: TrainingSlot) = if (slot.recurring) requireNotNull(weekly).start else start
    fun includes(date: LocalDate): Boolean =
        hasBase && date >= start && date < start.plusWeeks(6) ||
            weekly?.let { date >= it.start && date < it.start.plusWeeks(6) } == true

    fun destinations(slot: TrainingSlot, today: LocalDate): List<LocalDate> {
        if (slot !in slots) return emptyList()
        return (0L..41L).map { origin(slot).plusDays(it) }.filter { d -> d >= today && slots.none { it.date == d } }
    }
}

internal data class TrainingSegment(val number: Int, val meters: Double, val millis: Long)
internal data class TrainingSet(val run: TrainingSegment, val recovery: TrainingSegment? = null)

/** Boundary 0 ends warm-up. Skipping the final recovery advances twice with one sample.
 * Never reconstruct a time by interpolating across a missing boundary on old workouts. */
internal data class TrainingReviewData(
    val warmup: TrainingSegment?,
    val sets: List<TrainingSet>,
    val cooldown: TrainingSegment?,
    val completed: Boolean,
) {
    val fastest = sets.minByOrNull { it.run.millis }
    val halfDifferenceSeconds: Double?
        get() {
            val n = sets.size / 2
            if (n == 0) return null
            return (sets.takeLast(n).sumOf { it.run.millis } - sets.take(n).sumOf { it.run.millis }) / (n * 1000.0)
        }
    companion object {
        fun from(plan: OutdoorTraining, steps: List<RepBoundary>, meters: Double, millis: Long): TrainingReviewData {
            var previous = RepBoundary()
            val sets = mutableListOf<TrainingSet>()
            var warmup: TrainingSegment? = null
            for (next in steps) {
                if (previous.done(plan.repeats) || next.millis > millis || next.meters > meters ||
                    next.millis <= previous.millis || next.meters < previous.meters || !next.meters.isFinite()) break
                val delta = TrainingSegment(previous.number, next.meters - previous.meters, next.millis - previous.millis)
                if (plan.bookends && warmup == null) {
                    if (next.index != 0 || next.millis < 300_000) break
                    warmup = delta.copy(number = 0)
                } else {
                    val skip = plan.skipLast && previous.index == plan.repeats * 2 - 2
                    if (next.index != previous.index + (if (skip) 2 else 1)) break
                    if (previous.recovering) {
                        if (delta.millis < 90_000) break
                        sets[sets.lastIndex] = sets.last().copy(recovery = delta)
                    } else {
                        if (delta.meters < 400.0) break
                        sets += TrainingSet(delta)
                    }
                }
                previous = next
            }
            val done = previous.done(plan.repeats)
            val cool = if (done && plan.bookends) TrainingSegment(0, meters - previous.meters, millis - previous.millis) else null
            return TrainingReviewData(warmup, sets, cool, done && (cool == null || cool.millis >= 300_000L))
        }
    }
}

/** Compare full workouts only when they both reached the requested scope.
 * On unequal repeats, use just the first N recorded fast segments from each run. */
internal data class TrainingComparison(val currentMillis: Long, val previousMillis: Long, val fastSets: Int? = null) {
    companion object {
        fun between(current: RunRecord, plan: OutdoorTraining, review: TrainingReviewData,
                    previous: RunRecord, prior: OutdoorTraining, earlier: TrainingReviewData): TrainingComparison? {
            if (current.interrupted || previous.interrupted || current.activeDurationMillis <= 0 ||
                previous.activeDurationMillis <= 0 || plan.lesson != prior.lesson) return null
            if (plan.lesson == OutdoorLesson.REPEATS) {
                val n = minOf(review.sets.size, earlier.sets.size)
                if (n == 0) return null
                if (!review.completed || !earlier.completed || plan.repeats != prior.repeats ||
                    plan.bookends != prior.bookends || plan.skipLast != prior.skipLast) {
                    return TrainingComparison(review.sets.take(n).sumOf { it.run.millis },
                        earlier.sets.take(n).sumOf { it.run.millis }, n)
                }
            } else {
                if (plan.lesson == OutdoorLesson.PACE && plan.minutes != prior.minutes) return null
                if (plan.goal?.progress(current.distanceMeters, current.activeDurationMillis)?.reached != true ||
                    prior.goal?.progress(previous.distanceMeters, previous.activeDurationMillis)?.reached != true) return null
            }
            return TrainingComparison(current.activeDurationMillis, previous.activeDurationMillis)
        }
    }
}
