package com.kurtz.homerecord.core.model

/** A person or company the home calls for service (AC-C39): name, trade and how to reach them. */
data class Contact(
    val id: String,
    val homeId: String,
    val name: String,
    val company: String? = null,
    val trade: String? = null,
    val phone: String? = null,
    val email: String? = null,
    val notes: String? = null,
)
