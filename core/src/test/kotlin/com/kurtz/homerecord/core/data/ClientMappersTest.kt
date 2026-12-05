package com.kurtz.homerecord.core.data

import com.google.common.truth.Truth.assertThat
import com.kurtz.homerecord.core.model.Client
import org.junit.Test

/** AC-F45: Field Log screens read clients as the Client domain model. */
class ClientMappersTest {
    // AC-F45
    @Test fun clientRowMapsToTheDomainModel() {
        val row = ClientEntity(
            id = "k1", companyId = "co", name = "Dana Hale", phone = "555-014-2290", email = "dana@halehome.com",
            address = "418 Maple St", createdAt = 1, updatedAt = 2,
        )
        assertThat(row.toClient()).isEqualTo(Client("k1", "Dana Hale", "555-014-2290", "dana@halehome.com", "418 Maple St", deleted = false))
    }

    // AC-F45: a soft-deleted row reads as deleted so lists can leave it out.
    @Test fun softDeletedRowReadsAsDeleted() {
        val rows = listOf(
            ClientEntity(id = "k1", companyId = "co", name = "Rivera family", createdAt = 1, updatedAt = 1),
            ClientEntity(id = "k2", companyId = "co", name = "Old client", createdAt = 1, updatedAt = 1, deletedAt = 5),
        )
        assertThat(rows.toClients().map { it.deleted }).containsExactly(false, true).inOrder()
    }
}
