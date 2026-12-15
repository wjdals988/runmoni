package com.runmoni.app.avatar

import org.junit.Assert.*
import org.junit.Test

class StrideTest {
    @Test fun preservesCadenceAndNeverOvershootsEvenAtWraparound() {
        val positions = listOf(74,79,97,122,153,148,110,82)
        for (i in positions.indices) {
            assertEquals(i*6,Stride.index(i*90L))
            assertEquals(positions[i],Stride.sample(i*6,positions::get))
            val a = positions[i]
            val b = positions[(i+1)%8]
            for (j in 0..5) assertTrue(Stride.sample(i*6+j,positions::get) in minOf(a,b)..maxOf(a,b))
        }
        assertEquals(0,Stride.index(720))
        assertEquals(47,Stride.index(719))
        assertEquals(60,(0 until 60).map { Stride.index(it*1000L/60) }.zipWithNext().count { it.first != it.second }+1)
    }
}
