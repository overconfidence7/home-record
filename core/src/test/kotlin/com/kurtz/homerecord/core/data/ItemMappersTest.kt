package com.kurtz.homerecord.core.data

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ItemMappersTest {
    // AC-C30: the item keeps its name, category and subtype, room, plan and wall spot, make, model, serial, purchase facts,
    // manual link, notes, linked breaker and shutoff, and its source.
    @Test fun itemCarriesFields() {
        val fridge = listOf(
            ItemEntity(
                id = "i1", homeId = "h1", roomId = "r1", category = "KITCHEN", subtype = "REFRIGERATOR", name = "Refrigerator",
                make = "Whirlpool", model = "WRF555SDFZ", serial = "K12345678", manufacturedOn = "2021-03-01", purchasedOn = "2021-05-14",
                inServiceOn = "2021-05-20", priceCents = 189_900, vendor = "Lowe's", manualUrl = "https://example.com/manual.pdf",
                notes = "Water line behind the left side", planX = 200, planY = 96, wallId = "w1", wallX = 0.25f, wallY = 0.6f,
                poweredByBreakerId = "b12", shutoffItemId = "s1", createdAt = 5, updatedAt = 9, source = "field-log",
            ),
        ).toItems().single()
        assertThat(fridge.id).isEqualTo("i1")
        assertThat(fridge.homeId).isEqualTo("h1")
        assertThat(fridge.roomId).isEqualTo("r1")
        assertThat(fridge.category).isEqualTo("KITCHEN")
        assertThat(fridge.subtype).isEqualTo("REFRIGERATOR")
        assertThat(fridge.name).isEqualTo("Refrigerator")
        assertThat(fridge.make).isEqualTo("Whirlpool")
        assertThat(fridge.model).isEqualTo("WRF555SDFZ")
        assertThat(fridge.serial).isEqualTo("K12345678")
        assertThat(fridge.manufacturedOn).isEqualTo("2021-03-01")
        assertThat(fridge.purchasedOn).isEqualTo("2021-05-14")
        assertThat(fridge.inServiceOn).isEqualTo("2021-05-20")
        assertThat(fridge.priceCents).isEqualTo(189_900)
        assertThat(fridge.vendor).isEqualTo("Lowe's")
        assertThat(fridge.manualUrl).isEqualTo("https://example.com/manual.pdf")
        assertThat(fridge.notes).isEqualTo("Water line behind the left side")
        assertThat(fridge.planX).isEqualTo(200)
        assertThat(fridge.planY).isEqualTo(96)
        assertThat(fridge.wallId).isEqualTo("w1")
        assertThat(fridge.wallX).isEqualTo(0.25f)
        assertThat(fridge.wallY).isEqualTo(0.6f)
        assertThat(fridge.poweredByBreakerId).isEqualTo("b12")
        assertThat(fridge.shutoffItemId).isEqualTo("s1")
        assertThat(fridge.createdAt).isEqualTo(5)
        assertThat(fridge.source).isEqualTo("field-log")
    }

    // AC-H7: the item page's photos keep their path for the hero and the photos row; a room photo is not an item photo.
    @Test fun itemPhotoCarriesPath() {
        val photo = PhotoEntity(id = "p1", homeId = "h1", itemId = "fridge", path = "/media/p1.jpg", thumbPath = "/media/p1_t.jpg", takenAt = 42, createdAt = 1, updatedAt = 2).toItemPhoto()
        assertThat(photo?.id).isEqualTo("p1")
        assertThat(photo?.itemId).isEqualTo("fridge")
        assertThat(photo?.path).isEqualTo("/media/p1.jpg")
        assertThat(photo?.thumbPath).isEqualTo("/media/p1_t.jpg")
        assertThat(photo?.takenAt).isEqualTo(42)
        assertThat(PhotoEntity(id = "p2", homeId = "h1", roomId = "kitchen", path = "/media/p2.jpg", takenAt = 1, createdAt = 1, updatedAt = 1).toItemPhoto()).isNull()
    }

    // AC-C34: the stored confidence decodes once: a queued lookup, found terms awaiting review (level without the prefix),
    // and confirmed terms; the parts, labor, summary, source, lookup date and registration carry over.
    @Test fun warrantyDecodesStage() {
        val row = WarrantyEntity(
            id = "w1", itemId = "fridge", partsMonths = 120, laborMonths = 12, endsOn = "2031-05-20", registrationRequired = true,
            registered = true, registrationUrl = "https://example.com/register", sourceUrl = "https://example.com/terms",
            lookedUpAt = 77, confidence = "HIGH", summary = "10-year sealed system", createdAt = 1, updatedAt = 2,
        )
        val w = row.toWarranty()
        assertThat(w.id).isEqualTo("w1")
        assertThat(w.itemId).isEqualTo("fridge")
        assertThat(w.partsMonths).isEqualTo(120)
        assertThat(w.laborMonths).isEqualTo(12)
        assertThat(w.endsOn).isEqualTo("2031-05-20")
        assertThat(w.registrationRequired).isTrue()
        assertThat(w.registered).isTrue()
        assertThat(w.registrationUrl).isEqualTo("https://example.com/register")
        assertThat(w.sourceUrl).isEqualTo("https://example.com/terms")
        assertThat(w.lookedUpAt).isEqualTo(77)
        assertThat(w.summary).isEqualTo("10-year sealed system")
        assertThat(w.confidence).isEqualTo("HIGH")
        assertThat(w.stage).isEqualTo(com.kurtz.homerecord.core.model.WarrantyStage.Confirmed)
        val review = row.copy(confidence = "REVIEW_MEDIUM").toWarranty()
        assertThat(review.stage).isEqualTo(com.kurtz.homerecord.core.model.WarrantyStage.AwaitingReview)
        assertThat(review.confidence).isEqualTo("MEDIUM")
        assertThat(row.copy(confidence = "PENDING").toWarranty().stage).isEqualTo(com.kurtz.homerecord.core.model.WarrantyStage.Queued)
    }
}
