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
        prefs.edit().remove("coach.$id").remove("stage.$id").remove("stages.$id").remove("skip.$id").remove("auto.$id").remove("lesson.$id").remove("rep.$id").remove("shoe.$id")
            .remove("history.$id").remove("lessonDay.$id").remove("laps.$id").remove("savedCourse.$id").remove("condition.$id").apply()
    }
    private fun dayOf(start: Long) = Instant.ofEpochMilli(start).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()
    fun beginPlan(date: LocalDate, first: OutdoorLesson) {
        val editor = prefs.edit().putLong("start", date.toEpochDay()).putString("first", first.name)
        repeat(18) { editor.remove("offset.$it") }
        editor.apply()
    }
    fun calendar(): TrainingCalendar? {
        if (!prefs.contains("start")) return null
        val start = LocalDate.ofEpochDay(prefs.getLong("start", 0))
        val first = OutdoorLesson.entries.firstOrNull { it.name == prefs.getString("first", null) } ?: OutdoorLesson.EASY
        return TrainingCalendar(start, first, prefs.getInt("target", 26), (0..17).associateWith { prefs.getInt("offset.$it", -1) })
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
        prefs.edit().putInt("offset.${slot.key}", ChronoUnit.DAYS.between(calendar.start, date).toInt()).apply()
        return true
    }

    /** Undo only the last move visible to this sheet. Never replace another session. */
    fun undoMove(original: TrainingSlot, movedTo: LocalDate, records: List<RunRecord>): Boolean {
        val calendar = calendar() ?: return false
        val moved = original.copy(date = movedTo)
        if (moved !in calendar.slots || calendar.slots.any { it.date == original.date } ||
            completed(moved, records) != null || completed(original, records) != null) return false
        val offset = ChronoUnit.DAYS.between(calendar.start, original.date)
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
