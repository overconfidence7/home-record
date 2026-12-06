package com.kurtz.homerecord.core.model

/** The contractor's company as its documents head it (daily log, change order, photo report, job summary PDFs). */
data class Company(
    val id: String,
    val name: String,
    val phone: String? = null,
    val email: String? = null,
    /** Where the logo sits on this phone; null when the company has none. */
    val logoPath: String? = null,
)
