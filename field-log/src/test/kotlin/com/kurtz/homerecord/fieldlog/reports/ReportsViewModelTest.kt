package com.kurtz.homerecord.fieldlog.reports

import androidx.lifecycle.SavedStateHandle
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.map
import com.kurtz.homerecord.core.data.toMember
import com.kurtz.homerecord.core.company.CompanySettings
import com.kurtz.homerecord.core.data.JobEntity
import com.kurtz.homerecord.core.data.toJob
import com.kurtz.homerecord.core.data.MemberEntity
import com.kurtz.homerecord.core.data.PunchEntity
import com.kurtz.homerecord.core.data.toPunch
import com.kurtz.homerecord.core.model.DelayDay
import com.kurtz.homerecord.core.model.DelayReason
import com.kurtz.homerecord.core.model.LogDelay
import com.kurtz.homerecord.core.model.PunchKind
import com.kurtz.homerecord.core.punch.TimeExportFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneId

// AC-F46: hours by person and by job over a week range; AC-F15: exports go to the share sheet
@OptIn(ExperimentalCoroutinesApi::class)
class ReportsViewModelTest {
    private val zone = ZoneId.of("UTC")
    private val monday = LocalDate.of(2026, 10, 19)
    private val now = monday.plusDays(3).atTime(18, 0).atZone(zone).toInstant().toEpochMilli()
    private fun at(week: Long, day: Long, h: Int) = monday.minusWeeks(week).plusDays(day).atTime(h, 0).atZone(zone).toInstant().toEpochMilli()
    private val shared = mutableListOf<TimeExportFile>()
    private var shareFails = false
    private val delayRanges = mutableListOf<Pair<LocalDate, LocalDate>>()
    private val summariesAsked = mutableListOf<String>()
    private var summaryWorks = true
    private val photoAsks = mutableListOf<Triple<String, LocalDate, LocalDate>>()
    private var photoOutcome = PhotoReportOutcome.Shared
    private val photos = listOf(
        com.kurtz.homerecord.core.log.ReportPhoto("p1", "j3", monday.plusDays(1).atTime(9, 0).atZone(zone).toInstant().toEpochMilli(), "/m/p1.jpg"),
        com.kurtz.homerecord.core.log.ReportPhoto("p2", "j3", monday.plusDays(2).atTime(9, 0).atZone(zone).toInstant().toEpochMilli(), "/m/p2.jpg"),
        com.kurtz.homerecord.core.log.ReportPhoto("p3", "j1", monday.minusDays(3).atTime(9, 0).atZone(zone).toInstant().toEpochMilli(), "/m/p3.jpg"),
    )
    private val jobs = listOf(
        JobEntity(id = "j1", companyId = "c1", name = "Garage subpanel", createdAt = 1, updatedAt = 1).toJob(),
        JobEntity(id = "j2", companyId = "c1", name = "Bath fan", address = "22 Birch Ct", status = "DONE", createdAt = 1, updatedAt = 1).toJob(),
        JobEntity(id = "j3", companyId = "c1", name = "Attic run", status = "ACTIVE", createdAt = 1, updatedAt = 1).toJob(),
    )
    private val delayDays = listOf(
        DelayDay("j1", monday.plusDays(1), listOf(LogDelay(DelayReason.WEATHER, "Rain held up the siding"))),
        DelayDay("j1", monday.minusWeeks(1).plusDays(2), listOf(LogDelay(DelayReason.INSPECTION))),
    )

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private fun punch(id: String, who: String, kind: String, at: Long) =
        PunchEntity(id = id, companyId = "c1", memberId = who, jobId = "j1", kind = kind, at = at, createdAt = at, updatedAt = at).toPunch()

    private fun vm(saved: SavedStateHandle = SavedStateHandle(), empty: Boolean = false): ReportsViewModel {
        val punches = if (empty) emptyList() else listOf(
            punch("a", "m1", PunchKind.IN, at(0, 0, 8)), punch("b", "m1", PunchKind.OUT, at(0, 0, 16)),
            punch("c", "m1", PunchKind.IN, at(1, 1, 9)), punch("d", "m1", PunchKind.OUT, at(1, 1, 13)),
        )
        val deps = ReportsDeps(
            members = flowOf(listOf(MemberEntity(id = "m1", companyId = "c1", name = "Dana Whitfield", createdAt = 1, updatedAt = 1).toMember())),
            punches = flowOf(punches),
            jobs = flowOf(jobs),
            clients = flowOf(emptyList()),
            settings = flowOf(CompanySettings()),
            share = { if (shareFails) throw IOException("disk") else shared += it },
            delays = { from, to -> delayRanges += from to to; flowOf(delayDays) },
            shareJobSummary = { summariesAsked += it; summaryWorks },
            photos = flowOf(photos),
            sharePhotoReport = { job, from, to -> photoAsks += Triple(job, from, to); photoOutcome },
            zone = zone, now = { now },
        )
        return ReportsViewModel(deps, saved)
    }

    @Test fun thisWeekTotalsByPersonAndJob() {
        val s = vm().state.value
        assertThat(s.loading).isFalse()
        assertThat(s.from).isEqualTo(monday)
        assertThat(s.byPerson.map { it.name to it.workedMillis }).containsExactly("Dana Whitfield" to 8 * 3_600_000L)
        assertThat(s.byJob.map { it.name }).containsExactly("Garage subpanel")
        assertThat(s.totalMillis).isEqualTo(8 * 3_600_000L)
    }

    @Test fun lastFourWeeksAddsEarlierHoursAndIsRemembered() {
        val saved = SavedStateHandle()
        val vm = vm(saved)
        vm.onEvent(ReportsEvent.SelectRange(ReportRange.LastFourWeeks))
        assertThat(vm.state.value.totalMillis).isEqualTo(4 * 3_600_000L) // last 4 weeks ends last week
        assertThat(vm.state.value.from).isEqualTo(monday.minusWeeks(4))
        assertThat(vm(saved).state.value.range).isEqualTo(ReportRange.LastFourWeeks)
    }

    // judge:fl-reports-one-long-page: the picked tab survives process death; a fresh screen opens on Hours
    @Test fun theReportTabIsRemembered() {
        val saved = SavedStateHandle()
        assertThat(vm(saved).state.value.tab).isEqualTo(ReportTab.Hours)
        val vm = vm(saved)
        vm.onEvent(ReportsEvent.SelectTab(ReportTab.Summaries))
        assertThat(vm.state.value.tab).isEqualTo(ReportTab.Summaries)
        assertThat(vm(saved).state.value.tab).isEqualTo(ReportTab.Summaries)
    }

    @Test fun exportsShareAFileAndFailureShowsANotice() {
        val vm = vm()
        vm.onEvent(ReportsEvent.ExportShifts)
        vm.onEvent(ReportsEvent.ExportQuickBooks)
        assertThat(shared.map { it.name }).containsExactly(
            "shifts-$monday-to-${monday.plusDays(6)}.csv", "quickbooks-timesheet-$monday-to-${monday.plusDays(6)}.csv",
        ).inOrder()
        assertThat(vm.state.value.notice).isEqualTo(ExportNotice.Shared)
        shareFails = true
        vm.onEvent(ReportsEvent.ExportShifts)
        assertThat(vm.state.value.notice).isEqualTo(ExportNotice.Failed)
        assertThat(vm.state.value.exporting).isFalse()
    }

    @Test fun emptyRangeRefusesToExport() {
        val vm = vm(empty = true)
        assertThat(vm.state.value.isEmpty).isTrue()
        vm.onEvent(ReportsEvent.ExportShifts)
        assertThat(shared).isEmpty()
        assertThat(vm.state.value.notice).isEqualTo(ExportNotice.Empty)
        vm.onEvent(ReportsEvent.DismissNotice)
        assertThat(vm.state.value.notice).isNull()
    }

    // AC-F32: delays from the daily logs show as a job timeline for the range picked
    @Test fun delaysShowAsAJobTimelineForTheRange() {
        val vm = vm(empty = true)
        val week = vm.state.value.delays.single()
        assertThat(week.jobName).isEqualTo("Garage subpanel")
        assertThat(week.entries.map { it.reason to it.note }).containsExactly(DelayReason.WEATHER to "Rain held up the siding")
        assertThat(delayRanges.last()).isEqualTo(monday to monday.plusDays(6))
        vm.onEvent(ReportsEvent.SelectRange(ReportRange.LastWeek))
        assertThat(delayRanges.last()).isEqualTo(monday.minusWeeks(1) to monday.minusDays(1))
        assertThat(vm.state.value.delays.single().entries.map { it.reason }).containsExactly(DelayReason.INSPECTION)
    }

    // AC-F47: every job offers its summary PDF, Active jobs first; a failure says so and the next try clears it
    @Test fun jobSummariesListJobsAndShareThePdf() {
        val vm = vm()
        assertThat(vm.state.value.summaries.map { it.name }).containsExactly("Attic run", "Garage subpanel", "Bath fan").inOrder()
        assertThat(vm.state.value.summaries.last().line).isEqualTo("22 Birch Ct")
        vm.onEvent(ReportsEvent.ShareJobSummary("j1"))
        assertThat(summariesAsked).containsExactly("j1")
        assertThat(vm.state.value.summaryBusy).isNull()
        assertThat(vm.state.value.summaryFailed).isFalse()
        summaryWorks = false
        vm.onEvent(ReportsEvent.ShareJobSummary("j3"))
        assertThat(vm.state.value.summaryFailed).isTrue()
        summaryWorks = true
        vm.onEvent(ReportsEvent.ShareJobSummary("j3"))
        assertThat(vm.state.value.summaryFailed).isFalse()
    }

    // AC-F28: each job shows its photos in the range; a job with photos shares a photo report for those dates
    @Test fun photoReportsCountTheRangeAndShareForThoseDates() {
        val vm = vm()
        assertThat(vm.state.value.photoJobs.map { it.name to it.photos })
            .containsExactly("Attic run" to 2, "Garage subpanel" to 0, "Bath fan" to 0).inOrder()
        vm.onEvent(ReportsEvent.SharePhotoReport("j1"))
        assertThat(photoAsks).isEmpty()
        vm.onEvent(ReportsEvent.SharePhotoReport("j3"))
        assertThat(photoAsks.single()).isEqualTo(Triple("j3", monday, monday.plusDays(6)))
        assertThat(vm.state.value.photoBusy).isNull()
        assertThat(vm.state.value.photoNotice).isNull()

        vm.onEvent(ReportsEvent.SelectRange(ReportRange.LastWeek))
        assertThat(vm.state.value.photoJobs.first { it.id == "j1" }.photos).isEqualTo(1)
        photoOutcome = PhotoReportOutcome.NoneHere
        vm.onEvent(ReportsEvent.SharePhotoReport("j1"))
        assertThat(photoAsks.last()).isEqualTo(Triple("j1", monday.minusWeeks(1), monday.minusDays(1)))
        assertThat(vm.state.value.photoNotice).isEqualTo(PhotoReportOutcome.NoneHere)
        vm.onEvent(ReportsEvent.SelectRange(ReportRange.ThisWeek))
        assertThat(vm.state.value.photoNotice).isNull()
    }

    // AC-F28 date range: Whole job counts every photo and shares each job's report from its first photo day to its last
    @Test fun photoReportsWholeJobCoversEveryPhotoAndIsRemembered() {
        val saved = SavedStateHandle()
        val vm = vm(saved)
        vm.onEvent(ReportsEvent.SelectTab(ReportTab.Photos))
        vm.onEvent(ReportsEvent.SelectWholeJob)
        assertThat(vm.state.value.photoWholeJob).isTrue()
        assertThat(vm.state.value.photoJobs.map { it.name to it.photos })
            .containsExactly("Attic run" to 2, "Garage subpanel" to 1, "Bath fan" to 0).inOrder()
        vm.onEvent(ReportsEvent.SharePhotoReport("j3"))
        assertThat(photoAsks.last()).isEqualTo(Triple("j3", monday.plusDays(1), monday.plusDays(2)))
        vm.onEvent(ReportsEvent.SharePhotoReport("j1"))
        assertThat(photoAsks.last()).isEqualTo(Triple("j1", monday.minusDays(3), monday.minusDays(3)))

        assertThat(vm(saved).state.value.photoWholeJob).isTrue()
        vm.onEvent(ReportsEvent.SelectRange(ReportRange.ThisWeek))
        assertThat(vm.state.value.photoWholeJob).isFalse()
        assertThat(vm.state.value.photoJobs.first { it.id == "j1" }.photos).isEqualTo(0)
    }
}
