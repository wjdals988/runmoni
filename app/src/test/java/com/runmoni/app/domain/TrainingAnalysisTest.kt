package com.runmoni.app.domain

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class TrainingAnalysisTest {
    private val plan = OutdoorTraining(OutdoorLesson.REPEATS, week = 3, minutes = 26, bookends = true, skipLast = true)
    private val seconds = listOf(121L, 120L, 119L, 118L, 122L, 124L)
    private fun history(training: OutdoorTraining): List<RepBoundary> {
        var boundary = RepBoundary()
        val steps = mutableListOf<RepBoundary>()
        fun move(meters: Double, time: Long) {
            val sample = ActiveRun("A", RunPhase.RUNNING, distanceMeters = boundary.meters + meters,
                activeDurationMillis = boundary.millis + time * 1000)
            val original = boundary
            assertEquals(original, original.advance(sample.copy(phase = RunPhase.PAUSED), training))
            boundary = boundary.advance(sample, training)
            assertNotEquals(original, boundary)
            steps += boundary
        }
        if (training.bookends) move(600.0, 300)
        seconds.forEachIndexed { i, sec ->
            move(400.0, sec)
            if (i < seconds.lastIndex || !training.skipLast) move(100.0, 90)
        }
        return steps.map { requireNotNull(RepBoundary.decode(it.encode())) }
    }

    @Test fun lastRecoverySkippedHasSixFastRunsAndFiveRecoveries() {
        val steps = history(plan)
        val review = TrainingReviewData.from(plan, steps, 4100.0, 1_774_000L)
        assertEquals(6, review.sets.size)
        assertEquals(5, review.sets.count { it.recovery != null })
        assertEquals(seconds, review.sets.map { it.run.millis / 1000 })
        assertEquals(4, review.fastest?.run?.number)
        assertEquals(1.33333, review.halfDifferenceSeconds!!, .00001)
        assertEquals(300_000L, review.warmup?.millis)
        assertEquals(300_000L, review.cooldown?.millis)
        assertTrue(review.completed)
    }

    @Test fun noWarmupAndFullLastRecoveryRetainEveryTime() {
        val simple = plan.copy(bookends = false, skipLast = false)
        val steps = history(simple)
        val review = TrainingReviewData.from(simple, steps, 3000.0, 1_264_000L)
        assertEquals(6, review.sets.size)
        assertEquals(6, review.sets.count { it.recovery != null })
        assertEquals(90_000L, review.sets.last().recovery?.millis)
        assertNull(review.warmup)
        assertNull(review.cooldown)
        assertTrue(review.completed)
    }

    @Test fun interruptedOrLegacyTraceDoesNotInventMissingTimes() {
        val steps = history(plan)
        val early = TrainingReviewData.from(plan, steps.take(8), steps[7].meters, steps[7].millis)
        val stale = TrainingReviewData.from(plan, steps.take(8), steps[7].meters, steps[7].millis - 1)
        assertEquals(3, stale.sets.size)
        assertEquals(4, early.sets.size)
        assertFalse(early.completed)
        val missing = TrainingReviewData.from(plan, steps.filterNot { it.index == 3 }, 4100.0, 1_774_000L)
        assertEquals(1, missing.sets.size)
        assertFalse(missing.completed)
        assertTrue(TrainingReviewData.from(plan, listOf(steps.last()), 4100.0, 1_774_000L).sets.isEmpty())
        assertFalse(TrainingReviewData.from(plan, steps, 4100.0, 1_773_999L).completed)
    }

    @Test fun partialRepeatsCompareOnlyRecordedFastSetsAndRejectIncompleteDistanceGoals() {
        val complete = RunRecord("full", 1, 1800001, 4600.0, 1800000)
        val partial = RunRecord("part", 1, 1000001, 2600.0, 1000000)
        val all = TrainingReviewData.from(plan, history(plan), 4600.0, 1800000L)
        val three = TrainingReviewData.from(plan, history(plan).take(6), 2600.0, 1000000L)
        assertTrue(all.completed)
        assertEquals(3, three.sets.size)
        assertEquals(TrainingComparison(360000L, 360000L, 3),
            TrainingComparison.between(partial, plan, three, complete, plan, all))
        val easy = OutdoorTraining(OutdoorLesson.EASY, 1, 26)
        assertNull(TrainingComparison.between(partial, easy, three, complete, easy, all))
        assertNull(TrainingComparison.between(partial.copy(interrupted = true), plan, three, complete, plan, all))
    }

    @Test fun watchElapsedIsNotAddedToRecentActiveTime() {
        val zone = ZoneId.of("Asia/Seoul")
        val today = LocalDate.of(2027,1,6)
        val start = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val run = RunRecord("active",start,start + 1800000,5000.0,1800000)
        val watch = RunRecord("watch",start,start + 2100000,5000.0,2100000,2100000,watchSource="Health Connect")
        val activity = recentRunActivity(listOf(run, watch),today,zone,true,false)
        assertEquals(1800000L, activity.totals!!.activeDurationMillis)
        assertEquals(2100000L, activity.days.last().watchElapsed)
        assertEquals(1800000L, activity.days.last().activeDurationMillis)
    }

    @Test fun reschedulingAcrossAMondayPreservesWorkoutAndOtherDays() {
        val start = LocalDate.of(2027, 1, 6)
        val initial = TrainingCalendar(start, OutdoorLesson.PACE, 26)
        assertEquals(OutdoorLesson.PACE, initial.slots.first().plan.lesson)
        assertEquals(18, initial.slots.size)
        val slot = initial.slots[2]
        val destinations = initial.destinations(slot, start.plusDays(1))
        assertFalse(start in destinations)
        assertFalse(start.plusDays(2) in destinations)
        assertTrue(start.plusDays(4) in destinations)
        val changed = TrainingCalendar(start, OutdoorLesson.PACE, 26, mapOf(slot.key to 4))
        assertEquals(slot.copy(date = start.plusDays(4)), changed.slots[2])
        assertEquals(initial.slots - slot, changed.slots.filterNot { it.key == slot.key })
        assertTrue(start.plusDays(6) in initial.destinations(slot, start.plusDays(6)))
        assertTrue(initial.destinations(slot, start.plusDays(42)).isEmpty())
        assertEquals(18, changed.slots.map { it.date }.distinct().size)
    }

    @Test fun timeOnlyWorkoutDoesNotDisappearFromMixedWeek() {
        val today = LocalDate.of(2027, 1, 6)
        val zone = ZoneId.of("Asia/Seoul")
        val start = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val timer = RunRecord("a", start, start + 1_200_000L, 0.0, 1_200_000L, indoor = IndoorMetrics(IndoorSource.MANUAL))
        val outdoor = timer.copy(id = "b", startedAtMillis = start - 86_400_000L, finishedAtMillis = start - 85_200_000L,
            distanceMeters = 3000.0, indoor = null)
        val week = TrainingWeek.from(listOf(timer, outdoor), today, zone)
        assertEquals(1_200_000L, week.dailyDuration(zone)[2])
        assertEquals(2_400_000L, week.dailyDuration(zone).sum())
        assertEquals(3000.0, week.dailyMeters(zone).sum(), 0.0)
        assertFalse(week.timeOnly)
    }

    @Test fun onlyCompatiblePlanCanBePreparedFromVerifiedRecord() {
        val record = RunRecord("id", 1, 100, 4100.0, 99)
        val state = AppState(records = listOf(record))
        assertFalse(RunTrainingPreparation.available(state, record))
        assertTrue(RunTrainingPreparation.available(state, record, plan))
        assertEquals(plan, RunTrainingPreparation.applyTo(state, record, plan).trainingDraft)
        val pace = plan.copy(lesson = OutdoorLesson.PACE, minutes = 31, bookends = false, skipLast = false)
        assertFalse(RunTrainingPreparation.available(state, record, pace))
        val timed = record.copy(goal = pace.goal)
        assertTrue(RunTrainingPreparation.available(state.copy(records = listOf(timed)), timed, pace))
        assertEquals(31, RunTrainingPreparation.applyTo(state, timed, pace).trainingDraft?.minutes)
        assertFalse(RunTrainingPreparation.matches(record, record.copy(watchSource = "watch"), plan))
    }

    @Test fun weeklyRepeatHonorsWeekdaysAndKeepsExistingPlanPriority() {
        val monday = LocalDate.of(2026, 12, 28)
        val rule = WeeklyRepeat(monday, 10, OutdoorTraining(OutdoorLesson.PACE, 3, 30))
        val slots = rule.slots(emptyMap())
        assertEquals(12, slots.size)
        assertEquals(setOf(2,4), slots.map { it.date.dayOfWeek.value }.toSet())
        val changed = rule.slots(mapOf(101 to -1, 103 to 4))
        assertEquals(11, changed.size)
        assertEquals(monday.plusDays(4), changed.first().date)
        assertEquals(slots.drop(2), changed.drop(1))
        val calendar = TrainingCalendar(monday, OutdoorLesson.EASY, 30, weekly = rule.copy(mask = 127))
        assertEquals(42, calendar.slots.size)
        assertEquals(18, calendar.slots.count { !it.recurring })
        assertTrue(calendar.slots.first().plan.lesson == OutdoorLesson.EASY)
    }
}
