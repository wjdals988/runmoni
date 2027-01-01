package com.runmoni.app.domain

import org.junit.Assert.*
import org.junit.Test

class RunnerReviewTest {
    @Test fun mixedTrainingCanRepeatWithoutChangingPrivacyOrIndependentCoachOptions() {
        val record = RunRecord("mixed", 1, 1001, 3.0, 1000, 1000)
        val state = AppState(records = listOf(record))
        assertFalse(RunTrainingPreparation.available(state, record))
        assertTrue(RunTrainingPreparation.available(state, record, mixed = true))
        assertFalse(RunTrainingPreparation.matches(record, record.copy(watchSource = "watch"), mixed = true))
        val current = CoachConfig(countdown = 3, media = true, speakTurn = false, sets = 4)
        val saved = CoachConfig(custom = true, work = StepTarget(true,400), rest = StepTarget(false,60), sets = 6)
        assertEquals(current.copy(custom = true, sets = 6), RunTrainingPreparation.repeatCoach(current, saved))
        assertFalse(RunTrainingPreparation.repeatCoach(saved, current).custom)
        assertFalse(RunTrainingPreparation.applyTo(state, record).singleRunSharing)
    }

    @Test fun intervalFilterIncludesMixedAndCountsEachRunOnce() {
        val ordinary = RunRecord("easy", 1000)
        val mixed = ordinary.copy(id = "mixed")
        val interval = ordinary.copy(id = "repeats", interval = RunIntervalPlan(60, 60, 6))
        val records = listOf(ordinary, mixed, interval)
        assertEquals(listOf(mixed, interval), RunHistoryFilter.INTERVAL.apply(records) {
            it == "mixed" || it == "repeats"
        })
        assertSame(records, RunHistoryFilter.ALL.apply(records) { true })
    }

    @Test fun fillingBlanksNeverChangesDistanceUnitsOrTime() {
        val manual = Treadmill.Reading("30:00", "5", miles = true)
        val scan = Treadmill.Reading("27:00", "8", calories = "380")
        assertEquals(manual.copy(calories = "380"), manual.fillBlanks(scan))
        assertEquals(scan, Treadmill.Reading().fillBlanks(scan))
        val unknown = manual.copy(miles = false, confirmUnit = true)
        assertTrue(unknown.fillBlanks(scan).confirmUnit)
    }

    @Test fun multiSegmentGpxOffersTwoSeparateChoicesAndNoBridge() {
        val gpx = """<gpx><trk>
            <trkseg><trkpt lat="0" lon="0"/><trkpt lat="0" lon="0.002"/></trkseg>
            <trkseg><trkpt lat="45" lon="60"/><trkpt lat="45" lon="60.003"/></trkseg>
            </trk></gpx>"""
        val sections = CourseGpx.sections(gpx.byteInputStream())
        assertEquals(2, sections.size)
        assertEquals(0.0, sections.first().points.last().latitude, .001)
        assertEquals(45.0, sections.last().points.first().latitude, .001)
        assertTrue(sections.all { it.progress.last() in 200.0..250.0 })
        assertTrue(runCatching { CourseGpx.read(gpx.byteInputStream()) }.isFailure)
    }

    @Test fun pausedFiveKilometersKeepsTwoContinuousPartsOnly() {
        val points = (0..501).map { i ->
            val second = i > 200
            TrackPoint(i, 0.0, Math.toDegrees(i * 10.001 / 6_371_000.0), 3f,
                1000L + i * 4000L + (if (second) 56000L else 0L), if (second) 1 else 0)
        }
        val run = RunRecord("pause", 1000, points.last().recordedAtMillis, 5000.5,
            2000000L, 2060000L, points = points, timingEvidence = "paused")
        val trace = requireNotNull(PaceTrace.from(run))
        assertTrue(trace.segmented)
        assertEquals(2000000L, trace.observedMillis)
        assertEquals(2000000L, trace.movingMillis)
        assertEquals(listOf(400,1000,3000), trace.best.map { it.meters })
        assertTrue(trace.best.last().start >= 2000)
        assertNull(PaceTrace.from(run.copy(distanceMeters = 5500.0)))
    }
}
