package com.runmoni.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.runmoni.app.domain.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class WorkoutMergeTest {
    @Test fun correctionRechecksWatchAndDeletionRestoresOnlyHiddenOriginals() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(app,RunDatabase::class.java).build()
        val repo = RunRepository(db, credit = { _,_ -> })
        val end = System.currentTimeMillis()
        val photo = IndoorCommand.Save("photo",null,end,300000,800.0,IndoorMetrics(IndoorSource.PHOTO))
        val watch = WatchWorkout("hc-one",end-1800000,end-600000,3000.0,true)
        try {
            assertEquals(1,repo.importWatch(listOf(watch)))
            assertTrue(repo.indoor(photo,1))
            val correction = IndoorCommand.Correct("photo",null,1800000L,4800.0)
            assertFalse(repo.indoor(correction,1))
            assertEquals(800.0,repo.record("photo")!!.distanceMeters,0.0)
            assertTrue(repo.indoor(correction.copy(millis=400000,meters=1000.0),1))
            val stamp = repo.record("photo")!!.indoor!!.editedAt
            val choice = OverlapDecision(watch.id,watch.start,watch.finish,watch.elapsed,3000.0,OverlapChoice.KEEP_INCOMING)
            assertTrue(repo.indoor(correction.copy(expectedEditedAt=stamp,decision=choice),1))
            val second = watch.copy(id="hc-two",meters=3300.0)
            val keep = OverlapDecision("photo",end-1800000,end,1800000,4800.0,OverlapChoice.KEEP_EXISTING)
            assertEquals(1,repo.importWatch(listOf(second),mapOf(second.id to keep)))
            assertEquals(4800.0,db.runs().records().first().single().distanceMeters,0.0)
            val originals = db.runs().alternatives("photo").first()
            assertEquals(2,originals.size)
            repo.delete("photo")
            assertEquals(originals.sumOf { it.distanceMeters },db.runs().records().first().sumOf { it.distanceMeters },0.0)
        } finally { repo.close(); db.close() }
    }
    @Test fun retainsBothOriginalsAndCountsSelectedWorkoutInEitherOrder() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val end = System.currentTimeMillis()
        val span = 1800_000L
        for (watchFirst in listOf(true, false)) for (pick in OverlapChoice.entries) {
            val db = Room.inMemoryDatabaseBuilder(context,RunDatabase::class.java).build()
            val repo = RunRepository(db, credit = { _, _ -> })
            try {
                val photo = IndoorCommand.Save("photo",null,end,span,5120.0,IndoorMetrics(IndoorSource.PHOTO))
                val watch = WatchWorkout("hc-test",end-span,end,4940.0,true)
                if (watchFirst) assertEquals(1, repo.importWatch(listOf(watch)))
                else assertTrue(repo.indoor(photo, 1))
                val peer = db.runs().records().first().single()
                val decision = OverlapDecision(peer.id,peer.startedAtMillis,end,span,peer.distanceMeters,pick)
                if (watchFirst) {
                    assertFalse(repo.indoor(photo,1))
                    assertTrue(repo.indoor(photo.copy(decision = decision),1))
                } else {
                    assertEquals(0, repo.importWatch(listOf(watch)))
                    assertEquals(1, repo.importWatch(listOf(watch),mapOf(watch.id to decision)))
                }
                val rows = db.runs().records().first()
                assertEquals(0,repo.importWatch(listOf(watch)))
                if (pick == OverlapChoice.SEPARATE) assertEquals(2,rows.size)
                else {
                    val selected = rows.single()
                    assertEquals(pick == OverlapChoice.KEEP_EXISTING, selected.id == peer.id)
                    assertEquals(1,db.runs().alternatives(selected.id).first().size)
                    repo.separate(selected.id)
                }
                assertEquals(10060.0, db.runs().records().first().sumOf { it.distanceMeters },0.0)
            } finally { repo.close(); db.close() }
        }
    }

    @Test fun previewKeepsSetsAndShoesAndOmitsWatchAndRoutesUnlessRequested() {
        val id = UUID.randomUUID().toString()
        val run = RunRecord(id, 1000, 1300000, 5000.0, 1299000, 1299000, listOf(TrackPoint(1,37.0,127.0,4f,2000)),
            splits = listOf(KmSplit(1,260000L)))
        val records = listOf(run, run.copy(id = "hc-private",watchSource = "Health Connect"))
        val prefs = mapOf("shoe.$id" to 2, "lesson.$id" to "REPEATS:3:26:true:true", "history.$id" to "1:400.0:120000",
            "name.2" to "데일리", "laps.$id" to "120000,400.0", "token" to "excluded")
        for (routes in listOf(true,false)) {
            val archive = RunTransfer.decode(RunTransfer.encode(records,prefs,routes),1300000)
            assertEquals(1,archive.rows.size)
            assertEquals(1,archive.setCount)
            assertEquals(2,archive.rows.single().shoe)
            assertEquals("데일리",archive.journal["name.2"])
            assertFalse("token" in archive.journal)
            assertEquals(if (routes) 1 else 0,archive.routeCount)
            assertEquals("120000,400.0",archive.rows.single().laps)
            assertEquals("transferred",archive.rows.single().run.timingEvidence)
        }
    }

    @Test fun restoreKeepsJournalLinksAndRejectsReplayWithoutCredits() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Context>()
        val prefsName = "transfer-test-" + UUID.randomUUID()
        val context = object : android.content.ContextWrapper(app) {
            override fun getSharedPreferences(name: String?, mode: Int) = app.getSharedPreferences(prefsName,mode)
        }
        val db = Room.inMemoryDatabaseBuilder(context,RunDatabase::class.java).build()
        val repo = RunRepository(db,credit = { _,_ -> fail("Imported runs must not earn credit") })
        try {
            val id = UUID.randomUUID().toString()
            val run = RunRecord(id,1000L,1300000L,400.0,1299000L,1299000L,
                listOf(TrackPoint(1,37.0,127.0,4f,2000)))
            val metadata = mapOf("shoe.$id" to 1, "lesson.$id" to "REPEATS:3:26:true:true",
                "history.$id" to "1:400.0:120000", "name.1" to "데일리", "laps.$id" to "120000,400.0")
            val preview = RunTransfer.decode(RunTransfer.encode(listOf(run),metadata,true),1300000)
            val imported = preview.rows.single().run.id
            assertTrue(db.runs().records().first().isEmpty())
            assertEquals(1,repo.restoreArchive(context,preview,setOf(imported),false))
            assertTrue(repo.record(imported)!!.points.isEmpty())
            assertTrue(runCatching { repo.restoreArchive(context,preview,setOf(imported),true) }.isFailure)
            assertEquals(1,db.runs().records().first().size)
            val locations = preview.missingRoutes(listOf(requireNotNull(repo.record(imported))))
            assertEquals(setOf(imported),locations)
            assertTrue(runCatching { repo.restoreArchive(context,preview,emptySet(),false,locations) }.isFailure)
            val other = preview.copy(rows = preview.rows.map { it.copy(run = it.run.copy(distanceMeters = 900.0)) })
            assertTrue(runCatching { repo.restoreArchive(context,other,emptySet(),true,locations) }.isFailure)
            assertTrue(repo.record(imported)!!.points.isEmpty())
            assertEquals(0,repo.restoreArchive(context,preview,emptySet(),true,locations))
            assertEquals(1,repo.record(imported)!!.points.size)
            assertEquals(1,db.runs().records().first().size)
            assertTrue(runCatching { repo.restoreArchive(context,preview,emptySet(),true,locations) }.isFailure)
            assertNull(db.cloudBackups().origin(imported))
            val journal = TrainingJournal(context)
            assertEquals(1,journal.prefs.getInt("shoe.$imported",0))
            assertEquals(1,journal.boundary(imported).index)
            assertEquals(OutdoorLesson.REPEATS,journal.lesson(imported)?.lesson)
            assertEquals("120000,400.0",journal.prefs.getString("laps.$imported",null))
        } finally {
            repo.close()
            db.close()
            app.deleteSharedPreferences(prefsName)
        }
    }
}
