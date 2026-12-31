package com.runmoni.app.data

import android.content.SharedPreferences
import com.runmoni.app.domain.*

internal fun SharedPreferences.coach(id:String="") = CoachConfig.decode(getString("coach.$id",null))
internal fun SharedPreferences.stage(id:String):MixedStage {
    val parts = getString("stage.$id",null).orEmpty().split(',')
    return runCatching { MixedStage(parts[0].toInt(),parts[1].toDouble(),parts[2].toLong()) }.getOrDefault(MixedStage())
}
internal fun SharedPreferences.autoTimes(id:String) = getString("auto.$id",null).orEmpty().split(',').mapNotNull { it.toLongOrNull() }

internal class CoachStore(private val prefs:SharedPreferences) {
    var config = CoachConfig()
        private set
    val speakTurn get() = prefs.coach().speakTurn
    private var stage = MixedStage()
    private var count = 0
    private var priorTime = 0L
    private var priorDistance = 0.0
    private var id = ""
    fun start(run:ActiveRun, fresh:Boolean, allowMixed:Boolean) {
        id = run.id
        config = if (fresh) prefs.coach().let { it.copy(custom=it.custom && allowMixed) } else prefs.coach(id)
        if (fresh) prefs.edit().putString("coach.$id",config.encode()).apply()
        stage = prefs.stage(id)
        count = maxOf((run.distanceMeters/config.lap).toInt().coerceAtLeast(0),prefs.autoTimes(id).size)
        priorTime = run.activeDurationMillis
        priorDistance = run.distanceMeters
    }
    fun change(run:ActiveRun):String? {
        if (run.id!=id) return null
        val next = stage.next(config,run)
        if (next==stage) return null
        stage=next
        prefs.edit().putString("stage.$id","${stage.index},${stage.meters},${stage.time}").apply()
        return when {
            next.index>=2*config.sets -> "인터벌을 마쳤어요."
            next.index%2==1 -> "회복을 시작해요."
            else -> "${next.index/2+1}번째 달리기를 시작해요."
        }
    }
    fun lap(run:ActiveRun,voice:Boolean,sayPace:Boolean,vibrate:Boolean):RunLapCue? {
        if (run.id!=id || !run.distanceMeters.isFinite()) return null
        val n = (run.distanceMeters/config.lap).toInt()
        val prevD = priorDistance
        val prevT = priorTime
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
