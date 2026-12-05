package com.kurtz.homerecord.core.model

/** A file on a job's Files tab (AC-F19..AC-F23): a plan, permit or photo, one version of it. */
data class JobFile(
    val id: String,
    val jobId: String,
    /** Folder path, "" at the top ("Permits/2026"). */
    val folder: String,
    val name: String,
    /** Where the bytes sit on this phone, or null when they are only in the cloud. */
    val path: String?,
    val mime: String,
    val size: Long,
    val version: Int,
    /** The version this one was marked up from (AC-F21). */
    val parentFileId: String?,
    /** Member id of who added or marked it up. */
    val author: String?,
    /** Kept on this phone for offline use (AC-F20). */
    val offline: Boolean,
    val createdAt: Long,
)
