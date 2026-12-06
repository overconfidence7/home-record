package com.kurtz.homerecord.core.data

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class HomeMappersTest {
    // AC-C1: the home keeps its name, address and the house type and foundation picked in onboarding.
    @Test fun homeCarriesFields() {
        val home = HomeEntity(
            id = "h1", name = "Maple Street", address = "14 Maple St", lat = 41.5, lng = -81.7, houseType = "CAPE_COD", foundation = "CRAWLSPACE",
            attachedGarage = true, yearBuilt = 1952, climateZone = "5A", units = "METRIC", squareFeet = 1640, createdAt = 3, updatedAt = 9,
        ).toHome()
        assertThat(home.id).isEqualTo("h1")
        assertThat(home.name).isEqualTo("Maple Street")
        assertThat(home.address).isEqualTo("14 Maple St")
        assertThat(home.houseType).isEqualTo("CAPE_COD")
        assertThat(home.foundation).isEqualTo("CRAWLSPACE")
        assertThat(home.attachedGarage).isTrue()
        assertThat(home.yearBuilt).isEqualTo(1952)
        assertThat(home.climateZone).isEqualTo("5A")
        assertThat(home.units).isEqualTo("METRIC")
        assertThat(home.squareFeet).isEqualTo(1640)
        assertThat(home.createdAt).isEqualTo(3)
    }
}
