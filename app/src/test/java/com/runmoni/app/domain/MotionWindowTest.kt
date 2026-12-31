package com.runmoni.app.domain

import org.junit.Assert.*
import org.junit.Test

class MotionWindowTest {
    private fun runPath(meters: (Int) -> Double): RunEngine {
        val engine = RunEngine()
        for (i in 0..600) {
            engine.tick(i * 1000L,true)
            engine.addPoint(TrackPoint(i,37 + meters(i)/111194.9266,127.0,8f,1000000L+i*1000,0))
        }
        return engine
    }
    @Test fun stationaryWalkAndRestart() {
        val noise = java.util.Random(27)
        assertEquals(0.0,runPath { noise.nextDouble()*4-2 }.distanceMeters,0.01)
        assertEquals(720.0,runPath { it*1.2 }.distanceMeters,4.2)
        assertEquals(900.0,runPath { (it-300).coerceAtLeast(0)*3.0 }.distanceMeters,4.2)
        assertEquals(1800.0,runPath { kotlin.math.abs(it-300)*3.0 }.distanceMeters,4.2)
        val steady = runPath { it*3.0 }
        assertTrue(steady.lapAnchors.last().valid())
        assertTrue(kotlin.math.abs(steady.splits.first().durationMillis - 333333L) <= 2L)
    }
    @Test fun gapsAndWeakFixesAreNotValidatedDistance() {
        val points = listOf(TrackPoint(0,37.0,127.0,8f,1000L,0),TrackPoint(1,37.0,127.0,35f,2000L,0),
            TrackPoint(2,37.0,127.0,8f,65000L,1))
        assertEquals(RouteSignal(1,1),RouteSignal.of(points))
    }
}
