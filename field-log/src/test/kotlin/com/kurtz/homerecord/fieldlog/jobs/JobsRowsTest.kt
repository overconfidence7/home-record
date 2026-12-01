package com.kurtz.homerecord.fieldlog.jobs

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import com.kurtz.homerecord.core.model.JobStatus
import com.kurtz.homerecord.core.model.JobSummary
import com.kurtz.homerecord.core.testing.AcceptanceCriterion
import com.kurtz.homerecord.coreui.theme.Brand
import com.kurtz.homerecord.coreui.theme.HomeRecordTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** FL-Jobs rows follow rule 7 ([judge:fl-jobs-rows-no-icon]): a job with no client or address still has a second line. */
@AcceptanceCriterion("AC-F6")
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class JobsRowsTest {
    @get:Rule val rule = createComposeRule()

    @Test fun aJobWithNoClientOrAddressSaysSoUnderItsName() {
        val rows = listOf(
            JobRow(JobSummary("j1", "Hale kitchen", JobStatus.ACTIVE), "Dana Hale", "418 Linden Ave", "2026-11-06"),
            JobRow(JobSummary("j2", "Garage subpanel", JobStatus.ACTIVE), null, null, null),
        )
        rule.setContent {
            HomeRecordTheme(Brand.FieldLog, dynamicColor = false) {
                JobsScreen(JobsUiState(loading = false, groups = JobRowGroups(rows, emptyList(), emptyList(), emptyList()), today = "2026-11-05"), {})
            }
        }
        rule.onNodeWithText("Dana Hale, 418 Linden Ave").assertIsDisplayed()
        rule.onNodeWithText("No client or address yet").assertIsDisplayed()
    }

    // AC-U11: the trailing date is formatted once with the row, not while the list scrolls
    @Test fun theNextDayIsFormattedWithTheRowAndShownAsTrailingMeta() {
        val previous = java.util.Locale.getDefault()
        java.util.Locale.setDefault(java.util.Locale.US)
        try {
            val row = JobRow(JobSummary("j1", "Hale kitchen", JobStatus.ACTIVE), "Dana Hale", "418 Linden Ave", "2026-11-06")
            org.junit.Assert.assertEquals("Nov 6, 2026", row.nextDayLabel)
            org.junit.Assert.assertNull(JobRow(JobSummary("j2", "Garage subpanel", JobStatus.ACTIVE), null, null, null).nextDayLabel)
            org.junit.Assert.assertEquals("not-a-date", JobRow(JobSummary("j3", "Deck", JobStatus.ACTIVE), null, null, "not-a-date").nextDayLabel)
            rule.setContent {
                HomeRecordTheme(Brand.FieldLog, dynamicColor = false) {
                    JobsScreen(JobsUiState(loading = false, groups = JobRowGroups(listOf(row), emptyList(), emptyList(), emptyList()), today = "2026-11-05"), {})
                }
            }
            rule.onNodeWithText("Nov 6, 2026").assertIsDisplayed()
        } finally {
            java.util.Locale.setDefault(previous)
        }
    }

    // AC-U11 / rule 32 [judge:fl-jobs-date-200]: at 200% text the date moves under the client and address
    @Test fun atLargeTextTheNextDaySitsUnderTheDetailsInsteadOfBesideTheName() {
        val previous = java.util.Locale.getDefault()
        java.util.Locale.setDefault(java.util.Locale.US)
        try {
            val row = JobRow(JobSummary("j1", "Panel upgrade 200A", JobStatus.ACTIVE), "Dana Hale", "418 Linden Ave", "2026-11-06")
            rule.setContent {
                val density = androidx.compose.ui.platform.LocalDensity.current
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(density.density, fontScale = 2f),
                ) {
                    HomeRecordTheme(Brand.FieldLog, dynamicColor = false) {
                        JobsScreen(JobsUiState(loading = false, groups = JobRowGroups(listOf(row), emptyList(), emptyList(), emptyList()), today = "2026-11-05"), {})
                    }
                }
            }
            rule.onNodeWithText("Dana Hale, 418 Linden Ave\nNov 6, 2026").assertIsDisplayed()
            org.junit.Assert.assertTrue(rule.onAllNodesWithText("Nov 6, 2026").fetchSemanticsNodes().isEmpty())
        } finally {
            java.util.Locale.setDefault(previous)
        }
    }
}
