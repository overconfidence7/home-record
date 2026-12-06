package com.kurtz.homerecord.core.model

/** The house a House Manual is about: name, address and the shape choices made in onboarding (AC-C1). */
data class Home(
    val id: String,
    val name: String,
    val address: String? = null,
    val lat: Double? = null,
    val lng: Double? = null,
    val houseType: String = "OTHER",
    val foundation: String = "BASEMENT",
    val attachedGarage: Boolean = false,
    val yearBuilt: Int? = null,
    val climateZone: String? = null,
    val units: String = "IMPERIAL",
    val squareFeet: Int? = null,
    val createdAt: Long = 0,
)
