package com.runmoni.app.domain

import java.util.Random
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.cos

class OutdoorReliability35Test {
    private fun track(seed: Int, start: Long, back: Boolean = true, offset: Double = 0.0): RunRecord {
        val random = Random(seed.toLong())
        val engine = RunEngine()
        val points = (0..600).map { i ->
            val x = (if (back && i > 300) 600 - i else i) * 3 + random.nextDouble() * 4 - 2
            val y = offset + random.nextDouble() * 4 - 2
            engine.tick(i * 1000L, true)
            engine.addPoint(TrackPoint(i, 37 + x / 111194.9266,
                127 + y / (111194.9266 * cos(Math.toRadians(37.0))), 5f, start + i * 1000L))
        }
        return RunRecord("record-$seed-$start", start, start + 600_000, engine.distanceMeters,
            600_000, 600_000, points, engine.splits, lapAnchors = engine.lapAnchors, timingEvidence = "continuous")
    }

    @Test fun correctedDistanceFollowsTheSameOutAndBackButNotAdjacentRoads() = runBlocking {
        var same = 0
        repeat(100) { seed ->
            val today = track(seed, 10_000_000)
            val earlier = track(seed + 100, 1_000_000)
            val replay = GhostReplay.find(today, listOf(earlier))
            if (replay != null) {
                same++
                assertEquals(0L, replay.frame(1f).gapSeconds)
                assertTrue(replay.frame(.5f).currentMillis in 288_000L..312_000L)
            }
            val otherRoad = track(seed + 100, 1_000_000, offset = 10.0)
            assertNull(GhostReplay.find(today, listOf(otherRoad)))
        }
        assertTrue("Only $same of 100 same-route pairs passed", same >= 95)
    }

    @Test fun noisyReplayRejectsReverseBreakAndUnexplainedLength() = runBlocking {
        val today = track(27, 10_000_000, false)
        val prior = track(127, 1_000_000, false)
        val reversed = prior.points.mapIndexed { i, point ->
            prior.points[600-i].copy(sequence = i, recordedAtMillis = point.recordedAtMillis)
        }
        val replay = requireNotNull(GhostReplay.find(today, listOf(prior)))
        val clipped = requireNotNull(replay.window(listOf(today.points.subList(50,550))))
        assertNull(clipped.visible(0f))
        assertNull(clipped.visible(1f))
        val half = requireNotNull(clipped.visible(.5f))
        assertEquals(.5f, clipped.progress(half), .001f)
        assertEquals(replay.frame(.5f).currentMillis.toDouble(), clipped.frameAt(half).currentMillis.toDouble(), 2.0)
        assertNull(GhostReplay.find(today, listOf(prior.copy(points = reversed))))
        assertNull(GhostReplay.find(today, listOf(prior.copy(timingEvidence = "paused"))))
        assertNull(GhostReplay.find(today, listOf(prior.copy(timingEvidence = "gap"))))
        assertNull(CourseDistances.from(prior.copy(distanceMeters = prior.distanceMeters * .5)))
        val distances = requireNotNull(CourseDistances.from(today))
        assertEquals(today.distanceMeters, distances.last(), .001)
        assertTrue((1..distances.lastIndex).all { distances[it] >= distances[it - 1] })
    }

    @Test fun firstFixWaitAndMidRunLossAreDistinct() {
        val run = RunEngine()
        fun fix(i: Int, accuracy: Float) = TrackPoint(i, 37.0, 127.0, accuracy, i * 1_000L)
        run.addPoint(fix(0, 65f))
        run.breakSegment()
        run.addPoint(fix(1, 5f))
        assertEquals(0, run.segment)
        run.addPoint(fix(2, 65f))
        run.addPoint(fix(3, 5f))
        assertEquals(1, run.segment)
        assertEquals(0.0, run.distanceMeters, 0.0)
    }

    @Test fun timeGoalAndWaterAreAnnouncedOnceTogether() {
        val reminders = TimedReminders()
        val rep = RepBoundary()
        val active = ActiveRun("a", RunPhase.RUNNING, activeDurationMillis = 1_799_000L,
            goal = RunGoal(RunGoalKind.DURATION,30))
        reminders.start(active, null, rep)
        val atGoal = active.copy(activeDurationMillis = 1_800_000L)
        assertNull(reminders.observe(atGoal.copy(phase = RunPhase.PAUSED), null, rep,30,false))
        assertEquals("목표에 도달했어요. 물 마실 시간이에요.", reminders.observe(atGoal,null,rep,30,false))
        assertNull(reminders.observe(atGoal.copy(activeDurationMillis = 1_801_000),null,rep,30,false))
        assertNull(reminders.observe(atGoal.copy(activeDurationMillis = 1_810_000),null,rep,30,false))
    }

    @Test fun networkLocationCannotClaimPaceAndGoalDoesNotResetWhenReceptionDrops() {
        val plan = OutdoorTraining(OutdoorLesson.PACE,1,25)
        val rep = RepBoundary()
        val run = ActiveRun("a",RunPhase.RUNNING,distanceMeters = 4700.0,currentPaceSecondsPerKm = 250,
            accuracyMeters = 5f, alternativeFix = true)
        assertEquals("—",TrainingStage.from(run,plan,rep)?.value)
        assertEquals("5 km 도달",TrainingStage.from(run.copy(distanceMeters = 5000.0,
            accuracyMeters = null, currentPaceSecondsPerKm = null),plan,rep)?.compact)
    }

    @Test fun countdownChangesDoNotInvalidatePhaseButPauseAndReturnDo() {
        val gate = WidgetRenderGate()
        val run = ActiveRun("a", RunPhase.RUNNING)
        fun sample(i: Int, phase: String, state: ActiveRun = run) = gate.accept(
            RunWidgetSnapshot.from(state.copy(activeDurationMillis = i * 1_000L),
                RunPersistenceState(initialized = true), i * 1_000L), true, false, phase, i * 1_000L)
        assertEquals(18, (0 until 90).count { sample(it,"회복 1/6") })
        assertTrue(sample(90,"빠르게 달리기 2/6"))
        assertTrue(sample(91,"turn.1"))
        assertTrue(sample(92,"turn.1",run.copy(phase = RunPhase.PAUSED)))
        assertTrue(sample(93,"turn.1"))
        assertFalse(sample(94,"turn.1"))
        assertTrue(sample(95,"turn.2"))
    }
}
