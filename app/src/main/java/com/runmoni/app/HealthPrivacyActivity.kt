package com.runmoni.app

import android.app.Activity
import android.os.Bundle
import android.widget.ScrollView
import android.widget.TextView

/** Accessible from Health Connect before the user grants any permissions. */
class HealthPrivacyActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "런모니 운동 정보 사용 안내"
        val inset = (28 * resources.displayMetrics.density).toInt()
        setContentView(ScrollView(this).apply {
            addView(TextView(context).apply {
                textSize = 18f
                setPadding(inset, inset * 3, inset, inset * 3)
                text = "워치 운동 가져오기\n\n직접 불러올 때만 Health Connect에서 최근 30일의 운동과 거리를 읽어 러닝을 보여 줍니다. 위치 경로, 심박수, 백그라운드 읽기 권한은 요청하지 않습니다.\n\n선택한 운동의 식별자, 종류, 시각, 거리를 기기에 저장합니다. 외부 운동은 자동 백업과 마일리지에서 제외합니다. 공유를 선택하면 기록이 포함될 수 있습니다.\n\n러닝 기록에서 삭제해도 원본 운동은 유지됩니다. 권한은 Android 설정의 Health Connect에서 해제할 수 있습니다."
            })
        })
    }
}
