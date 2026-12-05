package com.kurtz.homerecord.core.data

import com.google.common.truth.Truth.assertThat
import com.kurtz.homerecord.core.model.Member
import org.junit.Test

/** AC-F13: Timesheets, Schedule, Today and Reports read company members as the Member domain model. */
class MemberMappersTest {
    // AC-F13
    @Test fun memberRowMapsToTheDomainModel() {
        val row = MemberEntity(id = "m1", companyId = "co", userId = "u1", name = "Dana Whitfield", role = "OWNER", rateCents = 4500, fcmToken = "t", createdAt = 1, updatedAt = 2)
        assertThat(row.toMember()).isEqualTo(Member("m1", "Dana Whitfield", "OWNER", deleted = false))
    }

    // AC-F13: a removed member reads as deleted so Schedule can leave them out.
    @Test fun softDeletedRowReadsAsDeleted() {
        val rows = listOf(
            MemberEntity(id = "m1", companyId = "co", name = "Sam Rivera", createdAt = 1, updatedAt = 1),
            MemberEntity(id = "m2", companyId = "co", name = "Gone Gary", createdAt = 1, updatedAt = 1, deletedAt = 9),
        )
        assertThat(rows.toMembers().map { it.deleted }).containsExactly(false, true).inOrder()
    }
}
