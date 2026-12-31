package com.runmoni.app.avatar

import com.runmoni.app.domain.RunningSet
import java.time.LocalDate

/** Device-only embellishments. No change to the outfit identifiers exchanged with crews. */
internal data class RaceFinish(val shoe:Int=0,val bib:String="",val edition:Int=0,val mood:Int=0,val gait:Int=2) {
    val ink get() = intArrayOf(0,0xff6745,0xa1f4ff,0xcaff41,0xc097ff,0xffb8ca,0x6cf9cb,0xfdb55a,0x92c2ff,0xffce58)[edition]
    val kit get() = listOf(null,RunningSet.SPLIT,RunningSet.TUNNEL,RunningSet.GYM,RunningSet.COMET,
        RunningSet.SPRING,RunningSet.SURF,RunningSet.FALL,RunningSet.WHITEOUT,RunningSet.MEDAL)[edition]
    companion object {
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
