package com.runmoni.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class HistoryLoadingTest {
    @Test fun historyLoadsOnlyTheSelectedTrackAndReleasesItOnClose() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), RunDatabase::class.java).build()
        val dao = db.runs()
        val queries = java.util.concurrent.atomic.AtomicInteger(0)
        val monitored = object : RunDao by dao {
            override suspend fun points(id: String): List<StoredPoint> {
                queries.incrementAndGet()
                return dao.points(id)
            }
        }
        for (id in listOf("one", "two")) {
            dao.save(StoredRun(id, 1000L, 2000L, 2.0, 1000L, 1000L))
            dao.savePoints(listOf(StoredPoint(id,0,37.0,127.0,3f,1000L,0)))
        }
        val repo = RunRepository(db, monitored, credit = { _,_ -> })
        try {
            withTimeout(30000) {
                val rows = repo.records.first { it.size == 2 }
                assertTrue(rows.all { it.hasRoute && it.points.isEmpty() })
                assertEquals(0, queries.get())
                repo.focusRecord("one")
                val detail = repo.records.first { records -> records.any { it.points.isNotEmpty() } }
                assertEquals("one", detail.single { it.points.isNotEmpty() }.id)
                assertEquals(1, queries.get())
                repo.focusRecord(null)
                repo.records.first { records -> records.all { it.routePending && it.points.isEmpty() } }
                assertEquals(1, queries.get())
            }
        } finally { repo.close(); db.close() }
    }
}
