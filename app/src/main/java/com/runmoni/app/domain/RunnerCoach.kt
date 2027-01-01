package com.runmoni.app.domain

import kotlin.math.roundToInt

internal enum class CoachMetric(val title:String) {
    AVG("평균 페이스"), SPEED("속도"), CLOCK("현재 시각"), LAP("다음 랩"), GPS("위치 정확도"), CADENCE_TIME("경과 시간"), FIVE("5 km 예상"), TEN("10 km 예상"), HALF("하프 예상"), ROLLING("최근 연속 1 km")
}

internal data class StepTarget(val meters:Boolean, val amount:Int) {
    val label get() = "$amount" + if (meters) " m" else "초"
    val valid get() = amount in 10..999
    fun code() = if (meters) amount else -amount
    companion object {
        fun read(n:Int) = StepTarget(n>0,kotlin.math.abs(n)).takeIf { it.valid }
    }
}

internal data class CoachConfig(
    val pace:Int = 0, val progressive:Boolean = false, val countdown:Int = 0, val lap:Int = 1000,
    val custom:Boolean = false, val work:StepTarget = StepTarget(true,400),
    val rest:StepTarget = StepTarget(false,60), val sets:Int = 6,
    val metrics:List<CoachMetric> = emptyList(), val media:Boolean = false,
    val speakDistance:Boolean = true, val speakTime:Boolean = false, val speakTurn:Boolean = true,
    val beginner:Boolean = false, val tolerance:Int = 0, val alertSeconds:Int = 20
) {
    fun target(run:ActiveRun):Int? {
        if (pace == 0) return null
        if (!progressive) return pace
        val fraction = run.goal?.progress(run.distanceMeters,run.activeDurationMillis)?.fraction
            ?: (run.distanceMeters / 5000).coerceIn(0.0,1.0).toFloat()
        return pace + (10 - 20 * fraction).roundToInt()
    }

    fun encode() = listOf(pace,progressive,countdown,lap,custom,work.code(),rest.code(),sets,
        metrics.joinToString(","){it.name},media,speakDistance,speakTime,speakTurn,beginner,tolerance,alertSeconds).joinToString("|")

    companion object {
        val laps = listOf(400,500,1000,2000)
        val starts = listOf(0,3,5,10)
        fun decode(s:String?):CoachConfig = runCatching {
            val x = s.orEmpty().split('|')
            CoachConfig(x[0].toInt().also { require(it==0 || it in 150..900) },x[1].toBooleanStrict(),
                x[2].toInt().also { require(it in starts) },x[3].toInt().also { require(it in laps) },
                x[4].toBooleanStrict(),requireNotNull(StepTarget.read(x[5].toInt())),requireNotNull(StepTarget.read(x[6].toInt())),
                x[7].toInt().also { require(it in 2..20) },x[8].split(",").filter { it.isNotEmpty() }.map { CoachMetric.valueOf(it) }.distinct(),
                x[9].toBooleanStrict(),x[10].toBooleanStrict(),x[11].toBooleanStrict(),x[12].toBooleanStrict(),
                x.getOrNull(13)?.toBooleanStrict() ?: false,
                x.getOrNull(14)?.toInt()?.also { require(it in 0..60) } ?: 0,
                x.getOrNull(15)?.toInt()?.also { require(it in 10..120) } ?: 20)
        }.getOrDefault(CoachConfig())
    }
}

internal fun ActiveRun.finishEstimate(km:Double):Long? =
    if (distanceMeters >= 200 && activeDurationMillis>0 && distanceMeters <= km*1000)
        (activeDurationMillis * (km*1000 / distanceMeters)).toLong() else null

internal data class MixedStage(val index:Int=0,val meters:Double=0.0,val time:Long=0) {
    fun complete(c:CoachConfig) = index>=2*c.sets + if(c.beginner) 1 else 0
    fun step(c:CoachConfig) = if(c.beginner && (index<0 || index>=2*c.sets)) StepTarget(false,300)
        else if (index%2==0) c.work else c.rest
    fun label(c:CoachConfig) = if (complete(c)) "인터벌 완료" else if (index<0) "준비 걷기"
        else if (index==2*c.sets) "정리 걷기" else
        "${index/2+1}/${c.sets} · " + (if (index%2==0) "달리기 " else if(c.beginner) "걷기 " else "회복 ") + step(c).label
    fun remaining(c:CoachConfig, r:ActiveRun):Double = step(c).run {
        amount - if (meters) r.distanceMeters-this@MixedStage.meters else (r.activeDurationMillis-time)/1000.0
    }
    fun next(c:CoachConfig,r:ActiveRun):MixedStage {
        if (!c.custom || complete(c) || r.phase!=RunPhase.RUNNING || remaining(c,r)>0 ||
            !r.distanceMeters.isFinite() || (step(c).meters && (r.alternativeFix || (r.accuracyMeters ?: Float.MAX_VALUE)>35f))) return this
        return MixedStage(index+1,r.distanceMeters,r.activeDurationMillis)
    }
}


internal fun turnOutput(voice:Boolean, speakTurn:Boolean, vibration:Boolean):String =
    listOfNotNull(if(voice && speakTurn) "음성" else null,if(vibration) "진동" else null)
        .joinToString(" + ").ifEmpty { "화면만" }

internal class PaceGuard {
    private var direction = 0
    private var since = 0L
    private var announced = false
    fun check(c:CoachConfig, run:ActiveRun, working:Boolean, now:Long):String? {
        val target = c.target(run)
        val current = run.currentPaceSecondsPerKm
        val next = when {
            !working || c.tolerance == 0 || target == null || current == null ||
                run.phase != RunPhase.RUNNING || !CourseFollower.usable(run,now) -> 0
            current > target+c.tolerance -> 1
            current < target-c.tolerance -> -1
            else -> 0
        }
        if(next != direction) {
            direction = next
            since = run.activeDurationMillis
            announced = false
        }
        if(direction == 0 || announced || run.activeDurationMillis-since < c.alertSeconds*1000L) return null
        announced = true
        return if(direction>0) "목표 페이스보다 느려요." else "목표 페이스보다 빨라요."
    }
}
