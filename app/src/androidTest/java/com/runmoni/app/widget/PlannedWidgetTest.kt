package com.runmoni.app.widget

import android.content.Context
import android.content.ContextWrapper
import androidx.test.core.app.ApplicationProvider
import com.runmoni.app.data.TrainingJournal
import com.runmoni.app.data.TurnStore
import com.runmoni.app.domain.*
import java.time.LocalDate
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class PlannedWidgetTest {
    private fun withFixture(block: (Context) -> Unit) {
        val app = ApplicationProvider.getApplicationContext<Context>()
        val name = "planned-widget-${UUID.randomUUID()}"
        val fixture = object : ContextWrapper(app) {
            override fun getSharedPreferences(key: String, mode: Int) =
                app.getSharedPreferences(name, mode)
        }
        try {
            fixture.getSharedPreferences("widget_modes", Context.MODE_PRIVATE).edit().putBoolean("plan.713",true).apply()
            block(fixture)
        } finally { app.deleteSharedPreferences(name) }
    }

    private fun actions(context: Context) = RunWidgetPublisher.plannedActions(context, 713,
        RunWidgetActions(start = "oneTimeToken", savedRunId = "unrelated"))

    @Test fun completedAndDeletedTrainingRenderTheSameAvailabilityAsTheApp() = withFixture { context ->
        val journal = TrainingJournal(context)
        val today = LocalDate.now()
        journal.beginPlan(today, OutdoorLesson.EASY)
        val plan = requireNotNull(journal.todayPlan(today, emptyList()))
        val start = System.currentTimeMillis()
        val record = RunRecord("test",start,start+1_000_000,3000.0,1_000_000)
        journal.begin(ActiveRun(record.id, RunPhase.RUNNING, start, goal = plan.goal), plan)
        assertNull(journal.todayPlan(today, listOf(record)))
        RunWidgetPublisher.trainingChanged(context, listOf(record))
        val complete = actions(context)
        assertNull(complete.start)
        assertEquals("오늘 훈련 완료", complete.planStatus)
        assertEquals(record.id,complete.savedRunId)
        RunWidgetPublisher.trainingChanged(context,emptyList())
        val ready = actions(context)
        assertNotNull(ready.start)
        assertNull(ready.savedRunId)
        assertEquals("713|${today.toEpochDay()}|${plan.encode()}",ready.training)
        assertTrue(journal.move(journal.calendar()!!.slots.first(), today.plusDays(1),emptyList()))
        assertNull(actions(context).start)
        assertEquals("오늘 훈련 없음",actions(context).planStatus)
    }

    @Test fun returnTicketDoesNotReuseCompletedLessonOrPersistAnOldPlan() = withFixture { context ->
        val turn = TurnStore(context)
        turn.widget(713,true)
        assertEquals("왕복 설정 확인",actions(context).planStatus)
        turn.save(TurnPlan(TurnKind.DISTANCE,10000),"test")
        val issued = requireNotNull(actions(context).training)
        assertTrue(issued.startsWith("713|turn|"))
        assertEquals(3,issued.split('|').size)
        turn.save(TurnPlan(TurnKind.TIME,60),"test2")
        assertNotEquals(issued, actions(context).training)
        turn.save(null,"")
        assertNull(actions(context).start)
    }
}
