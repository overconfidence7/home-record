package com.kurtz.homerecord.core.photo

import com.kurtz.homerecord.core.media.MediaUploader

/** Where a file's upload to R2 stands, for the row on the Files tab (AC-F19). */
enum class UploadStatus {
    None, Waiting, Uploading, Failed, Uploaded;

    companion object {
        /** A `media_upload` row's state as the file list shows it; "uploaded" means the bytes are already in R2. */
        fun of(state: String?): UploadStatus = when (state) {
            null -> None
            "uploading" -> Uploading
            "failed" -> Failed
            "done", MediaUploader.STATE_UPLOADED -> Uploaded
            else -> Waiting
        }
    }
}
