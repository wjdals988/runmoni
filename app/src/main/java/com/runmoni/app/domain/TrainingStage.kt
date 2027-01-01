package com.runmoni.app.domain

import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

internal data class TrainingStage(val title: String, val value: String, val unit: String,
    val next: String, val fraction: Float, val compact: String) {
    companion object {
        fun from(run: ActiveRun, plan: OutdoorTraining, rep: RepBoundary): TrainingStage? {
            val elapsed = (run.activeDurationMillis - rep.millis).coerceAtLeast(0)
            val set = "${rep.number.coerceAtMost(plan.repeats)}/${plan.repeats}"
            val reliable = !run.alternativeFix && run.accuracyMeters?.let { it in 0f..30f } == true
            val after = if (plan.bookends) "다음  ·  정리 운동 5분" else "마지막 구간"
            fun timed(title: String, length: Long, next: String): TrainingStage {
                val left = (length - elapsed).coerceAtLeast(0)
                val seconds = (left + 999) / 1000
                val value = String.format(Locale.KOREA,"%d:%02d", seconds/60, seconds%60)
                return TrainingStage(title, value, "남음", next, 1f - left.toFloat()/length, "$title $value")
            }
            return when {
                plan.lesson == OutdoorLesson.EASY -> null
                plan.lesson == OutdoorLesson.PACE -> {
                    fun pace(s: Int) = String.format(Locale.KOREA,"%d′%02d″",s/60,s%60)
                    val current = run.currentPaceSecondsPerKm?.takeIf { reliable && run.distanceMeters >= 50 }
                    val diff = ((run.activeDurationMillis - run.distanceMeters * plan.paceSeconds)/1000).roundToInt()
                    val hint = when {
                        run.distanceMeters >= 5000 -> "5 km 도달"
                        current == null -> "신호가 안정되면 안내해요"
                        current < plan.paceSeconds-5 -> "조금 천천히"
                        current > plan.paceSeconds+5 -> "조금 빠르게"
                        else -> "목표 범위 안"
                    }
                    val delta = if (current == null || run.distanceMeters >= 5000) "" else
                        "  ·  누적 " + when { diff == 0 -> "목표와 같음"; diff < 0 -> "${abs(diff)}초 앞섬"; else -> "${diff}초 늦음" }
                    TrainingStage("목표 ${pace(plan.paceSeconds-5)} – ${pace(plan.paceSeconds+5)}", current?.let(::pace) ?: "—",
                        "/km", hint+delta, (run.distanceMeters / 5000).toFloat().coerceIn(0f,1f), hint)
                }
                plan.bookends && rep.index == 0 && rep.millis == 0L -> timed("준비 운동",300000,"다음  ·  400 m 빠르게")
                rep.done(plan.repeats) && plan.bookends && elapsed < 300000 -> timed("정리 운동",300000,"이후 훈련 완료")
                rep.done(plan.repeats) -> TrainingStage("거리 인터벌", "완료", "", "기록은 계속돼요",1f,"인터벌 완료")
                rep.recovering -> timed("회복 $set",90000,if (rep.number == plan.repeats) after else "다음  ·  400 m 빠르게")
                else -> {
                    val meters = (run.distanceMeters - rep.meters).coerceIn(0.0,400.0)
                    val value = if (reliable) ceil(400.0-meters).toInt().toString() else "—"
                    TrainingStage("빠르게 달리기  ·  $set",value,"m 남음",
                        if (!reliable) "GPS 수신 대기 중" else if (plan.skipLast && rep.number == plan.repeats) after else "다음  ·  90초 회복",
                        (meters/400).toFloat(), "$set · ${value}m 남음")
                }
            }
        }
    }
}

// A change applies to just the selected occurrence, keeping later alarms on the original cadence.
internal data class FuelTimer(val minutes:Int, val changed:Long = 0L, val snoozed:Boolean=false) {
    val enabled get() = minutes in 5..120
    private val period get() = minutes*60_000L
    fun due(now:Long):Long {
        require(enabled)
        if (snoozed && changed>0 && changed+300_000L > now) return changed+300_000L
        val base = (now / period + 1) * period
        return if (changed==base) base+period else base
    }
    fun crossed(previous:Long, now:Long) = enabled && now>previous && due(previous)<=now
    // Keep the current occurrence actionable for two minutes after it rings.
    fun occurrence(now:Long):Long {
        val next = due((now-120_000L).coerceAtLeast(0))
        return if (snoozed && next==changed+300_000L) changed else next
    }
    fun schedule(at:Long) = if(snoozed && at==changed) at+300_000L else at
}

internal class TimedReminders {
    private var prior = 0L
    private var goalMet = false
    private var cooled = false
    fun start(run: ActiveRun, plan: OutdoorTraining?, rep: RepBoundary) {
        prior = run.activeDurationMillis
        goalMet = run.goal?.progress(run.distanceMeters,prior)?.reached == true
        cooled = cooldownDone(run,plan,rep)
    }
    private fun cooldownDone(run: ActiveRun, plan: OutdoorTraining?, rep: RepBoundary) =
        plan?.bookends == true && rep.done(plan.repeats) && run.activeDurationMillis - rep.millis >= 300000
    fun observe(run: ActiveRun, plan: OutdoorTraining?, rep: RepBoundary, minutes: Int, snack: Boolean) =
        observe(run,plan,rep,FuelTimer(if(snack) 0 else minutes),FuelTimer(if(snack) minutes else 0))

    fun observe(run: ActiveRun, plan: OutdoorTraining?, rep: RepBoundary, water:FuelTimer, food:FuelTimer): String? {
        val now = run.activeDurationMillis
        val goal = run.goal?.progress(run.distanceMeters,now)?.reached == true
        val done = cooldownDone(run,plan,rep)
        if (run.phase != RunPhase.RUNNING) return null
        // A single utterance preserves coincident reminders even with QUEUE_FLUSH.
        val message = buildList {
            if (goal && !goalMet) add("목표에 도달했어요.")
            if (done && !cooled) add("정리 운동을 마쳤어요.")
            val drink = water.crossed(prior,now)
            val snack = food.crossed(prior,now)
            when {
                drink && snack -> add("물과 간식 알림 시간이에요.")
                drink -> add("물 마실 시간이에요.")
                snack -> add("간식 알림 시간이에요.")
            }
        }
        prior = now
        goalMet = goalMet || goal
        cooled = cooled || done
        return message.takeIf { it.isNotEmpty() }?.joinToString(" ")
    }
}
