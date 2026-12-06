package com.kurtz.homerecord.core.data

import com.kurtz.homerecord.core.model.Item

fun ItemEntity.toItem(): Item = Item(
    id = id, homeId = homeId, roomId = roomId, category = category, subtype = subtype, name = name, make = make, model = model,
    serial = serial, manufacturedOn = manufacturedOn, purchasedOn = purchasedOn, inServiceOn = inServiceOn, priceCents = priceCents,
    vendor = vendor, manualUrl = manualUrl, notes = notes, planX = planX, planY = planY, wallId = wallId, wallX = wallX, wallY = wallY,
    poweredByBreakerId = poweredByBreakerId, shutoffItemId = shutoffItemId, createdAt = createdAt, source = source,
)

fun List<ItemEntity>.toItems(): List<Item> = map { it.toItem() }
