package com.runmoni.app.data

import android.content.Context
import com.runmoni.app.domain.*
import java.util.UUID
import com.runmoni.app.domain.CourseFollower.State as FollowState

internal class TurnStore(context: Context) {
    private val app = context.applicationContext
    private val prefs = TrainingJournal(context).prefs
    // The service keeps the matcher. UI, notification and widget read its latest sample.
    // Checkpoint only phase changes and each 25 m, not every GNSS tick.
    companion object {
        @Volatile private var latest: Pair<String,FollowState>? = null
    }
    suspend fun resolve(plan: TurnPlan, record: suspend (String) -> RunRecord?): TurnRoute? {
        val path = if (LocalCourses.owns(plan.source)) LocalCourses(app).load(plan.source)
            else record(plan.source)?.let { TurnRoute.from(it) }
        return path?.takeIf { it.accepts(plan) }?.forDirection(plan.kind == TurnKind.REVERSE)
    }

    private fun followed(id: String) = latest?.takeIf { it.first == id }?.second
        ?: FollowState(prefs.getInt("turn.mode.$id",0),prefs.getInt("turn.along.$id",0))

    private fun updateCourse(run: ActiveRun, route: TurnRoute, plan: TurnPlan, now: Long): TurnCue? {
        val id = run.id
        val old = followed(id)
        val next = route.follower.observe(run,now,old)
        if (next == old) return null
        latest = id to next
        if (old.mode != next.mode || next.meters - prefs.getInt("turn.along.$id",0) >= 25) {
            prefs.edit().putInt("turn.mode.$id",next.mode).putInt("turn.along.$id",next.meters).apply()
        }
        return when {
            old.mode == next.mode -> null
            next.mode == FollowState.FINISHED -> TurnCue("코스 끝에 도착했어요. 기록은 직접 종료해 주세요.",true)
            !plan.preview -> null
            next.mode == FollowState.BACKWARD -> TurnCue("코스 진행 방향을 확인하세요.",true)
            next.mode == FollowState.OUTSIDE -> TurnCue("코스에서 벗어났어요. 안전한 곳에서 경로를 확인하세요.",true)
            old.mode == FollowState.OUTSIDE -> TurnCue("코스로 돌아왔어요.",false)
            else -> null
        }
    }

    private fun courseStatus(run: ActiveRun, plan: TurnPlan, now: Long): TurnStatus {
        val match = followed(run.id)
        val fraction = (match.meters.toFloat()/plan.target).coerceIn(0f,1f)
        val left = TurnPlan.km((plan.target - match.meters).coerceAtLeast(0).toDouble())
        return when {
            prefs.getInt("turn.route.${run.id}",0) < 0 -> TurnStatus(-1,"코스 확인 불가","저장 경로를 불러오지 못했어요",fraction)
            match.mode == FollowState.FINISHED -> TurnStatus(8,"코스 도착","기록은 직접 종료하세요",1f)
            !CourseFollower.usable(run,now) -> TurnStatus(-1,"안내 대기","정확한 GPS 위치가 필요해요",fraction)
            match.mode == FollowState.WAITING -> TurnStatus(5,"출발점 확인 중","코스 시작점 35 m 안에서 안내를 시작해요",0f)
            match.mode == FollowState.BACKWARD -> TurnStatus(9,"진행 방향 확인","선택한 방향과 반대로 이동 중이에요",fraction)
            match.mode == FollowState.OUTSIDE -> TurnStatus(7,"코스 이탈","안전한 곳에서 확인하세요 · 자동 재탐색 없음",fraction)
            else -> TurnStatus(6,"남은 코스 $left","${plan.kind.label} · 경로 기준 추정",fraction)
        }
    }

    fun favorite() = TurnPlan.decode(prefs.getString("turn.favorite",null))
    fun alias() = prefs.getString("turn.name",null) ?: "나의 왕복"
    fun save(plan: TurnPlan?, name: String) {
        prefs.edit().putString("turn.favorite",plan?.encode())
            .putString("turn.name",name.trim().take(16).ifEmpty { if (plan?.follows == true) "나의 코스" else "나의 왕복" })
            .putString("turn.rev",UUID.randomUUID().toString()).apply()
    }
    fun widget(id: Int) = prefs.getBoolean("turn.widget.$id",false)
    fun widget(id: Int,value: Boolean) = prefs.edit().putBoolean("turn.widget.$id",value).apply()
    fun ticket(id: Int) = if (widget(id) && favorite()!=null) "$id|turn|${prefs.getString("turn.rev","")}" else null

    fun plan(id: String) = TurnPlan.decode(prefs.getString("turn.plan.$id",null))
    fun forget(id: String) {
        if (latest?.first == id) latest = null
        if (favorite()?.source == id) save(null,"")
        val edit = prefs.edit()
        // Keep recorded splits on other workouts while dropping the source reference.
        prefs.all.forEach { (key, value) ->
            if (key.startsWith("turn.plan.") && TurnPlan.decode(value as? String)?.source == id)
                edit.remove(key)
        }
        for (field in listOf("plan","end","stage","route","point","meters","time","again","mode","along")) edit.remove("turn.$field.$id")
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
        if (plan.follows) return courseStatus(run,plan,now)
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
            if (plan.follows) {
                if (prefs.getInt(key,0) < 0) prefs.edit().remove(key).apply()
                return updateCourse(run,route,plan,now)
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
