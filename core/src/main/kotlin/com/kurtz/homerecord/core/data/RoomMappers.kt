package com.kurtz.homerecord.core.data

import com.kurtz.homerecord.core.model.HouseRoom

fun RoomEntity.toHouseRoom(): HouseRoom = HouseRoom(id = id, floorId = floorId, name = name, kind = kind, color = color, notes = notes)

fun List<RoomEntity>.toHouseRooms(): List<HouseRoom> = map { it.toHouseRoom() }
