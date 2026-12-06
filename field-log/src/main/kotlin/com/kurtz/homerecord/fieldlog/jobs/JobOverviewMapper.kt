package com.kurtz.homerecord.fieldlog.jobs

import com.kurtz.homerecord.core.model.ScheduleEntry
import com.kurtz.homerecord.core.model.Client
import com.kurtz.homerecord.core.model.Member
import com.kurtz.homerecord.core.model.JobTask
import com.kurtz.homerecord.core.model.JobOrdering
import com.kurtz.homerecord.core.model.Job
import com.kurtz.homerecord.core.model.JobSummary

/** Builds the FL-Job Overview numbers from rows (AC-F7). */
object JobOverviewMapper {
    private const val HOUR_MILLIS = 3_600_000.0

    fun build(
        job: Job,
        client: Client?,
        /** Who is on the job's crew, by member id; a removed member drops out through [members]. */
        crewMemberIds: List<String>,
        members: List<Member>,
        assignments: List<ScheduleEntry>,
        tasks: List<JobTask>,
        workedMillis: Long,
        photoCount: Int,
        today: String,
        canManageTasks: Boolean = true,
        me: String? = null,
    ): JobOverviewUiState {
        val status = job.effectiveStatus(today)
        val summary = JobSummary(job.id, job.name, status, job.startDate, job.endDate, assignments.map { it.date.toString() })
        val names = members.associate { it.id to it.name }
        return JobOverviewUiState(
            loading = false,
            name = job.name,
            clientName = client?.name,
            address = job.address,
            lat = job.lat,
            lng = job.lng,
            status = status,
            startDate = job.startDate,
            endDate = job.endDate,
            phases = job.phases,
            hoursThisWeek = Math.round(workedMillis / HOUR_MILLIS * 10) / 10.0,
            photoCount = photoCount,
            // the same tasks the Tasks tab shows this person: Crew and Sub see only their own (R09, AC-F7)
            openTasks = tasks.count { !it.done && (canManageTasks || (me != null && it.assigneeId == me)) },
            nextDay = JobOrdering.nextDay(summary, today),
            crew = crewMemberIds.mapNotNull { names[it] }.distinct().sorted(),
            today = today,
            homeId = job.homeId,
        )
    }
}
