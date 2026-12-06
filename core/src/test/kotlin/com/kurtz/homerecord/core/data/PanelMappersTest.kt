package com.kurtz.homerecord.core.data

import com.google.common.truth.Truth.assertThat
import com.kurtz.homerecord.core.model.LinkConfidence
import org.junit.Test

class PanelMappersTest {
    // AC-C41: a breaker link names the room or item it feeds, with its confidence decoded once.
    @Test fun breakerLinkCarriesTargetAndConfidence() {
        val room = BreakerLinkEntity(id = "l1", breakerId = "b1", roomId = "kitchen", endpointLabel = "Outlet left of sink", confidence = "CONFIRMED", createdAt = 1, updatedAt = 2).toBreakerLink()
        assertThat(room.breakerId).isEqualTo("b1")
        assertThat(room.targetId).isEqualTo("kitchen")
        assertThat(room.endpointLabel).isEqualTo("Outlet left of sink")
        assertThat(room.confidence).isEqualTo(LinkConfidence.CONFIRMED)

        val item = BreakerLinkEntity(id = "l2", breakerId = "b1", itemId = "fridge", confidence = "garbled", createdAt = 1, updatedAt = 2).toBreakerLink()
        assertThat(item.targetId).isEqualTo("fridge")
        assertThat(item.confidence).isEqualTo(LinkConfidence.UNKNOWN)
    }
}
