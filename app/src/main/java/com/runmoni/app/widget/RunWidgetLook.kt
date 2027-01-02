package com.runmoni.app.widget

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import com.runmoni.app.data.LocalWallet
import com.runmoni.app.domain.RunRecord
import com.runmoni.app.domain.TrainingWeek
import com.runmoni.app.ui.strideBitmap
import com.runmoni.app.ui.look
import com.runmoni.app.data.TrainingJournal
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import java.util.concurrent.ForkJoinPool

internal enum class RunWidgetLook(val title: String) {
    RUNNER("미니미형"), WEEK("기록형"), MINIMAL("미니멀형")
}

internal data class WidgetFace(val look: RunWidgetLook, val week: String? = null, val runner: Bitmap? = null)

/** Cold widget updates read a formatted total only. No route, record IDs, name or account data. */
internal object WidgetLooks {
    private fun prefs(context: Context) = context.getSharedPreferences("widget_modes", Context.MODE_PRIVATE)

    fun selected(context: Context, id: Int): RunWidgetLook {
        val saved = prefs(context).getString("look.$id", null)
        return RunWidgetLook.entries.firstOrNull { it.name == saved } ?: RunWidgetLook.MINIMAL
    }

    fun choose(context: Context, id: Int, look: RunWidgetLook?) {
        val settings = prefs(context)
        settings.edit().putString("look.$id", look?.name).apply()
        if (!settings.includes(RunWidgetLook.WEEK)) settings.edit().remove("week").remove("weekStart").apply()
    }

    private fun SharedPreferences.includes(look: RunWidgetLook) =
        all.any { (key, value) -> key.startsWith("look.") && value == look.name }

    fun recordTotal(context: Context, rows: List<RunRecord>, day: LocalDate): Boolean {
        val settings = prefs(context)
        if (!settings.includes(RunWidgetLook.WEEK)) return false
        val week = TrainingWeek.from(rows, day, ZoneId.systemDefault())
        val amount = when {
            week.records.isEmpty() -> "0회"
            week.timeOnly || week.meters == 0.0 -> "${week.records.size}회"
            else -> String.format(Locale.ROOT, "%.2f km", week.meters / 1000)
        }
        val first = week.monday.toEpochDay()
        if (settings.getLong("weekStart", -1) == first && settings.getString("week", null) == amount) return false
        settings.edit().putLong("weekStart", first).putString("week", amount).apply()
        return true
    }

    fun face(context: Context, id: Int): WidgetFace {
        val look = selected(context, id)
        return when (look) {
            RunWidgetLook.RUNNER -> WidgetFace(look, runner = portrait(context.applicationContext))
            RunWidgetLook.WEEK -> {
                val settings = prefs(context)
                val monday = LocalDate.now().with(java.time.DayOfWeek.MONDAY).toEpochDay()
                WidgetFace(look, week = settings.getString("week", null).takeIf { settings.getLong("weekStart", -1) == monday })
            }
            RunWidgetLook.MINIMAL -> WidgetFace(look)
        }
    }

    // One small, borrowed portrait for every host size. Invalidate on saved outfit changes.
    // These fields are accessed only on main, including the preference listener.
    private var listener: SharedPreferences.OnSharedPreferenceChangeListener? = null
    private var revision = 0
    private var loading = false
    private var bitmap: Bitmap? = null

    private fun portrait(app: Context): Bitmap? {
        if (listener == null) {
            val changes = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                if (key == "localProfile" || key == null || key in setOf("look.extras","shoeColor","edition")) {
                    revision++
                    bitmap = null
                    RunWidgetPublisher.updateWidgets(app)
                }
            }
            listener = changes
            TrainingJournal(app).prefs.registerOnSharedPreferenceChangeListener(changes)
            app.getSharedPreferences("runmoni", Context.MODE_PRIVATE).registerOnSharedPreferenceChangeListener(changes)
        }
        if (bitmap != null || loading) return bitmap
        val ticket = revision
        loading = true
        ForkJoinPool.commonPool().execute {
            val frame = runCatching {
                val gear = TrainingJournal(app).prefs.look().gear.copy(bib = "")
                val art = strideBitmap(app, LocalWallet(app).read().avatar, 0, gear)
                Bitmap.createScaledBitmap(art, (art.width * 144 / art.height).coerceAtLeast(1), 144, false)
            }.getOrNull()
            android.os.Handler(app.mainLooper).post {
                loading = false
                if (ticket == revision) bitmap = frame
                if (frame != null || ticket != revision) RunWidgetPublisher.updateWidgets(app)
            }
        }
        return null
    }
}
