package com.kurtz.homerecord.core.model

/** A manual, receipt or permit kept with the home, optionally attached to a room or item (AC-C37). */
data class HomeDocument(
    val id: String,
    val homeId: String,
    val name: String,
    val mime: String,
    val folder: String = "",
    val roomId: String? = null,
    val itemId: String? = null,
    val size: Long = 0,
    val createdAt: Long = 0,
) {
    val isPdf: Boolean get() = mime == "application/pdf"
}
