package com.runmoni.app.widget

import android.Manifest
import com.runmoni.app.domain.widgetGoal
import com.runmoni.app.domain.CoachConfig
import com.runmoni.app.data.coach
import com.runmoni.app.domain.OutdoorTraining
import com.runmoni.app.domain.OutdoorLesson
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.runmoni.app.data.AppEntryStore
import com.runmoni.app.domain.ActiveRun
import com.runmoni.app.domain.IndoorTimer
import com.runmoni.app.domain.IndoorWidgetTime
import com.runmoni.app.domain.AppEntryChoice
import com.runmoni.app.domain.RunPersistenceIssue
import com.runmoni.app.domain.RunPersistenceState
import com.runmoni.app.domain.RunPhase
import com.runmoni.app.domain.RunWidgetActions
import com.runmoni.app.domain.RunWidgetContent
import com.runmoni.app.domain.RunWidgetControl
import com.runmoni.app.domain.RunWidgetOperation
import com.runmoni.app.domain.RunWidgetSession
import com.runmoni.app.domain.RunWidgetSnapshot
import com.runmoni.app.domain.RunWidgetTap
import java.util.UUID

/** Called by the existing recorder. Widget callbacks never initialize that recorder. */
object RunWidgetPublisher {
    private val session = RunWidgetSession()
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    private var renderGeneration = 0L
    private val renderGate = com.runmoni.app.domain.WidgetRenderGate()
    private var startingSchedule: String? = null
    @Volatile private var rejectedSchedule: String? = null
    private var starting = false
    private var appRequiredFor: String? = null
    private var finishRetryable = false
    private var stage: String? = null
    internal fun pinnedMode(context: Context, id: Int) =
        context.getSharedPreferences("widget_modes", Context.MODE_PRIVATE).contains("pin.$id")

    internal fun pinned(context: Context, id: Int): OutdoorTraining? {
        val prefs = context.getSharedPreferences("widget_modes", Context.MODE_PRIVATE)
        val plan = OutdoorTraining.decode(prefs.getString("pin.$id", null)) ?: return null
        val source = prefs.getString("origin.$id", null) ?: return plan
        return plan.takeIf { com.runmoni.app.data.TrainingJournal(context).lesson(source) == plan }
    }

    // Only the work/rest prescription goes into the launcher ticket.
    private fun CoachConfig.stages() = "mixed:${work.code()}:${rest.code()}:$sets:$beginner"

    internal fun mixedPin(context: Context, id: Int): CoachConfig? {
        val prefs = context.getSharedPreferences("widget_modes", Context.MODE_PRIVATE)
        val key = prefs.getString("pin.$id", null)?.takeIf { it.startsWith("mixed:") } ?: return null
        val journal = com.runmoni.app.data.TrainingJournal(context).prefs
        val origin = prefs.getString("origin.$id", null)
        val plan = if (origin != null) journal.coach(origin)
            else CoachConfig.decode(prefs.getString("mixed.$id", null))
        return plan.takeIf { it.custom && it.stages() == key }
    }

    internal fun sharingConflict(context: Context) =
        (context.applicationContext as com.runmoni.app.RunmoniApplication).sharingPreference.hasChoice() ||
            context.getSharedPreferences("runmoni", Context.MODE_PRIVATE).getBoolean("publicLocation", false)

    internal fun favoriteTitle(ticket: String?): String? {
        if (ticket?.contains("|pin|") != true) return null
        if (ticket.contains("|pin|mixed:")) {
            val parts = ticket.substringAfterLast('|').split(':')
            val work = parts.getOrNull(1)?.toIntOrNull()?.let { com.runmoni.app.domain.StepTarget.read(it) } ?: return null
            val sets = parts.getOrNull(3)?.toIntOrNull()?.takeIf { it in 2..20 } ?: return null
            return if (parts.getOrNull(4) == "true") "걷기·달리기" else "${work.label} × ${sets}회"
        }
        val plan = OutdoorTraining.decode(ticket.substringAfterLast('|')) ?: return null
        return when (plan.lesson) {
            OutdoorLesson.REPEATS -> "400 m × ${plan.repeats}회"
            OutdoorLesson.PACE -> "5 km · ${plan.minutes}분"
            OutdoorLesson.EASY -> "3 km"
        }
    }

    internal fun configured(context: Context, id: Int) =
        com.runmoni.app.data.TurnStore(context).widget(id) || pinnedMode(context,id) ||
            context.getSharedPreferences("widget_modes",Context.MODE_PRIVATE).getBoolean("plan.$id",false)

    @Synchronized internal fun configure(context: Context,id: Int, enabled: Boolean, pin: OutdoorTraining? = null, source: String? = null, mixed: CoachConfig? = null) {
        context.getSharedPreferences("widget_modes",Context.MODE_PRIVATE).edit().putBoolean("plan.$id",enabled)
            .putString("mixed.$id",mixed?.encode())
            .putString("pin.$id",mixed?.stages() ?: pin?.encode()).putString("origin.$id",source).apply()
        val cache = RunWidgetCache.from(context)
        if (cache.startToken()!=null) cache.writeStartToken(UUID.randomUUID().toString())
        renderGeneration++
        updateWidgets(context)
    }
    @Synchronized internal fun configureLook(context: Context, id: Int, look: RunWidgetLook?,
                                              records: List<com.runmoni.app.domain.RunRecord> = emptyList()) {
        WidgetLooks.choose(context, id, look)
        if (look == RunWidgetLook.WEEK) WidgetLooks.recordTotal(context, records, java.time.LocalDate.now())
        renderGeneration++
        updateWidgets(context)
    }

    internal fun scheduled(context: Context,id: Int): String? {
        val turn = com.runmoni.app.data.TurnStore(context)
        if (pinnedMode(context,id)) {
            if (turn.widget(id)) return null
            mixedPin(context,id)?.let { return "$id|pin|${it.stages()}" }
            val plan = pinned(context,id) ?: return null
            return "$id|pin|${plan.encode()}"
        }
        if (turn.widget(id)) return turn.ticket(id)
        if (!configured(context,id)) return null
        val day = java.time.LocalDate.now()
        val plan = com.runmoni.app.data.TrainingJournal(context).calendar()?.slots?.singleOrNull { it.date==day }?.plan ?: return null
        return "$id|${day.toEpochDay()}|${plan.encode()}"
    }


    private const val TRAINING_SNAPSHOT = "todayTraining"
    private const val TRAINING_RESULT = "todayResult"

    /** Build a small receipt from the same predicate as the home screen. A cold widget
     * never loads the recorder or exposes any coordinates to the launcher. */
    @Synchronized internal fun trainingChanged(context: Context, records: List<com.runmoni.app.domain.RunRecord>) {
        val journal = com.runmoni.app.data.TrainingJournal(context)
        val day = java.time.LocalDate.now()
        val slot = journal.calendar()?.slots?.singleOrNull { it.date == day }
        val key = slot?.let { "${day.toEpochDay()}|${it.plan.encode()}" }
        val result = slot?.let { journal.completed(it,records)?.id }
        val prefs = context.getSharedPreferences("widget_modes", Context.MODE_PRIVATE)
        val weekChanged = WidgetLooks.recordTotal(context, records, day)
        if (!weekChanged && prefs.getString(TRAINING_SNAPSHOT,null) == key && prefs.getString(TRAINING_RESULT,null) == result) return
        prefs.edit().putString(TRAINING_SNAPSHOT,key).putString(TRAINING_RESULT,result).apply()
        renderGeneration++
        updateWidgets(context)
    }

    internal fun trainingResult(context: Context, schedule: String): String? {
        val prefs = context.getSharedPreferences("widget_modes", Context.MODE_PRIVATE)
        if (prefs.getString(TRAINING_SNAPSHOT,null) != schedule.substringAfter('|')) return null
        return prefs.getString(TRAINING_RESULT,null)
    }

    internal fun plannedActions(context: Context, id: Int, actions: RunWidgetActions): RunWidgetActions {
        val schedule = scheduled(context,id)
        val completed = schedule?.takeUnless { it.contains("|turn|") }?.let { trainingResult(context,it) }
        val rejected = rejectedSchedule?.substringBefore('|') == id.toString()
        return when {
            pinnedMode(context,id) && schedule == null -> RunWidgetActions(needsApp = true, planStatus = "단골 훈련 다시 선택")
            schedule?.contains("|pin|") == true && sharingConflict(context) ->
                RunWidgetActions(needsApp = true, planStatus = "위치 공개 설정 확인")
            completed != null -> RunWidgetActions(savedRunId = completed, planStatus = "오늘 훈련 완료")
            rejected && schedule != rejectedSchedule -> RunWidgetActions(needsApp = true, planStatus = "일정 변경 · 앱에서 확인")
            rejected -> RunWidgetActions(needsApp = true, planStatus = "시작 조건 확인")
            schedule == null -> RunWidgetActions(needsApp = true, planStatus =
                if (com.runmoni.app.data.TurnStore(context).widget(id)) "저장 코스 확인" else "오늘 훈련 없음")
            else -> actions.copy(training = schedule, savedRunId = null)
        }
    }

    @Synchronized internal fun indoorChanged(context: Context, timer: IndoorTimer?) {
        val cache = RunWidgetCache.from(context)
        val running = timer?.let { it.since != null }
        val clock = timer?.let { IndoorWidgetTime(it.accumulated, it.since, it.boot) }
        if (cache.indoorRunning() == running && cache.indoorClock() == clock && cache.indoorId() == timer?.id) return
        cache.setIndoor(running, clock,timer?.id)
        if (running == null && !starting && appRequiredFor != "" && cache.read()?.phase == RunPhase.IDLE)
            cache.writeStartToken(UUID.randomUUID().toString())
        renderGeneration++
        updateWidgets(context)
    }

    @Synchronized fun publish(context: Context, run: ActiveRun, storage: RunPersistenceState, live: Boolean) {
        val elapsed = SystemClock.elapsedRealtime()
        val snapshot = RunWidgetSnapshot.from(run, storage, System.currentTimeMillis())
        session.observe(snapshot, live, elapsed)
        finishRetryable = storage.finishing && !storage.saving && storage.issue == RunPersistenceIssue.FINISH
        val journal = com.runmoni.app.data.TrainingJournal(context)
        val running = live && run.phase == RunPhase.RUNNING && !snapshot.blocked && !snapshot.finishing
        val turn = if (running) com.runmoni.app.data.TurnStore(context).status(run) else null
        val training = if (running) journal.lesson(run.id)?.let {
            com.runmoni.app.domain.TrainingStage.from(run,it,journal.boundary(run.id))
        } else null
        val phaseKey = turn?.let { "turn.${it.stage}" } ?: training?.title
        if (!renderGate.accept(snapshot, live, finishRetryable, phaseKey, elapsed)) return
        stage = turn?.compact ?: training?.compact ?: if (running) run.widgetGoal() else null
        renderGeneration++
        try {
            val cache = RunWidgetCache.from(context)
            cache.write(snapshot)
            if (run.phase == RunPhase.IDLE && !snapshot.blocked && !snapshot.finishing) {
                if (cache.indoorRunning() == null && !starting && appRequiredFor != "" && cache.startToken() == null) cache.writeStartToken(UUID.randomUUID().toString())
            } else {
                if (cache.startToken() != null) cache.writeStartToken(null)
                if (cache.savedRunId() != null) cache.saveReceipt(null)
            }
            updateWidgets(context)
        } catch (_: RuntimeException) { /* Optional widget cache cannot stop canonical recording. */ }
    }

    @Synchronized fun stopped(context: Context, expectedRunId: String? = null) {
        session.stopped(expectedRunId)
        renderGeneration++
        renderGate.reset()
        updateWidgets(context)
    }

    @Synchronized fun processStarted(context: Context) {
        session.processStarted()
        renderGeneration++
        renderGate.reset()
        appRequiredFor = null
        starting = false
        finishRetryable = false
        updateWidgets(context)
    }

    /** Called only after the app has verified local Room state. */
    @Synchronized internal fun verified(context: Context, run: ActiveRun, storage: RunPersistenceState) {
        appRequiredFor = null
        renderGate.reset()
        publish(context, run, storage, live = false)
    }

    internal fun locationReady(context: Context): Boolean = runCatching {
        val choice = context.getSharedPreferences("runmoni", Context.MODE_PRIVATE).getString(AppEntryStore.KEY, null)
        AppEntryChoice.fromWire(choice) != AppEntryChoice.CHOOSE &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED &&
            context.getSystemService(LocationManager::class.java)?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true
    }.getOrDefault(false)

    @Synchronized internal fun claimStart(context: Context, tap: RunWidgetTap): Boolean = runCatching {
        val cache = RunWidgetCache.from(context)
        val snapshot = cache.read()
        if (cache.indoorRunning() != null || starting || appRequiredFor == "" || !locationReady(context) || snapshot?.phase != RunPhase.IDLE ||
            snapshot.blocked || snapshot.finishing || !cache.consumeStart(tap.token)) return@runCatching false
        starting = true
        startingSchedule = tap.training
        rejectedSchedule = null
        renderGeneration++
        mainHandler.post { updateWidgets(context) }
        true
    }.getOrDefault(false)

    @Synchronized internal fun startSettled(context: Context, success: Boolean) {
        starting = false
        rejectedSchedule = startingSchedule.takeUnless { success }
        startingSchedule = null
        if (!success) appRequiredFor = ""
        renderGeneration++
        updateWidgets(context)
    }

    @Synchronized internal fun requestApp(context: Context, runId: String) {
        appRequiredFor = runId
        renderGeneration++
        updateWidgets(context)
    }

    @Synchronized internal fun activityVisible(context: Context) {
        rejectedSchedule = null
        if (appRequiredFor != null) runCatching {
            val cache = RunWidgetCache.from(context)
            val snapshot = cache.read()
            if (cache.indoorRunning() == null && snapshot?.phase == RunPhase.IDLE && !snapshot.blocked && !snapshot.finishing && cache.startToken() == null && !starting)
                cache.writeStartToken(UUID.randomUUID().toString())
            appRequiredFor = null
            renderGeneration++
        }
        updateWidgets(context)
    }

    @Synchronized internal fun saved(context: Context, runId: String) {
        if (!session.finishResolved(runId)) return
        runCatching { RunWidgetCache.from(context).saveReceipt(runId) }
        renderGeneration++
    }

    @Synchronized internal fun discardReceipt(context: Context, id: String) {
        runCatching {
            val cache = RunWidgetCache.from(context)
            if (cache.savedRunId() == id) cache.saveReceipt(null)
        }
        renderGeneration++
        updateWidgets(context)
    }

    @Synchronized internal fun canDispatch(context: Context, tap: RunWidgetTap): Boolean = runCatching {
        val snapshot = RunWidgetCache.from(context).read()
        if (snapshot?.runId != tap.runId || appRequiredFor == tap.runId) return@runCatching false
        val actions = session.actions(snapshot, SystemClock.elapsedRealtime(), finishRetryable)
        when (tap.operation) {
            RunWidgetOperation.PAUSE -> actions.live == tap.token && RunWidgetContent.from(snapshot, live = true).control == RunWidgetControl.PAUSE
            RunWidgetOperation.RESUME -> actions.live == tap.token && locationReady(context) && RunWidgetContent.from(snapshot, live = true).control == RunWidgetControl.RESUME
            RunWidgetOperation.ASK_FINISH -> actions.live == tap.token
            RunWidgetOperation.CANCEL_FINISH, RunWidgetOperation.FINISH -> actions.confirmation == tap.token
            RunWidgetOperation.RETRY -> actions.retry == tap.token
            RunWidgetOperation.START -> false
        }
    }.getOrDefault(false)

    @Synchronized internal fun accept(context: Context, tap: RunWidgetTap): Boolean = runCatching {
        val accepted = canDispatch(context, tap) &&
            session.accept(tap, RunWidgetCache.from(context).read(), SystemClock.elapsedRealtime(), finishRetryable)
        if (accepted && tap.operation == RunWidgetOperation.RETRY) finishRetryable = false
        accepted
    }.getOrDefault(false)

    internal fun applyConfirmation(context: Context, tap: RunWidgetTap) {
        synchronized(this) { if (accept(context, tap)) renderGeneration++ }
        updateWidgets(context)
    }

    fun requestPin(context: Context): Boolean = try {
        val manager = AppWidgetManager.getInstance(context)
        manager.isRequestPinAppWidgetSupported && manager.requestPinAppWidget(ComponentName(context, RunWidgetProvider::class.java), null, null)
    } catch (_: RuntimeException) { false }

    internal fun updateWidgets(context: Context, ids: IntArray? = null) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            val app = context.applicationContext
            val requestedIds = ids?.copyOf()
            // Do not wait for main while publish/stopped owns this object's
            // monitor. Read the current cache/session only when main runs.
            mainHandler.post { updateWidgets(app, requestedIds) }
            return
        }
        try {
            val manager = AppWidgetManager.getInstance(context)
            val widgetIds = ids ?: manager.getAppWidgetIds(ComponentName(context, RunWidgetProvider::class.java))
            if (widgetIds.isEmpty()) return
            val state = synchronized(this) {
                val cache = RunWidgetCache.from(context)
                val snapshot = cache.read()
                val elapsed = SystemClock.elapsedRealtime()
                val idle = snapshot?.phase == RunPhase.IDLE && !snapshot.blocked && !snapshot.finishing
                val ready = locationReady(context)
                val startToken = if (idle && !starting && ready) cache.startToken() else null
                val liveActions = session.actions(snapshot, elapsed, finishRetryable)
                val needsApp = (appRequiredFor != null && appRequiredFor == snapshot?.runId.orEmpty()) ||
                    ((idle || snapshot == null) && !starting && startToken == null)
                val indoor = cache.indoorRunning()
                val actions = if (indoor != null) {
                    val boot = android.provider.Settings.Global.getInt(context.contentResolver, android.provider.Settings.Global.BOOT_COUNT, -1)
                    val clock = cache.indoorClock()?.takeIf { it.current(boot, elapsed) }
                    RunWidgetActions(needsApp = true, indoorRunning = indoor && clock?.since != null, indoorClock = clock, indoorToken = cache.indoorToken())
                }
                else if (needsApp) RunWidgetActions(needsApp = true, savedRunId = if (idle) cache.savedRunId() else null)
                else liveActions.copy(
                    stage = stage, start = startToken,
                    starting = starting,
                    savedRunId = if (idle) cache.savedRunId() else null,
                    resumeNeedsApp = snapshot?.phase == RunPhase.PAUSED && !ready,
                )
                RenderState(renderGeneration, snapshot, session.isLive(snapshot, elapsed), actions)
            }
            for (id in widgetIds) {
                val options = manager.getAppWidgetOptions(id)
                val idle = state.snapshot?.phase == RunPhase.IDLE && !state.snapshot.blocked &&
                    !state.snapshot.finishing && !state.actions.starting && state.actions.indoorRunning == null
                val actions = if (idle && configured(context,id)) plannedActions(context,id,state.actions) else state.actions
                val face = if (idle || state.snapshot == null) WidgetLooks.face(context, id) else null
                val views = RunWidgetViews.forOptions(context, state.snapshot, state.live, options, actions, face)
                val published = synchronized(this) {
                    if (state.generation != renderGeneration ||
                        state.live != session.isLive(state.snapshot, SystemClock.elapsedRealtime())) false
                    else {
                        manager.updateAppWidget(id, views)
                        true
                    }
                }
                if (!published) {
                    // A different run/phase arrived during measurement. Drop
                    // these old controls and request a fresh read, not a replay
                    // of a captured snapshot or a service start fallback.
                    val app = context.applicationContext
                    val requestedIds = widgetIds.copyOf()
                    mainHandler.post { updateWidgets(app, requestedIds) }
                    return
                }
            }
        } catch (_: RuntimeException) { /* Launcher failure must not interrupt canonical GPS/Room recording. */ }
    }

    private data class RenderState(val generation: Long, val snapshot: RunWidgetSnapshot?, val live: Boolean, val actions: RunWidgetActions)
}
