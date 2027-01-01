package com.runmoni.app.data

import com.runmoni.app.domain.*
import org.junit.Assert.*
import org.junit.Test

class MixedComparisonTest {
    private val coach = CoachConfig(custom = true)
    private fun complete(i: Int, meters: Double = 400.0, duration: Long = 120_000L) =
        listOf(CoachStageRecord(i * 2, meters, duration), CoachStageRecord(i * 2 + 1, 70.0, 60_000))

    @Test fun matchUsesWorkoutConditionsRatherThanDisplayOptions() {
        assertTrue(coach.matchesMixed(coach.copy(media = true)))
        assertFalse(coach.matchesMixed(coach.copy(custom = false)))
        assertFalse(coach.matchesMixed(coach.copy(work = StepTarget(false, 400))))
        assertFalse(coach.matchesMixed(coach.copy(rest = StepTarget(true, 60))))
        assertFalse(coach.matchesMixed(coach.copy(sets = 8)))
        assertFalse(coach.matchesMixed(coach.copy(beginner = true)))
    }

    @Test fun rejectsMissingDuplicateOutOfRangeAndOvershotStages() {
        val stages = complete(0) + complete(1).first() + complete(2).last() + complete(3, 420.1) +
            complete(4) + complete(4) + complete(5, 420.0) + complete(6)
        assertEquals(setOf(0, 5), coach.completeEfforts(stages).keys)
    }

    @Test fun matchesSameIndexAcrossGapsAndReportsMeasuredTime() {
        val previous = coach.completeEfforts(complete(0) + complete(1) + complete(3))
        val current = coach.completeEfforts(complete(0, duration = 116_000L) + complete(2) + complete(3, duration = 118_000L))
        val compare = MixedComparison(1L, previous, current)
        assertEquals(setOf(0, 3), compare.common)
        assertEquals(3.0, compare.averageGain(true), .0001)
    }

    @Test fun fixedTimeComparesSpeedWithNoRecoveryDistance() {
        val timed = coach.copy(work = StepTarget(false, 120))
        val previous = timed.completeEfforts(complete(1, 360.0))
        val current = timed.completeEfforts(complete(1, 480.0))
        assertEquals(1.0, MixedComparison(1L, previous, current).averageGain(false), .0001)
    }

    @Test fun previewsArchivedShoeAndUnassignedWithoutAlteringTotals() {
        val totals = mapOf(5 to 5000.0, 19 to 100.0)
        assertEquals(listOf(ShoeMileage(5, 5000.0, 0.0), ShoeMileage(19, 100.0, 5100.0)),
            shoeMileageChanges(totals, 5000.0, 5, 19))
        assertEquals(listOf(ShoeMileage(5, 5000.0, 0.0)), shoeMileageChanges(totals, 5000.0, 5, 0))
        assertEquals(listOf(ShoeMileage(4, 0.0, 5000.0)), shoeMileageChanges(totals, 5000.0, 0, 4))
        assertTrue(shoeMileageChanges(totals, 0.0, 5, 19).isEmpty())
        assertTrue(shoeMileageChanges(totals, 5000.0, 5, 5).isEmpty())
    }
}
