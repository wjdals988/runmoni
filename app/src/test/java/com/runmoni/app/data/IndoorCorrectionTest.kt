package com.runmoni.app.data

import com.runmoni.app.domain.IndoorCommand
import org.junit.Assert.*
import org.junit.Test

class IndoorCorrectionTest {
    private val original = StoredRun("session", 2_000_000, 3_900_000, 5_000.0,
        1_800_000, 1_900_000, indoorSource = "TIMER", privateNote = "steady", finishLook = "pace")
    private val edit = IndoorCommand.Correct("session", null, 1_740_000, 4_800.0)

    @Test fun sameIdRestAndPrivateDataSurviveAndFirstValuesStayAvailable() {
        val first = requireNotNull(original.corrected(edit, 5_000_000))
        val second = requireNotNull(first.corrected(edit.copy(expectedEditedAt = 5_000_000, meters = 0.0), 5_500_000))
        assertEquals(original.id, second.id)
        assertEquals("pace", second.finishLook)
        assertEquals("steady", second.privateNote)
        assertEquals(100_000L, second.elapsedDurationMillis - second.activeDurationMillis)
        assertEquals(1_800_000L, second.originalIndoorMillis)
        assertEquals(5_000.0, second.originalIndoorMeters!!, 0.0)
        assertEquals(5_500_000L, second.indoorEditedAt)
        assertNull(first.corrected(edit.copy(meters = 3_000.0), 5_000_010))
    }

    @Test fun invalidStaleOutdoorAndImportedEditsAreRejected() {
        listOf(original.copy(indoorSource = null), original.copy(watchSource = "other"),
            original.copy(finishedAtMillis = 0), original.copy(synced = true), original.copy(id = "another"))
            .forEach { assertNull(it.corrected(edit, 6_000_000)) }
        listOf(edit.copy(meters = Double.NaN), edit.copy(meters = -2.0), edit.copy(millis = 0),
            edit.copy(meters = 99_000.0)).forEach { assertNull(original.corrected(it, 6_000_000)) }
    }
}
