package com.runmoni.app.domain

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class OutdoorTrainingTest {
    @Test fun planMovesIntoSixthWeekAndNeverSilentlyRestarts() {
        val start = LocalDate.of(2026, 12, 27)
        assertEquals(1, OutdoorTraining.week(start, start.plusDays(6)))
        assertEquals(6, OutdoorTraining.week(start, start.plusDays(41)))
        assertEquals(7, OutdoorTraining.week(start, start.plusDays(42)))
        assertEquals(1, OutdoorTraining.week(start, start.minusDays(10)))
        val lesson = OutdoorTraining(OutdoorLesson.PACE, 3, 26)
        assertEquals(312, lesson.paceSeconds)
        assertEquals(5, lesson.goal?.target)
        assertEquals(lesson, OutdoorTraining.decode(lesson.encode()))
        assertNull(OutdoorTraining.decode("PACE:7:26"))
        assertNull(OutdoorTraining.decode("PACE:3:0"))
        assertEquals(6, lesson.copy(lesson = OutdoorLesson.REPEATS).repeats)
    }

    @Test fun restsExcludeWalkingAndPauseAndLastSetCompletesOnce() {
        fun run(m: Double, ms: Long) = ActiveRun(phase = RunPhase.RUNNING, distanceMeters = m, activeDurationMillis = ms)
        val first = RepBoundary()
        assertSame(first, first.next(run(399.9, 100_000), 2))
        assertSame(first, first.next(run(402.0, 100_100).copy(phase = RunPhase.PAUSED), 2))
        assertSame(first, first.next(run(Double.NaN, 100_100), 2))
        val recovery = first.next(run(402.0, 100_100), 2)
        assertTrue(recovery.recovering)
        assertSame(recovery, recovery.next(run(531.0, 190_099), 2))
        val second = recovery.next(run(535.0, 190_100), 2)
        assertEquals(2, second.number)
        assertSame(second, second.next(run(934.9, 260_000), 2))
        val last = second.next(run(935.0, 261_000), 2)
        assertEquals(last, RepBoundary.decode(last.encode()))
        assertNull(RepBoundary.decode("1:NaN:66"))
        val complete = last.next(run(1000.0, 351_000), 2)
        assertTrue(complete.done(2))
        assertSame(complete, complete.next(run(2500.0, 551_000), 2))
    }

    @Test fun calendarWeekUsesLocalDatesAndComparesIdenticalWeekdays() {
        val today = LocalDate.of(2026, 3, 10)
        val zone = ZoneId.of("America/New_York")
        fun entry(id: String, offset: Long, meters: Double): RunRecord {
            val start = today.plusDays(offset).atStartOfDay(zone).toInstant().toEpochMilli()
            return RunRecord(id, start, start + 300_000L, meters, 300_000L)
        }
        val week = TrainingWeek.from(listOf(entry("A", -1, 900.0), entry("A", -1, 900.0), entry("B", 0, 0.0),
            entry("future", 1, 8000.0), entry("previous", -8, 850.0), entry("previous 2", -7, 1000.0),
            entry("sunday", -2, 7000.0), entry("invalid", -1, Double.NaN)), today, zone)
        assertEquals(2, week.records.size)
        assertEquals(900.0, week.meters, 0.0)
        assertEquals(1850.0, week.previousMeters, 0.0)
        assertEquals(600_000L, week.duration)
        assertEquals(listOf(900.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0), week.dailyMeters(zone))
    }

    @Test fun homeOnlyOmitsZeroWhenAllOfThatDaysRecordsLackDistance() {
        val today = LocalDate.of(2026, 6, 8)
        val zone = ZoneId.of("Asia/Seoul")
        val start = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val indoor = RunRecord("manual",start,start + 60_000,0.0,60_000,indoor = IndoorMetrics(IndoorSource.MANUAL))
        val watch = indoor.copy(id = "watch",indoor = null,watchSource = "health")
        val tracked = indoor.copy(id = "gps",indoor = null,distanceMeters = 1200.0)
        val noDistance = listOf(indoor,watch)
        assertTrue(recentRunActivity(noDistance,today,zone,true,false).days.last().timeOnly)
        assertTrue(TrainingWeek.from(noDistance,today,zone).timeOnly)
        assertFalse(recentRunActivity(noDistance+tracked,today,zone,true,false).days.last().timeOnly)
        assertFalse(TrainingWeek.from(listOf(tracked.copy(distanceMeters = 0.0)),today,zone).timeOnly)
    }

    @Test fun widgetChronometerRejectsRebootsAndClockRollbacks() {
        val clock = IndoorWidgetTime(5_000, 60_000, 1)
        assertTrue(clock.current(1, 70_000))
        assertEquals(55_000L, clock.base)
        assertFalse(clock.current(2, 80_000))
        assertFalse(clock.current(1, 40_000))
        assertTrue(clock.copy(since = null).current(2, 40_000))
        assertNull(clock.copy(since = null).base)
    }
}
