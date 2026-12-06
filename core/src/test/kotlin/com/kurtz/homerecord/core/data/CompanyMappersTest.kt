package com.kurtz.homerecord.core.data

import com.google.common.truth.Truth.assertThat
import com.kurtz.homerecord.core.model.Company
import org.junit.Test

/** AC-F33: the daily log and the other company PDFs head with the Company domain model. */
class CompanyMappersTest {
    // AC-F33
    @Test fun companyRowMapsToTheDomainModel() {
        val row = CompanyEntity(
            id = "c1", name = "Ortiz Electric", trade = "Electrical", logoPath = "/files/media/logo.png", phone = "(610) 555-0142",
            email = "office@ortizelectric.com", address = "9 Lancaster Ave", settingsJson = "{\"requireGps\":true}", createdAt = 1, updatedAt = 2,
        )
        assertThat(row.toCompany()).isEqualTo(Company("c1", "Ortiz Electric", "(610) 555-0142", "office@ortizelectric.com", "/files/media/logo.png"))
    }
}
