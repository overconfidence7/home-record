package com.kurtz.homerecord.core.model

/** A company member as Field Log screens read them: who punched, who is on a crew (AC-F13, AC-F7). */
data class Member(
    val id: String,
    val name: String,
    val role: String = "WORKER",
    val deleted: Boolean = false,
)
