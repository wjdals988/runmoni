package com.runmoni.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RunPersonalRecordsTest {
    private val now = 1_800_000_000_000L

    @Test fun longestUsesCompletedDistanceAndQuickestUsesOnlyAMeasuredKilometer() {
        val longest = run("longest", 6_500.0)
        val quickest = run("single-measured-lap", 2_230.0, splits = listOf(KmSplit(1, 277_235)))
        val fastAverage = run("no-measured-split", 3_000.0).copy(activeDurationMillis = 600_000)
        val impossible = run("impossible-split", 2_500.0, splits = listOf(KmSplit(1, 120_000)))
        val duplicate = run("ambiguous-split", 3_100.0, splits = listOf(KmSplit(1, 220_000), KmSplit(1, 250_000)))
        val partialTail = run("partial-tail", 1_500.0, splits = listOf(KmSplit(2, 219_000)))
        val records = RunPersonalRecords.from(listOf(longest, fastAverage, impossible, duplicate, partialTail, quickest), now)
        assertEquals(longest, records.longest)
        assertEquals(PersonalKilometer(quickest, 1, 277_235), records.quickestKilometer)
    }

    @Test fun interruptionsInvalidFieldsAndFutureSummariesCannotWin() {
        val stopped = run("interrupted", 6_500.0, splits = listOf(KmSplit(1, 130_000))).copy(interrupted = true)
        val unfinished = run("unfinished", 6_500.0).copy(finishedAtMillis = 0)
        val future = run("future", 6_500.0).copy(finishedAtMillis = now + 1)
        val brokenTime = run("broken-time", 6_500.0).copy(activeDurationMillis = Long.MAX_VALUE)
        val invalidDistance = run("not-finite", Double.POSITIVE_INFINITY)
        val paceImpossible = run("impossible-total", 100_000.0)
        val conflicting = run("duplicated-id", 6_500.0)
        val records = RunPersonalRecords.from(listOf(stopped, unfinished, future, brokenTime, invalidDistance,
            paceImpossible, conflicting, conflicting.copy(distanceMeters = 5_000.0)), now)
        assertNull(records.longest)
        assertNull(records.quickestKilometer)
    }

    @Test fun tiesUseTheMostRecentRecordAndTheFirstOfItsEqualKilometers() {
        val older = run("older", 2_200.0, splits = listOf(KmSplit(1, 300_000)))
        val newer = run("newer", 2_200.0, splits = listOf(KmSplit(1, 300_000), KmSplit(2, 300_000)))
            .copy(startedAtMillis = older.startedAtMillis + 1_000)
        val records = RunPersonalRecords.from(listOf(older, newer), now)
        assertEquals(newer, records.longest)
        assertEquals(PersonalKilometer(newer, 1, 300_000), records.quickestKilometer)
        val oneMillisecondFaster = older.copy(splits = listOf(KmSplit(1, 299_999)))
        assertEquals(PersonalKilometer(oneMillisecondFaster, 1, 299_999),
            RunPersonalRecords.from(listOf(oneMillisecondFaster, newer), now).quickestKilometer)
    }

    private fun run(id: String, meters: Double, splits: List<KmSplit> = emptyList()) =
        RunRecord(id, now - 2_000_000, now - 1, distanceMeters = meters, activeDurationMillis = 1_200_000, splits = splits)
}
