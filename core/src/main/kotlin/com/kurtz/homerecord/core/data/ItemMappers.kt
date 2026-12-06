package com.kurtz.homerecord.core.data

import com.kurtz.homerecord.core.model.Item
import com.kurtz.homerecord.core.model.ItemPhoto
import com.kurtz.homerecord.core.model.Warranty

fun ItemEntity.toItem(): Item = Item(
    id = id, homeId = homeId, roomId = roomId, category = category, subtype = subtype, name = name, make = make, model = model,
    serial = serial, manufacturedOn = manufacturedOn, purchasedOn = purchasedOn, inServiceOn = inServiceOn, priceCents = priceCents,
    vendor = vendor, manualUrl = manualUrl, notes = notes, planX = planX, planY = planY, wallId = wallId, wallX = wallX, wallY = wallY,
    poweredByBreakerId = poweredByBreakerId, shutoffItemId = shutoffItemId, createdAt = createdAt, source = source,
)

fun List<ItemEntity>.toItems(): List<Item> = map { it.toItem() }

/** Null for a photo not on an item (a room or job photo). */
fun PhotoEntity.toItemPhoto(): ItemPhoto? = itemId?.let { ItemPhoto(id = id, itemId = it, path = path, thumbPath = thumbPath, takenAt = takenAt) }

/** The stored confidence is decoded once: the stage, and the level without its review prefix. */
fun WarrantyEntity.toWarranty(): Warranty = Warranty(
    id = id, itemId = itemId, partsMonths = partsMonths, laborMonths = laborMonths, endsOn = endsOn,
    registrationRequired = registrationRequired, registered = registered, registrationUrl = registrationUrl,
    sourceUrl = sourceUrl, lookedUpAt = lookedUpAt, confidence = confidence.removePrefix(Warranty.REVIEW_PREFIX),
    summary = summary, stage = Warranty.stageOf(confidence),
)
