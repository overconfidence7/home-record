package com.kurtz.homerecord.housemodel.blueprint

import com.google.common.truth.Truth.assertThat
import com.kurtz.homerecord.housemodel.plan.OpeningKind
import com.kurtz.homerecord.housemodel.plan.PlanOpening
import com.kurtz.homerecord.housemodel.plan.PlanRoom
import com.kurtz.homerecord.housemodel.plan.Pt
import org.junit.Test

// AC-C13 [judge:hm-plan-name-under-door]: a room name keeps clear of the square its door swings through
class DoorSwingBoxTest {
    private fun powderRoom(vararg openings: PlanOpening) = PlanRoom(
        "p", "Powder room",
        points = listOf(Pt(0, 0), Pt(72, 0), Pt(72, 96), Pt(0, 96)),
        openings = openings.toList(),
    )

    private val door = PlanOpening("d", edgeIndex = 3, kind = OpeningKind.DOOR, offsetIn = 30, widthIn = 30, heightIn = 80)

    @Test fun doorOnTheLeftWallSwingsIntoTheRoom() {
        val box = doorSwingBox(powderRoom(door), door, z = 1f, ox = 0f, oy = 0f)
        assertThat(box).isEqualTo(LabelBox(0f, 36f, 30f, 66f))
    }

    @Test fun boxFollowsScaleAndOrigin() {
        val box = doorSwingBox(powderRoom(door), door, z = 2f, ox = 10f, oy = 5f)
        assertThat(box).isEqualTo(LabelBox(10f, 77f, 70f, 137f))
    }

    @Test fun windowsLeaveNoSwing() {
        val window = door.copy(id = "w", kind = OpeningKind.WINDOW, edgeIndex = 0)
        assertThat(doorSwingBoxes(listOf(powderRoom(window)), 1f, 0f, 0f)).isEmpty()
        assertThat(doorSwingBoxes(listOf(powderRoom(door, window)), 1f, 0f, 0f)).hasSize(1)
    }

    @Test fun nameMovesOffTheDoorSwing() {
        val room = powderRoom(door)
        val swing = doorSwingBoxes(listOf(room), 1f, 0f, 0f)
        val at = LabelPlacer.place(36f, 48f, 50f, 12f, LabelBox(0f, 0f, 72f, 96f), swing, emptyList(), 2f)
        assertThat(at).isNotNull()
        val (x, y) = at ?: return
        val name = LabelBox(x - 25f, y - 6f, x + 25f, y + 6f)
        assertThat(swing.none(name::overlaps)).isTrue()
    }
}
