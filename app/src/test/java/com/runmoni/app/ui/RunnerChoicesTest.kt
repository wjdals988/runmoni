package com.runmoni.app.ui

import com.runmoni.app.domain.*
import com.runmoni.app.avatar.RaceFinish
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class RunnerChoicesTest {
    @Test fun closetPreservesLegacyNamesAndRestoresStudioWithoutRevivingExpiredSeason() {
        val old = requireNotNull(ClosetLook.decode("25:10:8"))
        assertEquals("25:10:8", old.key)
        val studio = StudioLook(4, 2, RaceFinish(3, "007", 6))
        val look = old.copy(studio = studio)
        assertEquals(look, ClosetLook.decode(look.key))
        assertEquals(studio, look.resolved(LocalDate.of(2027, 7, 8)))
        assertEquals(studio.copy(gear = studio.gear.copy(edition = 0)), look.resolved(LocalDate.of(2027, 9, 8)))
        assertEquals(look.studio, look.shuffled(true, false, false).studio)
        assertEquals(0, look.shuffled(false, true, true).studio.gear.edition)
        for (key in listOf("25:10:8:1", "25:10:8:5:0:1:007:6", "25:10:8:0:0:0:1234:6", "25:10:8:0:0:0::99"))
            assertNull(ClosetLook.decode(key))
    }

    @Test fun sharingAfterStartIsDistinctFromLiveSharing() {
        val idle = AppState()
        assertEquals("지금 공유 전 → 출발 후 공유 안 함", idle.partyLocationLabel())
        val enabled = idle.copy(sharingPreferenceEnabled = true)
        assertEquals("지금 공유 전 → 출발 후 매번", enabled.partyLocationLabel())
        assertEquals("지금 공유 전 → 출발 후 이번만", enabled.copy(singleRunSharing = true).partyLocationLabel())
        assertEquals("지금 공유 중 → 출발 후 매번", enabled.copy(publicLocation = true).partyLocationLabel())
    }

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
