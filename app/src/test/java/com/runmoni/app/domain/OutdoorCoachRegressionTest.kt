package com.runmoni.app.domain

import android.content.SharedPreferences
import com.runmoni.app.data.*
import java.lang.reflect.Proxy
import org.junit.Assert.*
import org.junit.Test

class OutdoorCoachRegressionTest {
    private fun sample(seconds:Int, north:Int, meters:Int=north) = ActiveRun(
        "test",RunPhase.RUNNING,distanceMeters=meters.toDouble(),accuracyMeters=5f,
        activeDurationMillis=seconds*1000L,currentPaceSecondsPerKm=380,
        points=listOf(TrackPoint(seconds,north/111195.0,0.0,5f,seconds*1000L)))

    @Test fun turnCueChannelsRequireBothSpeechPreferences() {
        for(mask in 0..7) {
            val channels=turnOutput(mask and 1!=0, mask and 2!=0, mask and 4!=0)
            assertEquals(mask and 3==3,channels.contains("음성"))
            assertEquals(mask and 4==4,channels.contains("진동"))
            assertEquals(mask in 0..2,channels=="화면만")
        }
    }

    @Test fun previewLeadAndLegacyPlans() {
        val plan=TurnPlan(TurnKind.DISTANCE,5000,lead=3)
        assertEquals(plan,TurnPlan.decode(plan.encode()))
        assertEquals(plan.copy(lead=1),TurnPlan.decode(plan.encode().substringBeforeLast('|')))
        val run=sample(500,2320)
        assertEquals(1,TurnLogic.status(plan,run,0,null,500000,0).stage)
        assertTrue(TurnLogic.status(plan,run,0,TurnMark(2320.0,500000),500000,0).detail.contains("4.64 km"))
    }

    @Test fun beginnerRoutineIncludesBothWalksAndFreezesOnPause() {
        val config=CoachConfig(custom=true,beginner=true,work=StepTarget(false,120))
        assertEquals(config,CoachConfig.decode(config.encode()))
        var stage=MixedStage(-1)
        repeat(14) {
            val duration=stage.step(config).amount
            val next=sample(stage.time.toInt()/1000+duration,100)
            assertEquals(stage,stage.next(config,next.copy(phase=RunPhase.PAUSED)))
            stage=stage.next(config,next)
        }
        assertEquals(28*60000L,stage.time)
        assertTrue(stage.complete(config))
    }

    @Test fun paceRequiresSustainedDeviationAndRestartsAfterRecovery() {
        val coach=CoachConfig(pace=360,tolerance=10)
        val guard=PaceGuard()
        fun check(s:Int,work:Boolean=true)=guard.check(coach,sample(s,100),work,s*1000L)
        assertNull(check(0))
        assertNull(check(19))
        assertNull(check(20,false))
        assertNull(check(21))
        assertNotNull(check(41))
        assertNull(check(61))
        assertNull(guard.check(coach,sample(62,100).copy(accuracyMeters=30f),true,62000))
        assertNull(check(63))
    }

    @Test fun sustainedBacktrackingRequiresUnambiguousProjection() {
        val nodes=listOf(0,1000).map { sample(0,it).points.single() }
        for(loop in listOf(false,true)) {
            val route=TurnRoute.planned("line",if(loop) nodes+nodes.first() else nodes)!!
            var state=CourseFollower.State()
            for(i in 0..26) {
                val live=sample(i*5,if(i<=20) i*20 else (40-i)*20,i*20)
                state=route.follower.observe(live,i*5000L,state)
            }
            assertEquals(!loop,state.mode==CourseFollower.State.BACKWARD)
        }
    }

    @Test fun timerTicksDoNotMoveLapBoundaryAndSkippedStagesAreExcluded() {
        val config=CoachConfig(lap=400,custom=true)
        val prefs=preferences(config)
        val store=CoachStore(prefs)
        store.start(sample(0,0),true,true)
        fun tick(s:Int,m:Int) {
            val run=sample(s,m)
            store.lap(run,false,false,false)
            store.change(run)
        }
        tick(120,390)
        tick(125,390)
        tick(126,410)
        assertEquals(listOf(123000L),prefs.autoTimes("test"))
        assertEquals(listOf(CoachStageRecord(0,410.0,126000)),prefs.coachStages("test"))
        val walks=preferences(config.copy(beginner=true,work=StepTarget(false,120)))
        val walkStore=CoachStore(walks)
        walkStore.start(sample(0,0),true,true)
        walkStore.change(sample(300,400))
        walks.edit().putInt("skip.test",0).apply()
        walkStore.change(sample(311,420))
        assertEquals(1,walks.stage("test").index)
        assertTrue(walks.coachStages("test").isEmpty())
    }

    @Test fun deadlineCannotRollOverBetweenPlanningAndStart() {
        val zone=java.time.ZoneId.of("Asia/Seoul")
        val end=java.time.LocalDateTime.parse("2027-01-01T20:00").atZone(zone).toInstant().toEpochMilli()
        val clock=TurnPlan(TurnKind.DEADLINE,1200)
        assertFalse(clock.ready(end-1200000,zone))
        val booked=TurnPlan.decode(clock.copy(arrivalMillis=end).encode())!!
        assertTrue(booked.ready(end-1200000,zone))
        assertFalse(booked.ready(end+60000,zone))
        assertEquals(end,booked.deadline(end+60000,zone))
        assertFalse(booked.ready(end-30000,zone))
    }

    @Test fun previewSearchIncludesLeadAndEnoughHistoryToVerifyDirection() {
        val points=(0..200).map { sample(it,5*it).points.single() }
        val route=TurnRoute.from(RunRecord("route",0,distanceMeters=1000.0,points=points))!!
        val plan=TurnPlan(TurnKind.POINT,1000,source="route",index=200,lead=3)
        val run=sample(140,700).copy(points=points.take(141))
        assertEquals(300.0,route.approach(run,plan)!!,0.1)
        assertNull(route.approach(run.copy(points=run.points.takeLast(2)),plan))
        assertFalse(plan.copy(target=320).ready())
    }

    @Test fun lapAfterSignalBreakStartsAtFirstReacquiredFix() {
        val prefs=preferences(CoachConfig(lap=400))
        val coach=CoachStore(prefs)
        coach.start(sample(0,0),true,true)
        fun locate(sec:Int,m:Int,segment:Int) {
            val run=sample(sec,m)
            coach.lap(run.copy(points=run.points.map { it.copy(segment=segment) }),false,false,false)
        }
        locate(120,390,0)
        locate(180,390,1)
        locate(186,410,1)
        assertEquals(listOf(183000L),prefs.autoTimes("test"))
    }

    @Test fun continuousPaceRestartsAfterBreak() {
        val engine=RunEngine()
        fun point(i:Int) { engine.addPoint(TrackPoint(i,i*10.0/111194.0,0.0,5f,3000L*i)) }
        (0..95).forEach(::point)
        assertNull(engine.rollingPaceSeconds())
        (96..110).forEach(::point)
        assertEquals(300,engine.rollingPaceSeconds())
        engine.breakSegment()
        (111..150).forEach(::point)
        assertNull(engine.rollingPaceSeconds())
        (151..220).forEach(::point)
        assertEquals(300,engine.rollingPaceSeconds())
    }

    @Test fun fuelSnoozeMergesCuesAndResumesNormalCadence() {
        val minute=60000L
        val water=FuelTimer(20,40*minute,true)
        val snack=FuelTimer(45)
        val reminder=TimedReminders()
        val rep=RepBoundary()
        fun run(minutes:Int)=sample(minutes*60,0)
        reminder.start(run(38),null,rep)
        assertNull(reminder.observe(run(40),null,rep,water,snack))
        assertEquals("물과 간식 알림 시간이에요.",reminder.observe(run(45),null,rep,water,snack))
        assertNull(reminder.observe(run(45),null,rep,water,snack))
        assertNull(reminder.observe(run(46),null,rep,water,snack))
        assertEquals(60*minute,water.due(46*minute))
        assertFalse(water.copy(snoozed=false).crossed(38*minute,40*minute))
        assertFalse(FuelTimer(0).crossed(0,60*minute))
    }

    private fun preferences(config:CoachConfig):SharedPreferences {
        val values=mutableMapOf<String,Any?>("coach." to config.encode())
        val loader=javaClass.classLoader
        val edit=Proxy.newProxyInstance(loader,arrayOf(SharedPreferences.Editor::class.java)) { self,m,args ->
            when(m.name) {
                "putString","putInt" -> { values[args!![0] as String]=args[1]; self }
                "remove" -> { values.remove(args!![0]); self }
                "apply" -> null
                else -> error(m.name)
            }
        }
        return Proxy.newProxyInstance(loader,arrayOf(SharedPreferences::class.java)) { _,m,args ->
            when(m.name) {
                "edit" -> edit
                "getString","getInt" -> values[args!![0] as String] ?: args[1]
                else -> error(m.name)
            }
        } as SharedPreferences
    }
}
