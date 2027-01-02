package com.runmoni.app.domain

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class RaceDayTest {
    private val day = LocalDate.of(2028, 2, 29)
    private val best = PersonalKilometer(RunRecord("pr", 1, splits =
        listOf(360,355,370,365,350).mapIndexed { i,s -> KmSplit(i+1, s*1000L) }), 5, 1800000)
    private val run = ActiveRun("live", RunPhase.RUNNING, distanceMeters=2500.0, activeDurationMillis=888000,
        elapsedDurationMillis=888000, currentPaceSecondsPerKm=350, accuracyMeters=10f, goal=RunGoal.kilometers(5.0))

    @Test fun countdownSurvivesLeapDayAndRoundTrip() {
        val race = RaceDay(day,10000,60)
        assertEquals(race, RaceDay.decode(race.encode()))
        assertEquals(360,race.pace)
        assertEquals("D-1",race.label(day.minusDays(1)))
        assertEquals("D-Day",race.label(day))
        assertEquals("D+1",race.label(day.plusDays(1)))
        assertNull(RaceDay.decode(race.copy(minutes=0).encode()))
        assertNull(RaceDay.decode("broken"))
    }

    @Test fun ghostUsesEachMeasuredSplit() {
        val gap = requireNotNull(best.gap(run))
        assertEquals(12000L,gap.leadMillis)
        assertEquals(.5f, gap.ownFraction, 0.001f)
        assertEquals(.49351f, gap.ghostFraction, 0.0001f)
        assertEquals(-15000L,best.gap(run.copy(distanceMeters=5000.0, activeDurationMillis=1815000,
            elapsedDurationMillis=1815000))?.leadMillis)
    }

    @Test fun interruptedTimingCannotLookLikeARecord() {
        listOf(run.copy(elapsedDurationMillis=900000),run.copy(phase=RunPhase.PAUSED),
            run.copy(goal=null),run.copy(accuracyMeters=31f),run.copy(alternativeFix=true),
            run.copy(distanceMeters=Double.NaN),run.copy(currentPaceSecondsPerKm=null),
            run.copy(points=listOf(TrackPoint(1,37.0,127.0,3f,5000,1)))).forEach { assertNull(best.gap(it)) }
    }

    @Test fun widgetDistinguishesDurationAndDistance() {
        assertEquals("50% · 2.50 km 남음",run.widgetGoal())
        assertNull(run.copy(alternativeFix=true).widgetGoal())
        assertEquals("목표 달성",run.copy(distanceMeters=5010.0).widgetGoal())
        assertEquals("50% · 15:00 남음",run.copy(goal=RunGoal(RunGoalKind.DURATION,30),
            activeDurationMillis=900000, accuracyMeters=null).widgetGoal())
    }
}
