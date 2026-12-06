package com.kurtz.homerecord.housemodel.search

import com.kurtz.homerecord.core.data.BreakerSearchRow
import com.kurtz.homerecord.core.data.HomeRecordDatabase
import com.kurtz.homerecord.core.data.toConsumables
import com.kurtz.homerecord.core.data.toContacts
import com.kurtz.homerecord.core.data.toHomeDocuments
import com.kurtz.homerecord.core.data.toHouseRooms
import com.kurtz.homerecord.core.data.toItems
import com.kurtz.homerecord.core.model.Consumable
import com.kurtz.homerecord.core.model.Contact
import com.kurtz.homerecord.core.model.HomeDocument
import com.kurtz.homerecord.core.model.HouseRoom
import com.kurtz.homerecord.core.model.Item
import com.kurtz.homerecord.core.model.SearchDocument
import com.kurtz.homerecord.housemodel.overlays.Overlay
import com.kurtz.homerecord.housemodel.overlays.OverlayKind
import com.kurtz.homerecord.housemodel.overlays.toOverlay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

/**
 * [overlayKindName] is the overlay kind's shown name (string resources in the app), so "cold water" finds a pipe.
 * [breakerName] is "Breaker 14" from string resources.
 * [subtypeName] is [com.kurtz.homerecord.housemodel.items.ItemRepository.subtypeName], so "furnace" finds a furnace named "Basement unit".
 */
class SearchRepository(
    private val db: HomeRecordDatabase,
    private val overlayKindName: (OverlayKind) -> String = { it.wire },
    private val subtypeName: (String) -> String?,
    private val breakerName: (Int) -> String = { "Breaker $it" },
) {
    /** Everything searchable in the home, rebuilt when any of it changes. [pseudoNames] labels Exterior and Whole house. */
    fun observeIndex(homeId: String, pseudoNames: Map<String, String>): Flow<List<SearchDocument>> =
        combine(
            db.itemDao().observeFor(homeId).map { it.toItems() },
            db.roomDao().observeForHome(homeId).map { it.toHouseRooms() },
            db.consumableDao().observeForHome(homeId).map { it.toConsumables() },
            db.contactDao().observeFor(homeId).map { it.toContacts() },
            db.documentDao().observeFor(homeId).map { it.toHomeDocuments() },
            db.overlayDao().observeFor(homeId).map { rows -> rows.map { it.toOverlay() } },
            db.breakerDao().observeForHome(homeId),
        ) { rows ->
            @Suppress("UNCHECKED_CAST")
            SearchIndexBuilder.build(
                items = rows[0] as List<Item>,
                rooms = rows[1] as List<HouseRoom>,
                consumables = rows[2] as List<Consumable>,
                contacts = rows[3] as List<Contact>,
                documents = rows[4] as List<HomeDocument>,
                pseudoNames = pseudoNames,
                overlays = rows[5] as List<Overlay>,
                overlayKindName = overlayKindName,
                subtypeName = subtypeName,
                breakers = rows[6] as List<BreakerSearchRow>,
                breakerName = breakerName,
            )
        }
}
