package com.kurtz.homerecord.core.data

import com.kurtz.homerecord.core.model.Consumable
import com.kurtz.homerecord.core.model.ConsumableKind

/** An unknown kind (a newer app's value, or a hand-edited row) reads as Other. */
fun ConsumableEntity.toConsumable(): Consumable = Consumable(
    id = id, itemId = itemId, kind = runCatching { ConsumableKind.valueOf(kind) }.getOrDefault(ConsumableKind.OTHER),
    spec = spec, quantity = quantity, reorderUrl = reorderUrl,
)

fun List<ConsumableEntity>.toConsumables(): List<Consumable> = map { it.toConsumable() }
