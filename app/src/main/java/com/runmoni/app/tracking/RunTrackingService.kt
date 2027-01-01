package com.runmoni.app.tracking

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.*
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.*
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.content.ContextCompat
import com.runmoni.app.RunmoniApplication
import com.runmoni.app.domain.*
import com.runmoni.app.data.PilotClient
import com.runmoni.app.data.SecureSession
import com.runmoni.app.data.TrainingJournal
import com.runmoni.app.data.fuel
import com.runmoni.app.BuildConfig
import com.runmoni.app.widget.RunWidgetIntents
import com.runmoni.app.widget.RunWidgetPublisher
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import org.json.JSONObject
import java.io.FileDescriptor
import java.io.PrintWriter
import java.util.Locale

/** The recorder belongs to this location FGS, not to an Activity's visible lifecycle. */
class RunTrackingService : Service(), LocationListener {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val repository get() = (application as RunmoniApplication).runs
    private val preferences by lazy { getSharedPreferences("runmoni", MODE_PRIVATE) }
    private val journal by lazy { TrainingJournal(this) }
    private val reminders = TimedReminders()
    private var lastGnssAt = -60000L
    private var distancePlan: OutdoorTraining? = null
    private var boundary = RepBoundary()
    private val turns by lazy { com.runmoni.app.data.TurnStore(this) }
    private var turnRoute: TurnRoute? = null
    private data class Command(
        val action: String,
        val expectedRunId: String?,
        val goal: RunGoal?,
        val intervalPlan: RunIntervalPlan? = null,
        val widget: RunWidgetTap? = null,
        val lesson: OutdoorTraining? = null,
        val turn: TurnPlan? = null,
        val party:Boolean = false,
    )
    private data class LapSpeech(val utteranceId: String, val focus: AudioFocusRequest)
    private val commands = Channel<Command>(Channel.UNLIMITED)
    private var destroyed = false
    private var foreground = false
    private var pendingCommands = 0
    private var recordingRunId: String? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var lapSpeech: LapSpeech? = null
    private var lapSpeechTimeout: Job? = null
    private var afterTurnSpeech: String? = null
    private var lapVibrationEnd = 0L
    private var lastIntervalVibrationAt: Long? = null
    private var ticker: Job? = null
    private var presenceJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var renewWakeAt = 0L
    private var locationSubscribed = false
    private var lastNotificationAt = 0L
    private val autoPause = AutoPauseController()
    private val coach by lazy { com.runmoni.app.data.CoachStore(journal.prefs) }
    private var paceGuard = PaceGuard()
    private val intervalCueTracker = RunIntervalCueTracker()
    private val audioManager by lazy { getSystemService(AudioManager::class.java) }
    private val lapSpeechAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    private val lapVibrator by lazy {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) getSystemService(VibratorManager::class.java)?.defaultVibrator
        else getSystemService(Vibrator::class.java)
    }
    private val manager by lazy { getSystemService(LOCATION_SERVICE) as LocationManager }
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        RunNotifications.createChannel(this)
        tts = runCatching {
            TextToSpeech(this) { status -> scope.launch(Dispatchers.Main) { initializeLapSpeech(status) } }
        }.getOrNull()
        scope.launch {
            for (command in commands) {
                try { handle(command) }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) {
                    if (repository.persistence.value.issue == null)
                        repository.gpsStatus("러닝을 시작하지 못했어요. 앱에서 위치 권한과 저장 상태를 확인해 주세요.")
                    syncResources(); updateNotification(true)
                } finally {
                    if (command.widget?.operation == RunWidgetOperation.START) {
                        val active = repository.active.value
                        RunWidgetPublisher.startSettled(this@RunTrackingService,
                            foreground && active.id == recordingRunId && active.phase == RunPhase.RUNNING)
                    }
                    pendingCommands--
                    if (!destroyed && pendingCommands == 0) stopIfFinished()
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        val widget = RunWidgetIntents.decode(intent)
        val widgetStart = widget?.operation == RunWidgetOperation.START
        if (RunWidgetIntents.marked(intent) && (widget == null || RunWidgetIntents.serviceAction(widget.operation) != action)) {
            if (!foreground) {
                if (action == START) settleRejectedWidgetStart(startId) else stopSelfResult(startId)
            }
            return START_NOT_STICKY
        }
        if (action !in setOf(START, RECOVER, PAUSE, RESUME, FINISH, RETRY)) {
            if (!foreground) stopSelfResult(startId)
            return START_NOT_STICKY
        }
        if (widgetStart && !RunWidgetPublisher.claimStart(this, requireNotNull(widget))) {
            if (!foreground) settleRejectedWidgetStart(startId)
            RunWidgetPublisher.updateWidgets(this)
            return START_NOT_STICKY
        }
        if (action == START || action == RECOVER) {
            if (!foreground) {
                try {
                    check(hasPreciseLocation())
                    startForeground(RunNotifications.ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
                    foreground = true
                } catch (_: RuntimeException) {
                    if (widgetStart) {
                        settleRejectedWidgetStart(startId)
                        RunWidgetPublisher.startSettled(this, false)
                    } else {
                        stopSelfResult(startId)
                        repository.gpsStatus("앱을 열고 정밀 위치 권한을 확인한 뒤 다시 시작해 주세요.")
                    }
                    return START_NOT_STICKY
                }
            }
        } else if (widget != null && !foreground) {
            stopSelfResult(startId)
            RunWidgetPublisher.updateWidgets(this)
            return START_NOT_STICKY
        } else if (!foreground && action in setOf(PAUSE, RESUME)) {
            // A delayed old PendingIntent may create a Service, but must not restart GPS.
            // Remove the orphaned notification when there is no active recorder or pending save.
            val phase = repository.active.value.phase
            if (pendingCommands == 0 && !repository.persistence.value.finishing &&
                (phase == RunPhase.IDLE || phase == RunPhase.RECOVERY)) {
                getSystemService(NotificationManager::class.java).cancel(RunNotifications.ID)
            }
            stopSelfResult(startId)
            return START_NOT_STICKY
        }
        pendingCommands++
        val goal = if (action == START && widget == null) {
            RunGoal.fromStorage(intent?.getStringExtra(GOAL_KIND), intent?.getIntExtra(GOAL_TARGET, 0) ?: 0)
        } else null
        if (commands.trySend(Command(action!!, widget?.runId ?: intent?.getStringExtra(RunNotifications.RUN_ID), goal,
                intervalPlan = if (action == START && widget == null) readIntervalPlan(intent) else null, widget = widget,
                party = intent?.getBooleanExtra(PARTY,false)==true,
                turn = if (action == START && widget == null) TurnPlan.decode(intent?.getStringExtra(TURN)) else null,
                lesson = if (action == START && widget == null) OutdoorTraining.decode(intent?.getStringExtra(LESSON)) else null)).isFailure) {
            pendingCommands--
            if (widgetStart) RunWidgetPublisher.startSettled(this, false)
            if (pendingCommands == 0) stopIfFinished()
        }
        // System/user process termination needs explicit recovery; it is not continuous tracking.
        return START_NOT_STICKY
    }

    /** A foreground-service PendingIntent may already have armed Android's promotion watchdog. */
    private fun settleRejectedWidgetStart(startId: Int) {
        try {
            val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE
                else ServiceInfo.FOREGROUND_SERVICE_TYPE_NONE
            val notice = android.app.Notification.Builder(this, RunNotifications.CHANNEL)
                .setSmallIcon(com.runmoni.app.R.drawable.ic_stat_runmoni)
                .setContentTitle(getString(com.runmoni.app.R.string.run_widget_prepare))
                .setVisibility(android.app.Notification.VISIBILITY_SECRET)
                .build()
            startForeground(RunNotifications.ID, notice, type)
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (_: RuntimeException) { /* The platform can reject the entire foreground request. */ }
        finally { stopSelfResult(startId) }
    }

    private suspend fun handle(command: Command) {
        val widget = command.widget
        if (widget != null && widget.operation != RunWidgetOperation.START && !acceptWidgetCommand(widget)) return
        when (command.action) {
            START, RECOVER -> {
                if (widget != null && (!RunWidgetPublisher.locationReady(this) || repository.active.value.phase != RunPhase.IDLE)) return
                if (!hasPreciseLocation()) {
                    repository.gpsStatus("정밀 위치 권한을 확인한 뒤 다시 시작해 주세요.")
                    if (recordingRunId != null) repository.pause(expectedRunId = recordingRunId)
                    syncResources(); return
                }
                if (recordingRunId == repository.active.value.id && recordingRunId != null) {
                    updateNotification(true); return
                }
                val turnWidget = widget?.training?.contains("|turn|") == true
                val turnPlan = if (turnWidget) {
                    val token = widget?.training ?: return
                    val id = token.substringBefore('|').toIntOrNull() ?: return
                    if (RunWidgetPublisher.scheduled(this,id) != token) return
                    turns.favorite() ?: return
                } else command.turn
                var mixedPin: com.runmoni.app.domain.CoachConfig? = null
                val lesson = if (widget?.training != null && !turnWidget) {
                    val id = widget.training.substringBefore('|').toIntOrNull() ?: return
                    val records = repository.widgetRecords()
                    if (RunWidgetPublisher.scheduled(this,id) != widget.training) return
                    if (widget.training.contains("|pin|")) {
                        if (RunWidgetPublisher.sharingConflict(this)) return
                        mixedPin = RunWidgetPublisher.mixedPin(this, id)
                        if (mixedPin != null) null else RunWidgetPublisher.pinned(this, id) ?: return
                    } else journal.todayPlan(java.time.LocalDate.now(),records)?.takeIf {
                        it.encode() == widget.training.substringAfterLast('|')
                    } ?: return
                } else command.lesson
                if (turnPlan?.ready() == false) return
                repository.begin(command.action == RECOVER, lesson?.goal ?: command.goal, command.intervalPlan)
                val run = repository.active.value
                recordingRunId = run.id
                if (command.action == START) {
                    journal.begin(run, lesson)
                    turnPlan?.let { turns.begin(run,it) }
                }
                turnRoute = null
                turns.plan(run.id)?.takeIf { it.source.isNotEmpty() }?.let { plan ->
                    turnRoute = withContext(Dispatchers.IO) { turns.resolve(plan) { repository.record(it) } }
                }
                distancePlan = journal.lesson(run.id)?.takeIf { it.lesson == OutdoorLesson.REPEATS && run.interval == null }
                boundary = journal.boundary(run.id)
                autoPause.reset()
                lastGnssAt = -60000L
                reminders.start(run, distancePlan, boundary)
                coach.start(run,command.action == START,!command.party && widget == null && lesson == null && run.interval == null && turnPlan == null, mixedPin)
                paceGuard = PaceGuard()
                intervalCueTracker.start(run)
                lastIntervalVibrationAt = null
                syncResources(); startTicker(); startPresence()
            }
            PAUSE, RESUME -> {
                val control = if (command.action == PAUSE) RunNotificationControl.PAUSE else RunNotificationControl.RESUME
                if (!RunControlPolicy.allows(control, command.expectedRunId, recordingRunId, repository.active.value, repository.persistence.value)) return
                autoPause.reset()
                if (control == RunNotificationControl.PAUSE) recorderOperation { repository.pause(expectedRunId = command.expectedRunId) }
                else if (hasPreciseLocation()) recorderOperation { repository.resume(expectedRunId = command.expectedRunId) }
                else repository.gpsStatus("정밀 위치 권한을 확인한 뒤 계속 달릴 수 있어요.")
                syncResources()
                val expected = if (control == RunNotificationControl.PAUSE) RunPhase.PAUSED else RunPhase.RUNNING
                if (widget != null && repository.active.value.phase == expected && preferences.getBoolean("lapVibration", false))
                    deliverLapVibration()
            }
            FINISH -> {
                if (command.expectedRunId.isNullOrBlank() || command.expectedRunId != repository.active.value.id) return
                (application as com.runmoni.app.RunmoniApplication).runnerSharing.stopForRun(recordingRunId)
                preferences.edit().putBoolean("publicLocation", false).apply()
                presenceJob?.cancel(); presenceJob = null
                stopRecordingResources()
                recorderOperation(RunPersistenceIssue.FINISH) { repository.finish(command.expectedRunId, ::widgetFinishCommitted) }
                withTimeoutOrNull(5000) { revokePresence() }
            }
            RETRY -> {
                recorderOperation(repository.persistence.value.issue ?: RunPersistenceIssue.CHECKPOINT) {
                    repository.retryPersistence(command.expectedRunId, ::widgetFinishCommitted)
                }
                syncResources()
            }
        }
        updateNotification(true)
    }

    private fun acceptWidgetCommand(tap: RunWidgetTap): Boolean {
        val run = repository.active.value
        val storage = repository.persistence.value
        val acceptable = foreground && recordingRunId == tap.runId && run.id == tap.runId && storage.initialized && when (tap.operation) {
            RunWidgetOperation.FINISH -> !storage.finishing && storage.issue != RunPersistenceIssue.CHECKPOINT &&
                run.phase in setOf(RunPhase.RUNNING, RunPhase.PAUSED)
            RunWidgetOperation.RETRY -> storage.finishing && !storage.saving && storage.issue == RunPersistenceIssue.FINISH
            RunWidgetOperation.PAUSE -> run.phase == RunPhase.RUNNING
            RunWidgetOperation.RESUME -> run.phase == RunPhase.PAUSED && RunWidgetPublisher.locationReady(this)
            else -> false
        }
        if (!acceptable || !RunWidgetPublisher.accept(this, tap)) {
            RunWidgetPublisher.updateWidgets(this)
            return false
        }
        if (tap.operation == RunWidgetOperation.FINISH || tap.operation == RunWidgetOperation.RETRY)
            RunWidgetPublisher.updateWidgets(this)
        return true
    }

    private fun widgetFinishCommitted(id: String) {
        RunWidgetPublisher.saved(this, id)
        RunWidgetPublisher.publish(this, repository.active.value, repository.persistence.value, live = false)
    }

    private fun hasPreciseLocation() = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun syncResources() {
        val run = repository.active.value
        val storage = repository.persistence.value
        val canRecord = !destroyed && foreground && recordingRunId == run.id && !storage.finishing &&
            storage.issue != RunPersistenceIssue.CHECKPOINT && hasPreciseLocation()
        val wantsFixes = canRecord &&
            (run.phase == RunPhase.RUNNING || run.phase == RunPhase.PAUSED && run.pauseReason == PauseReason.AUTOMATIC)
        if (wantsFixes) { if (!locationSubscribed) startLocation(); renewWakeLease() }
        else { stopLocation(); releaseWakeLock() }
        val canAnnounce = canRecord && run.phase == RunPhase.RUNNING && ticker?.isActive == true
        // A newer fix can publish its distance before the Room checkpoint completes.
        if (!canAnnounce || !storage.saving) updateRunCues(run, canAnnounce)
    }

    private fun renewWakeLease() {
        val now = SystemClock.elapsedRealtime()
        if (wakeLock == null) wakeLock = (getSystemService(POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "runmoni:recording").apply { setReferenceCounted(false) }
        // Renew before expiry rather than relying on a sleeping CPU to notice an expired lease.
        if (wakeLock?.isHeld != true || now >= renewWakeAt) {
            wakeLock?.acquire(60 * 60 * 1000L)
            renewWakeAt = now + 30 * 60 * 1000L
        }
    }

    private fun startTicker() {
        if (ticker?.isActive == true) return
        ticker = scope.launch {
            while (isActive) {
                delay(1000)
                val run = repository.active.value
                recorderOperation {
                    if (!hasPreciseLocation() && run.phase in setOf(RunPhase.RUNNING, RunPhase.PAUSED)) {
                        autoPause.reset()
                        repository.interruptLocation("정밀 위치 권한이 해제됐어요. 앱에서 권한을 확인해 주세요.")
                        repository.pause(expectedRunId = recordingRunId)
                    } else if (run.interval == null && distancePlan == null && !coach.config.custom) {
                        applyAutoPause(autoPause.onTick(SystemClock.elapsedRealtime(),
                            preferences.getBoolean("autoPause", false), run.phase, run.pauseReason))
                    }
                    repository.tick()
                }
                syncResources(); updateNotification()
            }
        }
    }

    private fun initializeLapSpeech(status: Int) {
        val engine = tts ?: return
        if (destroyed || status != TextToSpeech.SUCCESS) return
        ttsReady = runCatching {
            engine.setLanguage(Locale.KOREAN) >= TextToSpeech.LANG_AVAILABLE &&
                engine.setAudioAttributes(lapSpeechAttributes) == TextToSpeech.SUCCESS &&
                engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String) = Unit
                    override fun onDone(utteranceId: String) = releaseFinishedLapSpeech(utteranceId)
                    @Suppress("OVERRIDE_DEPRECATION")
                    override fun onError(utteranceId: String) = releaseFinishedLapSpeech(utteranceId)
                    override fun onStop(utteranceId: String, interrupted: Boolean) = releaseFinishedLapSpeech(utteranceId)
                }) == TextToSpeech.SUCCESS
        }.getOrDefault(false)
    }

    private fun releaseFinishedLapSpeech(utteranceId: String) {
        scope.launch {
            if (lapSpeech?.utteranceId == utteranceId) {
                val queued = afterTurnSpeech
                stopLapSpeech(stopEngine = false)
                if (queued != null && preferences.getBoolean("voiceGuidance",true) &&
                    repository.active.value.phase == RunPhase.RUNNING)
                    deliverLapSpeech("interval:queued",queued)
            }
        }
    }

    private fun updateRunCues(run: ActiveRun, live: Boolean) {
        val voice = preferences.getBoolean("voiceGuidance", true)
        val lapVibration = preferences.getBoolean("lapVibration", false)
        val intervalVibration = run.interval?.vibration == true || distancePlan != null && lapVibration
        if (!live || !voice) stopLapSpeech()
        if (!live || (!lapVibration && !intervalVibration)) stopLapVibration()
        val mixed = if (live && run.id == recordingRunId) coach.change(run) else null
        val lap = if (live && run.phase == RunPhase.RUNNING) coach.lap(run, voice, preferences.getBoolean("lapPaceGuidance", false), lapVibration) else null
        val interval = distancePlan?.takeIf { live && run.id == recordingRunId }?.let { plan ->
            val next = boundary.advance(run, plan)
            if (next == boundary) null else {
                boundary = next
                journal.saveBoundary(run.id, next)
                val stage = when {
                    next.done(plan.repeats) -> RunIntervalStage.COMPLETE
                    next.recovering -> RunIntervalStage.RECOVERY
                    else -> RunIntervalStage.RUN
                }
                RunIntervalProgress(stage, next.index, next.number.coerceAtMost(plan.repeats),
                    (next.index + 1) / 2, next.index / 2, 0, if (next.recovering) 90_000L else 0)
            }
        } ?: intervalCueTracker.observe(run, live, repository.checkpointedIntervalMillis(run.id))
        val reminder = if (live && run.id == recordingRunId) reminders.observe(run,distancePlan,boundary,
            journal.fuel("water",run.id),journal.fuel("food",run.id)) else null
        val turn = if (live && run.id == recordingRunId) turns.observe(run,turnRoute) else null
        val working = live && run.id==recordingRunId && coach.working &&
            run.interval?.let { it.progress(run.activeDurationMillis).stage == RunIntervalStage.RUN } != false &&
            distancePlan?.let { !boundary.recovering && !boundary.done(it.repeats) &&
                (!it.bookends || boundary.millis > 0L) } != false
        val warning = paceGuard.check(coach.config,run,working,System.currentTimeMillis())
        if (warning == null && mixed == null && turn == null && lap == null && reminder == null && (interval == null || (!voice && !intervalVibration))) return
        val interruptionFilter = runCatching {
            getSystemService(NotificationManager::class.java)?.currentInterruptionFilter
        }.getOrNull()
        if (interruptionFilter == NotificationManager.INTERRUPTION_FILTER_NONE ||
            interruptionFilter == NotificationManager.INTERRUPTION_FILTER_ALARMS) return
        val now = SystemClock.elapsedRealtime()
        if ((interval != null && intervalVibration) || ((turn != null || mixed != null || warning != null || reminder != null) && lapVibration)) {
            deliverLapVibration(turn?.takeIf { lapVibration })
            lastIntervalVibrationAt = now
        } else if (lap?.vibrate == true &&
            lastIntervalVibrationAt?.let { now - it in 0..1_000 } != true) {
            deliverLapVibration()
        }

        if (voice) {
            val stageMessage = interval?.let {
                when (it.stage) {
                    RunIntervalStage.RUN -> "${it.repeat}번째 달리기를 시작해요."
                    RunIntervalStage.RECOVERY -> "${it.repeat}번째 회복을 시작해요."
                    RunIntervalStage.COMPLETE -> if (distancePlan?.bookends == true) "5분 동안 천천히 정리 운동을 해요." else "인터벌 훈련을 마쳤어요."
                }
            }
            val speech = listOfNotNull(turn?.speech?.takeIf { coach.speakTurn }, mixed, stageMessage, reminder, warning, lap?.speech).joinToString(" ")
            if (speech.isNotEmpty()) {
                if (turn == null && lapSpeech?.utteranceId?.startsWith("turn:")==true) {
                    afterTurnSpeech = listOfNotNull(afterTurnSpeech,speech).joinToString(" ")
                    return
                }
                val key = if (turn != null) "turn:cue" else if (interval != null || reminder != null) "interval:guidance" else "lap:${lap?.kilometer}"
                deliverLapSpeech(key,speech)
            }
        }
    }

    private fun deliverLapSpeech(cueKey: String, text: String) {
        val engine = tts?.takeIf { ttsReady } ?: return
        stopLapSpeech()
        val utteranceId = "$cueKey:${SystemClock.elapsedRealtimeNanos()}"
        try {
            val audio = audioManager ?: return
            if (audio.ringerMode == AudioManager.RINGER_MODE_SILENT || audio.isStreamMute(AudioManager.STREAM_MUSIC) || audio.getStreamVolume(AudioManager.STREAM_MUSIC) == 0) return
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(lapSpeechAttributes)
                .setOnAudioFocusChangeListener({ change ->
                    if (change < 0 && lapSpeech?.utteranceId == utteranceId) stopLapSpeech()
                }, mainHandler)
                .build()
            if (audio.requestAudioFocus(request) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return
            lapSpeech = LapSpeech(utteranceId, request)
            if (engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId) != TextToSpeech.SUCCESS) {
                stopLapSpeech(stopEngine = false)
                return
            }
            lapSpeechTimeout = scope.launch {
                delay(LAP_SPEECH_TIMEOUT_MILLIS)
                if (lapSpeech?.utteranceId == utteranceId) stopLapSpeech()
            }
        } catch (_: RuntimeException) { stopLapSpeech() }
    }

    private fun stopLapSpeech(stopEngine: Boolean = true) {
        val speech = lapSpeech ?: return
        lapSpeech = null
        afterTurnSpeech = null
        lapSpeechTimeout?.cancel()
        lapSpeechTimeout = null
        if (stopEngine) runCatching { tts?.stop() }
        runCatching { audioManager?.abandonAudioFocusRequest(speech.focus) }
    }

    @Suppress("DEPRECATION")
    private fun deliverLapVibration(turn: TurnCue? = null) {
        runCatching {
            val audio = audioManager ?: return
            if (audio.ringerMode == AudioManager.RINGER_MODE_SILENT) return
            val vibrator = lapVibrator?.takeIf { it.hasVibrator() } ?: return
            val effect = when {
                turn?.main == true -> VibrationEffect.createWaveform(longArrayOf(0,360,180,360),-1)
                turn != null -> VibrationEffect.createOneShot(120L,VibrationEffect.DEFAULT_AMPLITUDE)
                else -> VibrationEffect.createOneShot(LAP_VIBRATION_MILLIS, VibrationEffect.DEFAULT_AMPLITUDE)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                vibrator.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_NOTIFICATION))
            } else {
                val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build()
                vibrator.vibrate(effect, attributes)
            }
            lapVibrationEnd = SystemClock.elapsedRealtime() + (if (turn?.main == true) 900L else LAP_VIBRATION_MILLIS)
        }
    }

    private fun stopLapVibration() {
        val end = lapVibrationEnd
        lapVibrationEnd = 0L
        if (end > SystemClock.elapsedRealtime()) runCatching { lapVibrator?.cancel() }
    }

    private fun pilotClient(): PilotClient? {
        if (preferences.getString("communityBackend", BuildConfig.COMMUNITY_BACKEND) != "http") return null
        val token = SecureSession(this).read()
        if (token.isBlank()) return null
        return PilotClient(preferences.getString("apiUrl", BuildConfig.PILOT_API_URL)!!, token)
    }
    private suspend fun revokePresence() {
        try { pilotClient()?.request("DELETE", "/v1/presence") }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { /* Optional pilot presence cannot invalidate local recording. */ }
    }
    private fun startPresence() {
        presenceJob?.cancel()
        presenceJob = scope.launch {
            var sharing = false
            while (isActive) {
                val state = repository.active.value
                val point = state.points.lastOrNull()
                val enabled = preferences.getString("communityBackend", BuildConfig.COMMUNITY_BACKEND) == "http" && !preferences.getBoolean("communityGuest", false) && preferences.getBoolean("publicLocation", false) && state.phase == RunPhase.RUNNING && point != null && point.accuracyMeters <= 30 && System.currentTimeMillis() - point.recordedAtMillis in 0..30_000
                if (enabled) {
                    // The location recorder remains independent of every network failure.
                    try {
                        pilotClient()?.let { client ->
                            client.request("POST", "/v1/runs", JSONObject().put("id", state.id).put("started_at_ms", state.startedAtMillis))
                            client.request("PUT", "/v1/presence", JSONObject().put("run_id", state.id).put("scope_type", "pilot").put("exact_opt_in", true).put("latitude", point!!.latitude).put("longitude", point.longitude))
                            sharing = true
                        }
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { /* The next bounded presence attempt may recover. */ }
                } else if (sharing) { revokePresence(); sharing = false }
                delay(15_000)
            }
        }
    }
    @Suppress("MissingPermission")
    private fun startLocation() {
        try {
            if (LocationManager.GPS_PROVIDER in manager.allProviders) {
                manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, this, Looper.getMainLooper())
                locationSubscribed = true
                if (!manager.isProviderEnabled(LocationManager.GPS_PROVIDER)) repository.gpsStatus("기기의 GPS를 켜 주세요.")
            } else repository.gpsStatus("이 기기에서 GPS를 사용할 수 없어요.")
            if (LocationManager.NETWORK_PROVIDER in manager.allProviders) {
                manager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 3000L, 0f, this, Looper.getMainLooper())
                locationSubscribed = true
            }
        } catch (_: SecurityException) { repository.gpsStatus("위치 권한이 해제됐어요.") }
    }

    override fun onLocationChanged(location: Location) {
        scope.launch {
            recorderOperation {
                val now = SystemClock.elapsedRealtime()
                val run = repository.active.value
                val fresh = now - location.elapsedRealtimeNanos / 1_000_000 in 0..5_000 && location.time >= run.startedAtMillis
                if (fresh && location.provider == LocationManager.GPS_PROVIDER && location.hasAccuracy() &&
                    location.accuracy in 0f..30f) lastGnssAt = now
                if (location.provider == LocationManager.NETWORK_PROVIDER && now-lastGnssAt in 0..3000) return@recorderOperation
                if (run.interval == null && distancePlan == null && !coach.config.custom) applyAutoPause(autoPause.onLocation(now, preferences.getBoolean("autoPause", false), run.phase, run.pauseReason,
                    location.speed.takeIf { fresh && location.hasSpeed() }, location.accuracy.takeIf { fresh && location.hasAccuracy() }))
                repository.location(location)
            }
            syncResources(); updateNotification()
        }
    }

    private suspend fun applyAutoPause(decision: AutoPauseController.Decision) {
        if (repository.persistence.value.finishing || repository.persistence.value.issue == RunPersistenceIssue.CHECKPOINT) {
            autoPause.reset(); return
        }
        when (decision) {
            AutoPauseController.Decision.PAUSE -> repository.pause(PauseReason.AUTOMATIC, expectedRunId = recordingRunId)
            AutoPauseController.Decision.RESUME -> repository.resume(expectedRunId = recordingRunId)
            AutoPauseController.Decision.NONE -> return
        }
        syncResources(); updateNotification(true)
    }

    override fun onProviderDisabled(provider: String) {
        if (provider == LocationManager.GPS_PROVIDER) {
            autoPause.reset()
            scope.launch { recorderOperation { repository.interruptLocation("GPS 꺼짐 · 기존 기록은 보존돼요.") }; updateNotification(true) }
        }
    }
    override fun onProviderEnabled(provider: String) {
        if (provider == LocationManager.GPS_PROVIDER) {
            autoPause.reset()
            scope.launch { recorderOperation { repository.interruptLocation("GPS 신호 기다리는 중") }; updateNotification(true) }
        }
    }

    private fun notification(): Notification = RunNotifications.build(this, repository.active.value, repository.persistence.value)
    private fun updateNotification(force: Boolean = false) {
        (application as com.runmoni.app.RunmoniApplication).runnerSharing.observe(repository.active.value,
            live = foreground && !destroyed && recordingRunId == repository.active.value.id && recordingRunId != null, ownerRunId = recordingRunId)
        if (!foreground || destroyed) return
        com.runmoni.app.widget.RunWidgetPublisher.publish(this, repository.active.value, repository.persistence.value,
            live = recordingRunId == repository.active.value.id && recordingRunId != null)
        val now = SystemClock.elapsedRealtime()
        if (!force && now - lastNotificationAt < 1000) return
        try { getSystemService(NotificationManager::class.java).notify(RunNotifications.ID, notification()); lastNotificationAt = now }
        catch (_: SecurityException) { /* Notification permission is separate from local recording. */ }
    }

    private suspend fun recorderOperation(issue: RunPersistenceIssue = RunPersistenceIssue.CHECKPOINT, block: suspend () -> Unit) {
        try { block() }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { repository.reportOperationFailure(issue) }
    }
    private fun stopLocation() {
        try { manager.removeUpdates(this) } catch (_: RuntimeException) { /* Cleanup must not prevent a durable finish. */ }
        locationSubscribed = false
    }
    private fun releaseWakeLock() {
        try { if (wakeLock?.isHeld == true) wakeLock?.release() } catch (_: RuntimeException) { }
        renewWakeAt = 0L
    }
    private fun stopRecordingResources() {
        ticker?.cancel(); ticker = null
        stopLapSpeech(); stopLapVibration()
        stopLocation(); releaseWakeLock()
    }
    private fun stopIdleService() {
        (application as com.runmoni.app.RunmoniApplication).runnerSharing.stopForRun(recordingRunId)
        com.runmoni.app.widget.RunWidgetPublisher.stopped(this, recordingRunId)
        stopRecordingResources()
        if (foreground) stopForeground(STOP_FOREGROUND_REMOVE)
        foreground = false
        recordingRunId = null
        getSystemService(NotificationManager::class.java).cancel(RunNotifications.ID)
        stopSelf()
    }
    private fun stopIfFinished() {
        if (repository.active.value.phase in setOf(RunPhase.IDLE, RunPhase.RECOVERY) && !repository.persistence.value.finishing)
            stopIdleService()
        else updateNotification(true)
    }

    override fun onDestroy() {
        val id = recordingRunId
        if (id != null) (application as RunmoniApplication).runnerSharing.observe(repository.active.value, live = false, ownerRunId = id)
        RunWidgetPublisher.stopped(this, id)
        destroyed = true
        foreground = false
        stopRecordingResources(); presenceJob?.cancel(); runCatching { tts?.shutdown() }; commands.close(); scope.cancel()
        if (!id.isNullOrBlank()) repository.recorderStopped(id, SystemClock.elapsedRealtime())
        super.onDestroy()
    }

    override fun dump(fd: FileDescriptor, writer: PrintWriter, args: Array<out String>) {
        val run = repository.active.value
        writer.println("Runmoni recorder phase=${run.phase} foreground=$foreground locationSubscribed=$locationSubscribed wakeLockHeld=${wakeLock?.isHeld == true}")
        writer.println("distanceMeters=${run.distanceMeters} activeDurationMillis=${run.activeDurationMillis} pointCount=${run.points.size} speedMetersPerSecond=${run.currentSpeedMetersPerSecond}")
        writer.println("persistenceIssue=${repository.persistence.value.issue} finishing=${repository.persistence.value.finishing}")
    }

    companion object {
        private const val LAP_SPEECH_TIMEOUT_MILLIS = 10_000L
        private const val LAP_VIBRATION_MILLIS = 180L
        private const val GOAL_KIND = "runmoni.goal.kind"
        private const val GOAL_TARGET = "runmoni.goal.target"
        private const val INTERVAL_RUN = "runmoni.interval.runSeconds"
        private const val INTERVAL_RECOVERY = "runmoni.interval.recoverySeconds"
        private const val INTERVAL_REPEATS = "runmoni.interval.repeats"
        private const val INTERVAL_VIBRATION = "runmoni.interval.vibration"
        private const val PARTY = "runmoni.party"
        private const val TURN = "runmoni.turn"
        private const val LESSON = "runmoni.lesson"
        const val START = "runmoni.START"; const val RECOVER = "runmoni.RECOVER"
        const val PAUSE = "runmoni.PAUSE"; const val RESUME = "runmoni.RESUME"; const val FINISH = "runmoni.FINISH"
        const val RETRY = "runmoni.RETRY"
        private fun readIntervalPlan(intent: Intent?): RunIntervalPlan? = intent?.let {
            RunIntervalPlan.fromStorage(it.getIntExtra(INTERVAL_RUN, 0), it.getIntExtra(INTERVAL_RECOVERY, 0),
                it.getIntExtra(INTERVAL_REPEATS, 0), it.getBooleanExtra(INTERVAL_VIBRATION, false))
        }
        fun command(context: Context, action: String, expectedRunId: String? = null, goal: RunGoal? = null,
            interval: RunIntervalPlan? = null, lesson: OutdoorTraining? = null, turn: String? = null, party:Boolean = false): Boolean {
            val id = expectedRunId ?: (context.applicationContext as RunmoniApplication).runs.active.value.id
            val intent = Intent(context, RunTrackingService::class.java).setAction(action).putExtra(RunNotifications.RUN_ID, id)
            if (action == START && goal != null) intent.putExtra(GOAL_KIND, goal.kind.name).putExtra(GOAL_TARGET, goal.target)
            if (action == START && party) intent.putExtra(PARTY,true)
            if (action == START && !party && turn != null) intent.putExtra(TURN,turn)
            if (action == START && lesson != null) intent.putExtra(LESSON, lesson.encode())
            if (action == START && interval != null) intent.putExtra(INTERVAL_RUN, interval.runSeconds)
                .putExtra(INTERVAL_RECOVERY, interval.recoverySeconds).putExtra(INTERVAL_REPEATS, interval.repeats)
                .putExtra(INTERVAL_VIBRATION, interval.vibration)
            return try {
                if (action == START || action == RECOVER) ContextCompat.startForegroundService(context, intent) else context.startService(intent)
                true
            } catch (_: RuntimeException) { false }
        }
    }
}
