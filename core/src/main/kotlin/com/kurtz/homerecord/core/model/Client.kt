package com.kurtz.homerecord.core.model

/** A company's client as Field Log screens read it: who the job is for and how to reach them (AC-F45). */
data class Client(
    val id: String,
    val name: String,
    val phone: String? = null,
    val email: String? = null,
    val address: String? = null,
    val deleted: Boolean = false,
)
