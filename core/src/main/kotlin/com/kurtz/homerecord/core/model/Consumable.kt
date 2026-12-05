package com.kurtz.homerecord.core.model

/** A consumable on an item (AC-C35): what to buy, how many, and where to reorder it. */
data class Consumable(
    val id: String,
    val itemId: String,
    val kind: ConsumableKind,
    val spec: String,
    val quantity: Int = 1,
    val reorderUrl: String? = null,
)
