package com.kurtz.homerecord.core.model

/**
 * One maintenance reminder of a home (AC-C38, AC-C50): what to do, the day it is due (`yyyy-MM-dd`), how often it
 * repeats in months (null for once), when it was last done and how long it is snoozed. [itemId] links it to an item.
 */
data class Reminder(
    val id: String,
    val homeId: String,
    val itemId: String? = null,
    val title: String,
    val intervalMonths: Int? = null,
    val dueOn: String,
    val lastDoneOn: String? = null,
    val snoozedUntil: String? = null,
    val seasonal: Boolean = false,
)
