package com.runmoni.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.test.platform.app.InstrumentationRegistry
import com.runmoni.app.data.TrainingJournal
import com.runmoni.app.domain.CoachConfig
import com.runmoni.app.domain.RunRecord
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.UUID

class ResultComparisonUiTest : RunmoniDesignTestBase() {
    private val journal get() = TrainingJournal(InstrumentationRegistry.getInstrumentation().targetContext)
    private val prefs get() = journal.prefs

    @Test fun measuredSetsCanBeComparedAndShoeCanBeUndone() {
        val records = (0..3).map { n ->
            val start = 1730000000000L - n * 86_400_000L
            RunRecord(UUID.randomUUID().toString(), start, start + 1300000L, 3210.0, 1200000L)
        }
        val latest = records.first()
        val shoe = journal.activeShoes().first()
        val config = CoachConfig(custom = true)
        try {
            records.forEachIndexed { n, record ->
                val history = (0..5).joinToString(";") { i ->
                    "${i * 2},400.0,${120000 + n * 3000 - i * 1000};${i * 2 + 1},70.0,60000"
                }
                prefs.edit().putString("coach.${record.id}", config.encode())
                    .putString("stage.${record.id}", "12,2820.0,1065000")
                    .putString("stages.${record.id}", history).apply()
            }
            compose.setContent {
                RunmoniTheme {
                    Surface(Modifier.fillMaxSize()) {
                        Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            CoachSummary(latest, records)
                            TrainingShoeRow(latest, records)
                        }
                    }
                }
            }
            compose.waitUntil(10000) { compose.onAllNodesWithTag("mixed_compare_2").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("공통 완료 6세트", substring = true).assertExists()
            compose.onNodeWithTag("mixed_compare_2").performClick().assertIsSelected()
            captureDevice("result-mixed-comparison")
            compose.onNodeWithTag("record_shoe").performScrollTo().performClick()
            compose.onNodeWithTag("record_shoe_$shoe").performScrollTo().performClick()
            compose.runOnIdle { assertEquals(0, prefs.getInt("shoe.${latest.id}", 0)) }
            compose.onNodeWithTag("record_shoe_apply").performClick()
            compose.runOnIdle { assertEquals(shoe, prefs.getInt("shoe.${latest.id}", 0)) }
            compose.onNodeWithTag("record_shoe_undo").performScrollTo().performClick()
            compose.runOnIdle { assertEquals(0, prefs.getInt("shoe.${latest.id}", 0)) }
        } finally {
            records.forEach { record ->
                prefs.edit().remove("coach.${record.id}").remove("stage.${record.id}")
                    .remove("stages.${record.id}").remove("shoe.${record.id}").apply()
            }
        }
    }
}
