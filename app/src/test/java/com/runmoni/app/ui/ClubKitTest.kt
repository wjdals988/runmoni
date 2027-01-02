package com.runmoni.app.ui

import com.runmoni.app.avatar.ClubKit
import com.runmoni.app.avatar.RaceFinish
import com.runmoni.app.domain.*
import org.junit.Assert.*
import org.junit.Test

class ClubKitTest {
    private val five = RunRecord("first",0,distanceMeters=5_000.0,activeDurationMillis=1_800_000)

    @Test fun achievementThresholdsAreRetroactiveAndExcludeAbortedRuns() {
        val basic = ClubKit.unlocked(emptyList())
        assertEquals(8,basic.size)
        assertEquals(basic,ClubKit.unlocked(listOf(five.copy(interrupted=true),five.copy(distanceMeters=Double.NaN))))
        assertEquals(basic + ClubKit.FIRST + ClubKit.FIVE, ClubKit.unlocked(listOf(five)))
        for ((km, reward) in listOf(100 to ClubKit.BRONZE,500 to ClubKit.SILVER,1000 to ClubKit.GOLD)) {
            val runs = List(km/5) { five.copy(id=it.toString()) }
            assertFalse(reward in ClubKit.unlocked(runs.drop(1)))
            assertTrue(reward in ClubKit.unlocked(runs))
        }
        assertTrue(ClubKit.unlocked(listOf(five.copy(distanceMeters=21097.5))).containsAll(listOf(ClubKit.TEN,ClubKit.HALF)))
    }

    @Test fun fastRequiresStrictSubThirtyForFirstFive() {
        fun fast(run:RunRecord) = ClubKit.FAST in ClubKit.unlocked(listOf(run))
        assertTrue(fast(five.copy(activeDurationMillis=1_799_999)))
        val ten=five.copy(distanceMeters=10000.0, activeDurationMillis=3_000_000)
        assertFalse(fast(ten))
        assertTrue(fast(ten.copy(splits=(1..5).map { KmSplit(it,359999) })))
        assertFalse(fast(ten.copy(splits=(1..5).map { KmSplit(it,360000) })))
        assertFalse(fast(ten.copy(splits=(2..6).map { KmSplit(it,350000) })))
        assertTrue(fast(ten.copy(activeDurationMillis=1_799_999)))
    }

    @Test fun preservesExistingLooksAndRejectsCorruptFields() {
        val old = ClosetLook(6,0,0)
        assertEquals("6:0:0",old.key)
        assertEquals(old,ClosetLook.decode(old.key))
        for (design in ClubKit.entries) {
            val gear = RaceFinish(slim=false,hair=4,accessories=7,collection=design.id,main=1,accent=3)
            val look = old.copy(studio=StudioLook(gear=gear))
            assertEquals(look,ClosetLook.decode(look.key))
            assertEquals(design.cut,gear.kit)
            assertEquals(ClubKit.colors[3],gear.ink)
        }
        assertNull(RaceFinish().withExtras("0:1:4:1:999:2"))
        assertNull(RaceFinish(edition=2).withExtras("1:1:3:5:2:3"))
    }
}
