package com.kurtz.homerecord.core.data

import com.kurtz.homerecord.core.model.Consumable
import com.kurtz.homerecord.core.model.Contact
import com.kurtz.homerecord.core.model.ConsumableKind
import com.kurtz.homerecord.core.model.Reminder
import com.kurtz.homerecord.core.model.ServiceRecord

/** An unknown kind (a newer app's value, or a hand-edited row) reads as Other. */
fun ConsumableEntity.toConsumable(): Consumable = Consumable(
    id = id, itemId = itemId, kind = runCatching { ConsumableKind.valueOf(kind) }.getOrDefault(ConsumableKind.OTHER),
    spec = spec, quantity = quantity, reorderUrl = reorderUrl,
)

fun List<ConsumableEntity>.toConsumables(): List<Consumable> = map { it.toConsumable() }

fun ServiceRecordEntity.toServiceRecord(): ServiceRecord =
    ServiceRecord(id = id, itemId = itemId, date = date, contactId = contactId, description = description, costCents = costCents)

fun List<ServiceRecordEntity>.toServiceRecords(): List<ServiceRecord> = map { it.toServiceRecord() }

fun ContactEntity.toContact(): Contact =
    Contact(id = id, homeId = homeId, name = name, company = company, trade = trade, phone = phone, email = email, notes = notes)

fun List<ContactEntity>.toContacts(): List<Contact> = map { it.toContact() }

fun MaintenanceTaskEntity.toReminder(): Reminder = Reminder(
    id = id, homeId = homeId, itemId = itemId, title = title, intervalMonths = intervalMonths, dueOn = dueOn,
    lastDoneOn = lastDoneOn, snoozedUntil = snoozedUntil, seasonal = seasonal,
)

fun List<MaintenanceTaskEntity>.toReminders(): List<Reminder> = map { it.toReminder() }
