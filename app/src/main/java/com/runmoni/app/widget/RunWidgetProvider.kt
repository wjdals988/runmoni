package com.runmoni.app.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.Bundle
import kotlinx.coroutines.*
import com.runmoni.app.domain.RunWidgetOperation

/** All cold callbacks read only metrics. No Location, Auth or RunRepository access. */
class RunWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        RunWidgetPublisher.updateWidgets(context, appWidgetIds)
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, appWidgetId: Int, newOptions: Bundle) {
        RunWidgetPublisher.updateWidgets(context, intArrayOf(appWidgetId))
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == INDOOR) {
            val cache = RunWidgetCache.from(context)
            val token = cache.indoorToken() ?: return
            if (intent.data != RunWidgetViews.identity(token,"toggle")) return
            val pending = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    withTimeout(7500) {
                        val runs = (context.applicationContext as com.runmoni.app.RunmoniApplication).runs
                        val timer = runs.readyIndoorTimer() ?: return@withTimeout
                        val boot = android.provider.Settings.Global.getInt(context.contentResolver,android.provider.Settings.Global.BOOT_COUNT,-1)
                        if (cache.indoorId()==timer.id && token==cache.indoorToken() && boot>=0)
                            runs.indoor(com.runmoni.app.domain.IndoorCommand.Toggle(timer),boot)
                    }
                } catch (_: Exception) { /* No speculative state change. */ }
                finally {RunWidgetPublisher.updateWidgets(context);pending.finish()}
            }
            return
        }
        if (intent.action == RunWidgetIntents.TAP) {
            val tap = RunWidgetIntents.decode(intent) ?: return
            when (tap.operation) {
                RunWidgetOperation.ASK_FINISH, RunWidgetOperation.CANCEL_FINISH -> RunWidgetPublisher.applyConfirmation(context, tap)
                RunWidgetOperation.START -> Unit
                else -> if (RunWidgetPublisher.canDispatch(context, tap)) {
                    try { context.startService(RunWidgetIntents.service(context, tap)) }
                    catch (_: RuntimeException) { RunWidgetPublisher.requestApp(context, tap.runId) }
                } else RunWidgetPublisher.updateWidgets(context)
            }
            return
        }
        if (intent.action == ACTION_PAUSE || intent.action == ACTION_RESUME) {
            // A launcher can retain the previous version's tokenless views. A
            // recovered session can have the same ID, so refresh without control.
            RunWidgetPublisher.updateWidgets(context)
            return
        }
        super.onReceive(context, intent)
    }

    override fun onDeleted(context: Context, ids: IntArray) {
        ids.forEach {
            com.runmoni.app.data.TurnStore(context).widget(it, false)
            RunWidgetPublisher.configureLook(context, it, null)
            RunWidgetPublisher.configure(context, it, false)
        }
    }
    companion object {
        internal const val INDOOR = "com.runmoni.app.widget.INDOOR_TOGGLE"
        internal const val ACTION_PAUSE = "com.runmoni.app.widget.PAUSE"
        internal const val ACTION_RESUME = "com.runmoni.app.widget.RESUME"
    }
}
