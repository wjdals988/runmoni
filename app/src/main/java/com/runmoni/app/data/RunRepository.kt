package com.runmoni.app.data

import androidx.room.withTransaction
import android.content.Context
import android.location.Location
import android.os.SystemClock
import com.runmoni.app.domain.*
import com.runmoni.app.widget.RunWidgetPublisher
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import kotlin.math.floor

class RunRepository internal constructor(
    val database: RunDatabase,
    val dao: RunDao = database.runs(),
    private val credit: (String, Int) -> Unit,
    private val backupOwner: () -> String = { "" },
    private val completedBackup: () -> Unit = {},
    private val onRecoveryChecked: (ActiveRun, RunPersistenceState) -> Unit = { _, _ -> },
    private val currentBoot: () -> Int? = { null },
    private val indoorCue: () -> Unit = {},
    private val indoorChanged: (IndoorTimer?) -> Unit = {},
    private val finishAvatar: () -> AvatarStyle? = { null },
    private val onRunDeleted: (String) -> Unit = {},
    private val onWidgetHistory: (List<RunRecord>) -> Unit = {},
) {
    constructor(context: Context) : this(localDatabase(context), credit = localCredit(context),
        backupOwner = { (context.applicationContext as? com.runmoni.app.RunmoniApplication)?.cloud?.backupSession()?.uid.orEmpty() },
        completedBackup = {
            val uid = (context.applicationContext as? com.runmoni.app.RunmoniApplication)?.cloud?.backupSession()?.uid
            CloudSummaryBackupWorker.enqueue(context, uid)
        }, onRecoveryChecked = { run, storage -> RunWidgetPublisher.verified(context.applicationContext, run, storage) },
        currentBoot = { android.provider.Settings.Global.getInt(context.contentResolver, android.provider.Settings.Global.BOOT_COUNT, -1) },
        indoorCue = { vibrateIndoorStage(context.applicationContext) },
        indoorChanged = { timer -> RunWidgetPublisher.indoorChanged(context.applicationContext, timer) },
        finishAvatar = { LocalWallet(context).read().avatar },
        onRunDeleted = { id -> RunWidgetPublisher.discardReceipt(context.applicationContext, id) },
        onWidgetHistory = { records -> RunWidgetPublisher.trainingChanged(context.applicationContext, records) })

    val cloudBackups by lazy { CloudBackupRoomLedger(database.cloudBackups()) }

    private val mutex = Mutex()
    private var pendingFinishBackupOwner = ""
    private val checkpoints = RunCheckpointWriter { run, points ->
        if (run.finishedAtMillis > 0 && pendingFinishBackupOwner.isNotBlank())
            dao.saveOwnedCompletion(run, points, pendingFinishBackupOwner)
        else dao.saveCheckpoint(run, points)
    }
    private var engine = RunEngine()
    private var sequence = 0
    private var lastRecordedMillis = 0L
    private var lastGpsSignalElapsedMillis: Long? = null
    private var gpsSignalStale = true
    private var stored: StoredRun? = null
    private var pendingFinish: StoredRun? = null
    private var lastWriteAttemptMillis = 0L
    @Volatile private var intervalCheckpoint: Pair<String, Long>? = null
    private val pendingCredits = linkedMapOf<String, Int>()
    private var creditScanPending = true
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val recorderCleanupLock = Any()
    private var recorderCleanup: Job? = null
    private val initialization = CompletableDeferred<Unit>()
    val indoorTimer = MutableStateFlow<IndoorTimer?>(null)
    val active = MutableStateFlow(ActiveRun())
    private val persistenceState = MutableStateFlow(RunPersistenceState())
    private val historyRetry = Channel<Unit>(Channel.CONFLATED)
    val persistence: StateFlow<RunPersistenceState> = persistenceState.asStateFlow()
    private val routeRevision = MutableStateFlow(0L)
    private val openDetail = MutableStateFlow<String?>(null)
    internal fun focusRecord(id: String?) { openDetail.value = id }

    internal suspend fun hydrate(item: RunRecord): RunRecord {
        if (!item.routePending) return item
        val points = dao.points(item.id).map { it.toDomain() }
        check(points.isNotEmpty())
        return item.copy(points = points, routePending = false)
    }

    // An indexed existence probe replaces the eager point-list query per completed run.
    // Keep only the active detail and the actual matches in memory.
    @OptIn(ExperimentalCoroutinesApi::class)
    val records: StateFlow<List<RunRecord>> = dao.records().distinctUntilChanged().combine(routeRevision) { rows, _ ->
        val routes = dao.routeIds().toHashSet()
        rows.map { row -> recordWithPoints(row, emptyList()).copy(routePending = row.id in routes) }
            .also { runCatching { onWidgetHistory(it) } }
    }.combine(openDetail) { rows, id -> rows to id }.transformLatest { (rows, id) ->
        val summary = id?.let { rows.firstOrNull { it.id == id } }
        persistenceState.update { it.copy(historyUnavailable = false) }
        if (summary == null || !summary.routePending) {
            emit(rows)
        } else {
            val detail = hydrate(summary)
            val selected = rows.map { if (it.id == id) detail else it }
            emit(selected)
            val matches = SameCourseComparison.find(detail, rows, includeBest = true) {
                if (dao.pointCount(it.id) in 18..20000) hydrate(it) else it
            }.mapTo(hashSetOf()) { it.recordId }
            if (matches.isNotEmpty()) emit(selected.map { if (it.id in matches) hydrate(it) else it })
        }
    }.retryWhen { failure, _ ->
        if (failure is CancellationException) throw failure
        persistenceState.update { it.copy(historyUnavailable = true) }
        withTimeoutOrNull(WRITE_RETRY_MILLIS) { historyRetry.receive() }
        true
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())
    val lastFinished = MutableStateFlow<RunRecord?>(null)

    internal fun checkpointedIntervalMillis(runId: String): Long? =
        intervalCheckpoint?.takeIf { it.first == runId }?.second

    init { scope.launch {
        try {
            mutex.withLock {
                if (loadRecovery()) retryCredits()
            }
        } finally { initialization.complete(Unit) }
    } }

    init {
        scope.launch {
            indoorTimer.collectLatest { timer ->
                if (timer?.since == null) return@collectLatest
                while (isActive) {
                    delay(15_000)
                    try {
                        checkpointIndoor(timer, SystemClock.elapsedRealtime())
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) { /* Retry next tick. Keep the live clock running. */ }
                }
            }
        }
    }

    // One timer collector for the whole process. Wait only for the next edge;
    // a delayed wake, recovery, pause or tab switch must never queue old cues.
    init {
        scope.launch {
            indoorTimer.collectLatest { timer ->
                val plan = timer?.interval ?: return@collectLatest
                if (timer.since == null || !plan.vibration) return@collectLatest
                fun stage() = plan.progress(timer.active(SystemClock.elapsedRealtime(), timer.boot))
                var previous = stage()
                while (isActive && previous.stage != RunIntervalStage.COMPLETE) {
                    delay(previous.stageRemainingMillis.coerceAtLeast(1))
                    previous = mutex.withLock {
                        val next = stage()
                        if (indoorTimer.value == timer && next.index == previous.index + 1 &&
                            next.stageElapsedMillis <= 1_500) runCatching { indoorCue() }
                        next
                    }
                }
            }
        }
    }

    // For unfinished indoor records only, elapsedDurationMillis holds a fallback active
    // time. Keep the monotonic origin untouched so a checkpoint cannot stale a UI command.
    internal suspend fun checkpointIndoor(timer: IndoorTimer, elapsed: Long): Unit = mutex.withLock {
        if (timer.since == null || indoorTimer.value != timer) return@withLock
        val current = dao.unfinished() ?: return@withLock
        if (current.indoorSource != null && current.timer() == timer) {
            val activeMillis = timer.active(elapsed, timer.boot)
            if (activeMillis > current.elapsedDurationMillis)
                dao.save(current.copy(elapsedDurationMillis = activeMillis))
        }
    }

    private fun publishIndoor(timer: IndoorTimer?) {
        indoorTimer.value = timer
        runCatching { indoorChanged(timer) }
    }

    private suspend fun loadRecovery(): Boolean {
        persistenceState.update { it.copy(saving = true) }
        return try {
            val unfinished = dao.unfinished()
            val indoor = unfinished?.takeIf { it.indoorSource != null }
            val recovered = if (indoor?.indoorSince != null && currentBoot()?.let { it != indoor.indoorBoot } == true) {
                val paused = indoor.copy(indoorSince = null,
                    activeDurationMillis = maxOf(indoor.activeDurationMillis, indoor.elapsedDurationMillis))
                dao.save(paused)
                paused
            } else indoor
            publishIndoor(recovered?.timer())
            val row = unfinished?.takeIf { it.indoorSource == null }
            val points = row?.let { dao.points(it.id).map { point -> point.toDomain() } }.orEmpty()
            stored = row?.copy(interrupted = true)
            if (row != null) active.value = ActiveRun(row.id, RunPhase.RECOVERY, row.startedAtMillis,
                row.distanceMeters, row.activeDurationMillis, row.elapsedDurationMillis, points = points,
                gpsStatus = "이전 기록 복구 가능 · 공백 구간 제외", goal = row.runGoal(),
                lastCompletedSplit = parseSplits(row.splitsJson).lastOrNull(), interval = row.runInterval())
            persistenceState.update { it.copy(initialized = true, saving = false, issue = null) }
            runCatching { onRecoveryChecked(active.value, persistenceState.value) }
            true
        } catch (cancelled: CancellationException) {
            persistenceState.update { it.copy(saving = false, initialized = false, issue = RunPersistenceIssue.RECOVERY) }
            throw cancelled
        }
        catch (_: Exception) {
            persistenceState.update { it.copy(initialized = false, saving = false, issue = RunPersistenceIssue.RECOVERY) }
            runCatching { onRecoveryChecked(active.value, persistenceState.value) }
            false
        }
    }

    private fun StoredRun.timer() = IndoorTimer(id, startedAtMillis, activeDurationMillis, indoorSince,
        indoorBoot ?: -1, runGoal(), runInterval())

    internal suspend fun readyIndoorTimer(): IndoorTimer? { initialization.await(); return indoorTimer.value }
    internal suspend fun widgetRecords(): List<RunRecord> {
        initialization.await()
        return dao.records().first().map { row -> recordWithPoints(row, emptyList()) }
    }
    suspend fun indoor(command: IndoorCommand, boot: Int): Boolean {
        initialization.await()
        return mutex.withLock {
            if (!persistenceState.value.initialized || pendingFinish != null || active.value.phase != RunPhase.IDLE)
                return@withLock false
            val current = dao.unfinished()
            if (current != null && current.indoorSource == null) return@withLock false
            val now = android.os.SystemClock.elapsedRealtime()
            val wall = System.currentTimeMillis()
            val next = when (command) {
                is IndoorCommand.Correct -> {
                    if (current != null) return@withLock false
                    val previous = dao.get(command.id) ?: return@withLock false
                    if (previous.hiddenBy != null) return@withLock false
                    previous.corrected(command, wall) ?: return@withLock false
                }
                is IndoorCommand.Start -> {
                    if (current != null || command.goal?.distanceBased == true) return@withLock false
                    val interval = command.interval
                    StoredRun(UUID.randomUUID().toString(), wall, indoorSource = IndoorSource.TIMER.name,
                        indoorSince = now, indoorBoot = boot, goalKind = command.goal?.kind?.name,
                        goalTarget = command.goal?.target ?: 0, intervalRunSeconds = interval?.runSeconds ?: 0,
                        intervalRecoverySeconds = interval?.recoverySeconds ?: 0, intervalRepeats = interval?.repeats ?: 0,
                        intervalVibration = interval?.vibration ?: false)
                }
                is IndoorCommand.Toggle -> {
                    if (current?.timer() != command.timer) return@withLock false
                    current.copy(activeDurationMillis = command.timer.active(now, boot),
                        indoorSince = if (current.indoorSince == null) now else null, indoorBoot = boot)
                }
                is IndoorCommand.Discard -> {
                    if (current?.timer() != command.timer) return@withLock false
                    dao.delete(current.id)
                    publishIndoor(null)
                    return@withLock true
                }
                is IndoorCommand.Save -> {
                    if (current?.timer() != command.timer || !command.valid() || command.finished > wall + 1000 ||
                        command.id.isBlank() || (current == null && dao.get(command.id) != null)) return@withLock false
                    val start = minOf(current?.startedAtMillis ?: command.finished, command.finished - command.millis)
                    val metrics = command.metrics
                    (current ?: StoredRun(command.id, start)).copy(startedAtMillis = start, finishedAtMillis = command.finished,
                        activeDurationMillis = command.millis, elapsedDurationMillis = command.finished - start,
                        finishLook = captureLook(), distanceMeters = command.meters, indoorSource = metrics.source.name, indoorSince = null,
                        indoorBoot = null, calories = metrics.calories, heartRate = metrics.heartRate, incline = metrics.incline)
                }
            }
            // No GPS origin, cloud backup ledger, community sync or mileage for self-reported runs.
            if (command is IndoorCommand.Save || command is IndoorCommand.Correct) {
                val decision = if (command is IndoorCommand.Save) command.decision else (command as IndoorCommand.Correct).decision
                val ok = database.withTransaction {
                    val matches = dao.records().first().filter { it.watchSource != null &&
                        sessionsOverlap(next.startedAtMillis, next.finishedAtMillis, it.startedAtMillis, it.finishedAtMillis) }
                    storeWithDecision(next, matches, decision)
                }
                if (!ok) return@withLock false
            } else dao.save(next)
            publishIndoor(next.takeIf { it.finishedAtMillis == 0L }?.timer())
            true
        }
    }

    suspend fun begin(recover: Boolean = false, goal: RunGoal? = null, interval: RunIntervalPlan? = null) {
        awaitRecorderCleanup()
        initialization.await()
        mutex.withLock {
            check(persistenceState.value.initialized) { "기기 기록을 다시 확인한 뒤 시작해 주세요." }
            check(pendingFinish == null) { "종료 기록을 먼저 저장해 주세요." }
            if (active.value.phase == RunPhase.RUNNING || active.value.phase == RunPhase.PAUSED) return@withLock
            if (recover && stored != null && active.value.phase == RunPhase.RECOVERY && !checkpoint(force = true)) {
                active.update { it.copy(phase = RunPhase.RECOVERY, pauseReason = null, accuracyMeters = null,
                    currentPaceSecondsPerKm = null, currentSpeedMetersPerSecond = null) }
                throw IllegalStateException("기기 기록을 먼저 저장한 뒤 이어서 달려 주세요.")
            }
            val unfinished = try { dao.unfinished() }
            catch (cancelled: CancellationException) {
                persistenceState.update { it.copy(initialized = false, saving = false, issue = RunPersistenceIssue.RECOVERY) }
                throw cancelled
            }
            catch (failure: Exception) {
                persistenceState.update { it.copy(initialized = false, saving = false, issue = RunPersistenceIssue.RECOVERY) }
                throw IllegalStateException("기기 기록을 다시 확인한 뒤 시작해 주세요.", failure)
            }
            check(unfinished?.indoorSource == null) { "실내 러닝을 먼저 마쳐 주세요." }
            if (!recover && unfinished != null) throw IllegalStateException("이전 기록을 복구하거나 종료한 뒤 시작해 주세요.")
            if (recover && unfinished == null) throw IllegalStateException("복구할 러닝 기록이 없어요. 새 러닝을 시작해 주세요.")
            val previous = unfinished.takeIf { recover }
            engine = RunEngine()
            val row = previous?.copy(interrupted = true) ?: StoredRun(UUID.randomUUID().toString(),
                System.currentTimeMillis(), timingEvidence = "continuous", goalKind = goal?.kind?.name, goalTarget = goal?.target ?: 0,
                intervalRunSeconds = interval?.runSeconds ?: 0, intervalRecoverySeconds = interval?.recoverySeconds ?: 0,
                intervalRepeats = interval?.repeats ?: 0, intervalVibration = interval?.vibration == true)
            if (previous != null) engine.restore(row.distanceMeters, row.activeDurationMillis, row.segment,
                parseSplits(row.splitsJson), parseLapAnchors(row.lapAnchorsJson))
            val restored = try { if (previous != null) dao.points(row.id).map { it.toDomain() } else emptyList() }
            catch (cancelled: CancellationException) {
                persistenceState.update { it.copy(initialized = false, saving = false, issue = RunPersistenceIssue.RECOVERY) }
                throw cancelled
            }
            catch (failure: Exception) {
                persistenceState.update { it.copy(initialized = false, saving = false, issue = RunPersistenceIssue.RECOVERY) }
                throw IllegalStateException("기기 기록을 다시 확인한 뒤 시작해 주세요.", failure)
            }
            try { if (previous == null) dao.createLocal(row, runCatching { backupOwner() }.getOrDefault("")) else dao.save(row) }
            catch (cancelled: CancellationException) {
                persistenceState.update { it.copy(initialized = false, saving = false, issue = RunPersistenceIssue.RECOVERY) }
                throw cancelled
            }
            catch (failure: Exception) {
                // A commit may have succeeded before an acknowledgement failed. Reload before
                // creating another id so that an existing unfinished row becomes recoverable.
                persistenceState.update { it.copy(initialized = false, issue = RunPersistenceIssue.RECOVERY, saving = false) }
                throw IllegalStateException("러닝을 시작하지 못했어요. 기기 저장 공간을 확인한 뒤 다시 시도해 주세요.", failure)
            }
            stored = row
            sequence = (restored.maxOfOrNull { it.sequence } ?: -1) + 1
            lastRecordedMillis = restored.lastOrNull()?.recordedAtMillis ?: 0
            lastGpsSignalElapsedMillis = null
            gpsSignalStale = true
            savedCheckpoint()
            engine.tick(SystemClock.elapsedRealtime(), true)
            active.value = ActiveRun(row.id, RunPhase.RUNNING, row.startedAtMillis, row.distanceMeters,
                row.activeDurationMillis, System.currentTimeMillis() - row.startedAtMillis, points = restored,
                gpsStatus = "GPS 신호 기다리는 중", goal = row.runGoal(), lastCompletedSplit = engine.splits.lastOrNull(),
                interval = row.runInterval())
        }
    }

    suspend fun tick() = mutex.withLock {
        if (pendingFinish != null) return@withLock
        if (active.value.phase !in setOf(RunPhase.RUNNING, RunPhase.PAUSED)) return@withLock
        engine.tick(SystemClock.elapsedRealtime(), active.value.phase == RunPhase.RUNNING)
        if (active.value.phase == RunPhase.RUNNING && !gpsSignalStale && GpsSignalFreshness.isStale(lastGpsSignalElapsedMillis, SystemClock.elapsedRealtime())) {
            engine.breakSegment()
            gpsStatus("GPS 신호 확인 중 · 기존 경로 유지")
        }
        publish()
        checkpoint()
    }

    suspend fun location(location: Location) = mutex.withLock {
        if (active.value.phase != RunPhase.RUNNING) return@withLock
        val time = location.time
        if (time < (stored?.startedAtMillis ?: Long.MAX_VALUE) || time <= lastRecordedMillis || time > System.currentTimeMillis() + 30_000) return@withLock
        val receivedElapsedMillis = SystemClock.elapsedRealtime()
        val measuredElapsedMillis = GpsSignalFreshness.measurementElapsedMillis(location.elapsedRealtimeNanos, time, System.currentTimeMillis(), receivedElapsedMillis)
        if (measuredElapsedMillis == null || GpsSignalFreshness.isStale(measuredElapsedMillis, receivedElapsedMillis)) {
            if (lastGpsSignalElapsedMillis == null || GpsSignalFreshness.isStale(lastGpsSignalElapsedMillis, receivedElapsedMillis)) {
                engine.breakSegment()
                gpsStatus("GPS 신호 확인 중 · 기존 경로 유지")
            }
            return@withLock
        }
        if (!location.hasAccuracy() || !location.accuracy.isFinite() || location.accuracy < 0 ||
            !location.latitude.isFinite() || location.latitude !in -90.0..90.0 ||
            !location.longitude.isFinite() || location.longitude !in -180.0..180.0) {
            engine.breakSegment()
            gpsStatus("위치 정보를 확인하지 못했어요 · 다음 신호를 기다려요")
            return@withLock
        }
        if (!gpsSignalStale && GpsSignalFreshness.isStale(lastGpsSignalElapsedMillis, SystemClock.elapsedRealtime())) engine.breakSegment()
        engine.tick(SystemClock.elapsedRealtime(), true)
        val point = engine.addPoint(TrackPoint(sequence++, location.latitude, location.longitude, location.accuracy, time))
        lastRecordedMillis = time
        lastGpsSignalElapsedMillis = measuredElapsedMillis
        gpsSignalStale = false
        val old = active.value
        val alternative = location.provider != android.location.LocationManager.GPS_PROVIDER
        if (alternative) engine.resetRollingPace()
        val status = when {
            alternative && location.accuracy > 30 -> "대체 위치 부정확 · 거리 계산에서 제외"
            alternative -> "대체 위치 사용 중 · 위성 신호 대기"
            location.accuracy > 30 -> "GPS 정확도 낮음 · 거리 계산에서 제외"
            else -> "GPS 수신 중 · 정확도 ${location.accuracy.toInt()}m"
        }
        active.value = old.copy(points = old.points + point, accuracyMeters = location.accuracy,
            alternativeFix = alternative, gpsStatus = status)
        publish()
        val row = stored ?: return@withLock
        checkpoints.enqueue(StoredPoint(row.id, point.sequence, point.latitude, point.longitude, point.accuracyMeters, point.recordedAtMillis, point.segment))
        checkpoint()
    }

    suspend fun pause(reason: PauseReason = PauseReason.MANUAL, expectedRunId: String? = null) {
        awaitRecorderCleanup()
        mutex.withLock {
            if (expectedRunId != null && active.value.id != expectedRunId) return@withLock
            if (active.value.phase == RunPhase.PAUSED && reason == PauseReason.MANUAL) {
                active.update { it.copy(pauseReason = reason) }
            }
            if (active.value.phase != RunPhase.RUNNING) return@withLock
            engine.tick(SystemClock.elapsedRealtime(), true)
            engine.breakSegment()
            stored = stored?.copy(timingEvidence = "paused")
            publish(active.value.copy(phase = RunPhase.PAUSED, pauseReason = reason))
            checkpoint()
        }
    }
    suspend fun resume(expectedRunId: String? = null) {
        awaitRecorderCleanup()
        mutex.withLock {
            if (expectedRunId != null && active.value.id != expectedRunId) return@withLock
            if (active.value.phase != RunPhase.PAUSED) return@withLock
            if (pendingFinish != null || !checkpoint(force = true)) return@withLock
            engine.tick(SystemClock.elapsedRealtime(), false)
            engine.breakSegment()
            lastGpsSignalElapsedMillis = null
            gpsSignalStale = true
            active.value = active.value.copy(phase = RunPhase.RUNNING, pauseReason = null, accuracyMeters = null, alternativeFix = false, gpsStatus = "GPS 재수신 중", currentSpeedMetersPerSecond = null)
            publish()
        }
    }
    suspend fun finish(expectedRunId: String? = null, onCommitted: ((String) -> Unit)? = null) {
        awaitRecorderCleanup()
        mutex.withLock {
            if (expectedRunId != null && active.value.id != expectedRunId) return@withLock
            if (!persistenceState.value.initialized) return@withLock
            if (pendingFinish != null) { finishPending(onCommitted); return@withLock }
            val row = stored ?: return@withLock
            if (active.value.phase != RunPhase.RECOVERY) {
                engine.tick(SystemClock.elapsedRealtime(), active.value.phase == RunPhase.RUNNING)
                publish()
            }
            val final = (stored ?: row).copy(finishLook = captureLook(), finishedAtMillis = System.currentTimeMillis(), mileage = floor((stored ?: row).distanceMeters / 10).toInt())
            // Freeze time, route and reward on the first finish attempt. A retry must not add time.
            pendingFinish = final
            pendingFinishBackupOwner = runCatching { backupOwner() }.getOrDefault("")
            active.value = active.value.copy(phase = RunPhase.PAUSED, pauseReason = null, currentPaceSecondsPerKm = null, currentSpeedMetersPerSecond = null)
            persistenceState.update { it.copy(finishing = true) }
            finishPending(onCommitted)
        }
    }

    private suspend fun finishPending(onCommitted: ((String) -> Unit)?) {
        val final = pendingFinish ?: return
        persistenceState.update { it.copy(saving = true, finishing = true) }
        try {
            checkpoints.save(final)
        } catch (cancelled: CancellationException) {
            persistenceState.update { it.copy(issue = RunPersistenceIssue.FINISH, saving = false, unsavedPointCount = checkpoints.unsavedPointCount) }
            throw cancelled
        }
        catch (_: Exception) {
            persistenceState.update { it.copy(issue = RunPersistenceIssue.FINISH, saving = false, unsavedPointCount = checkpoints.unsavedPointCount) }
            return
        }
        val finishedPoints = active.value.points
        pendingCredits[final.id] = final.mileage
        pendingFinish = null
        pendingFinishBackupOwner = ""
        stored = null
        active.value = ActiveRun()
        savedCheckpoint()
        persistenceState.update { it.copy(finishing = false) }
        if (onCommitted != null) withContext(NonCancellable + Dispatchers.IO) { runCatching { onCommitted(final.id) } }
        // Room completion is durable before any cloud job is requested. A scheduler
        // failure cannot prevent recording, wallet credit or the periodic repair scan.
        runCatching { completedBackup() }
        try { retryCredits() }
        finally { lastFinished.value = recordWithPoints(final, finishedPoints) }
    }

    /** Retry only the unfinished local operation; cloud backup has its own durable worker. */
    suspend fun retryPersistence(expectedRunId: String? = null, onCommitted: ((String) -> Unit)? = null) {
        awaitRecorderCleanup()
        initialization.await()
        mutex.withLock {
            if (expectedRunId != null && active.value.id != expectedRunId) return@withLock
            if (persistenceState.value.historyUnavailable) historyRetry.trySend(Unit)
            if (!persistenceState.value.initialized && !loadRecovery()) return@withLock
            if (pendingFinish != null) { finishPending(onCommitted); return@withLock }
            if (stored != null && !checkpoint(force = true)) return@withLock
            retryCredits()
        }
    }

    /** Preserve this process's queued points when its recording service unexpectedly stops. */
    fun recorderStopped(expectedRunId: String, stoppedElapsedMillis: Long): Job = synchronized(recorderCleanupLock) {
        val previous = recorderCleanup
        scope.launch(start = CoroutineStart.LAZY) {
            previous?.join()
            initialization.await()
            mutex.withLock {
                if (active.value.id != expectedRunId || pendingFinish != null ||
                    active.value.phase !in setOf(RunPhase.RUNNING, RunPhase.PAUSED)) return@withLock
                engine.tick(stoppedElapsedMillis, active.value.phase == RunPhase.RUNNING)
                stored = stored?.copy(interrupted = true)
                publish()
                checkpoint(force = true)
                gpsStatus("러닝 기록이 중단됐어요 · 공백 구간을 제외하고 이어갈 수 있어요")
                active.update { it.copy(phase = RunPhase.RECOVERY, pauseReason = null,
                    currentPaceSecondsPerKm = null, currentSpeedMetersPerSecond = null) }
            }
        }.also { cleanup -> recorderCleanup = cleanup; cleanup.start() }
    }

    private suspend fun awaitRecorderCleanup() {
        while (true) {
            val cleanup = synchronized(recorderCleanupLock) { recorderCleanup } ?: return
            cleanup.join()
            if (synchronized(recorderCleanupLock) { recorderCleanup === cleanup }) return
        }
    }

    private suspend fun checkpoint(force: Boolean = false): Boolean {
        val row = stored ?: return true
        val now = SystemClock.elapsedRealtime()
        if (!force && persistenceState.value.issue == RunPersistenceIssue.CHECKPOINT && now - lastWriteAttemptMillis < WRITE_RETRY_MILLIS) return false
        lastWriteAttemptMillis = now
        persistenceState.update { it.copy(saving = true, unsavedPointCount = checkpoints.unsavedPointCount) }
        return try {
            checkpoints.save(row)
            savedCheckpoint()
            true
        } catch (cancelled: CancellationException) {
            checkpointFailed()
            throw cancelled
        }
        catch (_: Exception) {
            checkpointFailed()
            false
        }
    }

    private fun checkpointFailed() {
        engine.breakSegment()
        active.value = active.value.copy(phase = RunPhase.PAUSED, pauseReason = null, currentPaceSecondsPerKm = null, currentSpeedMetersPerSecond = null)
        publish()
        persistenceState.update { it.copy(issue = RunPersistenceIssue.CHECKPOINT, saving = false, unsavedPointCount = checkpoints.unsavedPointCount) }
    }

    /** Last-resort boundary for a recorder operation; never show an exception as GPS status. */
    suspend fun reportOperationFailure(issue: RunPersistenceIssue) = mutex.withLock {
        if (stored != null && pendingFinish == null) checkpointFailed()
        persistenceState.update { it.copy(saving = false, issue = if (pendingFinish != null) RunPersistenceIssue.FINISH else issue,
            finishing = pendingFinish != null, unsavedPointCount = checkpoints.unsavedPointCount) }
    }

    private fun savedCheckpoint() {
        intervalCheckpoint = stored?.takeIf { it.intervalRepeats > 0 }?.let { it.id to it.activeDurationMillis }
        persistenceState.update { it.copy(saving = false, lastSavedAtMillis = System.currentTimeMillis(), unsavedPointCount = checkpoints.unsavedPointCount,
            issue = if (it.creditPending) RunPersistenceIssue.CREDIT else null) }
    }

    private suspend fun retryCredits() {
        persistenceState.update { it.copy(saving = true) }
        try {
            // Replaying the wallet's persistent run-id ledger is safe after process death.
            // A failed credit scan must not stop the unfinished-record recovery above.
            if (creditScanPending) {
                dao.records().first().filter { !it.id.startsWith("restored-") && it.indoorSource == null && it.watchSource == null }.forEach { pendingCredits[it.id] = it.mileage }
                creditScanPending = false
            }
            val entries = pendingCredits.toMap()
            entries.forEach { (id, points) ->
                withContext(Dispatchers.IO) { credit(id, points) }
                pendingCredits.remove(id)
            }
            persistenceState.update { it.copy(saving = false, creditPending = false, pendingCreditRunIds = emptySet(),
                issue = it.issue.takeUnless { issue -> issue == RunPersistenceIssue.CREDIT }) }
        } catch (cancelled: CancellationException) {
            persistenceState.update { it.copy(saving = false, creditPending = true, pendingCreditRunIds = pendingCredits.keys.toSet(),
                issue = it.issue ?: RunPersistenceIssue.CREDIT) }
            throw cancelled
        }
        catch (_: Exception) {
            persistenceState.update { it.copy(saving = false, creditPending = true, pendingCreditRunIds = pendingCredits.keys.toSet(),
                issue = it.issue ?: RunPersistenceIssue.CREDIT) }
        }
    }

    fun gpsStatus(message: String) {
        gpsSignalStale = true
        active.update { it.copy(gpsStatus = message, accuracyMeters = null, alternativeFix = false, currentPaceSecondsPerKm = null, currentSpeedMetersPerSecond = null) }
    }
    suspend fun interruptLocation(message: String) = mutex.withLock {
        if (pendingFinish != null) return@withLock
        if (active.value.phase !in setOf(RunPhase.RUNNING, RunPhase.PAUSED)) return@withLock
        engine.breakSegment()
        gpsStatus(message)
        publish()
    }
    // Import summaries locally. Do not register cloud origins or issue mileage.
    internal suspend fun importWatch(rows: List<WatchWorkout>, decisions: Map<String, OverlapDecision> = emptyMap()): Int = mutex.withLock {
        database.withTransaction {
            check(dao.unfinished() == null)
            rows.count { item ->
                if (!item.valid(System.currentTimeMillis()) || dao.get(item.id) != null) false
                else {
                    val stored = StoredRun(item.id,item.start,item.finish,item.meters ?: 0.0,item.elapsed,item.elapsed,
                        watchSource = "Health Connect", indoorSource = if (item.treadmill) IndoorSource.WATCH.name else null)
                    val matches = dao.records().first().filter { item.overlaps(it.startedAtMillis,it.finishedAtMillis) }
                    storeWithDecision(stored, matches, decisions[item.id])
                }
            }
        }
    }

    // Review and write run in the same transaction. Never collapse a device GPS run
    // carrying points, mileage or a cloud origin. A later undo restores both originals.
    private suspend fun storeWithDecision(next: StoredRun, matches: List<StoredRun>, decision: OverlapDecision?): Boolean {
        if (matches.isEmpty() && decision == null) {
            dao.save(next)
            return true
        }
        if (decision == null) return false
        val peer = matches.firstOrNull { it.id == decision.peer } ?: return false
        if ((matches.size > 1 && decision.choice != OverlapChoice.SEPARATE) ||
            matches.map { it.id }.toSet() - peer.id != decision.additional) return false
        if (!decision.matches(peer.id,peer.startedAtMillis,peer.finishedAtMillis,
                peer.activeDurationMillis,peer.distanceMeters)) return false
        when (decision.choice) {
            OverlapChoice.SEPARATE -> dao.save(next)
            OverlapChoice.KEEP_EXISTING -> {
                dao.save(next.copy(hiddenBy = peer.id))
                dao.regroup(next.id, peer.id)
            }
            OverlapChoice.KEEP_INCOMING -> {
                if (peer.indoorSource == null && peer.watchSource == null) return false
                dao.save(next)
                dao.save(peer.copy(hiddenBy = next.id))
                dao.regroup(peer.id, next.id)
            }
        }
        return true
    }

    internal suspend fun separate(id: String) = mutex.withLock { dao.separate(id) }

    suspend fun delete(id: String) = mutex.withLock {
        check(id != active.value.id && id != indoorTimer.value?.id) { "진행 중인 기록은 먼저 종료해 주세요." }
        if (creditScanPending || id in pendingCredits) retryCredits()
        check(!creditScanPending && id !in pendingCredits) { "포인트 적립을 먼저 다시 확인한 뒤 기록을 삭제해 주세요." }
        database.withTransaction {
            dao.separate(id)
            dao.delete(id)
        }
        runCatching { onRunDeleted(id) }
    }
    suspend fun record(id: String): RunRecord? = dao.get(id)?.let { toRecord(it) }
    suspend fun updateReflection(id: String, reflection: RunReflection?): Boolean = mutex.withLock {
        if (id.isBlank()) return@withLock false
        val value = RunReflection.fromInput(reflection?.effort, reflection?.note)
        dao.updateReflection(id, value?.effort?.wireValue, value?.note) == 1
    }
    private fun publish(run: ActiveRun = active.value) {
        val row = stored ?: return
        val elapsed = (System.currentTimeMillis() - row.startedAtMillis).coerceAtLeast(0)
        val liveFix = run.phase == RunPhase.RUNNING && !gpsSignalStale && lastGpsSignalElapsedMillis != null &&
            !GpsSignalFreshness.isStale(lastGpsSignalElapsedMillis, SystemClock.elapsedRealtime())
        stored = row.copy(distanceMeters = engine.distanceMeters, activeDurationMillis = engine.activeDurationMillis,
            elapsedDurationMillis = elapsed, segment = engine.segment,
            timingEvidence = if (engine.segment > 0 && row.timingEvidence == "continuous") "gap" else row.timingEvidence,
            splitsJson = JSONArray().apply {
                engine.splits.forEach { put(JSONObject().put("km", it.kilometer).put("duration", it.durationMillis)) }
            }.toString(),
            lapAnchorsJson = JSONArray().apply {
                engine.lapAnchors.forEach { anchor ->
                    put(JSONObject().put("km", anchor.kilometer).put("from", anchor.beforeSequence)
                        .put("to", anchor.afterSequence).put("fraction", anchor.fraction))
                }
            }.toString())
        val liveSatellite = liveFix && !run.alternativeFix
        active.value = run.copy(distanceMeters = engine.distanceMeters, activeDurationMillis = engine.activeDurationMillis, elapsedDurationMillis = elapsed,
            rollingPaceSeconds = if (liveSatellite) engine.rollingPaceSeconds() else null,
            currentPaceSecondsPerKm = if (liveSatellite) engine.currentPaceSecondsPerKm() else null,
            currentSpeedMetersPerSecond = if (liveSatellite) engine.currentSpeedMetersPerSecond() else null,
            lastCompletedSplit = engine.splits.lastOrNull())
    }
    // Capture once when finishing. Optional artwork metadata must never block saving a workout.
    private fun captureLook(): String? = runCatching {
        finishAvatar()?.let { PilotClient.encodeAvatar(it).put("lookVersion", 1).toString() }
    }.getOrNull()

    private suspend fun toRecord(row: StoredRun) = recordWithPoints(row, dao.points(row.id).map { it.toDomain() })
    private fun recordWithPoints(row: StoredRun, points: List<TrackPoint>) = RunRecord(row.id, row.startedAtMillis,
        row.finishedAtMillis, row.distanceMeters, row.activeDurationMillis, row.elapsedDurationMillis, points,
        parseSplits(row.splitsJson), row.synced, row.interrupted, row.mileage,
        lapAnchors = parseLapAnchors(row.lapAnchorsJson),
        goal = row.runGoal(), interval = row.runInterval(),
        finishLook = row.finishLook?.let { encoded ->
            runCatching { with(PilotClient) {
                JSONObject(encoded).takeIf { it.optInt("lookVersion") == 1 }?.toAvatar()
            } }.getOrNull()
        },
        watchSource = row.watchSource, timingEvidence = row.timingEvidence,
        indoor = row.indoorSource?.let { IndoorMetrics(IndoorSource.valueOf(it), row.calories, row.heartRate, row.incline,
            row.originalIndoorMillis, row.originalIndoorMeters, row.indoorEditedAt) },
        reflection = RunReflection.fromStorage(row.perceivedEffort, row.privateNote))
    private fun StoredRun.runGoal() = RunGoal.fromStorage(goalKind, goalTarget)
    private fun StoredRun.runInterval() =
        RunIntervalPlan.fromStorage(intervalRunSeconds, intervalRecoverySeconds, intervalRepeats, intervalVibration)
    private fun StoredPoint.toDomain() = TrackPoint(sequence, latitude, longitude, accuracyMeters, recordedAtMillis, segment)
    private fun parseSplits(json: String): List<KmSplit> = runCatching { val list = JSONArray(json); (0 until list.length()).map { val item = list.getJSONObject(it); KmSplit(item.getInt("km"), item.getLong("duration")) } }.getOrDefault(emptyList())

    private fun parseLapAnchors(json: String): List<RunLapAnchor> = runCatching {
        val values = JSONArray(json)
        List(values.length()) { index ->
            val anchor = values.getJSONObject(index)
            RunLapAnchor(anchor.getInt("km"), anchor.getInt("from"), anchor.getInt("to"), anchor.getDouble("fraction"))
        }
    }.getOrDefault(emptyList())

    internal suspend fun restoreArchive(context: Context, archive: TransferPreview, expected: Set<String>,
        locations: Boolean, addRoutes: Set<String> = emptySet()): Int = withContext(Dispatchers.IO) {
        initialization.await()
        mutex.withLock {
            check(persistenceState.value.initialized && active.value.phase == RunPhase.IDLE && pendingFinish == null)
            val prefs = TrainingJournal(context).prefs
            val before = prefs.all
            val updates = mutableMapOf<String,Any>()
            var written = false
            fun apply(values: Map<String,*>) = prefs.edit().apply {
                for (key in updates.keys) when (val value = values[key]) {
                    null -> remove(key)
                    is String -> putString(key,value)
                    is Int -> putInt(key,value)
                    is Long -> putLong(key,value)
                }
            }.commit()
            // Finish the paired local writes even if the settings screen is closed during restore.
            withContext(NonCancellable) {
                try {
                    database.withTransaction {
                        check(dao.unfinished() == null)
                        val ids = (dao.records().first().map { it.id } + dao.hiddenIds().first()).toSet()
                        val fresh = archive.fresh(ids)
                        require(expected == fresh.map { it.run.id }.toSet())
                        require(fresh.isNotEmpty() || addRoutes.isNotEmpty())
                        require(addRoutes.isEmpty() || locations && addRoutes.none { it in expected })
                        val supplemental = archive.rows.filter { it.run.id in addRoutes }
                        require(supplemental.size == addRoutes.size)
                        for (item in supplemental) {
                            val local = requireNotNull(dao.get(item.run.id))
                            require(local.id.startsWith("restored-") && local.timingEvidence == "transferred" &&
                                local.watchSource == null && local.indoorSource == null && local.hiddenBy == null &&
                                local.copy(perceivedEffort = null, privateNote = null, lapAnchorsJson = "[]") ==
                                    item.run.copy(lapAnchorsJson = "[]") &&
                                item.points.isNotEmpty() && item.points.all { it.runId == local.id } && dao.pointCount(local.id) == 0)
                            dao.save(local.copy(lapAnchorsJson = item.run.lapAnchorsJson))
                            item.points.chunked(500).forEach { dao.savePoints(it) }
                        }
                        if (fresh.isEmpty()) return@withTransaction 0
                        val pristine = ids.isEmpty() && before.none { (key,_) ->
                            key.startsWith("name.") || key.startsWith("slot.") || key.startsWith("limit.") || key == "defaultShoe"
                        }
                        val shoes = fresh.map { it.shoe }.filter { it > 0 }.distinct().sorted()
                        val mapping = mutableMapOf<Int, Int>()
                        if (pristine) {
                            updates.putAll(archive.journal.filterKeys { it !in before })
                        } else {
                            var latest = prefs.getInt("lastShoe", 3)
                            for (shoe in shoes) {
                                val newId = ++latest
                                require(newId <= 1000)
                                mapping[shoe] = newId
                                updates["lastShoe"] = latest
                                updates["name.$newId"] = archive.journal["name.$shoe"] ?: "이전 러닝화 $shoe"
                                updates["limit.$newId"] = archive.journal["limit.$shoe"] ?: 500
                            }
                        }
                        for (item in fresh) {
                            val id = item.run.id
                            check(dao.get(id) == null)
                            dao.save(if (locations) item.run else item.run.copy(lapAnchorsJson = "[]"))
                            if (locations) item.points.chunked(500).forEach { dao.savePoints(it) }
                            if (item.shoe > 0) updates["shoe.$id"] = mapping[item.shoe] ?: item.shoe
                            if (item.lesson.isNotEmpty()) updates["lesson.$id"] = item.lesson
                            if (item.lessonDay > 0) updates["lessonDay.$id"] = item.lessonDay
                            if (item.steps.isNotEmpty()) {
                                updates["history.$id"] = item.steps
                                updates["rep.$id"] = item.steps.substringAfterLast(';')
                            }
                            if (item.laps.isNotEmpty()) updates["laps.$id"] = item.laps
                        }
                        check(prefs.all == before)
                        written = true
                        check(apply(updates))
                        fresh.size
                    }.also { if (addRoutes.isNotEmpty()) routeRevision.update { it + 1 } }
                } catch (failure: Throwable) {
                      if (written) apply(before)
                      throw failure
                }
            }
        }
    }

    internal fun close() { scope.cancel() }

    companion object {
        private const val WRITE_RETRY_MILLIS = 5_000L
        private fun localDatabase(context: Context) =
            (context.applicationContext as? com.runmoni.app.RunmoniApplication)?.runDatabase ?: RunDatabase.create(context)
        private fun localCredit(context: Context): (String, Int) -> Unit {
            val wallet = LocalWallet(context)
            return { id, points -> wallet.credit(id, points); Unit }
        }
    }
}
