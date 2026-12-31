package com.runmoni.app.data

import android.content.Context
import com.runmoni.app.domain.*

/** Optional device-only coaching metadata. Never part of location sharing or backup. */
internal class TrainingJournal(context: Context) {
    val prefs = context.getSharedPreferences("training_journal", Context.MODE_PRIVATE)
    fun lesson(id: String) = OutdoorTraining.decode(prefs.getString("lesson.$id", null))
    fun boundary(id: String) = RepBoundary.decode(prefs.getString("rep.$id", null)) ?: RepBoundary()
    fun begin(run: ActiveRun, lesson: OutdoorTraining?) {
        if (run.phase != RunPhase.RUNNING || run.id.isBlank()) return
        val edit = prefs.edit()
        lesson?.takeIf { it.goal == run.goal && run.interval == null }?.let { edit.putString("lesson.${run.id}", it.encode()) }
        val shoe = prefs.getInt("defaultShoe", 0)
        if (shoe != 0) edit.putInt("shoe.${run.id}", shoe)
        edit.apply()
    }
    fun forget(id: String) {
        prefs.edit().remove("lesson.$id").remove("rep.$id").remove("shoe.$id").apply()
    }
}
