package com.kurtz.homerecord.core.data

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class DocumentMappersTest {
    // AC-C37: a document keeps its name, type, folder, size and the item it is attached to for the item page.
    @Test fun documentCarriesFields() {
        val manual = listOf(
            DocumentEntity(id = "d1", homeId = "h1", itemId = "i1", folder = "Appliances", name = "Furnace manual.pdf", path = "/media/d1.pdf", mime = "application/pdf", size = 2_411_520, createdAt = 5, updatedAt = 6),
        ).toHomeDocuments().single()
        assertThat(manual.id).isEqualTo("d1")
        assertThat(manual.homeId).isEqualTo("h1")
        assertThat(manual.itemId).isEqualTo("i1")
        assertThat(manual.folder).isEqualTo("Appliances")
        assertThat(manual.name).isEqualTo("Furnace manual.pdf")
        assertThat(manual.size).isEqualTo(2_411_520)
        assertThat(manual.createdAt).isEqualTo(5)
        assertThat(manual.isPdf).isTrue()
        assertThat(manual.path).isEqualTo("/media/d1.pdf")
        val receipt = DocumentEntity(id = "d2", homeId = "h1", name = "Receipt.jpg", path = "", mime = "image/jpeg", createdAt = 1, updatedAt = 1).toHomeDocument()
        assertThat(receipt.isPdf).isFalse()
        assertThat(receipt.itemId).isNull()
        assertThat(receipt.path).isEmpty()
    }
}
