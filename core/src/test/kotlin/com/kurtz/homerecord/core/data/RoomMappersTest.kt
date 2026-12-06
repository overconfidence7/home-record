package com.kurtz.homerecord.core.data

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class RoomMappersTest {
    // AC-C38: a room is searchable by its name and notes, so the model keeps both, with its floor and kind.
    @Test fun roomCarriesFields() {
        val room = RoomEntity(
            id = "r1", floorId = "f1", name = "Kitchen", kind = "KITCHEN", polygonJson = "[{\"x\":0,\"y\":0}]", color = 7,
            notes = "Shutoff under the sink", createdAt = 1, updatedAt = 2,
        ).toHouseRoom()
        assertThat(room.id).isEqualTo("r1")
        assertThat(room.floorId).isEqualTo("f1")
        assertThat(room.name).isEqualTo("Kitchen")
        assertThat(room.kind).isEqualTo("KITCHEN")
        assertThat(room.color).isEqualTo(7)
        assertThat(room.notes).isEqualTo("Shutoff under the sink")
        assertThat(room.placed).isTrue()
    }

    // AC-F48: a room typed on FL-JobEdit has no outline yet, so it is unplaced.
    @Test fun emptyOutlineIsUnplaced() {
        assertThat(RoomEntity(id = "r", floorId = "f", name = "Bath", createdAt = 1, updatedAt = 1).toHouseRoom().placed).isFalse()
        assertThat(RoomEntity(id = "r", floorId = "f", name = "Bath", polygonJson = " [ ] ", createdAt = 1, updatedAt = 1).toHouseRoom().placed).isFalse()
    }

    // AC-C38: the list mapper keeps every room in order.
    @Test fun listKeepsOrder() {
        val rooms = listOf(
            RoomEntity(id = "a", floorId = "f1", name = "Hall", createdAt = 1, updatedAt = 1),
            RoomEntity(id = "b", floorId = "f2", name = "Den", createdAt = 1, updatedAt = 1),
        ).toHouseRooms()
        assertThat(rooms.map { it.name }).containsExactly("Hall", "Den").inOrder()
    }
}
