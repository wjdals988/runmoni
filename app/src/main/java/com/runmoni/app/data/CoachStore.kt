package com.runmoni.app.data

import android.content.SharedPreferences
import com.runmoni.app.domain.*

internal fun SharedPreferences.coach(id:String="") = CoachConfig.decode(getString("coach.$id",null))
internal fun SharedPreferences.stage(id:String):MixedStage {
    val parts = getString("stage.$id",null).orEmpty().split(',')
    return runCatching { MixedStage(parts[0].toInt(),parts[1].toDouble(),parts[2].toLong()) }.getOrDefault(MixedStage())
}
internal fun SharedPreferences.autoTimes(id:String) = getString("auto.$id",null).orEmpty().split(',').mapNotNull { it.toLongOrNull() }

internal data class CoachStageRecord(val index:Int,val meters:Double,val millis:Long)

internal fun SharedPreferences.coachStages(id:String):List<CoachStageRecord> =
    getString("stages.$id",null).orEmpty().split(';').mapNotNull { raw ->
        val fields=raw.split(',')
        if(fields.size!=3) return@mapNotNull null
        val index=fields[0].toIntOrNull() ?: return@mapNotNull null
        val meters=fields[1].toDoubleOrNull() ?: return@mapNotNull null
        val millis=fields[2].toLongOrNull() ?: return@mapNotNull null
        CoachStageRecord(index,meters,millis).takeIf { index in 0..39 && meters.isFinite() && meters>=0 && millis>0 }
    }

internal class CoachStore(private val prefs:SharedPreferences) {
    var config = CoachConfig()
        private set
    val speakTurn get() = prefs.coach().speakTurn
    private var stage = MixedStage()
    private var count = 0
    private var segment = 0
    private var priorTime = 0L
    private var priorDistance = 0.0
    private var id = ""
    @JvmOverloads
    fun start(run:ActiveRun, fresh:Boolean, allowMixed:Boolean, pinned:CoachConfig? = null) {
        id = run.id
        config = if (fresh) prefs.coach().let {
            if (pinned != null) it.copy(custom=true, beginner=pinned.beginner, work=pinned.work, rest=pinned.rest, sets=pinned.sets)
            else it.copy(custom=it.custom && allowMixed, beginner=it.beginner && it.custom && allowMixed)
        } else prefs.coach(id)
        if (fresh) prefs.edit().putString("coach.$id",config.encode()).apply()
        stage = if(fresh && config.beginner) MixedStage(-1) else prefs.stage(id)
        if(stage.index<0) prefs.edit().putString("stage.$id","-1,0,0").apply()
        count = maxOf((run.distanceMeters/config.lap).toInt().coerceAtLeast(0),prefs.autoTimes(id).size)
        segment = run.points.lastOrNull()?.segment ?: 0
        priorTime = run.activeDurationMillis
        priorDistance = run.distanceMeters
    }
    val working get() = !config.custom || stage.index in 0 until 2*config.sets && stage.index%2==0
    fun change(run:ActiveRun):String? {
        if (run.id!=id) return null
        val skip = config.custom && config.beginner && !stage.complete(config) &&
            run.phase==RunPhase.RUNNING && prefs.getInt("skip.$id",-2)==stage.index
        val next = if(skip) MixedStage(stage.index+1,run.distanceMeters,run.activeDurationMillis)
            else stage.next(config,run)
        if (next==stage) return null
        val edit=prefs.edit().remove("skip.$id")
        if(!skip && stage.index in 0 until 2*config.sets) {
            val prior=prefs.getString("stages.$id",null)
            val record=listOf(stage.index,next.meters-stage.meters,next.time-stage.time).joinToString(",")
            edit.putString("stages.$id",listOfNotNull(prior,record).joinToString(";"))
        }
        stage=next
        edit.putString("stage.$id","${stage.index},${stage.meters},${stage.time}").apply()
        return when {
            next.complete(config) -> "인터벌을 마쳤어요."
            next.index==2*config.sets -> "정리 걷기를 시작해요."
            next.index%2==1 && config.beginner -> "걷기를 시작해요."
            next.index%2==1 -> "회복을 시작해요."
            else -> "${next.index/2+1}번째 달리기를 시작해요."
        }
    }
    fun lap(run:ActiveRun,voice:Boolean,sayPace:Boolean,vibrate:Boolean):RunLapCue? {
        if (run.id!=id || !run.distanceMeters.isFinite()) return null
        val n = (run.distanceMeters/config.lap).toInt()
        // Reacquisition starts a new interpolation window even at unchanged distance.
        val fix = run.points.lastOrNull()
        if (fix != null && fix.accuracyMeters in 0f..30f && fix.segment != segment) {
            segment = fix.segment
            priorTime = run.activeDurationMillis
        }
        val prevD = priorDistance
        val prevT = priorTime
        // A timer publication is not a new distance sample.
        if(run.distanceMeters<=prevD) return null
        priorDistance = run.distanceMeters
        priorTime = run.activeDurationMillis
        if (n<=count || n>2000 || priorDistance<=prevD) return null
        val times = prefs.autoTimes(id).take(count).toMutableList()
        while (times.size<count) times.add(0L)
        for (i in count+1..n) {
            val ratio = ((i*config.lap-prevD)/(priorDistance-prevD)).coerceIn(0.0,1.0)
            times.add(prevT+((priorTime-prevT)*ratio).toLong())
        }
        count=n
        prefs.edit().putString("auto.$id",times.joinToString(",")).apply()
        val last = times.last()/1000
        val before = times.getOrNull(n-2) ?: 0L
        val pace = (times.last()-before)/config.lap
        val spoken = prefs.coach()
        val words = buildList {
            if (spoken.speakDistance) add(if (n*config.lap%1000==0) "${n*config.lap/1000}킬로미터 달렸어요." else "${n*config.lap}미터 달렸어요.")
            if (spoken.speakTime) add("운동 시간 ${last/60}분 ${last%60}초.")
            if (sayPace && pace>0 && (n==1 || before>0)) add("이번 구간 페이스는 ${pace/60}분 ${pace%60}초예요.")
        }
        return RunLapCue(n,words.joinToString(" ").takeIf { voice && it.isNotEmpty() },vibrate)
    }
}
