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

    @Test fun appearanceIsIndependentFromTheTrainingSlotAndWeekStatsAreOptIn() = withFixture { context ->
        val now = System.currentTimeMillis()
        val rows = listOf(RunRecord("private-id", now, now + 10000, 2580.0, 10000))
        assertEquals(RunWidgetLook.MINIMAL, WidgetLooks.selected(context, 713))
        assertFalse(WidgetLooks.recordTotal(context, rows, LocalDate.now()))
        WidgetLooks.choose(context, 713, RunWidgetLook.WEEK)
        WidgetLooks.choose(context, 714, RunWidgetLook.RUNNER)
        assertTrue(RunWidgetPublisher.configured(context, 713))
        assertTrue(WidgetLooks.recordTotal(context, rows + rows, LocalDate.now()))
        assertEquals("2.58 km", WidgetLooks.face(context, 713).week)
        assertEquals(RunWidgetLook.RUNNER, WidgetLooks.selected(context, 714))
        val prefs = context.getSharedPreferences("widget_modes", Context.MODE_PRIVATE)
        assertFalse(prefs.all.toString().contains("private-id"))
        WidgetLooks.choose(context, 713, null)
        assertFalse(prefs.contains("week"))
        assertTrue(RunWidgetPublisher.configured(context, 713))
    }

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
        assertEquals("저장 코스 확인",actions(context).planStatus)
        turn.save(TurnPlan(TurnKind.DISTANCE,10000),"test")
        val issued = requireNotNull(actions(context).training)
        assertTrue(issued.startsWith("713|turn|"))
        assertEquals(3,issued.split('|').size)
        turn.save(TurnPlan(TurnKind.TIME,60),"test2")
        assertNotEquals(issued, actions(context).training)
        turn.save(null,"")
        assertNull(actions(context).start)
    }

    @Test fun mixedTicketExcludesHistoryIdentityAndHonoursDeletion() = withFixture { context ->
        val plan = CoachConfig(custom = true, work = StepTarget(true, 600), sets = 8)
        val journal = TrainingJournal(context)
        journal.prefs.edit().putString("coach.private", plan.encode()).apply()
        RunWidgetPublisher.configure(context, 713, false, source = "private", mixed = plan)
        val ticket = requireNotNull(RunWidgetPublisher.scheduled(context, 713))
        assertFalse(ticket.contains("private"))
        assertEquals("600 m × 8회", RunWidgetPublisher.favoriteTitle(ticket))
        val coach = com.runmoni.app.data.CoachStore(journal.prefs)
        coach.start(ActiveRun("next", RunPhase.RUNNING), true, false, RunWidgetPublisher.mixedPin(context, 713))
        assertEquals(plan.work, coach.config.work)
        assertEquals(8, coach.config.sets)
        assertTrue(coach.config.custom)
        journal.prefs.edit().remove("coach.private").apply()
        assertNull(RunWidgetPublisher.scheduled(context, 713))
    }

    @Test fun onlyPinnedTrainingCanStartAndDeletingItsSourceBlocksIt() = withFixture { context ->
        val journal = TrainingJournal(context)
        val plan = OutdoorTraining(OutdoorLesson.REPEATS,3,30,true,true)
        journal.begin(ActiveRun("private-source",RunPhase.RUNNING),plan)
        journal.prefs.edit().putString("pin.713",plan.encode()).putString("origin.713","private-source").apply()
        val ticket = RunWidgetPublisher.scheduled(context,713)
        assertEquals("713|pin|${plan.encode()}", ticket)
        assertEquals("400 m × 6회", RunWidgetPublisher.favoriteTitle(ticket))
        assertNull(RunWidgetPublisher.favoriteTitle("713|turn|other"))
        journal.forget("private-source")
        assertNull(RunWidgetPublisher.scheduled(context,713))
        assertNull(actions(context).start)
        assertTrue(actions(context).needsApp)
    }
}
