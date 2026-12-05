package com.kurtz.homerecord.core.model

/**
 * A job as Field Log screens read it (AC-F6): name, client, site, dates and the stored status, which is only a
 * snapshot from the last save, so screens read [effectiveStatus] instead.
 */
data class Job(
    val id: String,
    val name: String,
    val clientId: String? = null,
    val homeId: String? = null,
    val address: String? = null,
    val lat: Double? = null,
    val lng: Double? = null,
    val status: String = JobStatus.ACTIVE.name,
    val startDate: String? = null,
    val endDate: String? = null,
    val budgetHours: Int? = null,
    /** Phase names in order, as the job edit form saved them (AC-F7). */
    val phases: List<String> = emptyList(),
    val notes: String? = null,
    val deleted: Boolean = false,
) {
    fun effectiveStatus(today: String): JobStatus = JobStatusRule.effective(status, startDate, endDate, today)
}
