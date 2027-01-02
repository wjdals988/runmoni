package com.runmoni.app.avatar

import com.runmoni.app.domain.RunRecord
import com.runmoni.app.domain.RunningSet

// Local collections reuse tested sleeve, shoulder and waist cuts. Their prints,
// colours and achievement flags do not alter network costume/inventory IDs.
internal enum class ClubKit(val title:String, val cut:RunningSet, val fabric:Int, val piping:Int, val condition:String = "") {
    SEOUL("미드나이트 서울", RunningSet.TUNNEL, 0x1f2435, 0x78ffe4),
    BLOOM("체리 블라썸", RunningSet.PACE, 0xfbc8d9, 0xc02562),
    CARBON("카본 엘리트", RunningSet.SPLIT, 0x27273b, 0xe0ff4b),
    TRACK("빈티지 트랙", RunningSet.VARSITY, 0x277367, 0xffdc81),
    NEON("시티 팝 · 네온", RunningSet.POP, 0x4533a9, 0xff679a),
    SUNDAY("선데이 클럽", RunningSet.CAFE, 0xf6e6c5, 0x266767),
    SHOWER("레인 러너", RunningSet.RAIN, 0x69bacc, 0xf1feff),
    FINISH("피니시 라인", RunningSet.MEDAL, 0x252357, 0xffca45),
    FIRST("스타터", RunningSet.GYM, 0x35536f, 0x7df7da, "첫 러닝"),
    FIVE("루키 레이서", RunningSet.SPLIT, 0xaa375d, 0xffdd80, "한 번에 5 km"),
    TEN("10K 피니셔", RunningSet.COMET, 0x144884, 0x8cd9fe, "한 번에 10 km"),
    FAST("스피드 에디션", RunningSet.TURBINE, 0x3b223e, 0xf6ff4c, "첫 5 km를 30분 미만에"),
    HALF("하프마라톤 메달", RunningSet.MEDAL, 0x364d58, 0xffba98, "한 번에 21.098 km"),
    BRONZE("브론즈 클럽", RunningSet.VARSITY, 0x5a2823, 0xffaf75, "누적 100 km"),
    SILVER("실버 클럽", RunningSet.WHITEOUT, 0x626780, 0xf5f8ff, "누적 500 km"),
    GOLD("골드 클럽", RunningSet.MOONLIGHT, 0x221c37, 0xffcf56, "누적 1,000 km");

    val id get() = ordinal + 1
    companion object {
        val colors = listOf(0,0x1a1f31,0xfff2db,0xeb5346,0xffadcf,0xffcf47,0x54cf9f,0x3473ca,0x844fd3)
        val shades = listOf("기본","잉크","크림","코랄","로즈","레몬","민트","블루","퍼플")
        fun unlocked(records: List<RunRecord>): Set<ClubKit> {
            val runs = records.filter { !it.interrupted && it.activeDurationMillis > 0 &&
                it.distanceMeters.isFinite() && it.distanceMeters > 0 }
            val total = runs.sumOf { it.distanceMeters }
            val longest = runs.maxOfOrNull { it.distanceMeters } ?: 0.0
            return buildSet {
                addAll(ClubKit.entries.filter { it.condition.isEmpty() })
                if (runs.isNotEmpty()) add(FIRST)
                if (longest >= 5000) add(FIVE)
                if (longest >= 10000) add(TEN)
                if (runs.any { it.fastFive() }) add(FAST)
                if (longest >= 21097.5) add(HALF)
                if (total >= 100000) add(BRONZE)
                if (total >= 500000) add(SILVER)
                if (total >= 1000000) add(GOLD)
            }
        }
    }
}

private fun RunRecord.fastFive(): Boolean {
    if (distanceMeters < 5000) return false
    val first = splits.take(5)
    if (distanceMeters > 5000 && first.size == 5 &&
        first.withIndex().all { (index, split) ->
            split.kilometer == index + 1 && split.durationMillis in 1L..activeDurationMillis
        }) {
        return first.all { it.durationMillis < 1_800_000 } &&
            first.sumOf { it.durationMillis } < 1_800_000
    }
    return activeDurationMillis < 1_800_000
}
