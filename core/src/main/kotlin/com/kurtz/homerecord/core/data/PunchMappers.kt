package com.kurtz.homerecord.core.data

import com.kurtz.homerecord.core.model.Punch
import com.kurtz.homerecord.core.model.TimesheetApproval
import com.kurtz.homerecord.core.punch.PunchEdit
import kotlinx.serialization.json.Json

private val punchJson = Json { ignoreUnknownKeys = true }

/** A malformed audit trail reads as no edits rather than failing the whole list. */
fun PunchEntity.toPunch(): Punch = Punch(
    id = id, memberId = memberId, jobId = jobId, kind = kind, at = at, lat = lat, lng = lng,
    farFromJob = farFromJob, reason = reason, note = note,
    edits = if (editsJson == "[]") emptyList() else runCatching { punchJson.decodeFromString<List<PunchEdit>>(editsJson) }.getOrDefault(emptyList()),
    deleted = deletedAt != null,
)

fun List<PunchEntity>.toPunches(): List<Punch> = map { it.toPunch() }

fun TimesheetApprovalEntity.toTimesheetApproval(): TimesheetApproval =
    TimesheetApproval(id = id, memberId = memberId, weekStart = weekStart, approvedBy = approvedBy, at = at)

fun List<TimesheetApprovalEntity>.toTimesheetApprovals(): List<TimesheetApproval> = map { it.toTimesheetApproval() }
