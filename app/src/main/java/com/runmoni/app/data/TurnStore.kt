package com.runmoni.app.data

import android.content.Context
import com.runmoni.app.domain.*
import java.util.UUID

internal class TurnStore(context: Context) {
    private val prefs = TrainingJournal(context).prefs
    fun favorite() = TurnPlan.decode(prefs.getString("turn.favorite",null))
    fun alias() = prefs.getString("turn.name",null) ?: "나의 왕복"
    fun save(plan: TurnPlan?, name: String) {
        prefs.edit().putString("turn.favorite",plan?.encode())
            .putString("turn.name",name.trim().take(16).ifEmpty { "나의 왕복" })
            .putString("turn.rev",UUID.randomUUID().toString()).apply()
    }
    fun widget(id: Int) = prefs.getBoolean("turn.widget.$id",false)
    fun widget(id: Int,value: Boolean) = prefs.edit().putBoolean("turn.widget.$id",value).apply()
    fun ticket(id: Int) = if (widget(id) && favorite()!=null) "$id|turn|${prefs.getString("turn.rev","")}" else null

    fun plan(id: String) = TurnPlan.decode(prefs.getString("turn.plan.$id",null))
    fun forget(id: String) {
        if (favorite()?.source == id) save(null,"")
        val edit = prefs.edit()
        // Keep recorded splits on other workouts while dropping the source reference.
        prefs.all.forEach { (key, value) ->
            if (key.startsWith("turn.plan.") && TurnPlan.decode(value as? String)?.source == id)
                edit.remove(key)
        }
        for (field in listOf("plan","end","stage","route","point","meters","time","again")) edit.remove("turn.$field.$id")
        edit.apply()
    }
    fun begin(run: ActiveRun, plan: TurnPlan) {
        if (!plan.valid() || run.id.isBlank() || this.plan(run.id)!=null) return
        val edit = prefs.edit().putString("turn.plan.${run.id}",plan.encode())
        if (plan.kind == TurnKind.DEADLINE) edit.putLong("turn.end.${run.id}",plan.deadline(run.startedAtMillis))
        edit.apply()
    }
    fun mark(runId: String): TurnMark? {
        if (!prefs.contains("turn.time.$runId")) return null
        return TurnMark(Double.fromBits(prefs.getLong("turn.meters.$runId",0)),prefs.getLong("turn.time.$runId",0))
    }
    fun again(run: ActiveRun) {
        if (run.phase == RunPhase.RUNNING && prefs.getInt("turn.stage.${run.id}",0) == 2 && mark(run.id) == null)
            prefs.edit().putLong("turn.again.${run.id}",(run.distanceMeters+80).toBits()).apply()
    }
    private fun againRemaining(run: ActiveRun) =
        Double.fromBits(prefs.getLong("turn.again.${run.id}",0)) - run.distanceMeters

    fun confirm(run: ActiveRun, undo: Boolean = false) {
        if (run.id.isBlank() || run.phase != RunPhase.RUNNING) return
        val edit = prefs.edit()
        if (undo) edit.remove("turn.meters.${run.id}").remove("turn.time.${run.id}")
        else edit.putLong("turn.meters.${run.id}",run.distanceMeters.toBits())
            .putLong("turn.time.${run.id}",run.activeDurationMillis)
        edit.remove("turn.again.${run.id}").apply()
    }
    fun status(run: ActiveRun, now: Long = System.currentTimeMillis()): TurnStatus? {
        val id = run.id
        val plan = plan(id) ?: return null
        if (prefs.contains("turn.again.$id") && againRemaining(run)>0) {
            val left = againRemaining(run)
            return if (TurnLogic.reliable(run,now)) TurnStatus(4,"다시 알림까지 ${kotlin.math.ceil(left).toInt()} m",
                "안전한 지점에서 돌아가세요", (1-left/80).toFloat().coerceIn(0f,1f))
            else TurnStatus(-1,"반환 안내 대기","위치 신호 확인 중",0f)
        }
        return TurnLogic.status(plan,run,prefs.getInt("turn.stage.$id",0),mark(id),now,
            prefs.getLong("turn.end.$id",0),prefs.getInt("turn.route.$id",0),
            prefs.getFloat("turn.point.$id",Float.NaN).takeIf { it.isFinite() }?.toDouble())
    }

    fun observe(run: ActiveRun, route: TurnRoute?, now: Long = System.currentTimeMillis()): TurnCue? {
        val id = run.id
        val plan = plan(id) ?: return null
        if (run.phase != RunPhase.RUNNING || mark(id) != null) return null
        if (prefs.contains("turn.again.$id") && againRemaining(run)<=0 && TurnLogic.reliable(run,now)) {
            prefs.edit().remove("turn.again.$id").apply()
            return TurnCue("반환 알림이에요. 안전한 곳에서 돌아가세요.",true)
        }
        if (plan.source.isNotEmpty()) {
            val key = "turn.route.$id"
            if (route == null || !route.accepts(plan)) {
                if (prefs.getInt(key,0) != -1) prefs.edit().putInt(key,-1).apply()
                return null
            }
            if (!TurnLogic.reliable(run,now)) return null
            if (!prefs.contains(key)) {
                val near = TurnRoute.gap(route.points.first(),run.points.firstOrNull { it.validForMap() } ?: return null) <= 40
                prefs.edit().putInt(key,if (near) 1 else -2).apply()
            }
            if (plan.kind == TurnKind.POINT) {
                val point = route.approach(run,plan)?.toFloat() ?: Float.NaN
                val last = prefs.getFloat("turn.point.$id",Float.NaN)
                if (last.toBits()!=point.toBits()) prefs.edit().putFloat("turn.point.$id",point).apply()
            }
        }
        val live = status(run,now) ?: return null
        val cue = TurnLogic.cue(live,prefs.getInt("turn.stage.$id",0),true) ?: return null
        prefs.edit().putInt("turn.stage.$id",live.stage).apply()
        return cue
    }
}
