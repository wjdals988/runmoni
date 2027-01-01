package com.runmoni.app.data

import android.content.Context
import android.content.ContextWrapper
import androidx.test.core.app.ApplicationProvider
import com.runmoni.app.domain.*
import java.time.LocalDate
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class TrainingJournalTest {
    private fun withJournal(test: (TrainingJournal) -> Unit) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val temporary = "training-test-${UUID.randomUUID()}"
        val fixture = object : ContextWrapper(context) {
            override fun getSharedPreferences(name: String, mode: Int) =
                context.getSharedPreferences(temporary, mode)
        }
        try {
            test(TrainingJournal(fixture))
        } finally {
            context.deleteSharedPreferences(temporary)
        }
    }

    @Test fun shoeSwapPreservesPriorRunAndDuplicateTapCannotRetireTheNewShoe() = withJournal { journal ->
        journal.prefs.edit().putInt("defaultShoe", 1).putInt("shoe.previous", 1).apply()
        journal.replaceShoe(1, 1, "데일리 02")
        journal.replaceShoe(1, 1, "데일리 03")
        assertEquals(listOf(4, 2, 3), journal.activeShoes())
        assertEquals(listOf(1), journal.archivedShoes())
        assertEquals(1, journal.prefs.getInt("shoe.previous", 0))
        assertEquals(4, journal.prefs.getInt("defaultShoe", 0))
        journal.begin(ActiveRun("new", RunPhase.RUNNING), null)
        assertEquals(4, journal.prefs.getInt("shoe.new", 0))
    }

    @Test fun oneRunShoeOverrideSurvivesRepeatBeginButDoesNotChangeTheDefault() = withJournal { journal ->
        journal.prefs.edit().putInt("defaultShoe",1).apply()
        journal.chooseNextShoe(2)
        journal.begin(ActiveRun("a",RunPhase.RUNNING),null)
        journal.begin(ActiveRun("a",RunPhase.RUNNING),null)
        assertEquals(2,journal.prefs.getInt("shoe.a",0))
        assertEquals(1,journal.nextShoe())
        journal.begin(ActiveRun("b",RunPhase.RUNNING),null)
        assertEquals(1,journal.prefs.getInt("shoe.b",0))
        journal.chooseNextShoe(3)
        journal.replaceShoe(3,3,"신발")
        assertEquals(1,journal.nextShoe())
    }

    @Test fun missedSessionRetainsWeekWhenRescheduledAndCanBeUndone() = withJournal { journal ->
        val today = LocalDate.now()
        journal.beginPlan(today.minusDays(15),OutdoorLesson.REPEATS)
        val missed = journal.calendar()!!.slots.first()
        assertTrue(journal.move(missed, today, emptyList()))
        assertEquals(4,journal.todayPlan(today, emptyList())!!.repeats)
        assertFalse(journal.move(missed,today.plusDays(2),emptyList()))
        assertTrue(journal.undoMove(missed,today,emptyList()))
        assertEquals(missed,journal.calendar()!!.slots.first())
        assertFalse(journal.undoMove(missed,today,emptyList()))
    }

    @Test fun rerunningAndDeletingABoundaryKeepsOneHistoryPerRun() = withJournal { journal ->
        val plan = OutdoorTraining(OutdoorLesson.REPEATS, 1, 26)
        val record = RunRecord("record", 200, 211_000, 550.0, 210_000)
        val first = RepBoundary(1, 400.0, 120_000)
        journal.saveBoundary(record.id, first)
        journal.saveBoundary(record.id, first)
        journal.saveBoundary(record.id, RepBoundary(2, 550.0, 210_000))
        assertEquals(1, journal.review(record, plan).sets.size)
        assertEquals(90_000L, journal.review(record, plan).sets.single().recovery?.millis)
        journal.forget(record.id)
        assertTrue(journal.review(record, plan).sets.isEmpty())
    }

    @Test fun completingTodayAndReschedulingNextSessionKeepsThePriorDate() = withJournal { journal ->
        val today = LocalDate.now()
        journal.beginPlan(today, OutdoorLesson.EASY)
        val slots = journal.calendar()!!.slots
        val plan = requireNotNull(journal.todayPlan(today, emptyList()))
        val start = System.currentTimeMillis()
        val record = RunRecord("today", start, start + 1_200_000, 3000.0, 1_200_000)
        assertEquals(plan, journal.todayPlan(today, listOf(record)))
        journal.begin(ActiveRun(record.id, RunPhase.RUNNING, start, goal = plan.goal), plan)
        assertNull(journal.todayPlan(today, listOf(record)))
        assertFalse(journal.move(slots[0], today.plusDays(1), listOf(record)))
        assertFalse(journal.move(slots[1], slots[2].date, listOf(record)))
        assertTrue(journal.move(slots[1], today.plusDays(3), listOf(record)))
        assertEquals(slots[1].plan, journal.todayPlan(today.plusDays(3), listOf(record)))
        assertEquals(slots[0], journal.calendar()!!.slots[0])
    }

    @Test fun weeklyEditsAffectOnlyOneRunAndKeepCompletedRecords() = withJournal { journal ->
        val today = LocalDate.now()
        val plan = OutdoorTraining(OutdoorLesson.PACE, 3, 30)
        journal.setRepeat(WeeklyRepeat(today,1 shl (today.dayOfWeek.value - 1),plan))
        val slots = journal.calendar()!!.slots
        assertEquals(6, slots.size)
        assertEquals(plan, journal.todayPlan(today, emptyList()))
        val time = System.currentTimeMillis()
        journal.begin(ActiveRun("a",RunPhase.RUNNING,startedAtMillis = time,goal = plan.goal),plan)
        val records = listOf(RunRecord("a",time,time+1800000,5000.0,1800000))
        assertFalse(journal.skip(slots.first(), records))
        assertTrue(journal.skip(slots[1], records))
        assertFalse(journal.move(slots[2], slots[3].date,records))
        val target = today.plusDays(4)
        assertTrue(journal.move(slots[2],target,records))
        assertEquals(plan,journal.todayPlan(target,records))
        assertTrue(journal.undoMove(slots[2],target,records))
        assertEquals(slots - slots[1],journal.calendar()!!.slots)
        journal.setRepeat(null)
        assertNull(journal.calendar())
        assertEquals(plan,journal.lesson("a"))
    }
}
