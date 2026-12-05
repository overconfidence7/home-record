package com.kurtz.homerecord.core.data

import com.google.common.truth.Truth.assertThat
import com.kurtz.homerecord.core.model.ConsumableKind
import org.junit.Test

class UpkeepMappersTest {
    // AC-C35: the consumable keeps its spec, quantity and reorder link; the kind decodes, an unknown one reads as Other.
    @Test fun consumableCarriesFieldsAndDecodesKind() {
        val filter = ConsumableEntity("c1", "i1", "FILTER", "16x25x1 MERV 8", 2, "https://example.com/filters", 1, 1).toConsumable()
        assertThat(filter.kind).isEqualTo(ConsumableKind.FILTER)
        assertThat(filter.spec).isEqualTo("16x25x1 MERV 8")
        assertThat(filter.quantity).isEqualTo(2)
        assertThat(filter.reorderUrl).isEqualTo("https://example.com/filters")
        val odd = listOf(ConsumableEntity("c2", "i1", "GASKET", "Door gasket", 1, null, 1, 1)).toConsumables().single()
        assertThat(odd.kind).isEqualTo(ConsumableKind.OTHER)
        assertThat(odd.reorderUrl).isNull()
    }

    // AC-C36: a service visit keeps its day, contact, description and cost.
    @Test fun serviceRecordCarriesFields() {
        val visit = listOf(ServiceRecordEntity("s1", "i1", "2026-03-14", "k1", "Annual tune-up, replaced igniter", 18_900, 1, 1)).toServiceRecords().single()
        assertThat(visit.date).isEqualTo("2026-03-14")
        assertThat(visit.contactId).isEqualTo("k1")
        assertThat(visit.description).isEqualTo("Annual tune-up, replaced igniter")
        assertThat(visit.costCents).isEqualTo(18_900)
    }

    // AC-C39: a contact keeps its name, company, trade, phone, email and notes for the service picker and the Contacts screen.
    @Test fun contactCarriesFields() {
        val dale = listOf(ContactEntity("k1", "h1", "Dale Harmon", "Harmon Heating", "HVAC", "5555550142", "dale@example.com", "Ask for Dale", 1, 1)).toContacts().single()
        assertThat(dale.id).isEqualTo("k1")
        assertThat(dale.homeId).isEqualTo("h1")
        assertThat(dale.name).isEqualTo("Dale Harmon")
        assertThat(dale.company).isEqualTo("Harmon Heating")
        assertThat(dale.trade).isEqualTo("HVAC")
        assertThat(dale.phone).isEqualTo("5555550142")
        assertThat(dale.email).isEqualTo("dale@example.com")
        assertThat(dale.notes).isEqualTo("Ask for Dale")
    }
}
