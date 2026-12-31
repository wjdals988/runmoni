package com.runmoni.app.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.test.platform.app.InstrumentationRegistry
import com.runmoni.app.data.TurnStore
import com.runmoni.app.domain.*
import org.junit.Assert.*
import org.junit.Test

class TurnUiTest : RunmoniDesignTestBase() {
    @Test fun courseIsIndependentOfTrainingAndDoesNotStartTheRecorder() {
        val goal=RunGoal(RunGoalKind.DISTANCE,5)
        val state=mutableStateOf(AppState(plannedRunGoal=goal))
        val actions=object: AppActions by RunmoniUiTest.FakeActions(state) {
            override fun planTurn(plan: TurnPlan?) { state.value=state.value.copy(turnPlan=plan) }
        }
        compose.setContent { ViewportBox(Viewport()) { RunmoniApp(state.value,actions) } }
        compose.onNodeWithTag("nav_run").performClick()
        compose.onNodeWithTag("choose_turn").performScrollTo().assertIsDisplayed()
        capture("turn-preparation")
        compose.onNodeWithTag("choose_turn").performClick()
        compose.onNodeWithText("2.50 km에서 반환 · 같은 길로 복귀").assertExists()
        compose.waitForIdle()
        captureDevice("turn-sheet")
        compose.onNodeWithTag("turn_kind_1").performClick()
        compose.onNodeWithText("운동 20:00에 반환 · 일시정지 제외").assertExists()
        compose.onNodeWithTag("turn_apply").performClick()
        compose.runOnIdle {
            assertEquals(TurnPlan(TurnKind.TIME,40),state.value.turnPlan)
            assertEquals(goal,state.value.plannedRunGoal)
            assertEquals(RunPhase.IDLE,state.value.activeRun.phase)
        }
    }
    @Test fun cueAndManualMarkSurviveStoreRecreation() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val store=TurnStore(context)
        val now=System.currentTimeMillis()
        val r=ActiveRun("turn-fixture",RunPhase.RUNNING,now-1800000,4900.0,1764000,1764000,360,
            listOf(TrackPoint(0,37.0,127.0,5f,now)),"GPS 수신 중",5f)
        val state=mutableStateOf(AppState(activeRun=r))
        val actions=RunmoniUiTest.FakeActions(state)
        store.forget(r.id)
        try {
            store.begin(r,TurnPlan(TurnKind.DISTANCE,10000))
            assertFalse(store.observe(r,null,now)!!.main)
            assertNull(TurnStore(context).observe(r,null,now))
            compose.setContent { ViewportBox(Viewport()) { RunmoniApp(state.value,actions) } }
            compose.onNodeWithTag("nav_run").performClick()
            compose.onNodeWithTag("turn_live").performScrollTo()
            capture("turn-preview")
            val crossing=r.copy(distanceMeters=5080.0,activeDurationMillis=1829000L)
            compose.runOnIdle {
                assertTrue(store.observe(crossing,null,now)!!.main)
                state.value=state.value.copy(activeRun=crossing)
            }
            compose.onNodeWithTag("turn_mark").performScrollTo()
            capture("turn-alert")
            compose.onNodeWithTag("turn_mark").performClick()
            compose.runOnIdle {
                assertEquals(TurnMark(5080.0,1829000),TurnStore(context).mark(r.id))
                state.value=state.value.copy(activeRun=crossing.copy(distanceMeters=7180.0,activeDurationMillis=2566000))
            }
            compose.onNodeWithText("같은 길 기준 예상 10.16 km · 직접 종료").performScrollTo()
            capture("turn-back")
            compose.onNodeWithTag("turn_mark").performScrollTo().performClick()
            compose.runOnIdle {
                assertNull(store.mark(r.id))
                assertNull(TurnStore(context).observe(crossing,null,now))
            }
        } finally { store.forget(r.id) }
    }
}
