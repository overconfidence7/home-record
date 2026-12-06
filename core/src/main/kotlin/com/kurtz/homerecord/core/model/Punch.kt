package com.kurtz.homerecord.core.model

import com.kurtz.homerecord.core.punch.PunchEdit

/**
 * A clock punch as Field Log screens read it (AC-F8, AC-F10, AC-F14): who, which job, IN/OUT/break kind, when,
 * the clock-in fix when there was one, and the audit trail of manager edits, already decoded.
 */
data class Punch(
    val id: String,
    val memberId: String,
    val jobId: String?,
    val kind: String,
    val at: Long,
    val lat: Double? = null,
    val lng: Double? = null,
    val farFromJob: Boolean = false,
    val reason: String? = null,
    val note: String? = null,
    val edits: List<PunchEdit> = emptyList(),
    val deleted: Boolean = false,
) {
    val edited: Boolean get() = edits.isNotEmpty()

    fun toShiftPunch(): ShiftPunch = ShiftPunch(memberId, jobId, kind, at, farFromJob, edited)
}

/** One person's approved week (AC-F14), keyed by the Monday's ISO date; punches in it are locked. */
data class TimesheetApproval(
    val id: String,
    val memberId: String,
    val weekStart: String,
    val approvedBy: String,
    val at: Long,
)
