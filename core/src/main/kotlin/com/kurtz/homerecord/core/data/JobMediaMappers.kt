package com.kurtz.homerecord.core.data

import com.kurtz.homerecord.core.model.JobFile
import com.kurtz.homerecord.core.model.JobNote
import com.kurtz.homerecord.core.model.JobPhoto
import com.kurtz.homerecord.core.photo.AnnotationCodec
import com.kurtz.homerecord.core.photo.PhotoEdits

fun PhotoEntity.toJobPhoto(): JobPhoto = JobPhoto(
    id = id, jobId = jobId, roomId = roomId, phase = stage, path = path, thumbPath = thumbPath, takenAt = takenAt,
    caption = caption, beforeOfPhotoId = beforeOfPhotoId, isBefore = pairRole == PhotoEdits.BEFORE,
    annotated = AnnotationCodec.decode(annotationsJson).isNotEmpty(), deleted = deletedAt != null, authorMemberId = authorMemberId,
)

fun NoteEntity.toJobNote(): JobNote = JobNote(id, jobId, day, text, voicePath, transcript, createdAt)

fun JobFileEntity.toJobFile(): JobFile = JobFile(id, jobId, folder, name, path, mime, size, version, parentFileId, author, offline, createdAt)
