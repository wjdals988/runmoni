package com.runmoni.app.domain

import org.junit.Assert.*
import org.junit.Test

class RunResultAnalysisTest {
    private val baseline = RunRecord("analysis", 1_000, 1_400_000, 3_230.0, 1_080_000, 1_200_000,
        splits = listOf(KmSplit(3, 348_000), KmSplit(1, 335_000), KmSplit(2, 303_000)))

    @Test fun completeKilometersAreSortedWithoutCreatingPaceForTheRemainder() {
        val result = RunResultAnalysis.from(baseline)

        assertEquals(listOf(1, 2, 3), result.splits.map { it.kilometer })
        assertEquals(listOf(335L, 303L, 348L), result.splits.map { it.paceSeconds })
        assertEquals(listOf(2), result.fastestSplits.map { it.kilometer })
        assertEquals(334L, result.averagePaceSeconds)
        assertEquals(1_200_000L, result.elapsedMillis)
        assertFalse(result.hasMissingSplits)
        val ticks = requireNotNull(result.paceScale).ticksSeconds
        assertTrue(ticks.first() <= 303)
        assertTrue(ticks.last() >= 348)
        assertTrue(ticks.zipWithNext().all { (a, b) -> a < b })
    }

    @Test fun ambiguousAndUnfinishedKilometersAndInvalidPaceAreNotPlotted() {
        val record = baseline.copy(distanceMeters = 4_010.0, splits = listOf(
            KmSplit(0, 1_000), KmSplit(1, 300_000), KmSplit(1, 250_000), KmSplit(2, 0),
            KmSplit(3, 302_000), KmSplit(4, 1_080_001), KmSplit(5, 200_000),
        ))
        val result = RunResultAnalysis.from(record)

        assertEquals(listOf(RunResultSplit(3, 302, null)), result.splits)
        assertEquals(4, result.completedKilometers)
        assertTrue(result.fastestSplits.isEmpty())
        assertNull(result.paceScale)
        assertTrue(result.hasMissingSplits)
    }

    @Test fun passageTimesSumExactActiveSplitsUntilTheFirstMissingOrAmbiguousKilometer() {
        val record = baseline.copy(distanceMeters = 5_300.0, activeDurationMillis = 1_800_000,
            splits = listOf(KmSplit(5, 300_100), KmSplit(2, 300_900), KmSplit(1, 311_900),
                KmSplit(3, 308_000), KmSplit(3, 309_000), KmSplit(4, 305_300)))
        val splits = RunResultAnalysis.from(record).splits
        assertEquals(listOf(1, 2, 4, 5), splits.map { it.kilometer })
        assertEquals(listOf(311_900L, 612_800L, null, null), splits.map { it.cumulativeActiveMillis })
        val afterGap = record.copy(splits = listOf(KmSplit(2, 320_000), KmSplit(3, 350_000)))
        assertTrue(RunResultAnalysis.from(afterGap).splits.all { it.cumulativeActiveMillis == null })
    }

    @Test fun rankingUsesDisplayedPrecisionAndDoesNotRankAnInterruptedRecord() {
        val record = baseline.copy(splits = listOf(KmSplit(1, 302_012), KmSplit(2, 302_986), KmSplit(3, 340_001)))
        val result = RunResultAnalysis.from(record)
        assertEquals(listOf(1, 2), result.fastestSplits.map { it.kilometer })

        val interrupted = RunResultAnalysis.from(record.copy(interrupted = true))
        assertEquals(result.splits, interrupted.splits)
        assertTrue(interrupted.fastestSplits.isEmpty())
    }

    @Test fun lapPaceSpreadUsesOnlyMeasuredCompleteKilometersAndPreservesDisplayedTies() {
        val record = baseline.copy(distanceMeters = 7_210.0, activeDurationMillis = 1_650_000,
            finishedAtMillis = baseline.startedAtMillis + 1_700_000, elapsedDurationMillis = 1_700_000,
            splits = listOf(KmSplit(7, 345_900), KmSplit(1, 299_900), KmSplit(2, 299_001), KmSplit(3, 310_000),
                KmSplit(5, 305_000), KmSplit(5, 300_000), KmSplit(6, 345_001), KmSplit(8, 100_000)))
        val result = RunResultAnalysis.from(record)
        val spread = requireNotNull(result.lapPaceSpread)

        assertEquals(7, result.completedKilometers)
        assertEquals(listOf(1, 2, 3, 6, 7), result.splits.map { it.kilometer })
        assertEquals(result.fastestSplits, spread.fastest)
        assertEquals(listOf(1, 2), spread.fastest.map { it.kilometer })
        assertEquals(listOf(6, 7), spread.slowest.map { it.kilometer })
        assertEquals(46L, spread.differenceSeconds)
        assertNull(RunResultAnalysis.from(record.copy(finishedAtMillis = 0)).lapPaceSpread)
        assertNull(RunResultAnalysis.from(record.copy(interrupted = true)).lapPaceSpread)
        assertNull(RunResultAnalysis.from(record.copy(splits = record.splits.take(1))).lapPaceSpread)
        assertNull(RunResultAnalysis.from(record.copy(activeDurationMillis = 980_000)).lapPaceSpread)
    }

    @Test fun oneDisplayedPaceDoesNotCreateAnArtificialSpread() {
        val record = baseline.copy(splits = listOf(KmSplit(1, 300_001), KmSplit(2, 300_998), KmSplit(3, 300_400)))
        val spread = requireNotNull(RunResultAnalysis.from(record).lapPaceSpread)

        assertEquals(0L, spread.differenceSeconds)
        assertEquals(listOf(1, 2, 3), spread.fastest.map { it.kilometer })
        assertEquals(spread.fastest, spread.slowest)
    }

    @Test fun contradictoryTotalsAndInvalidDistanceDoNotCreatePublicMetricValues() {
        val contradictory = baseline.copy(splits = listOf(KmSplit(1, Long.MAX_VALUE - 1), KmSplit(2, Long.MAX_VALUE - 1)),
            activeDurationMillis = Long.MAX_VALUE)
        val result = RunResultAnalysis.from(contradictory)
        assertTrue(result.splits.isEmpty())
        assertTrue(result.hasMissingSplits)

        val invalidDistance = RunResultAnalysis.from(baseline.copy(distanceMeters = Double.NaN))
        assertTrue(invalidDistance.splits.isEmpty())
        assertNull(invalidDistance.averagePaceSeconds)
    }

    @Test fun identicalPacesHaveAReadableScaleAndConfirmedElapsedTimeStillAppears() {
        val record = baseline.copy(distanceMeters = 3_000.0, activeDurationMillis = 900_000, elapsedDurationMillis = 900_999,
            splits = (1..3).map { KmSplit(it, 300_000L) })
        val result = RunResultAnalysis.from(record)

        assertEquals(900_999L, result.elapsedMillis)
        val scale = requireNotNull(result.paceScale)
        assertTrue(scale.fastestSeconds < 300L)
        assertTrue(scale.slowestSeconds > 300L)
        assertEquals(3, result.fastestSplits.size)
    }

    @Test fun elapsedComesFromValidStoredTimeWithoutInferringFromTheTimestamps() {
        assertNull(RunResultAnalysis.from(baseline.copy(elapsedDurationMillis = 0)).elapsedMillis)
        assertNull(RunResultAnalysis.from(baseline.copy(elapsedDurationMillis = baseline.activeDurationMillis - 1)).elapsedMillis)
        assertNull(RunResultAnalysis.from(baseline.copy(elapsedDurationMillis = baseline.finishedAtMillis)).elapsedMillis)
        assertNull(RunResultAnalysis.from(baseline.copy(finishedAtMillis = 0)).elapsedMillis)
        assertEquals(baseline.activeDurationMillis,
            RunResultAnalysis.from(baseline.copy(elapsedDurationMillis = baseline.activeDurationMillis)).elapsedMillis)
    }

    private val fourSplits = listOf(KmSplit(3, 292_100), KmSplit(1, 301_999), KmSplit(4, 284_900), KmSplit(2, 302_999))

    @Test fun halfPaceUsesEqualCompletedKilometersExactDurationsAndAnExplicitTail() {
        val record = baseline.copy(distanceMeters = 4_230.5, activeDurationMillis = 1_300_000, splits = fourSplits)
        val comparison = requireNotNull(RunResultAnalysis.from(record).halfPace)

        assertEquals(2, comparison.kilometersPerHalf)
        assertEquals(302L, comparison.frontPaceSeconds)
        assertEquals(288L, comparison.backPaceSeconds)
        assertEquals(230.5, comparison.excludedTailMeters, 0.0)
        assertEquals(0.0, requireNotNull(RunResultAnalysis.from(record.copy(distanceMeters = 4_000.0)).halfPace).excludedTailMeters, 0.0)
    }

    @Test fun oddCompletedKilometersCompareEqualEndsWithoutAveragingTheMiddleKilometer() {
        val record = baseline.copy(distanceMeters = 5_230.0, finishedAtMillis = 1_800_000, activeDurationMillis = 1_690_000,
            splits = fourSplits.map { if (it.kilometer == 3) it.copy(durationMillis = 390_000) else it } + KmSplit(5, 300_000))
        val comparison = requireNotNull(RunResultAnalysis.from(record).halfPace)

        assertEquals(5, comparison.completedKilometers)
        assertEquals(2, comparison.kilometersPerHalf)
        assertTrue(comparison.excludesMiddleKilometer)
        assertEquals(302L, comparison.frontPaceSeconds)
        assertEquals(292L, comparison.backPaceSeconds)
        assertEquals(230.0, comparison.excludedTailMeters, 0.0)
    }

    @Test fun incompleteInterruptedOrContradictorySplitsCannotCreateAHalfComparison() {
        val record = baseline.copy(distanceMeters = 4_230.0, activeDurationMillis = 1_300_000, splits = fourSplits)
        val invalid = listOf(
            record.copy(splits = fourSplits.drop(1)),
            record.copy(splits = fourSplits + KmSplit(2, 270_000)),
            record.copy(splits = fourSplits + KmSplit(5, 270_000)),
            record.copy(splits = fourSplits.map { if (it.kilometer == 4) it.copy(durationMillis = 0) else it }),
            record.copy(activeDurationMillis = 1_000_000),
            record.copy(interrupted = true),
            record.copy(finishedAtMillis = 0),
        )

        invalid.forEach { assertNull(RunResultAnalysis.from(it).halfPace) }
    }
}
