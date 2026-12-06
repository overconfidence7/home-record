package com.kurtz.homerecord.core.data

import com.kurtz.homerecord.core.model.ScheduleEntry
import java.time.LocalDate

/** A scheduled day as the domain model; null when the stored date does not parse (a bad row is left off the schedule). */
fun AssignmentEntity.toScheduleEntry(): ScheduleEntry? =
    runCatching { LocalDate.parse(date) }.getOrNull()?.let { ScheduleEntry(id, jobId, memberId, it) }

/** Scheduled days oldest-created first, rows with a bad date dropped (AC-F41). */
fun List<AssignmentEntity>.toScheduleEntries(): List<ScheduleEntry> = sortedBy { it.createdAt }.mapNotNull { it.toScheduleEntry() }
