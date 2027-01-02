package com.runmoni.app.avatar

import org.junit.Assert.*
import org.junit.Test

class StrideTimingTest {
    @Test fun authoredContactsCannotOvershootEvenAtWrap() {
        val contact = listOf(343,350,353,354,353,347,340,330,316,304,296,295,303,318,333,338)
        assertEquals(Stride.KEY_COUNT, contact.size)
        for (i in contact.indices) {
            val a = contact[i]
            val b = contact[(i+1)%contact.size]
            assertEquals(a, Stride.pose(i*3,contact::get))
            for (j in 0..2) assertTrue(Stride.pose(i*3+j, contact::get) in minOf(a,b)..maxOf(a,b))
        }
    }

    @Test fun idleHoldsBlinksAndEndsOnRelaxedPose() {
        val frames = (0L until IdleMotion.period.toLong()).map(IdleMotion::index)
        assertEquals((0 until Stride.COUNT).toList(), frames.distinct())
        assertEquals(105, frames.count { it == 8 })
        assertEquals(105, frames.count { it == 37 })
        assertEquals(0, IdleMotion.index(IdleMotion.period.toLong()))
    }
}
