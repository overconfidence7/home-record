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
}
