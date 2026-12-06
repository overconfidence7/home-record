package com.kurtz.homerecord.core.data

import com.google.common.truth.Truth.assertThat
import com.kurtz.homerecord.core.model.PunchKind
import com.kurtz.homerecord.core.punch.PunchEdit
import kotlinx.serialization.json.Json
import org.junit.Test

class PunchMappersTest {
    private fun row(editsJson: String = "[]", deletedAt: Long? = null) = PunchEntity(
        id = "p1", companyId = "c1", memberId = "m1", jobId = "j1", kind = PunchKind.IN, at = 1_000, lat = 40.1, lng = -75.2,
        farFromJob = true, reason = "Picking up wire", note = "Supply house", editsJson = editsJson, createdAt = 1, updatedAt = 2, deletedAt = deletedAt,
    )

    // AC-F14: the audit trail reaches the screens decoded, and an edited punch flags its shift as edited.
    @Test fun decodesEditsAndCarriesTheFix() {
        val edit = PunchEdit("o1", "Dana Ruiz", 5_000, "Forgot to clock in", 2_000, 1_000, "j2", "j1")
        val punch = row(Json.encodeToString(listOf(edit))).toPunch()
        assertThat(punch.edits).containsExactly(edit)
        assertThat(punch.edited).isTrue()
        assertThat(punch.toShiftPunch().edited).isTrue()
        assertThat(punch.lat).isEqualTo(40.1)
        assertThat(punch.farFromJob).isTrue()
        assertThat(punch.reason).isEqualTo("Picking up wire")
        assertThat(punch.deleted).isFalse()
    }

    // AC-F10: an unedited or soft-deleted row, and a malformed trail that reads as no edits instead of failing the list.
    @Test fun unEditedDeletedAndMalformed() {
        assertThat(row().toPunch().edited).isFalse()
        assertThat(row(deletedAt = 9).toPunch().deleted).isTrue()
        assertThat(listOf(row("not json")).toPunches().single().edits).isEmpty()
    }

    // AC-F14: an approved week keeps who it is for, its Monday, who approved it and when.
    @Test fun approvalCarriesWeek() {
        val a = listOf(TimesheetApprovalEntity("a1", "m1", "2026-11-30", "owner", 42, 1, 2)).toTimesheetApprovals().single()
        assertThat(a.id).isEqualTo("a1")
        assertThat(a.memberId).isEqualTo("m1")
        assertThat(a.weekStart).isEqualTo("2026-11-30")
        assertThat(a.approvedBy).isEqualTo("owner")
        assertThat(a.at).isEqualTo(42)
    }
}
