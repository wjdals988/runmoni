package com.runmoni.app.avatar

import com.runmoni.app.domain.RunningSet
import java.time.LocalDate

/** Device-only embellishments. No change to the outfit identifiers exchanged with crews. */
internal data class RaceFinish(val shoe:Int=0,val bib:String="",val edition:Int=0,val mood:Int=0,val gait:Int=2,
    val slim:Boolean=true, val hair:Int=0, val accessories:Int=0, val collection:Int=0,
    val main:Int=0, val accent:Int=0, val idle:Int=0) {
    val design get() = ClubKit.entries.getOrNull(collection - 1)
    val fabric get() = ClubKit.colors[main].takeIf { main != 0 } ?: design?.fabric
    val piping get() = ClubKit.colors[accent].takeIf { accent != 0 } ?: design?.piping
    val extras get() = listOf(if (slim) 1 else 0, hair, accessories, collection, main, accent)
    fun extrasKey() = if (extras == defaults) "" else extras.joinToString(":")
    fun withExtras(raw: String): RaceFinish? {
        if (raw.isEmpty()) return this
        val x = raw.split(':').map { it.toIntOrNull() ?: return null }
        if (x.size != 6 || x[0] !in 0..1 || x[1] !in 0..4 || x[2] !in 0..7 ||
            x[3] !in 0..ClubKit.entries.size || x[4] !in ClubKit.colors.indices || x[5] !in ClubKit.colors.indices ||
            (x[3] != 0 && edition != 0)) return null
        return copy(slim=x[0]==1,hair=x[1],accessories=x[2],collection=x[3],main=x[4],accent=x[5])
    }
    val ink get() = design?.let { piping } ?: intArrayOf(0,0xff6745,0xa1f4ff,0xcaff41,0xc097ff,0xffb8ca,0x6cf9cb,0xfdb55a,0x92c2ff,0xffce58)[edition]
    val kit get() = design?.cut ?: listOf(null,RunningSet.SPLIT,RunningSet.TUNNEL,RunningSet.GYM,RunningSet.COMET,
        RunningSet.SPRING,RunningSet.SURF,RunningSet.FALL,RunningSet.WHITEOUT,RunningSet.MEDAL)[edition]
    companion object {
        private val defaults = listOf(1,0,0,0,0,0)
        val names=listOf("내 의상","새벽 불꽃","아이스 빔","라임 볼트","은하 질주","꽃비","민트 파도","단풍길","오로라","새해 첫 런")
        val thresholds=listOf(0,10,50,100,500)
        fun season(date:LocalDate):Int = when {
            date.dayOfYear<=7 -> 9
            date.monthValue in 3..5 -> 5
            date.monthValue in 6..8 -> 6
            date.monthValue in 9..11 -> 7
            else -> 8
        }
    }
}
