package com.kurtz.homerecord.core.data

import com.google.common.truth.Truth.assertThat
import com.kurtz.homerecord.core.photo.Annotation
import com.kurtz.homerecord.core.photo.AnnotationCodec
import com.kurtz.homerecord.core.photo.NormPoint
import com.kurtz.homerecord.core.photo.PhotoEdits
import org.junit.Test

// AC-F24, AC-F25, AC-F26, AC-F27: job photos, notes and files reach the screens as domain models ([cr:no-domain-models])
class JobMediaMappersTest {
    @Test fun photoKeepsWhatTheJobScreensShow() {
        val row = PhotoEntity(
            id = "p1", homeId = "h1", roomId = "r1", jobId = "j1", stage = "Rough-in", path = "/m/p1.jpg", thumbPath = "/m/p1_t.jpg",
            r2Key = "c1/photo/p1/p1.jpg", takenAt = 5, caption = "Panel", beforeOfPhotoId = "p0", pairRole = PhotoEdits.BEFORE,
            annotationsJson = AnnotationCodec.encode(listOf(Annotation.Circle(NormPoint(0.5f, 0.5f), 0.1f))),
            createdAt = 5, updatedAt = 6, deletedAt = 9, authorMemberId = "u1",
        )
        val photo = row.toJobPhoto()
        assertThat(photo.phase).isEqualTo("Rough-in")
        assertThat(photo.thumbPath).isEqualTo("/m/p1_t.jpg")
        assertThat(photo.beforeOfPhotoId).isEqualTo("p0")
        assertThat(photo.isBefore).isTrue()
        assertThat(photo.annotated).isTrue()
        assertThat(photo.deleted).isTrue()
        assertThat(photo.authorMemberId).isEqualTo("u1")
    }

    @Test fun plainPhotoIsNotBeforeAnnotatedOrDeleted() {
        val photo = PhotoEntity(id = "p2", homeId = "h1", path = "", takenAt = 1, createdAt = 1, updatedAt = 1).toJobPhoto()
        assertThat(photo.isBefore).isFalse()
        assertThat(photo.annotated).isFalse()
        assertThat(photo.deleted).isFalse()
    }

    @Test fun noteKnowsVoiceFromTyped() {
        val memo = NoteEntity(id = "n1", jobId = "j1", day = "2026-12-05", voicePath = "/m/n1.m4a", transcript = "Order the vanity", createdAt = 3, updatedAt = 3).toJobNote()
        val typed = NoteEntity(id = "n2", jobId = "j1", day = "2026-12-05", text = "Set the base cabinets", createdAt = 4, updatedAt = 4).toJobNote()
        assertThat(memo.isVoice).isTrue()
        assertThat(memo.transcript).isEqualTo("Order the vanity")
        assertThat(typed.isVoice).isFalse()
        assertThat(typed.text).isEqualTo("Set the base cabinets")
    }

    // AC-F21, AC-F23
    @Test fun fileKeepsVersionFolderAndOfflineState() {
        val file = JobFileEntity(
            id = "f2", jobId = "j1", folder = "Plans", name = "Kitchen elevations.pdf", path = "/m/f2.pdf", r2Key = "c1/job_file/f2/f2.pdf",
            mime = "application/pdf", size = 48_213, version = 2, parentFileId = "f1", author = "u-dee", offline = true, createdAt = 7, updatedAt = 8,
        ).toJobFile()
        assertThat(file.folder).isEqualTo("Plans")
        assertThat(file.version).isEqualTo(2)
        assertThat(file.parentFileId).isEqualTo("f1")
        assertThat(file.author).isEqualTo("u-dee")
        assertThat(file.offline).isTrue()
        assertThat(file.createdAt).isEqualTo(7)
    }
}
