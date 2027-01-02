package com.runmoni.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.runmoni.app.data.TrainingJournal
import com.runmoni.app.domain.*
import org.junit.Test
import java.util.UUID

class RunDebriefUiTest : RunmoniDesignTestBase() {
    @Test fun completedSuppliesTargetZoneAndGapAreAvailableTogether() {
        val journal = TrainingJournal(InstrumentationRegistry.getInstrumentation().targetContext)
        val t = 1_700_000_000_000L
        val id = UUID.randomUUID().toString()
        val samples = List(101) { n ->
            val p = TrackPoint(n, 37.0 + n / 12000.0, 127.0 + kotlin.math.sin(n/9.0) / 1000, 6f,
                t + 3000L*n + if (n > 50) 30000 else 0, if (n > 50) 1 else 0)
            PaceSample(p, n * 10.0, if (n < 79) 300 else 340)
        }
        val trace = PaceTrace(samples, emptyList(), 300000, 300000, segmented = true)
        val run = RunRecord(id, t, t+330000, 1000.0,300000,330000,samples.map { it.point })
        val geometry = RouteGeometry.from(run.points)
        try {
            journal.prefs.edit()
                .putString("coach.$id", CoachConfig(pace = 300,tolerance = 10).encode())
                .putString("supply.water.$id", "300000:299000")
                .apply()
            compose.setContent {
                RunmoniTheme(false) {
                    Surface {
                        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            RunDebrief(run, trace, geometry)
                        }
                    }
                }
            }
            compose.onNodeWithTag("pace_zone_report").assertExists()
            compose.onNodeWithTag("supply_timeline").assertExists()
            compose.onNodeWithTag("gps_evidence").performScrollTo().performClick()
            compose.onNodeWithTag("gps_gap_map").performScrollTo().assertIsDisplayed()
            capture("run-debrief")
        } finally { journal.forget(id) }
    }
}
