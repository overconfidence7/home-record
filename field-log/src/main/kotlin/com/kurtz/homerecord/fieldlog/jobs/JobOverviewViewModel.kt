package com.kurtz.homerecord.fieldlog.jobs

import androidx.lifecycle.ViewModel
import com.kurtz.homerecord.core.data.toScheduleEntries
import com.kurtz.homerecord.core.task.toModel
import androidx.lifecycle.viewModelScope
import com.kurtz.homerecord.core.data.AssignmentDao
import com.kurtz.homerecord.core.data.ClientDao
import com.kurtz.homerecord.core.data.toClient
import com.kurtz.homerecord.core.data.toJob
import com.kurtz.homerecord.core.model.Job
import com.kurtz.homerecord.core.data.toMembers
import com.kurtz.homerecord.core.data.JobCrewDao
import com.kurtz.homerecord.core.data.JobDao
import com.kurtz.homerecord.core.data.MemberDao
import com.kurtz.homerecord.core.data.PhotoDao
import com.kurtz.homerecord.core.data.PunchDao
import com.kurtz.homerecord.core.data.Reloadable
import com.kurtz.homerecord.core.data.TaskDao
import com.kurtz.homerecord.core.model.JobHours
import com.kurtz.homerecord.core.model.PunchPoint
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** FL-Job Overview: address, dates, crew and the three totals (AC-F7). The week runs Monday to Sunday. */
@OptIn(ExperimentalCoroutinesApi::class)
class JobOverviewViewModel(
    private val companyId: String,
    private val jobId: String,
    jobs: JobDao,
    clients: ClientDao,
    crew: JobCrewDao,
    members: MemberDao,
    assignments: AssignmentDao,
    tasks: TaskDao,
    punches: PunchDao,
    photos: PhotoDao,
    gates: Flow<com.kurtz.homerecord.core.company.RoleGates>,
    private val provisionHouse: suspend (jobId: String) -> String? = { null },
    private val clock: () -> Long = System::currentTimeMillis,
    private val zone: ZoneId = ZoneId.systemDefault(),
    /** The signed-in member, so the open-task count matches what their Tasks tab shows. */
    private val me: String? = null,
) : ViewModel() {
    private val job: Flow<Job?> = jobs.observeFor(companyId).map { list -> list.firstOrNull { it.id == jobId }?.toJob() }

    /** A failed read shows the error state with Retry instead of ending the ViewModel (AC-U4). */
    private val load = Reloadable("Job overview")

    val state: StateFlow<JobOverviewUiState> = combine(load.wrap(JobOverviewUiState(loading = false, loadFailed = true)) { job.flatMapLatest { j ->
        if (j == null) {
            flowOf(JobOverviewUiState(loading = false, notFound = true))
        } else {
            val client = clients.observeFor(companyId).map { l -> l.firstOrNull { it.id == j.clientId }?.toClient() }
            combine(
                combine(client, crew.observeFor(jobId).map { rows -> rows.map { it.memberId } }, members.observeFor(companyId).map { it.toMembers() }) { c, cr, m -> Triple(c, cr, m) },
                combine(assignments.observeFor(jobId).map { it.toScheduleEntries() }, tasks.observeFor(jobId).map { rows -> rows.map { it.toModel() } }) { a, t -> a to t },
                combine(punches.observeFor(companyId), photos.observeCountForJob(jobId)) { p, n -> p to n },
                gates,
            ) { (c, cr, m), (a, t), (p, n), g ->
                val now = clock()
                val today = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
                val weekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).atStartOfDay(zone).toInstant().toEpochMilli()
                val weekEnd = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).plusDays(7).atStartOfDay(zone).toInstant().toEpochMilli()
                val points = p.map { PunchPoint(it.memberId, it.jobId, it.kind, it.at) }
                val worked = JobHours.workedMillis(points, jobId, weekStart, weekEnd, now)
                JobOverviewMapper.build(j, c, cr, m, a, t, worked, n, today.toString(), g.canManageTasks(jobId), me)
            }
        }
    } }, gates) { s, g -> s.copy(canEdit = g.canEditJobs) }.stateIn(viewModelScope, SharingStarted.Eagerly, JobOverviewUiState(canEdit = false))

    /** Read the job again after a failed read. */
    fun retry() = load.retry()

    private var startingHouse = false

    /** House tab "Start the house": creates the job's home with a Main floor once; a second tap while it runs does nothing (AC-F48). */
    fun startHouse() {
        if (startingHouse || state.value.homeId != null) return
        startingHouse = true
        viewModelScope.launch {
            try {
                provisionHouse(jobId)
            } finally {
                startingHouse = false
            }
        }
    }
}
