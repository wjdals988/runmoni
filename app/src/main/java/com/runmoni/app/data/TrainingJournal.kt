package com.runmoni.app.data

import android.content.Context
import com.runmoni.app.domain.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Optional device-only coaching metadata. Never part of location sharing or automatic backup. */
internal class TrainingJournal(context: Context) {
    companion object { const val MAX_SHOES = 1000 }
    val prefs = context.getSharedPreferences("training_journal", Context.MODE_PRIVATE)
    fun lesson(id: String) = OutdoorTraining.decode(prefs.getString("lesson.$id", null))
    fun boundary(id: String) = RepBoundary.decode(prefs.getString("rep.$id", null)) ?: RepBoundary()
    private fun steps(id: String) = prefs.getString("history.$id", null)?.split(';')
        ?.mapNotNull { RepBoundary.decode(it) }.orEmpty()
    fun saveBoundary(id: String, next: RepBoundary) {
        if (id.isBlank()) return
        val steps = steps(id).filter { it.index < next.index } + next
        prefs.edit().putString("rep.$id", next.encode())
            .putString("history.$id", steps.joinToString(";") { it.encode() }).apply()
    }
    fun review(record: RunRecord, plan: OutdoorTraining) =
        TrainingReviewData.from(plan, steps(record.id), record.distanceMeters, record.activeDurationMillis)

    fun begin(run: ActiveRun, lesson: OutdoorTraining?) {
        if (run.phase != RunPhase.RUNNING || run.id.isBlank()) return
        val edit = prefs.edit()
        lesson?.takeIf { it.goal == run.goal && run.interval == null }?.let {
            edit.putString("lesson.${run.id}", it.encode())
            edit.putLong("lessonDay.${run.id}", dayOf(run.startedAtMillis))
        }
        if (prefs.getString("lastShoeRun", null) != run.id) {
            val shoe = nextShoe()
            edit.remove("nextShoe").remove("nextShoeDay").putString("lastShoeRun", run.id)
            if (shoe != 0 && !prefs.contains("shoe.${run.id}")) edit.putInt("shoe.${run.id}", shoe)
        }
        edit.apply()
    }
    fun forget(id: String) {
        prefs.edit().remove("water.$id").remove("food.$id").remove("coach.$id").remove("stage.$id").remove("stages.$id").remove("skip.$id").remove("auto.$id").remove("lesson.$id").remove("rep.$id").remove("shoe.$id")
            .remove("history.$id").remove("lessonDay.$id").remove("laps.$id").remove("savedCourse.$id").remove("condition.$id")
            .remove("departureC.$id").remove("supply.water.$id").remove("supply.food.$id").apply()
    }
    private fun dayOf(start: Long) = Instant.ofEpochMilli(start).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()
    fun beginPlan(date: LocalDate, first: OutdoorLesson) {
        val editor = prefs.edit().putLong("start", date.toEpochDay()).putString("first", first.name)
        repeat(18) { editor.remove("offset.$it") }
        editor.apply()
    }
    fun weeklyRepeat(): WeeklyRepeat? {
        val plan = OutdoorTraining.decode(prefs.getString("weeklyRepeat.plan",null)) ?: return null
        return WeeklyRepeat(LocalDate.ofEpochDay(prefs.getLong("weeklyRepeat.start",0)),
            prefs.getInt("weeklyRepeat.days",0), plan)
    }

    fun setRepeat(next: WeeklyRepeat?) {
        if (next != null && next.mask !in 1..127) return
        val previous = weeklyRepeat()
        if (previous == next) return
        val editor = prefs.edit()
            .putString("weeklyRepeat.plan", next?.plan?.encode())
            .putInt("weeklyRepeat.days", next?.mask ?: 0)
            .putLong("weeklyRepeat.start", next?.start?.toEpochDay() ?: 0L)
        repeat(42) { editor.remove("offset.${100 + it}") }
        editor.apply()
    }

    fun skip(slot: TrainingSlot, records: List<RunRecord>): Boolean {
        if (!slot.recurring || calendar()?.slots?.contains(slot) != true || completed(slot, records) != null) return false
        prefs.edit().putInt("offset.${slot.key}", -1).apply()
        return true
    }

    fun calendar(): TrainingCalendar? {
        val weekly = weeklyRepeat()
        val base = prefs.contains("start")
        if (!base && weekly == null) return null
        val start = LocalDate.ofEpochDay(prefs.getLong("start", weekly?.start?.toEpochDay() ?: 0))
        val first = OutdoorLesson.entries.firstOrNull { it.name == prefs.getString("first", null) } ?: OutdoorLesson.EASY
        val offsets = (0..17).associateWith { prefs.getInt("offset.$it", -1) }.toMutableMap()
        if (weekly != null) for (key in 100..141) if (prefs.contains("offset.$key"))
            offsets[key] = prefs.getInt("offset.$key", -1)
        return TrainingCalendar(start, first, prefs.getInt("target", 26), offsets, weekly, base)
    }
    fun completed(slot: TrainingSlot, records: List<RunRecord>): RunRecord? = records.firstOrNull { r ->
        if (r.interrupted || r.finishedAtMillis < r.startedAtMillis ||
            r.startedAtMillis <= 0) return@firstOrNull false
        val day = prefs.getLong("lessonDay.${r.id}", 0L)
        if (day > 0 && day != slot.date.toEpochDay()) return@firstOrNull false
        val plan = lesson(r.id) ?: return@firstOrNull false
        if (plan.lesson != slot.plan.lesson || plan.week != slot.plan.week ||
            day == 0L && dayOf(r.startedAtMillis) != slot.date.toEpochDay()) return@firstOrNull false
        plan.goal?.progress(r.distanceMeters, r.activeDurationMillis)?.reached ?: review(r, plan).completed
    }
    fun todayPlan(today: LocalDate, records: List<RunRecord>): OutdoorTraining? =
        calendar()?.slots?.singleOrNull { it.date == today }?.takeIf { completed(it, records) == null }?.plan

    fun move(slot: TrainingSlot, date: LocalDate, records: List<RunRecord>): Boolean {
        val calendar = calendar() ?: return false
        if (date !in calendar.destinations(slot, LocalDate.now()) || completed(slot, records) != null) return false
        prefs.edit().putInt("offset.${slot.key}", ChronoUnit.DAYS.between(calendar.origin(slot), date).toInt()).apply()
        return true
    }

    /** Undo only the last move visible to this sheet. Never replace another session. */
    fun undoMove(original: TrainingSlot, movedTo: LocalDate, records: List<RunRecord>): Boolean {
        val calendar = calendar() ?: return false
        val moved = original.copy(date = movedTo)
        if (moved !in calendar.slots || calendar.slots.any { it.date == original.date } ||
            completed(moved, records) != null || completed(original, records) != null) return false
        val offset = ChronoUnit.DAYS.between(calendar.origin(original), original.date)
        if (offset !in 0L..41L) return false
        prefs.edit().putInt("offset.${original.key}", offset.toInt()).apply()
        return true
    }

    fun nextShoe(): Int {
        val id = prefs.getInt("nextShoe", -1)
        if (prefs.getLong("nextShoeDay", -1) == LocalDate.now().toEpochDay() &&
            (id == 0 || id in activeShoes())) return id
        return prefs.getInt("defaultShoe", 0)
    }

    fun chooseNextShoe(id: Int) {
        if (id != 0 && id !in activeShoes()) return
        if (id == prefs.getInt("defaultShoe", 0)) prefs.edit().remove("nextShoe").remove("nextShoeDay").apply()
        else prefs.edit().putInt("nextShoe", id).putLong("nextShoeDay", LocalDate.now().toEpochDay()).apply()
    }

    // 1..3 were the original fixed IDs. Moving the slot pointer preserves all old assignments.
    fun activeShoes() = (1..3).map { prefs.getInt("slot.$it", it) }
    fun archivedShoes(): List<Int> {
        val active = activeShoes()
        return (1..prefs.getInt("lastShoe", 3)).filterNot { it in active }.reversed()
    }
    fun replaceShoe(slot: Int, expectedId: Int, name: String) {
        if (slot !in 1..3 || name.isBlank() || activeShoes()[slot - 1] != expectedId) return
        val newId = prefs.getInt("lastShoe", 3) + 1
        if (newId !in 4..MAX_SHOES) return
        val edit = prefs.edit().putInt("lastShoe", newId).putInt("slot.$slot", newId)
            .putString("name.$newId", name.trim())
        if (prefs.getInt("nextShoe", -1) == expectedId) edit.remove("nextShoe").remove("nextShoeDay")
        if (prefs.getInt("defaultShoe", 0) == expectedId) edit.putInt("defaultShoe", newId)
        edit.apply()
    }
}

internal fun TrainingJournal.fuel(key:String,id:String=""):com.runmoni.app.domain.FuelTimer {
    val legacy = if ((key=="food")==prefs.getBoolean("fuelSnack",false)) prefs.getInt("fuelMinutes",0) else 0
    val minutes = prefs.getInt("fuel.$key",legacy)
    val change = if(id.isBlank()) 0L else prefs.getLong("$key.$id",0L)
    return com.runmoni.app.domain.FuelTimer(minutes,kotlin.math.abs(change),change<0L)
}
