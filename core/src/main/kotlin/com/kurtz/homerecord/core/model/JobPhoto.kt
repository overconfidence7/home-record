package com.kurtz.homerecord.core.model

/**
 * A photo as the job screens see it (AC-F24, AC-F25, AC-F26): what was shot, where on the job, and how it pairs.
 * Storage-only columns (sync keys, raw tags and marks JSON, timestamps other than [takenAt]) stay on the entity.
 */
data class JobPhoto(
    val id: String,
    val jobId: String?,
    val roomId: String?,
    /** The job phase chip it was shot under, if any. */
    val phase: String?,
    /** Where the bytes sit on this phone; "" when the photo is on another phone and not downloaded yet. */
    val path: String,
    val thumbPath: String?,
    val takenAt: Long,
    val caption: String?,
    /** Set on an "after" shot: the "before" it pairs with. */
    val beforeOfPhotoId: String?,
    /** Marked as a Before shot, ready to be paired with an After. */
    val isBefore: Boolean,
    /** Carries arrows, circles, text or measurements. */
    val annotated: Boolean,
    val deleted: Boolean,
    val authorMemberId: String?,
)

/** A typed note or voice memo on a job day (AC-F27). */
data class JobNote(
    val id: String,
    val jobId: String,
    /** ISO `yyyy-MM-dd`. */
    val day: String,
    val text: String,
    val voicePath: String?,
    val transcript: String?,
    val createdAt: Long,
) {
    val isVoice: Boolean get() = voicePath != null
}
