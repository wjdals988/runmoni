package com.runmoni.app.ui

import com.runmoni.app.domain.*
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class RunnerChoicesTest {
    @Test fun tenShufflesKeepPinnedAccessoriesAndChangeOnlyUnlockedItems() {
        val initial = ClosetLook(25, 10, 8)
        var worn = initial
        repeat(10) {
            val next = worn.shuffled(false, true, true)
            assertEquals(initial.hat, next.hat)
            assertEquals(initial.glasses, next.glasses)
            assertNotEquals(worn.costume, next.costume)
            worn = next
        }
        assertEquals(worn, worn.shuffled(true, true, true))
        assertEquals(initial.costume, initial.shuffled(true, false, false).costume)
    }

    @Test fun weeklyMinutesKeepFractionalRemainingTimeAndDoNotIncludeWatchElapsed() {
        val date = LocalDate.of(2027, 1, 6)
        val zone = ZoneId.of("Asia/Seoul")
        val start = date.atStartOfDay(zone).toInstant().toEpochMilli()
        val run = RunRecord("app", start, start + 5_400_000L, 15000.0, 5_400_000L)
        val watch = RunRecord("watch", start, start + 2_100_000L, 5000.0, 2_100_000L, 2_100_000L, watchSource = "test")
        val week = TrainingWeek.from(listOf(run, watch), date, zone)
        assertEquals("30분 남았어요", week.timeRemaining(120))
        assertEquals("시간 목표 달성", week.timeRemaining(90))
        assertEquals("1분 남았어요", TrainingWeek.from(listOf(run.copy(activeDurationMillis = 5_399_999L)), date, zone).timeRemaining(90))
    }
}
