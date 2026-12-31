package com.runmoni.app.domain

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class RunnerDiaryTest {
    private val zone = ZoneId.of("Asia/Seoul")
    private val today = LocalDate.of(2026,1,5)
    private fun run(daysAgo: Long, km: Int, id: String = daysAgo.toString()): RunRecord {
        val start = today.minusDays(daysAgo).atStartOfDay(zone).toInstant().toEpochMilli()
        val time = km.coerceAtLeast(1) * 300_000L
        return RunRecord(id, start, start + time, km * 1000.0, time, time)
    }

    @Test fun localCalendarExcludesFutureDuplicatesAndUnfinished() {
        val monday = run(0, 3)
        val last = run(1, 2)
        val watch = run(2, 0).copy(watchSource = "watch")
        val data = RunnerDiary.from(listOf(monday, monday, last, watch, run(-1,4), run(4,2).copy(finishedAtMillis = 0)),
            today, zone)
        assertEquals(3, data.days.size)
        assertEquals(3, data.streak)
        assertEquals(3000.0, data.week.meters, 0.0)
        assertEquals(2000.0, data.lastWeek.meters, 0.0)
        assertEquals(600_000L, data.lastWeek.duration)
        assertEquals(300_000L, data.lastWeek.watchElapsed)
    }

    @Test fun forecastIncludesRestDaysCountsRealCrossingAndResetsOnNewYear() {
        val data = RunnerDiary.from(listOf(run(5, 10), run(4,5), run(1,5)), today, zone)
        assertEquals(today.minusDays(1), data.streakEnd)
        assertEquals(1, data.streak)
        val reached = data.goal(true, 8)
        assertEquals(10_000.0, reached.meters, 0.0)
        assertEquals(today.minusDays(1), reached.achieved)
        assertNull(reached.forecast)
        assertEquals(today.plusDays(5), data.goal(false,20).forecast)
        assertTrue(data.goal(false,100).beyondPeriod)
        assertNull(data.goal(false,100).forecast)
        assertFalse(data.goal(true,100).beyondPeriod)
        assertNull(RunnerDiary.from(listOf(run(1,10)), today, zone).goal(false,20).forecast)
    }

    @Test fun conditionRestRulesUseRecentEntriesAndPreferPainOverMileage() {
        val data = RunnerDiary.from(listOf(run(0,7),run(3,3),run(8,5)),today,zone)
        assertEquals(RecoveryReason.PAIN, data.recovery { RunCondition(effort=9, pain=1) }?.reason)
        assertEquals(RecoveryReason.FATIGUE, data.recovery { RunCondition(fatigue=5) }?.reason)
        assertEquals(RecoveryReason.SLEEP, data.recovery { RunCondition(sleepHalfHours=10) }?.reason)
        assertEquals(RecoveryReason.VOLUME, data.recovery { if (it=="3") RunCondition(pain=9) else RunCondition() }?.reason)
        assertNull(RunnerDiary.from(listOf(run(8,5)),today,zone).recovery { RunCondition() })
    }

    @Test fun optionalFieldsRoundTripWithoutEquatingMissingAndZero() {
        val saved = RunCondition(10,0,null,0,4)
        assertEquals(saved, RunCondition.decode(saved.encode()))
        assertEquals(RunCondition(), RunCondition.decode("11,49,0,-1,bad"))
        assertEquals(RunCondition(), RunCondition.decode("7,8"))
    }

    @Test fun dashboardDoesNotLoseSectionsIfConfigurationIsStale() {
        val order = HomeBlock.order("GOALS,OBSOLETE,GOALS,TODAY")
        assertEquals(HomeBlock.GOALS, order.first())
        assertEquals(HomeBlock.TODAY, order[1])
        assertEquals(HomeBlock.entries.size, order.size)
        assertEquals(HomeBlock.entries.toSet(), order.toSet())
    }

    @Test fun snoozeCannotHideFirstThresholdCrossing() {
        val before = ShoeAlert(2,449_999.0,500)
        assertFalse(before.visible(0))
        val soon = before.copy(meters = 450_000.0)
        assertTrue(soon.visible(0))
        assertFalse(soon.visible(soon.remindAt()))
        val due = soon.copy(meters = 500_000.0)
        assertTrue(due.visible(soon.remindAt()))
        assertEquals(525_000L, due.remindAt())
        assertFalse(due.visible(due.remindAt()))
    }
}
