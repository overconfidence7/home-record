package com.kurtz.homerecord.core.data

import com.google.common.truth.Truth.assertThat
import com.kurtz.homerecord.core.model.JobStatus
import org.junit.Test

class JobMappersTest {
    private fun row(status: String = "ACTIVE", startDate: String? = null, endDate: String? = null, deletedAt: Long? = null) = JobEntity(
        id = "j1", companyId = "c1", clientId = "k1", name = "Ortiz kitchen remodel", address = "412 Maple Ave", lat = 40.1, lng = -75.2,
        status = status, startDate = startDate, endDate = endDate, budgetHours = 120, createdAt = 1, updatedAt = 2, deletedAt = deletedAt,
    )

    // AC-F6: the job keeps its client, site and budget; deleted rows are flagged.
    @Test fun carriesFieldsAndDeleted() {
        val job = row().toJob()
        assertThat(job.clientId).isEqualTo("k1")
        assertThat(job.address).isEqualTo("412 Maple Ave")
        assertThat(job.budgetHours).isEqualTo(120)
        assertThat(job.deleted).isFalse()
        assertThat(listOf(row(deletedAt = 5)).toJobs().single().deleted).isTrue()
    }

    // AC-F8: status reads through the dates on the day asked, the same as the entity rule.
    @Test fun effectiveStatusFollowsDates() {
        assertThat(row(status = "UPCOMING", startDate = "2026-10-25").toJob().effectiveStatus("2026-10-25")).isEqualTo(JobStatus.ACTIVE)
        assertThat(row(endDate = "2026-10-01").toJob().effectiveStatus("2026-10-25")).isEqualTo(JobStatus.DONE)
        assertThat(row(status = "ARCHIVED").toJob().effectiveStatus("2026-10-25")).isEqualTo(JobStatus.ARCHIVED)
    }

    // AC-F7: phases decode in order; a broken phases column reads as none.
    @Test fun decodesPhases() {
        assertThat(row().copy(phasesJson = "[\"Demo\",\"Rough-in\",\"Finish\"]").toJob().phases).containsExactly("Demo", "Rough-in", "Finish").inOrder()
        assertThat(row().copy(phasesJson = "not json").toJob().phases).isEmpty()
    }
}
