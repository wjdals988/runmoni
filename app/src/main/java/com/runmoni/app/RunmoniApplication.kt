package com.runmoni.app

import android.app.Application
import com.runmoni.app.data.RunRepository
import com.runmoni.app.data.FirebaseCloudAccount
import com.runmoni.app.data.FirebaseCommunityRepository

class RunmoniApplication : Application() {
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        // RemoteViews follows the launcher's system appearance. Refresh only
        // the existing metrics cache; this callback never opens Auth or GPS.
        com.runmoni.app.widget.RunWidgetPublisher.updateWidgets(this)
    }

    val runDatabase by lazy { com.runmoni.app.data.RunDatabase.create(this) }
    val runs by lazy { RunRepository(this) }
    val cloud by lazy { FirebaseCloudAccount(this) }
    val community by lazy { FirebaseCommunityRepository(this) }
    val sharingPreference by lazy { com.runmoni.app.data.RunnerSharingPreferenceStore(getSharedPreferences("runmoni", MODE_PRIVATE)) }
    val runnerPresence by lazy { com.runmoni.app.data.RunnerPresenceRepository(
        firestore = { community.presenceFirestore() }, acceptedUid = { if (getSharedPreferences("runmoni", MODE_PRIVATE).getString("communityBackend", BuildConfig.COMMUNITY_BACKEND) == "firebase") community.uid else "" }) }
    val runnerSharing by lazy { com.runmoni.app.data.RunnerSharingController(runnerPresence,
        acceptedUid = { if (getSharedPreferences("runmoni", MODE_PRIVATE).getString("communityBackend", BuildConfig.COMMUNITY_BACKEND) == "firebase") community.uid else "" }, publicProfile = {
            val name = community.currentNickname() ?: error("프로필 연결을 확인해 주세요")
            name to com.runmoni.app.data.LocalWallet(this).read().avatar
        }, preferredUid = { sharingPreference.uidForRun(runs.active.value.id) }) }
    // Keep the listener alive. Only intentional plan edits trigger a widget refresh.
    private val scheduleListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "turn.rev" || key?.startsWith("lesson.") == true) com.runmoni.app.widget.RunWidgetPublisher.updateWidgets(this)
        if (key?.startsWith("weeklyRepeat.") == true || key == "start" || key == "first" || key == "target" || key?.startsWith("offset.") == true)
            com.runmoni.app.widget.RunWidgetPublisher.trainingChanged(this, runs.records.value)
    }
    override fun onCreate() {
        super.onCreate()
        java.util.concurrent.ForkJoinPool.commonPool().execute {
            com.runmoni.app.sharing.GpxCache.prune(cacheDir)
        }
        // A saved choice is UID-bound; only a new live recorder may publish it.
        getSharedPreferences("runmoni", MODE_PRIVATE).edit().putBoolean("publicLocation", false).apply()
        // A new process has no live recorder. Old widget controls must be stale.
        getSharedPreferences("training_journal", MODE_PRIVATE).registerOnSharedPreferenceChangeListener(scheduleListener)
        com.runmoni.app.widget.RunWidgetPublisher.processStarted(this)
        // WorkManager retains this reconciliation across normal process restarts.
        // No account is created or signed in by scheduling it.
        com.runmoni.app.data.CloudSummaryBackupWorker.schedulePeriodic(this)
    }
}
