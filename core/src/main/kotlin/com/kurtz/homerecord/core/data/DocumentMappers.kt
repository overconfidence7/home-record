package com.kurtz.homerecord.core.data

import com.kurtz.homerecord.core.model.HomeDocument

fun DocumentEntity.toHomeDocument(): HomeDocument = HomeDocument(
    id = id, homeId = homeId, name = name, mime = mime, folder = folder, roomId = roomId, itemId = itemId, size = size, createdAt = createdAt, path = path,
)

fun List<DocumentEntity>.toHomeDocuments(): List<HomeDocument> = map { it.toHomeDocument() }
