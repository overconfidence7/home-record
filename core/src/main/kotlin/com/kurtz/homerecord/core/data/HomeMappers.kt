package com.kurtz.homerecord.core.data

import com.kurtz.homerecord.core.model.Home

fun HomeEntity.toHome(): Home = Home(
    id = id, name = name, address = address, lat = lat, lng = lng, houseType = houseType, foundation = foundation,
    attachedGarage = attachedGarage, yearBuilt = yearBuilt, climateZone = climateZone, units = units, squareFeet = squareFeet, createdAt = createdAt,
)
