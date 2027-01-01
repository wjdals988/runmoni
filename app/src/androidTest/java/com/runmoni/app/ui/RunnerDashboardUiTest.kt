package com.runmoni.app.ui

import androidx.compose.ui.test.*

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Surface
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.test.platform.app.InstrumentationRegistry
import com.runmoni.app.data.TrainingJournal
import com.runmoni.app.domain.*
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class RunnerDashboardUiTest : RunmoniDesignTestBase() {
    private val journal get() = TrainingJournal(InstrumentationRegistry.getInstrumentation().targetContext)

    @Test fun paceMapAppearsOnlyUponRequestAndScrubberUpdatesThePosition() {
        val points = (0..200).map {
            TrackPoint(it, 0.0, Math.toDegrees(it * 10.0 / 6_371_000.0), 3f, 1000L + it * 3000L)
        }
        val run = RunRecord("heat-ui",1000L,601000L,2000.0,600000L,600000L,points)
        val model = PaceInsights.from(run, emptyList())
        compose.setContent {
            RunmoniTheme(true) {
                ScreenContent { PaceExplorer(run, RunResultAnalysis.from(run), model) }
            }
        }
        compose.onNodeWithTag("pace_heat_map").assertDoesNotExist()
        compose.onNodeWithTag("open_pace_map").performScrollTo().performClick()
        compose.onNodeWithTag("pace_heat_map",useUnmergedTree=true).assertExists()
        compose.onNodeWithTag("pace_cursor").performSemanticsAction(SemanticsActions.SetProgress) { it(.75f) }
        compose.onNodeWithTag("pace_cursor_value").assertTextContains("1.50 km",substring=true)
        compose.onNodeWithTag("pace_cursor").performSemanticsAction(SemanticsActions.SetProgress) { it(.25f) }
        compose.onNodeWithTag("pace_cursor_value").assertTextContains("0.50 km",substring=true)
    }

    @Test fun conditionSaveIsOptionalAndRecordRemovalErasesLocalValues() {
        val run = recordPageFixture("condition-ui-${System.nanoTime()}")
        val key = "condition.${run.id}"
        val store = journal
        try {
            compose.setContent {
                RunmoniTheme(false) {
                    Surface { Column { RunConditionEntry(run) } }
                }
            }
            compose.onNodeWithTag("condition_open").performClick()
            compose.onNodeWithTag("condition_rpe").performSemanticsAction(SemanticsActions.SetProgress) { it(8f) }
            compose.onNodeWithTag("condition_pain").performSemanticsAction(SemanticsActions.SetProgress) { it(0f) }
            assertFalse(store.prefs.contains(key))
            compose.onNodeWithTag("condition_save").performClick()
            compose.runOnIdle {
                assertEquals(RunCondition(effort=8,pain=0), RunCondition.decode(store.prefs.getString(key,null)))
                store.forget(run.id)
                assertFalse(store.prefs.contains(key))
            }
        } finally {
            store.forget(run.id)
        }
    }

    @Test fun editingDashboardPersistsOrderAndVisibilityWithoutHidingShortcuts() {
        val prefs = journal.prefs
        val originalOrder = prefs.getString("dashboard.order",null)
        val hidden = prefs.getStringSet("dashboard.hidden",null)?.toSet()
        val date = LocalDate.of(2026,1,5)
        val activity = recentRunActivity(emptyList(), date, ZoneId.systemDefault(), true, false)
        try {
            prefs.edit().remove("dashboard.order").remove("dashboard.hidden").apply()
            compose.setContent {
                RunmoniTheme(true) {
                    ScreenContent {
                        RunnerDashboard(AppState(),date,activity,{}, {}, {}, {}, {
                            androidx.compose.material3.Text("고정 바로가기")
                        })
                    }
                }
            }
            compose.onNodeWithTag("dashboard_edit").performScrollTo().performClick()
            compose.onNodeWithTag("dashboard_drag_TODAY").performScrollTo().performTouchInput {
                swipe(center, center.copy(y = center.y - height * 1.4f))
            }
            captureDevice("dashboard-edit")
            compose.onNodeWithTag("dashboard_toggle_RECENT").performScrollTo().performClick()
            compose.onNodeWithTag("dashboard_save").performClick()
            compose.onNodeWithTag("home_recent_activity").assertDoesNotExist()
            compose.onNodeWithText("고정 바로가기").assertExists()
            assertEquals(HomeBlock.TODAY,HomeBlock.order(prefs.getString("dashboard.order",null)).first())
            assertTrue("RECENT" in prefs.getStringSet("dashboard.hidden",null).orEmpty())
        } finally {
            prefs.edit().putString("dashboard.order",originalOrder).putStringSet("dashboard.hidden",hidden).apply()
        }
    }
}
