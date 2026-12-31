package com.runmoni.app.domain

import java.time.YearMonth
import java.time.ZoneOffset
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class RunnerData035Test {
    private val record = RunRecord("original", 1000L, 1801000L, 5000.0, 1800000L, 1800000L)

    @Test fun elapsedClockDoesNotCompleteAnActiveGoal() {
        val watch = record.copy(id = "hc-01", activeDurationMillis = 2100000, elapsedDurationMillis = 2100000,
            watchSource = "Health Connect", finishedAtMillis = 2101000)
        val week = TrainingWeek(java.time.LocalDate.of(1969,12,29), listOf(record,watch),0.0)
        assertEquals(1800000L,week.duration)
        assertEquals(1800000L,week.dailyDuration(ZoneOffset.UTC).sum())
        assertEquals(2100000L,week.watchElapsed)
        assertEquals(10000.0,week.meters,0.0)
        assertTrue(week.duration < 3600000L)
        assertEquals("전체 경과",RunShareContent.from(watch)?.timeLabel)
        assertEquals("러닝 시간",RunShareContent.from(record)?.timeLabel)
    }

    @Test fun canonicalCrewProofAndWithdrawalSurviveDeviceTransfer() {
        val room = "crew:abc"
        val restored = record.copy(id="restored-original")
        val proof = requireNotNull(CrewMileage.message(room,record))
        assertEquals(proof,CrewMileage.message(room,restored))
        val aliasTag = UUID.nameUUIDFromBytes("crew:abc|restored-original".toByteArray()).toString().replace("-","").take(12)
        val original = ChatMessage("a",room,"runner",proof,1801000L,mine=true,senderId="uid")
        val old = original.copy(id="b",body = proof.substringBeforeLast('#') + "#" + aliasTag)
        val undo = old.copy(id="c",body = requireNotNull(CrewMileage.withdraw(old)))
        fun total(vararg posts: ChatMessage) = CrewMileage.meters(CrewMileage.active(posts.toList(),room,
            YearMonth.of(1970,1),ZoneOffset.UTC,CrewMileage.aliases(room,listOf(restored))))
        assertEquals(5000L,total(original, old))
        assertEquals(0L,total(original,old,undo))
        assertEquals(5000L,total(original,old,undo.copy(senderId="stranger")))
        assertEquals(10000L,total(original,old,original.copy(id="d",
            body = requireNotNull(CrewMileage.message(room,record.copy(id="another"))))))
    }
}
