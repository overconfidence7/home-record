package com.kurtz.homerecord.core.model

/**
 * A room on one of the home's floors, as search and room lists read it (AC-C38). Named HouseRoom so it never reads as
 * the androidx Room database. The outline stays in the plan model (PlanRoom), which decodes the stored polygon; [placed]
 * says only whether it has one (a room typed on FL-JobEdit is unplaced until it is dragged onto the plan, AC-F48).
 */
data class HouseRoom(
    val id: String,
    val floorId: String,
    val name: String,
    val kind: String = "OTHER",
    val color: Int? = null,
    val notes: String? = null,
    val placed: Boolean = false,
)
