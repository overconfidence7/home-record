package com.kurtz.homerecord.housemodel.items

import com.kurtz.homerecord.core.model.Shutoff
import com.kurtz.homerecord.core.model.ShutoffGroups
import com.kurtz.homerecord.core.model.ShutoffSection
import com.kurtz.homerecord.housemodel.panel.isPanelSubtype
import kotlinx.coroutines.ExperimentalCoroutinesApi
import com.kurtz.homerecord.core.units.Money
import androidx.room.withTransaction
import com.kurtz.homerecord.core.Ids
import com.kurtz.homerecord.core.data.ConsumableEntity
import com.kurtz.homerecord.core.data.HomeRecordDatabase
import com.kurtz.homerecord.core.data.ItemEntity
import com.kurtz.homerecord.core.data.MaintenanceTaskEntity
import com.kurtz.homerecord.core.data.toItem
import com.kurtz.homerecord.core.data.toItemPhoto
import com.kurtz.homerecord.core.data.toReminders
import com.kurtz.homerecord.core.data.toWarranty
import com.kurtz.homerecord.core.model.Item
import com.kurtz.homerecord.core.data.PhotoEntity
import com.kurtz.homerecord.core.model.ItemCategory
import com.kurtz.homerecord.core.model.WarrantyStatus
import com.kurtz.homerecord.housemodel.plan.PlanCodec
import com.kurtz.homerecord.housemodel.plan.PlanRoom
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.time.LocalDate

/** "Exterior" and "Whole house" stand in for a room (AC-C30); their ids are reserved and never collide with UUIDs. */
object PseudoRooms {
    const val EXTERIOR = "pseudo:exterior"
    const val WHOLE_HOUSE = "pseudo:whole_house"
    fun isPseudo(roomId: String?) = roomId == EXTERIOR || roomId == WHOLE_HOUSE
}

enum class PhotoKind(val tag: String) {
    DATA_PLATE("data-plate"), ITEM("item");

    companion object {
        fun fromTagsJson(json: String) = entries.firstOrNull { "\"${it.tag}\"" in json } ?: ITEM
    }
}

/** A photo on the form; [id] is null until it is saved. */
data class DraftPhoto(val id: String?, val path: String, val kind: PhotoKind)

/** What the ItemEdit form holds. [id] is null for a new item. */
data class ItemDraft(
    val id: String? = null,
    val subtypeId: String? = null,
    val roomId: String? = null,
    val name: String = "",
    val make: String = "",
    val model: String = "",
    val serial: String = "",
    val manufacturedOn: String = "",
    val purchasedOn: String = "",
    val inServiceOn: String = "",
    val price: String = "",
    val vendor: String = "",
    val manualUrl: String = "",
    val notes: String = "",
    val photos: List<DraftPhoto> = emptyList(),
) {
    /** Price in cents, or null when blank or not a number. */
    val priceCents: Long? get() = Money.parseCents(price)

    fun errors(): Set<ItemField> = buildSet {
        if (subtypeId == null || ItemCategory.subtype(subtypeId) == null) add(ItemField.SUBTYPE)
        if (roomId.isNullOrBlank()) add(ItemField.ROOM)
        if (name.isBlank()) add(ItemField.NAME)
        if (price.isNotBlank() && priceCents == null) add(ItemField.PRICE)
        listOf(ItemField.MANUFACTURED to manufacturedOn, ItemField.PURCHASED to purchasedOn, ItemField.IN_SERVICE to inServiceOn)
            .forEach { (f, v) -> if (v.isNotBlank() && !isIsoDate(v)) add(f) }
    }
}

enum class ItemField { SUBTYPE, ROOM, NAME, PRICE, MANUFACTURED, PURCHASED, IN_SERVICE }

internal fun isIsoDate(s: String) = runCatching { LocalDate.parse(s) }.isSuccess

/** Everything the item page shows; [warranty] is null until one is looked up or entered (AC-H7). */
data class ItemDetail(
    val item: Item,
    val category: ItemCategory,
    val subtypeLabel: String,
    val roomName: String,
    val warranty: com.kurtz.homerecord.core.model.Warranty?,
    val status: WarrantyStatus,
    val photos: List<com.kurtz.homerecord.core.model.ItemPhoto>,
    /** The wall the item hangs on (AC-C30 position), named as the room page names it; null when it is not on a wall. */
    val wall: com.kurtz.homerecord.housemodel.walls.RoomWall? = null,
)

/**
 * Items for a home. Creating one seeds the consumables and reminders its subtype calls for (AC-C30, AC-C35).
 * [onChange] is called with the entity name and id after every write so the sync outbox can pick it up.
 */
/** [strings] resolves a string resource (Resources::getString): item type names and seeded upkeep text (cr:seed-strings). */
class ItemRepository(
    private val db: HomeRecordDatabase,
    private val strings: (Int) -> String,
    private val now: () -> Long = System::currentTimeMillis,
    private val today: () -> LocalDate = LocalDate::now,
    /** The app stamped on new rows: House Manual, or Field Log for items installed on a job (T062, AC-F50). */
    private val source: String = com.kurtz.homerecord.core.data.Sources.HOUSE_MANUAL,
    private val onChange: suspend (entity: String, id: String) -> Unit = { _, _ -> },
    /** Queues a new item photo's file for upload (Field Log sends it to the company's media, r12:fl-item-photo-upload). */
    private val queuePhotoUpload: suspend (photoId: String, path: String) -> Unit = { _, _ -> },
) {
    suspend fun get(id: String): ItemEntity? = db.itemDao().get(id)

    /** The type's display name, which a new item takes as its name until the homeowner writes one. */
    fun subtypeName(subtypeId: String): String? = ItemCategory.subtype(subtypeId)?.let { strings(it.labelRes) }

    /** Items the home holds now (not deleted); the free tier's limit counts these. */
    suspend fun count(homeId: String): Int = db.itemDao().observeFor(homeId).first().size

    /** Live shutoff items of the home, for the Emergency widget's count (AC-H11). */
    suspend fun countShutoffs(homeId: String): Int =
        db.itemDao().observeFor(homeId).first().count { ItemCategory.orOther(it.category) == ItemCategory.SHUTOFFS }

    /** Breaker panels the home holds now, leaving out [exceptItemId] (the item being edited); the free tier allows one (AC-H18). */
    suspend fun countPanels(homeId: String, exceptItemId: String? = null): Int =
        db.itemDao().observeFor(homeId).first().count { isPanelSubtype(it.subtype) && it.id != exceptItemId }

    /** Every live item of the home as list rows; warranty status is as of today. [pseudoNames] labels Exterior and Whole house. */
    fun observeRows(homeId: String, pseudoNames: Map<String, String>): Flow<List<ItemRow>> =
        combine(db.itemDao().observeFor(homeId), db.roomDao().observeForHome(homeId), db.warrantyDao().observeAll()) { items, rooms, warranties ->
            val roomNames = rooms.associate { it.id to it.name }
            val endsOn = warranties.associate { it.itemId to it.endsOn }
            val todayIso = today().toString()
            items.map { i ->
                ItemRow(
                    id = i.id, name = i.name, make = i.make, model = i.model, category = ItemCategory.orOther(i.category),
                    subtypeId = i.subtype, roomId = i.roomId,
                    roomName = i.roomId?.let { roomNames[it] ?: pseudoNames[it] }.orEmpty(),
                    warranty = WarrantyStatus.of(endsOn[i.id], todayIso), createdAt = i.createdAt,
                )
            }
        }

    /**
     * HM-Emergency (AC-C44): the home's live shutoff items, grouped Water / Gas / Electrical / HVAC / Other with mains
     * first. A shutoff's instructions are its notes and its photo the first photo taken of it.
     */
    fun observeShutoffs(homeId: String, pseudoNames: Map<String, String>): Flow<List<ShutoffSection>> =
        combine(db.itemDao().observeFor(homeId), db.roomDao().observeForHome(homeId), db.photoDao().observeFor(homeId)) { items, rooms, photos ->
            val roomNames = rooms.associate { it.id to it.name }
            val firstPhoto = photos.filter { it.itemId != null && it.path.isNotEmpty() }.groupBy { it.itemId }.mapValues { (_, p) -> p.first().path }
            val shutoffs = items.filter { ItemCategory.orOther(it.category) == ItemCategory.SHUTOFFS }.map { i ->
                Shutoff(
                    itemId = i.id, name = i.name, subtypeId = i.subtype,
                    roomName = i.roomId?.let { roomNames[it] ?: pseudoNames[it] }.orEmpty(),
                    instructions = i.notes.orEmpty().trim(), photoPath = firstPhoto[i.id], createdAt = i.createdAt,
                )
            }
            ShutoffGroups.sections(shutoffs)
        }

    /** HM-Home: attention rows, recent items and the shutoff count, as of today (AC-H2). */
    fun observeHomeSummary(homeId: String, pseudoNames: Map<String, String>): Flow<com.kurtz.homerecord.housemodel.home.HomeSummary> =
        combine(observeRows(homeId, pseudoNames), db.maintenanceTaskDao().observeFor(homeId)) { rows, tasks ->
            com.kurtz.homerecord.housemodel.home.HomeSummaryBuilder.build(rows, tasks.toReminders(), today())
        }

    /** The item page; emits null when the item is gone. */
    fun observeDetail(id: String, homeId: String, pseudoNames: Map<String, String>): Flow<ItemDetail?> =
        combine(
            db.itemDao().observeOne(id), db.roomDao().observeForHome(homeId),
            db.warrantyDao().observeFor(id), db.photoDao().observeForItem(id),
        ) { item, rooms, warranties, photos ->
            item ?: return@combine null
            val warranty = warranties.firstOrNull()
            val subtype = ItemCategory.subtype(item.subtype)
            ItemDetail(
                item = item.toItem(), category = ItemCategory.orOther(item.category), subtypeLabel = subtype?.let { strings(it.labelRes) } ?: item.subtype,
                roomName = item.roomId?.let { rid -> rooms.firstOrNull { it.id == rid }?.name ?: pseudoNames[rid] }.orEmpty(),
                warranty = warranty?.toWarranty(), status = WarrantyStatus.of(warranty?.endsOn, today().toString()), photos = photos.mapNotNull { it.toItemPhoto() },
                wall = item.wallId?.let { wid ->
                    item.roomId?.let { rid -> com.kurtz.homerecord.housemodel.walls.RoomWalls.build(db.wallDao().listFor(rid), emptyList()).firstOrNull { it.id == wid } }
                },
            )
        }

    /** Copies the item's details under "[name] [copySuffix]"; photos stay with the original. Returns the new id. */
    suspend fun duplicate(id: String, copySuffix: String): String? {
        val item = get(id) ?: return null
        val draft = draftFor(id)?.copy(id = null, photos = emptyList()) ?: return null
        return save(item.homeId, draft.copy(name = "${draft.name} $copySuffix"))
    }

    /** One item as it changes; null once it is deleted. */
    fun observeItem(id: String): Flow<Item?> = db.itemDao().observeOne(id).map { it?.toItem() }

    /**
     * Places item [itemId] at [place] on the plan, moving it into that room (AC-C30 position), or takes it off the plan
     * when [place] is null (it keeps its room).
     */
    suspend fun setPlanSpot(itemId: String, place: ItemPlace?) {
        val item = get(itemId) ?: return
        val moved = place != null && place.roomId != item.roomId
        db.itemDao().upsert(
            item.copy(
                roomId = place?.roomId ?: item.roomId, planX = place?.xIn, planY = place?.yIn,
                // A spot picked on the plan replaces a spot on a wall.
                wallId = item.wallId.takeIf { !moved && place == null }, wallX = null, wallY = null, updatedAt = now(),
            ),
        )
        onChange("item", itemId)
    }

    /**
     * Hangs item [itemId] on wall [wallId] at wall-space ([x], [y]) (AC-C30 position): the item moves into the wall's room,
     * keeps the spot on the wall for the 3D view (AC-C23) and gets the plan spot just inside that wall for the blueprint.
     * Returns false when the wall or its room is gone.
     */
    suspend fun setWallSpot(itemId: String, wallId: String, x: Float, y: Float): Boolean {
        val item = get(itemId) ?: return false
        val wall = db.wallDao().get(wallId) ?: return false
        val room = db.roomDao().get(wall.roomId) ?: return false
        val wx = x.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: return false
        val wy = y.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: return false
        val plan = PlanRoom(room.id, room.name, points = PlanCodec.decode(room.polygonJson))
        val spot = ItemPlacement.onWall(plan, wall.edgeIndex, wx) ?: return false
        db.itemDao().upsert(
            item.copy(
                roomId = room.id, planX = spot.xIn, planY = spot.yIn, wallId = wallId, wallX = wx, wallY = wy, updatedAt = now(),
            ),
        )
        onChange("item", itemId)
        return true
    }

    /**
     * Moves item [itemId] to room [roomId] (item page overflow "Move to room", SPEC HM-Item): a room of the item's own home,
     * or Exterior / Whole house. The plan and wall spots belonged to the old room, so they are cleared. Returns false when
     * the item or the room is gone or the room is in another home; moving to the room it is already in changes nothing.
     */
    suspend fun moveToRoom(itemId: String, roomId: String): Boolean {
        val item = get(itemId) ?: return false
        if (!PseudoRooms.isPseudo(roomId)) {
            val room = db.roomDao().get(roomId) ?: return false
            val floor = db.floorDao().get(room.floorId) ?: return false
            if (floor.homeId != item.homeId) return false
        }
        if (item.roomId == roomId) return true
        db.itemDao().upsert(item.copy(roomId = roomId, planX = null, planY = null, wallId = null, wallX = null, wallY = null, updatedAt = now()))
        onChange("item", itemId)
        return true
    }

    /** The shutoff that isolates item [itemId] (AC-C45); null when none is linked or that shutoff was deleted. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeShutoffFor(itemId: String): Flow<com.kurtz.homerecord.core.model.LinkedShutoff?> =
        db.itemDao().observeOne(itemId).map { it?.shutoffItemId }.distinctUntilChanged()
            .flatMapLatest { sid -> sid?.let { db.itemDao().observeOne(it) } ?: flowOf(null) }
            .map { row -> row?.let { com.kurtz.homerecord.core.model.LinkedShutoff(it.id, it.name) } }
            .distinctUntilChanged()

    /**
     * Links item [itemId] to the shutoff that isolates it (AC-C45), or clears the link when [shutoffId] is null. Only a
     * live Shutoffs item of the same home counts, and a shutoff never isolates itself; returns false when refused.
     */
    suspend fun setShutoff(itemId: String, shutoffId: String?): Boolean {
        val item = get(itemId) ?: return false
        if (shutoffId != null) {
            val shutoff = get(shutoffId) ?: return false
            if (shutoffId == itemId || shutoff.homeId != item.homeId || ItemCategory.orOther(shutoff.category) != ItemCategory.SHUTOFFS) return false
        }
        if (item.shutoffItemId == shutoffId) return true
        db.itemDao().upsert(item.copy(shutoffItemId = shutoffId, updatedAt = now()))
        onChange("item", itemId)
        return true
    }

    /** The Registered toggle on the warranty section (AC-C33). No-op when the item has no warranty row. */
    suspend fun setRegistered(itemId: String, registered: Boolean) {
        val w = db.warrantyDao().listFor(itemId).firstOrNull() ?: return
        db.warrantyDao().upsert(w.copy(registered = registered, updatedAt = now()))
        onChange("warranty", w.id)
    }

    suspend fun draftFor(id: String): ItemDraft? = get(id)?.let {
        ItemDraft(
            id = it.id, subtypeId = it.subtype, roomId = it.roomId, name = it.name, make = it.make.orEmpty(),
            model = it.model.orEmpty(), serial = it.serial.orEmpty(), manufacturedOn = it.manufacturedOn.orEmpty(),
            purchasedOn = it.purchasedOn.orEmpty(), inServiceOn = it.inServiceOn.orEmpty(),
            price = it.priceCents?.let { c -> "${c / 100}.${(c % 100).toString().padStart(2, '0')}" }.orEmpty(),
            vendor = it.vendor.orEmpty(), manualUrl = it.manualUrl.orEmpty(), notes = it.notes.orEmpty(),
            photos = db.photoDao().listForItem(id).map { p -> DraftPhoto(p.id, p.path, PhotoKind.fromTagsJson(p.tagsJson)) },
        )
    }

    /** Saves a valid draft; returns the item id, or null when [ItemDraft.errors] is not empty. */
    suspend fun save(homeId: String, draft: ItemDraft): String? {
        if (draft.errors().isNotEmpty()) return null
        val subtype = ItemCategory.subtype(draft.subtypeId ?: return null) ?: return null
        val at = now()
        val existing = draft.id?.let { db.itemDao().get(it) }
        val id = existing?.id ?: Ids.newId()
        db.withTransaction {
            db.itemDao().upsert(
                ItemEntity(
                    id = id, homeId = homeId, roomId = draft.roomId, category = subtype.category.name, subtype = subtype.id,
                    name = draft.name.trim(), make = draft.make.clean(), model = draft.model.clean(), serial = draft.serial.clean(),
                    manufacturedOn = draft.manufacturedOn.clean(), purchasedOn = draft.purchasedOn.clean(),
                    inServiceOn = draft.inServiceOn.clean(), priceCents = draft.priceCents, vendor = draft.vendor.clean(),
                    manualUrl = draft.manualUrl.clean(), notes = draft.notes.clean(),
                    // The spot belongs to the room it was placed in: moving the item to another room takes it off the plan.
                    planX = existing?.planX?.takeIf { existing.roomId == draft.roomId },
                    planY = existing?.planY?.takeIf { existing.roomId == draft.roomId },
                    wallId = existing?.wallId?.takeIf { existing.roomId == draft.roomId },
                    wallX = existing?.wallX?.takeIf { existing.roomId == draft.roomId },
                    wallY = existing?.wallY?.takeIf { existing.roomId == draft.roomId },
                    poweredByBreakerId = existing?.poweredByBreakerId, shutoffItemId = existing?.shutoffItemId,
                    createdAt = existing?.createdAt ?: at, updatedAt = at, source = existing?.source ?: source,
                ),
            )
            onChange("item", id)
            if (existing == null) seedDefaults(homeId, id, subtype, at)
            savePhotos(homeId, id, draft, at)
        }
        return id
    }

    private suspend fun savePhotos(homeId: String, itemId: String, draft: ItemDraft, at: Long) {
        val kept = draft.photos.mapNotNull { it.id }.toSet()
        db.photoDao().listForItem(itemId).filter { it.id !in kept }.forEach {
            db.photoDao().softDelete(it.id, at)
            onChange("photo", it.id)
        }
        draft.photos.filter { it.id == null }.forEach {
            val pid = Ids.newId()
            db.photoDao().upsert(
                PhotoEntity(
                    id = pid, homeId = homeId, roomId = draft.roomId?.takeUnless(PseudoRooms::isPseudo), itemId = itemId,
                    path = it.path, takenAt = at, tagsJson = "[\"${it.kind.tag}\"]", createdAt = at, updatedAt = at, source = source,
                ),
            )
            onChange("photo", pid)
            if (it.path.isNotEmpty()) queuePhotoUpload(pid, it.path)
        }
    }

    private suspend fun seedDefaults(homeId: String, itemId: String, subtype: com.kurtz.homerecord.core.model.ItemSubtype, at: Long) {
        subtype.consumables.forEach {
            val cid = Ids.newId()
            db.consumableDao().upsert(ConsumableEntity(id = cid, itemId = itemId, kind = it.kind.name, spec = strings(it.specRes), createdAt = at, updatedAt = at, source = source))
            onChange("consumable", cid)
        }
        subtype.reminders.forEach {
            val tid = Ids.newId()
            db.maintenanceTaskDao().upsert(
                MaintenanceTaskEntity(
                    id = tid, homeId = homeId, itemId = itemId, title = strings(it.titleRes), intervalMonths = it.intervalMonths,
                    dueOn = today().plusMonths(it.intervalMonths.toLong()).toString(), createdAt = at, updatedAt = at, source = source,
                ),
            )
            onChange("maintenance_task", tid)
        }
    }

    /**
     * Soft deletes the item with its warranty, consumables, service history, reminders, photos and panel, in one
     * transaction (cr:item-delete-cascade). Documents and overlays stay in the home with the link cleared, breaker
     * links go, and items that named it as their shutoff lose that link.
     */
    suspend fun delete(id: String) {
        val at = now()
        db.withTransaction {
            db.warrantyDao().listFor(id).forEach { db.warrantyDao().softDelete(it.id, at); onChange("warranty", it.id) }
            db.consumableDao().listFor(id).forEach { db.consumableDao().softDelete(it.id, at); onChange("consumable", it.id) }
            db.serviceRecordDao().listFor(id).forEach { db.serviceRecordDao().softDelete(it.id, at); onChange("service_record", it.id) }
            db.maintenanceTaskDao().listForItem(id).forEach { db.maintenanceTaskDao().softDelete(it.id, at); onChange("maintenance_task", it.id) }
            db.photoDao().listForItem(id).forEach { db.photoDao().softDelete(it.id, at); onChange("photo", it.id) }
            db.breakerLinkDao().listForItem(id).forEach { db.breakerLinkDao().softDelete(it.id, at); onChange("breaker_link", it.id) }
            db.panelDao().listFor(id).forEach { panel ->
                db.breakerDao().listFor(panel.id).forEach { b ->
                    db.breakerLinkDao().listFor(b.id).forEach { db.breakerLinkDao().softDelete(it.id, at); onChange("breaker_link", it.id) }
                    db.breakerDao().softDelete(b.id, at)
                    onChange("breaker", b.id)
                }
                db.panelDao().softDelete(panel.id, at)
                onChange("panel", panel.id)
            }
            db.documentDao().listForItem(id).forEach { db.documentDao().upsert(it.copy(itemId = null, updatedAt = at)); onChange("document", it.id) }
            db.overlayDao().listForItem(id).forEach { db.overlayDao().upsert(it.copy(itemId = null, updatedAt = at)); onChange("overlay", it.id) }
            db.itemDao().listByShutoff(id).forEach { db.itemDao().upsert(it.copy(shutoffItemId = null, updatedAt = at)); onChange("item", it.id) }
            db.itemDao().softDelete(id, at)
            onChange("item", id)
        }
    }

    private fun String.clean() = trim().takeIf { it.isNotEmpty() }
}
