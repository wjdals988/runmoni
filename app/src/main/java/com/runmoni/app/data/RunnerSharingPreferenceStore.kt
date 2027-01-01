package com.runmoni.app.data

import android.content.SharedPreferences
import java.util.concurrent.atomic.AtomicReference

/** A durable, UID-bound choice; it is never evidence of a live public location. */
class RunnerSharingPreferenceStore(private val preferences: SharedPreferences) {
    private class Gate(val suppressed: Boolean, val acceptedUid: String? = null, val single: SingleRun? = null)
    private val gate = AtomicReference(Gate(suppressed = false))
    private val writeLock = Any()
    private data class SingleRun(val uid: String, val id: String)

    // One-shot consent is never persisted. It can bind exactly once and
    // cannot be inherited by another recording, even without a UI collector.
    fun acceptOnce(uid: String, runId: String, adultConfirmed: Boolean): Boolean {
        if (!adultConfirmed || uid.isBlank() || runId.isBlank()) return false
        val operation = Gate(true)
        gate.set(operation)
        return synchronized(writeLock) {
            if (gate.get() !== operation) return@synchronized false
            val saved = try { preferences.edit().remove(KEY_UID).remove(KEY_VERSION).commit() }
                catch (_: Exception) { false }
            saved && gate.compareAndSet(operation, Gate(true, single = SingleRun(uid, runId)))
        }
    }
    fun uidForRun(id: String): String {
        val before = gate.get()
        val once = before.single ?: return preferredUid()
        if (id.isBlank()) return ""
        if (once.id == NEXT_RUN) gate.compareAndSet(before, Gate(true, single = once.copy(id = id)))
        return gate.get().single?.takeIf { it.id == id }?.uid.orEmpty()
    }
    fun updateRun(id: String, running: Boolean) {
        val before = gate.get()
        val once = before.single ?: return
        if (once.id == NEXT_RUN) {
            if (running && id.isNotBlank()) gate.compareAndSet(before, Gate(true, single = once.copy(id = id)))
        } else if (once.id != id) gate.compareAndSet(before, Gate(true))
    }
    fun onceFor(uid: String) = uid.isNotBlank() && gate.get().single?.uid == uid


    fun preferredUid(): String {
        val before = gate.get()
        if (before.suppressed) return ""
        val saved = preferences.getString(KEY_UID, "").orEmpty()
            .takeIf { preferences.getInt(KEY_VERSION, 0) == CONSENT_VERSION }.orEmpty()
        // A read begun before suppression cannot authorize the old choice after
        // it. A newer accepted operation also cannot expose another UID's write.
        return saved.takeIf { gate.get() === before && (before.acceptedUid == null || before.acceptedUid == it) }.orEmpty()
    }

    fun hasChoice() = gate.get().single != null || preferredUid().isNotBlank()

    fun enabledFor(uid: String): Boolean = uid.isNotBlank() && (onceFor(uid) || preferredUid() == uid)

    /** No disk access or writer lock: callers suppress before stopping sharing. */
    fun suppressAutomaticSharing() { gate.set(Gate(suppressed = true)) }

    fun accept(uid: String, adultConfirmed: Boolean): Boolean {
        require(uid.isNotBlank() && adultConfirmed)
        val operation = Gate(suppressed = true)
        gate.set(operation)
        return synchronized(writeLock) {
            if (gate.get() !== operation) return@synchronized false
            val saved = try { preferences.edit().putString(KEY_UID, uid).putInt(KEY_VERSION, CONSENT_VERSION).commit() }
                catch (_: Exception) { false }
            // A delayed ACK must never undo an off/logout/backend suppression.
            saved && gate.compareAndSet(operation, Gate(suppressed = false, acceptedUid = uid))
        }
    }

    fun clear(): Boolean {
        val operation = Gate(suppressed = true)
        gate.set(operation)
        return synchronized(writeLock) {
            if (gate.get() !== operation) return@synchronized false
            // commit can fail after updating the in-memory map. The memory gate
            // remains suppressed until a new explicit choice is acknowledged.
            try { preferences.edit().remove(KEY_UID).remove(KEY_VERSION).commit() }
                catch (_: Exception) { false }
        }
    }

    companion object {
        const val NEXT_RUN = "next-running-session"
        private const val KEY_UID = "runnerSharingPreferredUidV1"
        private const val KEY_VERSION = "runnerSharingConsentVersion"
        private const val CONSENT_VERSION = 1
    }
}
