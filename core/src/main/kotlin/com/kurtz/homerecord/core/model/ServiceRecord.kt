package com.kurtz.homerecord.core.model

/** One service visit on an item (AC-C36): the day, who did it, what was done and what it cost in cents. */
data class ServiceRecord(
    val id: String,
    val itemId: String,
    val date: String,
    val contactId: String? = null,
    val description: String,
    val costCents: Long? = null,
)
