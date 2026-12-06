package com.kurtz.homerecord.core.model

/**
 * One item of a home (AC-C30): what it is, the room it is in, its spot on the plan (inches) and on a wall (x 0..1 left to
 * right seen from the room, y 0 ceiling to 1 floor), the make/model/purchase facts and its linked breaker and shutoff.
 * [category] and [subtype] are the stored ids ([ItemCategory.fromId], [ItemCategory.subtype]).
 */
data class Item(
    val id: String,
    val homeId: String,
    val roomId: String? = null,
    val category: String,
    val subtype: String,
    val name: String,
    val make: String? = null,
    val model: String? = null,
    val serial: String? = null,
    val manufacturedOn: String? = null,
    val purchasedOn: String? = null,
    val inServiceOn: String? = null,
    val priceCents: Long? = null,
    val vendor: String? = null,
    val manualUrl: String? = null,
    val notes: String? = null,
    val planX: Int? = null,
    val planY: Int? = null,
    val wallId: String? = null,
    val wallX: Float? = null,
    val wallY: Float? = null,
    val poweredByBreakerId: String? = null,
    val shutoffItemId: String? = null,
    val createdAt: Long,
    val source: String,
)

/** A photo on the item page (AC-H7): the hero and the photos row. Sync keys and tags stay on the entity. */
data class ItemPhoto(
    val id: String,
    val itemId: String,
    /** Where the bytes sit on this phone; "" when the photo is on another phone and not downloaded yet. */
    val path: String,
    val thumbPath: String?,
    val takenAt: Long,
)
