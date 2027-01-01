package com.runmoni.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.util.SizeF
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.RemoteViews
import android.widget.TextView
import com.runmoni.app.R
import com.runmoni.app.domain.RunPhase
import com.runmoni.app.domain.RunWidgetActions
import com.runmoni.app.domain.RunWidgetContent
import com.runmoni.app.domain.RunWidgetControl
import com.runmoni.app.domain.RunWidgetOperation
import com.runmoni.app.domain.RunWidgetSnapshot
import com.runmoni.app.domain.RunWidgetTap
import com.runmoni.app.tracking.RunNotifications
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

internal object RunWidgetViews {
    private const val FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

    fun identity(id: String, verb: String): Uri = Uri.Builder().scheme("runmoni").authority("widget")
        .appendPath(id).appendPath(verb).build()

    internal fun control(context: Context, id: String, control: RunWidgetControl): PendingIntent {
        val pause = control == RunWidgetControl.PAUSE
        return PendingIntent.getBroadcast(context, 0, Intent(context, RunWidgetProvider::class.java)
            .setAction(if (pause) RunWidgetProvider.ACTION_PAUSE else RunWidgetProvider.ACTION_RESUME)
            .setData(identity(id, if (pause) "pause" else "resume")).putExtra(RunNotifications.RUN_ID, id), FLAGS)
    }

    internal fun open(context: Context, snapshot: RunWidgetSnapshot?): PendingIntent = if (!snapshot?.runId.isNullOrBlank())
        RunNotifications.activity(context, snapshot!!.runId, false)
    else RunWidgetIntents.prepare(context)

    @Suppress("DEPRECATION")
    fun forOptions(context: Context, snapshot: RunWidgetSnapshot?, live: Boolean, options: Bundle,
                   actions: RunWidgetActions, face: WidgetFace? = null): RemoteViews {
        if (Build.VERSION.SDK_INT >= 31) {
            val sizes = options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES).orEmpty()
                .filter { it.width.isFinite() && it.height.isFinite() && it.width >= 1 && it.height >= 1 }
                .distinct().take(16)
            if (sizes.isNotEmpty()) {
                val layouts = sizes.associateWith { forSize(context, snapshot, live, it.width.toInt(), it.height.toInt(), actions, face) }
                return if (layouts.size == 1) layouts.values.first() else RemoteViews(layouts)
            }
        }
        // The host has already removed its default padding from the content bounds.
        return forSize(context, snapshot, live, options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH),
            options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT), actions, face)
    }

    /** Measure every candidate, including the compact fallback, using the
     * launcher's available bounds and the user's actual font configuration.
     * Never shrink text below that font setting to make a widget fit. */
    fun forSize(context: Context, snapshot: RunWidgetSnapshot?, live: Boolean, widthDp: Int, heightDp: Int,
                actions: RunWidgetActions = RunWidgetActions(), face: WidgetFace? = null): RemoteViews {
        // The publisher dispatches to main without blocking its session lock.
        // Unknown bounds/incorrect callers get a labelled icon action, rather
        // than an unmeasured block of potentially clipped Korean text.
        if (widthDp <= 0 || heightDp <= 0 || Looper.myLooper() != Looper.getMainLooper())
            return iconOnly(context, snapshot, live, actions)
        val content = RunWidgetContent.from(snapshot, live)
        val directFinish = widthDp >= 240 && snapshot != null && actions.live != null &&
            fits(context, confirmation(context, snapshot.runId), widthDp, heightDp)
        val maxStripHeight = if (widthDp < 208) 128 else 112
        val candidates = sequence {
            if (actions.indoorRunning != null && actions.indoorClock != null) {
                val clock = actions.indoorClock
                val base = clock.base
                val open = RunWidgetIntents.prepare(context)
                yield(RemoteViews(context.packageName, R.layout.run_widget_indoor).apply {
                    setOnClickPendingIntent(R.id.run_widget_root, open)
                    setOnClickPendingIntent(R.id.run_widget_open, open)
                    setTextViewText(R.id.run_widget_title, actions.status(context))
                    if (widthDp >= 208 && actions.indoorToken != null) {
                        val toggle = Intent(context,RunWidgetProvider::class.java).setAction(RunWidgetProvider.INDOOR)
                            .setData(identity(actions.indoorToken, "toggle"))
                        setOnClickPendingIntent(R.id.run_widget_open,PendingIntent.getBroadcast(context,0,toggle,FLAGS))
                        setImageViewResource(R.id.run_widget_open,if(base!=null) R.drawable.run_widget_pause_icon else R.drawable.run_widget_resume_icon)
                        setContentDescription(R.id.run_widget_open,if(base!=null) "실내 일시정지" else "실내 재개")
                    }
                    if (base != null) setChronometer(R.id.run_widget_indoor_clock, base, null, true)
                    else {
                        setViewVisibility(R.id.run_widget_indoor_clock, View.GONE)
                        setViewVisibility(R.id.run_widget_duration, View.VISIBLE)
                        setTextViewText(R.id.run_widget_duration, android.text.format.DateUtils.formatElapsedTime(clock.accumulated / 1000))
                    }
                })
            }
            if (actions.confirmation != null && directFinish) {
                yield(confirmation(context, snapshot.runId, actions.confirmation, content))
                yield(confirmation(context, snapshot.runId, actions.confirmation))
            }
            // The second tap at the same position cancels. A stale tap cannot save a new run.
            if (widthDp >= 96 && heightDp >= 48 && snapshot != null && actions.live != null &&
                actions.showsRunControls(content) && (!directFinish || heightDp <= maxStripHeight)) {
                if (widthDp >= 208 && actions.confirmation == null)
                    yield(compactControls(context, snapshot, content, actions, widthDp, heightDp, true, true))
                yield(compactControls(context, snapshot, content, actions, widthDp, heightDp, true))
                if (heightDp >= 80) yield(compactControls(context, snapshot, content, actions, widthDp, heightDp, false, stacked = true))
                yield(compactControls(context, snapshot, content, actions, widthDp, heightDp, false))
            }
            if (widthDp >= 240 && actions.training == null && actions.savedRunId != null && actions.start != null)
                yield(receipt(context, actions.savedRunId, actions.start))
            if (isIdle(snapshot) && !actions.needsApp && actions.start != null && actions.training == null &&
                actions.savedRunId != null && widthDp >= 96 && heightDp >= 48) {
                // A saved receipt must not force an app visit before the next run.
                yield(strip(context, snapshot, false, actions, heightDp, showBody = false).apply {
                    setViewPadding(R.id.run_widget_panel, 0, 0, 0, 0)
                    setImageViewResource(R.id.run_widget_open, R.drawable.run_widget_save_icon)
                    setContentDescription(R.id.run_widget_open, "저장 완료 · 결과 보기")
                    setViewVisibility(R.id.widget_second, View.VISIBLE)
                    setImageViewResource(R.id.widget_second, R.drawable.run_widget_start_next_icon)
                    setContentDescription(R.id.widget_second, context.getString(R.string.run_widget_start))
                    setOnClickPendingIntent(R.id.widget_second, RunWidgetIntents.pending(context,
                        RunWidgetTap(RunWidgetOperation.START, "", actions.start)))
                })
            }
            // Active, saved, interrupted and blocked sessions retain the safety controls.
            if (face != null && isIdle(snapshot) && snapshot?.blocked != true && snapshot?.finishing != true &&
                actions.status(context) == null && actions.confirmation == null && widthDp >= 96 && heightDp >= 48) {
                yield(idleFace(context, snapshot, actions, face, heightDp, short = false))
                yield(idleFace(context, snapshot, actions, face, heightDp, short = true))
            }
            if (widthDp >= 96 && heightDp in 48..maxStripHeight) {
                if (isIdle(snapshot) && ((actions.start != null || actions.indoorRunning != null) &&
                        actions.savedRunId == null || actions.planStatus != null))
                    yield(strip(context, snapshot, live, actions, heightDp, textStart = true))
                if (!isIdle(snapshot) && widthDp >= 208)
                    yield(strip(context, snapshot, live, actions, heightDp, showDistance = true))
                yield(strip(context, snapshot, live, actions, heightDp))
                yield(strip(context, snapshot, live, actions, heightDp, showBody = false))
            }
            if (widthDp >= 240 && heightDp <= 180 && content.control != null)
                yield(populate(context, snapshot, live, R.layout.run_widget_wide, compact = true, iconControls = true, actions = actions, directFinish = directFinish))
            if (widthDp >= 208) yield(populate(context, snapshot, live, R.layout.run_widget, compact = false, actions = actions, directFinish = directFinish))
            yield(populate(context, snapshot, live, R.layout.run_widget_compact, compact = true, actions = actions))
            if (content.control != null) {
                // Keep the elapsed time and primary action on short hosts.
                yield(populate(context, snapshot, live, R.layout.run_widget_compact, compact = true, actions = actions).apply {
                    setViewVisibility(R.id.run_widget_status_row, View.GONE)
                    setViewVisibility(R.id.run_widget_title, View.GONE)
                })
            }
            val minimal = { populate(context, snapshot, live, R.layout.run_widget_minimal, compact = true, minimal = true, actions = actions) }
            yield(minimal())
            yield(minimal().apply {
                setViewVisibility(R.id.run_widget_footer, View.GONE)
            })
            yield(minimal().apply {
                setViewVisibility(R.id.run_widget_status_row, View.GONE)
                setViewVisibility(R.id.run_widget_title, View.GONE)
                setViewVisibility(R.id.run_widget_footer, View.GONE)
                // Retain the running cue when enlarged text leaves room only
                // for a short app action, rather than an empty branded panel.
                setViewVisibility(R.id.run_widget_brand, View.GONE)
                if (actions.indoorRunning == null && actions.start == null && actions.retry == null && actions.savedRunId == null)
                    setTextViewText(R.id.run_widget_open, context.getString(R.string.run_widget_open_short))
            })
        }
        return candidates.firstOrNull { fits(context, it, widthDp, heightDp) } ?: iconOnly(context, snapshot, live, actions)
    }

    private fun fits(context: Context, views: RemoteViews, widthDp: Int, heightDp: Int): Boolean = try {
        val density = context.resources.displayMetrics.density
        val width = (widthDp * density).toInt()
        val height = (heightDp * density).toInt()
        val root = views.apply(context, FrameLayout(context)) as ViewGroup
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
        fun fitsChild(view: View): Boolean {
            if (view.visibility != View.VISIBLE) return true
            val rect = Rect().also { view.getDrawingRect(it); root.offsetDescendantRectToMyCoords(view, it) }
            if (rect.left < 0 || rect.top < 0 || rect.right > width || rect.bottom > height) return false
            val minimumTarget = (48 * density).roundToInt()
            if ((view is Button || view is ImageButton) && (view.width < minimumTarget || view.height < minimumTarget)) return false
            if (view is TextView && view.text.isNotEmpty()) {
                val layout = view.layout ?: return false
                val textWidth = view.width - view.compoundPaddingLeft - view.compoundPaddingRight
                if (layout.lineCount == 0 || layout.getLineEnd(layout.lineCount - 1) != view.text.length ||
                    layout.getLineBottom(layout.lineCount - 1) > view.height - view.compoundPaddingTop - view.compoundPaddingBottom ||
                    (0 until layout.lineCount).any { layout.getEllipsisCount(it) > 0 ||
                        layout.getLineWidth(it) > textWidth + 0.5f }) return false
            }
            return view !is ViewGroup || (0 until view.childCount).all { fitsChild(view.getChildAt(it)) }
        }
        fun childrenFit(): Boolean = (0 until root.childCount).all { fitsChild(root.getChildAt(it)) }
        // Keep the natural-height check: an exact host height alone could
        // conceal content that was compressed or placed above its bounds.
        val naturalFits = root.measuredHeight <= height && childrenFit()
        // CENTER_VERTICAL only takes effect when the launcher supplies its
        // final height. Recheck every line and complete 48dp target after
        // that layout, retaining both results even if either one fails.
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
        val exactFits = root.measuredWidth == width && root.measuredHeight == height && childrenFit()
        naturalFits && exactFits
    } catch (_: RuntimeException) { false }

    fun create(context: Context, snapshot: RunWidgetSnapshot?, live: Boolean, minimal: Boolean): RemoteViews =
        populate(context, snapshot, live, if (minimal) R.layout.run_widget_minimal else R.layout.run_widget,
            compact = minimal, minimal = minimal)

    private fun isIdle(snapshot: RunWidgetSnapshot?): Boolean =
        snapshot == null || snapshot.runId.isBlank() || snapshot.phase == RunPhase.IDLE

    private fun description(content: RunWidgetContent, footer: String, idle: Boolean): String =
        if (idle) "런모니, ${content.title}"
        else listOf("런모니", content.title, "러닝 시간 ${content.duration}", content.distance, content.speed, footer)
            .filter { it.isNotEmpty() }.joinToString(", ")

    private fun footer(snapshot: RunWidgetSnapshot?, compact: Boolean): String = snapshot?.updatedAtMillis?.takeIf { it > 0 }?.let {
        SimpleDateFormat(if (compact) "HH:mm" else "HH:mm:ss", Locale.KOREA).format(Date(it)) + " 기준"
    }.orEmpty()

    private fun iconOnly(context: Context, snapshot: RunWidgetSnapshot?, live: Boolean, actions: RunWidgetActions): RemoteViews =
        RemoteViews(context.packageName, R.layout.run_widget_action_only).apply {
            val content = RunWidgetContent.from(snapshot, live)
            val action = actions.savedRunId?.let { RunWidgetIntents.result(context, it) } ?: open(context, snapshot)
            val idle = isIdle(snapshot)
            val label = context.getString(when {
                actions.savedRunId != null -> R.string.run_widget_result
                actions.indoorRunning != null -> R.string.run_widget_indoor
                actions.needsApp && idle -> R.string.run_widget_prepare
                actions.resumeNeedsApp && content.control == RunWidgetControl.RESUME -> R.string.run_widget_resume_in_app
                else -> R.string.run_widget_open
            })
            val status = actions.status(context) ?: description(content, footer(snapshot, compact = true), idle)
            setContentDescription(R.id.run_widget_open, context.getString(R.string.run_widget_action_summary, label, status))
            setOnClickPendingIntent(R.id.run_widget_open, action)
        }

    private fun compactControls(context: Context, run: RunWidgetSnapshot, content: RunWidgetContent,
                                actions: RunWidgetActions, width: Int, height: Int, showTime: Boolean, distance: Boolean = false, stacked: Boolean = false): RemoteViews =
        strip(context, run, true, actions, height, showDistance = distance, showBody = showTime).apply {
            setViewVisibility(R.id.widget_gap, if (width >= 104) View.VISIBLE else View.GONE)
            setViewVisibility(R.id.widget_second, View.VISIBLE)
            val density = context.resources.displayMetrics.density
            val pad = (minOf(4f, (height - 48) / 2f) * density).toInt()
            setViewPadding(R.id.run_widget_panel, 0, pad, 0, pad)
            val token = actions.confirmation ?: requireNotNull(actions.live)
            fun bind(view: Int, icon: Int, label: String, operation: RunWidgetOperation?) {
                setImageViewResource(view, icon)
                setContentDescription(view, "$label · ${content.duration} · ${content.distance}")
                setOnClickPendingIntent(view, if (operation == null) open(context, run) else
                    RunWidgetIntents.pending(context, RunWidgetTap(operation, run.runId, token)))
            }
            val confirming = actions.confirmation != null
            if (stacked) {
                setViewVisibility(R.id.widget_caption, View.VISIBLE)
                setTextViewText(R.id.widget_caption, if (confirming) "마칠까요?" else content.duration)
            }
            setTextViewText(R.id.run_widget_duration, if (confirming) "마칠까요?" else content.duration)
            setContentDescription(R.id.run_widget_root, if (confirming) "마치고 저장할까요?" else content.title)
            if (!showTime) setViewVisibility(R.id.run_widget_metrics, View.GONE)
            if (confirming) {
                bind(R.id.run_widget_open, R.drawable.run_widget_save_icon, "마치고 저장", RunWidgetOperation.FINISH)
                bind(R.id.widget_second, R.drawable.run_widget_cancel_icon, "종료 취소", RunWidgetOperation.CANCEL_FINISH)
            } else {
                if (content.control == RunWidgetControl.PAUSE)
                    bind(R.id.run_widget_open, R.drawable.run_widget_pause_icon, "러닝 일시정지", RunWidgetOperation.PAUSE)
                else if (actions.resumeNeedsApp)
                    bind(R.id.run_widget_open, R.drawable.run_widget_resume_in_app_icon, "앱에서 재개", null)
                else bind(R.id.run_widget_open, R.drawable.run_widget_resume_icon, "러닝 재개", RunWidgetOperation.RESUME)
                bind(R.id.widget_second, R.drawable.run_widget_stop_icon, "종료 확인", RunWidgetOperation.ASK_FINISH)
            }
        }

    private fun confirmation(context: Context, id: String, token: String? = null, metrics: RunWidgetContent? = null) = actionPair(context,
        R.string.run_widget_confirm_title,
        R.string.run_widget_cancel, token?.let { RunWidgetIntents.pending(context, RunWidgetTap(RunWidgetOperation.CANCEL_FINISH, id, it)) },
        R.string.run_widget_confirm, token?.let { RunWidgetIntents.pending(context, RunWidgetTap(RunWidgetOperation.FINISH, id, it)) },
        token?.let { RunNotifications.activity(context, id, false) }, metrics)

    private fun receipt(context: Context, id: String, startToken: String) = actionPair(context,
        R.string.run_widget_saved,
        R.string.run_widget_start_short, RunWidgetIntents.pending(context, RunWidgetTap(RunWidgetOperation.START, "", startToken)),
        R.string.run_widget_result, RunWidgetIntents.result(context, id),
        RunWidgetIntents.result(context, id))

    private fun actionPair(context: Context, title: Int, firstLabel: Int, first: PendingIntent?,
                           secondLabel: Int, second: PendingIntent?, open: PendingIntent?, metrics: RunWidgetContent? = null) =
        RemoteViews(context.packageName, R.layout.run_widget_pair).apply {
            setTextViewText(R.id.run_widget_title, context.getString(title))
            setTextViewText(R.id.run_widget_control, context.getString(firstLabel))
            setTextViewText(R.id.run_widget_finish, context.getString(secondLabel))
            if (metrics != null) {
                setViewVisibility(R.id.run_widget_confirm_metrics, View.VISIBLE)
                setTextViewText(R.id.run_widget_confirm_metrics, "${metrics.duration} · ${metrics.distance}")
                setContentDescription(R.id.run_widget_confirm_metrics, context.getString(
                    R.string.run_widget_metrics_summary, metrics.duration, metrics.distance))
            }
            if (open != null) setOnClickPendingIntent(R.id.run_widget_root, open)
            if (first != null) setOnClickPendingIntent(R.id.run_widget_control, first)
            if (second != null) setOnClickPendingIntent(R.id.run_widget_finish, second)
        }

    private fun RunWidgetActions.status(context: Context): String? = when {
        indoorRunning != null -> context.getString(if (indoorRunning) R.string.run_widget_indoor_running else R.string.run_widget_indoor_paused)
        starting -> context.getString(R.string.run_widget_starting)
        saving -> context.getString(R.string.run_widget_saving)
        retry != null -> context.getString(R.string.run_widget_save_failed)
        planStatus != null -> planStatus
        savedRunId != null -> context.getString(R.string.run_widget_saved)
        else -> null
    }

    private fun RunWidgetActions.showsRunControls(content: RunWidgetContent): Boolean =
        content.control != null && content.canFinish && !starting && !saving && !needsApp && retry == null

    private fun primaryAction(context: Context, snapshot: RunWidgetSnapshot?, actions: RunWidgetActions,
                              resumeInApp: Boolean, open: PendingIntent): Pair<Int, PendingIntent> = when {
        actions.indoorRunning != null -> R.string.run_widget_indoor to open
        actions.retry != null && snapshot != null -> R.string.run_widget_retry to
            RunWidgetIntents.pending(context, RunWidgetTap(RunWidgetOperation.RETRY, snapshot.runId, actions.retry))
        actions.savedRunId != null -> R.string.run_widget_result to RunWidgetIntents.result(context, actions.savedRunId)
        actions.start != null -> when {
            actions.training?.contains("|turn|") == true -> R.string.run_widget_turn
            actions.training != null -> R.string.run_widget_plan
            else -> R.string.run_widget_start
        } to
            RunWidgetIntents.pending(context, RunWidgetTap(RunWidgetOperation.START, "", actions.start, actions.training))
        actions.needsApp && isIdle(snapshot) -> R.string.run_widget_prepare to open
        resumeInApp -> R.string.run_widget_resume_in_app to open
        else -> R.string.run_widget_open to open
    }

    private fun statusMark(content: RunWidgetContent, actionStatus: String?): Int = when {
        actionStatus != null -> 0
        content.control == RunWidgetControl.PAUSE -> R.drawable.run_widget_recording_mark
        content.control == RunWidgetControl.RESUME -> R.drawable.run_widget_paused_mark
        else -> 0
    }

    private fun idleFace(context: Context, snapshot: RunWidgetSnapshot?, actions: RunWidgetActions,
                         face: WidgetFace, height: Int, short: Boolean): RemoteViews {
        val (word, intent) = primaryAction(context, snapshot, actions, false, open(context, snapshot))
        val shortWord = when (word) {
            R.string.run_widget_start -> R.string.run_widget_start_short
            R.string.run_widget_turn -> R.string.run_widget_turn_short
            R.string.run_widget_plan -> R.string.run_widget_plan_short
            R.string.run_widget_prepare -> R.string.run_widget_prepare_short
            else -> R.string.run_widget_open_short
        }
        val density = context.resources.displayMetrics.density
        val gutter = (4 * density).roundToInt()
        val pad = (minOf(6f, (height - 48) / 2f) * density).toInt()
        return RemoteViews(context.packageName, R.layout.run_widget_idle).apply {
            setViewPadding(R.id.run_widget_panel, gutter, pad, gutter, pad)
            setViewVisibility(R.id.run_widget_week, if (face.look == RunWidgetLook.WEEK) View.VISIBLE else View.GONE)
            setViewVisibility(R.id.run_widget_runner, if (face.look == RunWidgetLook.RUNNER) View.VISIBLE else View.GONE)
            if (face.look == RunWidgetLook.RUNNER && face.runner != null) setImageViewBitmap(R.id.run_widget_runner, face.runner)
            val compactKm = short && face.week?.endsWith(" km") == true
            setTextViewText(R.id.run_widget_week_label, context.getString(
                if (compactKm) R.string.run_widget_week_km else R.string.run_widget_week))
            setTextViewText(R.id.run_widget_total, if (compactKm) face.week?.removeSuffix(" km") else face.week ?: "—")
            val pin = RunWidgetPublisher.favoriteTitle(actions.training)?.takeIf { actions.start != null }
            val primary = pin?.let { "$it 시작" } ?: context.getString(word)
            setTextViewText(R.id.run_widget_open, if (!short) primary else pin ?: context.getString(shortWord))
            setContentDescription(R.id.run_widget_open, "런모니, $primary")
            setOnClickPendingIntent(R.id.run_widget_open, intent)
        }
    }

    private fun strip(context: Context, snapshot: RunWidgetSnapshot?, live: Boolean, actions: RunWidgetActions, heightDp: Int,
                      textStart: Boolean = false, showDistance: Boolean = false, showBody: Boolean = true): RemoteViews {
        val content = RunWidgetContent.from(snapshot, live)
        val idle = isIdle(snapshot)
        val actionStatus = actions.status(context)
        val resumeInApp = actions.resumeNeedsApp && content.control == RunWidgetControl.RESUME
        val pause = content.control == RunWidgetControl.PAUSE
        val liveToken = actions.live
        val direct = !resumeInApp && liveToken != null && actions.showsRunControls(content)
        val (primaryLabel, primaryIntent) = primaryAction(context, snapshot, actions, resumeInApp, open(context, snapshot))
        val (label, intent) = if (direct) {
            val operation = if (pause) RunWidgetOperation.PAUSE else RunWidgetOperation.RESUME
            val word = context.getString(if (pause) R.string.run_widget_pause else R.string.run_widget_resume)
            "러닝 $word" to RunWidgetIntents.pending(context,
                RunWidgetTap(operation, requireNotNull(snapshot).runId, requireNotNull(liveToken)))
        } else context.getString(primaryLabel) to primaryIntent
        val mark = statusMark(content, actionStatus)
        val icon = when {
            direct && pause -> R.drawable.run_widget_pause_icon
            direct || primaryLabel in listOf(R.string.run_widget_start,R.string.run_widget_plan,R.string.run_widget_turn) -> R.drawable.run_widget_resume_icon
            resumeInApp -> R.drawable.run_widget_resume_in_app_icon
            else -> R.drawable.run_widget_forward
        }
        val useText = textStart && !direct && (actions.start != null || actions.indoorRunning != null || actions.planStatus != null)
        val actionView = if (useText) R.id.run_widget_strip_start else R.id.run_widget_open
        val summary = RunWidgetPublisher.favoriteTitle(actions.training) ?: actionStatus ?: description(content, footer(snapshot, compact = true), idle)
        val density = context.resources.displayMetrics.density
        val gutter = (4 * density).roundToInt()
        val vertical = (minOf(4f, (heightDp - 48) / 2f) * density).toInt()
        return RemoteViews(context.packageName, R.layout.run_widget_strip).apply {
            setViewVisibility(R.id.widget_second, View.GONE)
            setViewVisibility(R.id.widget_gap, View.GONE)
            setViewVisibility(R.id.widget_caption, View.GONE)
            setViewPadding(R.id.run_widget_panel, gutter, vertical, gutter, vertical)
            setContentDescription(R.id.run_widget_root, summary)
            setViewVisibility(R.id.run_widget_brand_icon, if (idle && showBody) View.VISIBLE else View.GONE)
            setViewVisibility(R.id.run_widget_metrics, if (!idle && showBody) View.VISIBLE else View.GONE)
            setViewVisibility(R.id.run_widget_status_mark, if (mark == 0) View.GONE else View.VISIBLE)
            if (mark != 0) setImageViewResource(R.id.run_widget_status_mark, mark)
            setTextViewText(R.id.run_widget_duration, content.duration)
            setContentDescription(R.id.run_widget_duration, "러닝 시간 ${content.duration}")
            setViewVisibility(R.id.run_widget_distance, if (!idle && showDistance) View.VISIBLE else View.GONE)
            setTextViewText(R.id.run_widget_distance, actions.stage.takeIf { live } ?: content.distance)
            setTextViewText(R.id.run_widget_strip_start, context.getString(when (primaryLabel) {
                R.string.run_widget_indoor -> R.string.run_widget_indoor_short
                R.string.run_widget_turn -> R.string.run_widget_turn_short
                R.string.run_widget_plan -> R.string.run_widget_plan_short
                R.string.run_widget_result -> R.string.run_widget_result_short
                R.string.run_widget_prepare -> R.string.run_widget_prepare_short
                else -> R.string.run_widget_start_short
            }))
            setViewVisibility(R.id.run_widget_strip_start, if (useText) View.VISIBLE else View.GONE)
            setViewVisibility(R.id.run_widget_open, if (useText) View.GONE else View.VISIBLE)
            setImageViewResource(R.id.run_widget_open, icon)
            setContentDescription(actionView, context.getString(R.string.run_widget_action_summary, label, summary))
            setOnClickPendingIntent(actionView, intent)
        }
    }

    private fun populate(context: Context, snapshot: RunWidgetSnapshot?, live: Boolean, layout: Int,
                         compact: Boolean, minimal: Boolean = false, iconControls: Boolean = false,
                         actions: RunWidgetActions = RunWidgetActions(), directFinish: Boolean = false): RemoteViews {
        val content = RunWidgetContent.from(snapshot, live)
        val idle = isIdle(snapshot)
        val actionStatus = actions.status(context)
        val idleReady = idle && snapshot?.blocked != true && snapshot?.finishing != true && actionStatus == null
        val durationOnly = layout == R.layout.run_widget_compact
        val resumeInApp = actions.resumeNeedsApp && content.control == RunWidgetControl.RESUME
        val views = RemoteViews(context.packageName, layout)
        val open = open(context, snapshot)
        views.setViewVisibility(R.id.run_widget_identity, if (idle || minimal) View.VISIBLE else View.GONE)
        views.setViewVisibility(R.id.run_widget_status_row, if (idleReady) View.GONE else View.VISIBLE)
        views.setViewVisibility(R.id.run_widget_title, if (idleReady) View.GONE else View.VISIBLE)
        views.setTextViewText(R.id.run_widget_title, actionStatus ?: actions.stage.takeIf { live } ?: if (!compact) content.title else when {
            snapshot?.phase == RunPhase.RECOVERY -> "중단된 러닝"
            content.stale -> "마지막 러닝 정보"
            snapshot?.blocked == true || snapshot?.finishing == true -> "저장 확인"
            content.control == RunWidgetControl.PAUSE -> "러닝 중"
            content.control == RunWidgetControl.RESUME -> if (snapshot?.automaticPause == true) "자동 일시정지" else "일시정지 중"
            else -> content.title
        })
        val statusMark = statusMark(content, actionStatus)
        views.setViewVisibility(R.id.run_widget_status_mark, if (statusMark == 0) View.GONE else View.VISIBLE)
        if (statusMark != 0) views.setImageViewResource(R.id.run_widget_status_mark, statusMark)
        val footer = footer(snapshot, compact)
        views.setTextViewText(R.id.run_widget_footer, footer)
        views.setViewVisibility(R.id.run_widget_footer,
            if (!idle && footer.isNotEmpty() && (!compact || content.control == null)) View.VISIBLE else View.GONE)
        views.setContentDescription(R.id.run_widget_root, actionStatus ?: description(content, footer, idle))
        views.setOnClickPendingIntent(R.id.run_widget_root, open)
        val (primaryLabel, primaryAction) = primaryAction(context, snapshot, actions, resumeInApp, open)
        views.setOnClickPendingIntent(R.id.run_widget_open, primaryAction)
        val title = RunWidgetPublisher.favoriteTitle(actions.training)?.takeIf { actions.start != null }
            ?.let { "$it 시작" } ?: context.getString(primaryLabel)
        views.setContentDescription(R.id.run_widget_open, title)
        views.setTextViewText(R.id.run_widget_open, title)
        if (!minimal) {
            // Empty placeholders are not run metrics. Keep idle focused on one app action.
            views.setViewVisibility(R.id.run_widget_metrics, if (idle) View.GONE else View.VISIBLE)
            if (!durationOnly) views.setTextViewText(R.id.run_widget_distance, content.distance)
            views.setTextViewText(R.id.run_widget_duration, content.duration)
            views.setContentDescription(R.id.run_widget_duration, "러닝 시간 ${content.duration}")
            if (!compact) {
                views.setTextViewText(R.id.run_widget_speed, content.speed)
                views.setViewVisibility(R.id.run_widget_speed,
                    if (content.control == RunWidgetControl.PAUSE) View.VISIBLE else View.GONE)
            }
            val controls = actions.showsRunControls(content) && (!resumeInApp || (directFinish && !durationOnly))
            views.setViewVisibility(R.id.run_widget_actions, if (controls) View.VISIBLE else View.GONE)
            views.setViewVisibility(R.id.run_widget_open, if (controls) View.GONE else View.VISIBLE)
            if (controls) {
                val pause = content.control == RunWidgetControl.PAUSE
                val controlLabel = context.getString(when {
                    resumeInApp -> R.string.run_widget_resume_in_app
                    pause -> R.string.run_widget_pause
                    else -> R.string.run_widget_resume
                })
                if (iconControls) views.setImageViewResource(R.id.run_widget_control,
                    when {
                        resumeInApp -> R.drawable.run_widget_resume_in_app_icon
                        pause -> R.drawable.run_widget_pause_icon
                        else -> R.drawable.run_widget_resume_icon
                    })
                else views.setTextViewText(R.id.run_widget_control, controlLabel)
                views.setContentDescription(R.id.run_widget_control, if (resumeInApp) controlLabel else "러닝 $controlLabel")
                val runId = requireNotNull(snapshot).runId
                val operation = if (pause) RunWidgetOperation.PAUSE else RunWidgetOperation.RESUME
                val control = if (resumeInApp) open else
                    actions.live?.let { RunWidgetIntents.pending(context, RunWidgetTap(operation, runId, it)) }
                        ?: control(context, runId, requireNotNull(content.control))
                views.setOnClickPendingIntent(R.id.run_widget_control, control)
                if (!durationOnly) {
                    val finish = if (directFinish && actions.live != null) RunWidgetIntents.pending(context,
                        RunWidgetTap(RunWidgetOperation.ASK_FINISH, runId, actions.live))
                    else RunNotifications.activity(context, runId, true)
                    if (directFinish) views.setContentDescription(R.id.run_widget_finish, context.getString(R.string.run_widget_finish))
                    views.setOnClickPendingIntent(R.id.run_widget_finish, finish)
                }
            }
        }
        return views
    }
}
