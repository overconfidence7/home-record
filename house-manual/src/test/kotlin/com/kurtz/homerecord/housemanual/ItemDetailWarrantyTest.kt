package com.kurtz.homerecord.housemanual

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.kurtz.homerecord.core.company.ApiFailure
import com.kurtz.homerecord.core.company.ApiResult
import com.kurtz.homerecord.core.data.HomeRecordDatabase
import com.kurtz.homerecord.core.testing.AcceptanceCriterion
import com.kurtz.homerecord.core.warranty.WarrantyLookupApi
import com.kurtz.homerecord.core.warranty.WarrantyTerms
import com.kurtz.homerecord.housemanual.items.ItemDetailEvent
import com.kurtz.homerecord.housemanual.items.ItemDetailNav
import com.kurtz.homerecord.housemanual.items.ItemDetailViewModel
import com.kurtz.homerecord.housemanual.items.RecallUi
import com.kurtz.homerecord.housemanual.items.UpkeepDelete
import com.kurtz.homerecord.housemanual.items.LookupNote
import com.kurtz.homerecord.housemodel.items.ItemDraft
import com.kurtz.homerecord.housemodel.items.ItemRepository
import com.kurtz.homerecord.housemodel.items.PseudoRooms
import com.kurtz.homerecord.housemodel.items.WarrantyLookupRepository
import com.kurtz.homerecord.housemodel.upkeep.ConsumableDraft
import com.kurtz.homerecord.housemodel.upkeep.ServiceDraft
import com.kurtz.homerecord.housemodel.upkeep.UpkeepRepository
import java.time.LocalDate
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class ItemDetailWarrantyTest {
    private lateinit var db: HomeRecordDatabase
    private lateinit var items: ItemRepository
    private lateinit var lookup: WarrantyLookupRepository
    private lateinit var docs: com.kurtz.homerecord.housemodel.documents.DocumentRepository
    private var result: ApiResult<WarrantyTerms> = ApiResult.Ok(WarrantyTerms(partsMonths = 72, laborMonths = 12, confidence = "HIGH", sourceUrl = "https://rheem.com/w"))
    private val vms = mutableListOf<ItemDetailViewModel>()
    private val slowImport = kotlinx.coroutines.CompletableDeferred<Unit>()

    @Before fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), HomeRecordDatabase::class.java)
            .allowMainThreadQueries().build()
        items = ItemRepository(db, ApplicationProvider.getApplicationContext<Context>().resources::getString, today = { LocalDate.of(2026, 10, 24) })
        docs = com.kurtz.homerecord.housemodel.documents.DocumentRepository(
            db,
            object : com.kurtz.homerecord.core.media.DocumentFiles {
                override suspend fun import(uri: String) =
                    if (uri == "u/slow.pdf") slowImport.await().let { com.kurtz.homerecord.core.media.StoredDocument("documents/s.pdf", "Slow manual.pdf", "application/pdf", 4096) }
                    else if (uri == "u/manual.pdf") com.kurtz.homerecord.core.media.StoredDocument("documents/a.pdf", "Water heater manual.pdf", "application/pdf", 2048)
                    else if (uri == "u/notes.txt") com.kurtz.homerecord.core.media.StoredDocument("documents/c.txt", "notes.txt", "text/plain", 10) else null
                override fun discard(path: String) = Unit
            },
        )
        lookup = WarrantyLookupRepository(db, object : WarrantyLookupApi {
            override suspend fun lookup(make: String, model: String, category: String?, serial: String?) = result
        })
    }

    @After fun tearDown() {
        runBlocking { vms.forEach { it.viewModelScope.coroutineContext[Job]?.cancelAndJoin() } }
        db.close()
        Dispatchers.resetMain()
    }

    private suspend fun heater(model: String = "XG50T06"): String =
        items.save("h1", ItemDraft(subtypeId = "water_heater", roomId = PseudoRooms.WHOLE_HOUSE, name = "Water heater", make = "Rheem", model = model, inServiceOn = "2024-01-15")).orEmpty()

    private var recallResult: ApiResult<List<com.kurtz.homerecord.core.lookup.RecallInfo>> = ApiResult.Ok(emptyList())
    private val recallApi = object : com.kurtz.homerecord.core.lookup.RecallApi {
        override suspend fun check(make: String, model: String?) = recallResult
    }

    private fun vm(id: String, saved: SavedStateHandle = SavedStateHandle()) = ItemDetailViewModel(items, lookup, UpkeepRepository(db), docs, id, "h1", items.observeDetail(id, "h1", emptyMap()), "copy", saved, recallApi = recallApi).also {
        vms += it
        it.state.onEach { }.launchIn(kotlinx.coroutines.CoroutineScope(Dispatchers.Main))
    }

    /** Room and the lookup hop to real threads, so wait for the state instead of reading it straight away. */
    private suspend fun ItemDetailViewModel.await(until: (com.kurtz.homerecord.housemanual.items.ItemDetailUiState) -> Boolean) =
        kotlinx.coroutines.withContext(Dispatchers.Default) { kotlinx.coroutines.withTimeout(10_000) { state.first(until) } }

    @AcceptanceCriterion("AC-C49")
    @Test fun itemPageListsThisItemsRemindersAndDoneMovesTheNextDate() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val reminders = com.kurtz.homerecord.housemodel.reminders.ReminderRepository(db, context.resources::getString, today = { LocalDate.of(2026, 10, 24) })
        val id = heater()
        val other = items.save("h1", ItemDraft(subtypeId = "furnace", roomId = PseudoRooms.WHOLE_HOUSE, name = "Furnace")).orEmpty()
        val vm = ItemDetailViewModel(items, lookup, UpkeepRepository(db), docs, id, "h1", items.observeDetail(id, "h1", emptyMap()), "copy", SavedStateHandle(), reminderRepo = reminders, today = { LocalDate.of(2026, 10, 24) }).also {
            vms += it
            it.state.onEach { }.launchIn(kotlinx.coroutines.CoroutineScope(Dispatchers.Main))
        }
        val rows = vm.await { it.reminders.isNotEmpty() }.reminders
        assertThat(rows.map { it.itemId }.toSet()).containsExactly(id)
        assertThat(db.maintenanceTaskDao().listFor("h1").any { it.itemId == other }).isTrue()
        val first = rows.first()
        vm.onEvent(ItemDetailEvent.ReminderOpenSnooze(first.id))
        assertThat(vm.await { it.reminderSnoozeFor != null }.reminderSnoozeFor).isEqualTo(first.id)
        vm.onEvent(ItemDetailEvent.ReminderSnooze(first.id, com.kurtz.homerecord.housemodel.reminders.SnoozeLength.WEEK))
        val snoozed = vm.await { s -> s.reminderSnoozeFor == null && s.reminders.firstOrNull { it.id == first.id }?.snoozedUntil != null }
        assertThat(snoozed.reminders.first { it.id == first.id }.snoozedUntil).isEqualTo(LocalDate.of(2026, 10, 31))
        vm.onEvent(ItemDetailEvent.ReminderDone(first.id))
        val after = vm.await { s -> s.reminders.firstOrNull { it.id == first.id }?.let { it.lastDoneOn != null } ?: true }
        after.reminders.firstOrNull { it.id == first.id }?.let { assertThat(it.dueOn).isGreaterThan(first.dueOn) }
    }

    @AcceptanceCriterion("AC-C49")
    @Test fun addReminderFromTheItemPageSavesItForThisItem() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val reminders = com.kurtz.homerecord.housemodel.reminders.ReminderRepository(db, context.resources::getString, today = { LocalDate.of(2026, 10, 24) })
        val id = heater()
        val vm = ItemDetailViewModel(items, lookup, UpkeepRepository(db), docs, id, "h1", items.observeDetail(id, "h1", emptyMap()), "copy", SavedStateHandle(), reminderRepo = reminders).also {
            vms += it
            it.state.onEach { }.launchIn(kotlinx.coroutines.CoroutineScope(Dispatchers.Main))
        }
        vm.onEvent(ItemDetailEvent.OpenReminderForm)
        val open = vm.await { it.reminderForm != null }
        assertThat(open.reminderForm?.itemId).isEqualTo(id)
        assertThat(open.reminderFormDirty).isFalse()
        // An empty form shows its errors instead of saving.
        vm.onEvent(ItemDetailEvent.SaveReminderForm)
        assertThat(vm.await { it.showReminderErrors }.reminderForm).isNotNull()
        vm.onEvent(ItemDetailEvent.ChangeReminderForm(com.kurtz.homerecord.housemodel.reminders.ReminderDraft(title = "Check anode rod", dueOn = LocalDate.of(2027, 1, 15), intervalMonths = 12)))
        assertThat(vm.await { it.reminderFormDirty }.reminderForm?.itemId).isEqualTo(id)
        vm.onEvent(ItemDetailEvent.SaveReminderForm)
        val saved = vm.await { s -> s.reminderForm == null && s.reminders.any { it.title == "Check anode rod" } }
        assertThat(saved.reminders.first { it.title == "Check anode rod" }.itemId).isEqualTo(id)
    }

    @AcceptanceCriterion("AC-H7")
    @Test fun moveToRoomListsRoomsMovesTheItemAndSurvivesProcessDeath() = runTest {
        val id = heater()
        val choices = listOf(
            com.kurtz.homerecord.housemanual.items.MoveChoice("k", "Kitchen", "Main"),
            com.kurtz.homerecord.housemanual.items.MoveChoice(PseudoRooms.EXTERIOR, "Exterior"),
        )
        val saved = SavedStateHandle()
        val vm = ItemDetailViewModel(items, lookup, UpkeepRepository(db), docs, id, "h1", items.observeDetail(id, "h1", emptyMap()), "copy", saved, moveChoices = { choices }).also {
            vms += it
            it.state.onEach { }.launchIn(kotlinx.coroutines.CoroutineScope(Dispatchers.Main))
        }
        vm.onEvent(ItemDetailEvent.ShowMove)
        assertThat(vm.await { it.showMove }.moveChoices.map { it.name }).containsExactly("Kitchen", "Exterior").inOrder()
        // A new ViewModel on the same saved state reopens the sheet.
        val again = ItemDetailViewModel(items, lookup, UpkeepRepository(db), docs, id, "h1", items.observeDetail(id, "h1", emptyMap()), "copy", saved, moveChoices = { choices }).also {
            vms += it
            it.state.onEach { }.launchIn(kotlinx.coroutines.CoroutineScope(Dispatchers.Main))
        }
        assertThat(again.await { it.showMove }.moveChoices).hasSize(2)
        vm.onEvent(ItemDetailEvent.MoveTo(PseudoRooms.EXTERIOR))
        assertThat(vm.await { !it.showMove && it.detail?.item?.roomId == PseudoRooms.EXTERIOR }.detail).isNotNull()
        assertThat(saved.get<Boolean>("showMove")).isFalse()
    }

    @AcceptanceCriterion("AC-C34")
    @Test fun lookUpShowsTermsThenEditedConfirmStoresThemAsManual() = runTest {
        val id = heater()
        val vm = vm(id)
        vm.onEvent(ItemDetailEvent.LookUp(again = false))
        assertThat(vm.await { it.review != null }.review?.partsMonths).isEqualTo(72)
        vm.onEvent(ItemDetailEvent.ConfirmTerms(partsMonths = 60, laborMonths = 12))
        val w = vm.await { it.review == null && it.detail?.warranty != null }.detail?.warranty
        assertThat(w?.partsMonths).isEqualTo(60)
        assertThat(w?.confidence).isEqualTo("MANUAL")
        assertThat(w?.endsOn).isNotNull()
    }

    @AcceptanceCriterion("AC-C34")
    @Test fun discardStoresNothingAndMissingModelExplainsWhy() = runTest {
        val vm = vm(heater())
        vm.onEvent(ItemDetailEvent.LookUp(again = false))
        vm.await { it.review != null }
        vm.onEvent(ItemDetailEvent.DiscardTerms)
        assertThat(vm.await { it.review == null && !it.lookupBusy && it.detail != null }.detail?.warranty).isNull()
        val bare = vm(heater(model = ""))
        bare.onEvent(ItemDetailEvent.LookUp(again = false))
        assertThat(bare.await { it.lookupNote != null }.lookupNote).isEqualTo(LookupNote.NeedsMakeModel)
    }

    @AcceptanceCriterion("AC-C34")
    @Test fun offlineQueuesThenRunPendingLeavesTermsForReview() = runTest {
        val id = heater()
        val vm = vm(id)
        result = ApiResult.Err(ApiFailure.Offline)
        vm.onEvent(ItemDetailEvent.LookUp(again = false))
        assertThat(vm.await { it.lookupNote != null }.lookupNote).isEqualTo(LookupNote.Queued)
        assertThat(vm.await { it.detail?.warranty != null }.detail?.warranty?.stage).isEqualTo(com.kurtz.homerecord.core.model.WarrantyStage.Queued)
        result = ApiResult.Ok(WarrantyTerms(partsMonths = 72, confidence = "HIGH"))
        lookup.runPending()
        assertThat(vm.await { it.detail?.warranty?.stage == com.kurtz.homerecord.core.model.WarrantyStage.AwaitingReview }.detail).isNotNull()
        vm.onEvent(ItemDetailEvent.OpenReview)
        assertThat(vm.await { it.review != null }.review?.partsMonths).isEqualTo(72)
    }

    @AcceptanceCriterion("AC-C34")
    @Test fun autoLookupLeavesFoundTermsAsABadgeWithoutASheet() = runTest {
        val id = heater()
        assertThat(lookup.autoLookup(id)).isTrue()
        val vm = vm(id)
        assertThat(vm.await { it.detail?.warranty != null }.review).isNull()
        assertThat(vm.state.value.detail?.warranty?.stage).isEqualTo(com.kurtz.homerecord.core.model.WarrantyStage.AwaitingReview)
        assertThat(vm.state.value.detail?.warranty?.confidence).isEqualTo("HIGH")
    }

    @AcceptanceCriterion("AC-C35")
    @Test fun upkeepFormsSaveConsumableAndServiceNewestFirst() = runTest {
        // AC-C35, AC-C36
        val id = heater()
        val vm = vm(id)
        vm.onEvent(ItemDetailEvent.OpenConsumable(null))
        vm.onEvent(ItemDetailEvent.SaveConsumable)
        assertThat(vm.await { it.showFormErrors }.consumableForm).isNotNull()
        vm.onEvent(ItemDetailEvent.ChangeConsumable(ConsumableDraft(spec = "16x25x1 MERV 8", quantity = "2")))
        vm.onEvent(ItemDetailEvent.SaveConsumable)
        assertThat(vm.await { it.consumableForm == null && it.consumables.any { c -> c.spec == "16x25x1 MERV 8" } }.consumables).isNotEmpty()

        vm.onEvent(ItemDetailEvent.OpenService(null))
        vm.onEvent(ItemDetailEvent.ChangeService(ServiceDraft(date = "2025-01-10", description = "Flushed tank")))
        vm.onEvent(ItemDetailEvent.SaveService)
        vm.await { it.serviceForm == null && it.service.size == 1 }
        vm.onEvent(ItemDetailEvent.OpenService(null))
        vm.onEvent(ItemDetailEvent.ChangeService(ServiceDraft(date = "2026-02-01", description = "New anode rod", cost = "89.50")))
        vm.onEvent(ItemDetailEvent.SaveService)
        val rows = vm.await { it.serviceForm == null && it.service.size == 2 }.service
        assertThat(rows.map { it.description }).containsExactly("New anode rod", "Flushed tank").inOrder()
        assertThat(rows.first().costCents).isEqualTo(8950L)
    }

    @AcceptanceCriterion("AC-U6")
    @Test fun upkeepFormIsDirtyOnlyAfterAChangeAndKeepsDraftThroughProcessDeath() = runTest {
        // AC-C35 (cr:form-dialog): Save stays off and Close needs no prompt until something changes
        val id = heater()
        val saved = SavedStateHandle()
        val first = vm(id, saved)
        first.onEvent(ItemDetailEvent.OpenConsumable(null))
        val opened = first.await { it.consumableForm != null }
        assertThat(opened.formDirty).isFalse()
        assertThat(opened.formCanSave).isTrue() // a new record's Save shows what is missing
        val typed = ConsumableDraft(spec = "16x25x1 MERV 8", quantity = "2")
        first.onEvent(ItemDetailEvent.ChangeConsumable(typed))
        assertThat(first.await { it.consumableForm == typed }.formDirty).isTrue()
        first.onEvent(ItemDetailEvent.ChangeConsumable(ConsumableDraft()))
        assertThat(first.await { it.consumableForm == ConsumableDraft() }.formDirty).isFalse()
        first.onEvent(ItemDetailEvent.ChangeConsumable(typed))

        val second = vm(id, saved)
        val restored = second.await { it.consumableForm != null }
        assertThat(restored.consumableForm).isEqualTo(typed)
        assertThat(restored.formDirty).isTrue()
        second.onEvent(ItemDetailEvent.CloseForm)
        assertThat(second.await { it.consumableForm == null }.formDirty).isFalse()
        assertThat(vm(id, saved).await { !it.loading }.consumableForm).isNull()

        second.onEvent(ItemDetailEvent.OpenService(null))
        val service = ServiceDraft(date = "2026-02-01", description = "Tune-up", cost = "89.50")
        second.onEvent(ItemDetailEvent.ChangeService(service))
        val third = vm(id, saved).await { it.serviceForm != null }
        assertThat(third.serviceForm).isEqualTo(service)
        assertThat(third.formDirty).isTrue()
    }

    @AcceptanceCriterion("AC-C39")
    @Test fun serviceFormOffersContactsAndSavesTheChosenOne() = runTest {
        val id = heater()
        val cid = UpkeepRepository(db).saveContact("h1", com.kurtz.homerecord.housemodel.upkeep.ContactDraft(name = "Dale Harlan", trade = "HVAC")).orEmpty()
        val vm = vm(id)
        vm.onEvent(ItemDetailEvent.OpenService(null))
        assertThat(vm.await { it.contacts.isNotEmpty() }.contacts.map { it.name }).containsExactly("Dale Harlan")
        vm.onEvent(ItemDetailEvent.ChangeService(ServiceDraft(date = "2026-02-01", contactId = cid, description = "Tune-up")))
        vm.onEvent(ItemDetailEvent.SaveService)
        assertThat(vm.await { it.serviceForm == null && it.service.size == 1 }.service.first().contactId).isEqualTo(cid)
    }

    @AcceptanceCriterion("AC-C37")
    @Test fun documentsAddAttachAndRejectUnsupportedFiles() = runTest {
        val vm = vm(heater())
        vm.onEvent(ItemDetailEvent.DocumentPicked("u/manual.pdf"))
        assertThat(vm.await { it.documents.size == 1 }.documents.single().name).isEqualTo("Water heater manual.pdf")
        vm.onEvent(ItemDetailEvent.DocumentPicked("u/notes.txt"))
        assertThat(vm.await { it.documentNotice }.documents).hasSize(1)
        vm.onEvent(ItemDetailEvent.DismissDocumentNotice)
        val homeDoc = docs.add("h1", com.kurtz.homerecord.housemodel.documents.DocumentScope.Home, "u/manual.pdf").orEmpty()
        vm.onEvent(ItemDetailEvent.ShowAttach)
        assertThat(vm.await { it.showAttach && it.attachable.any { d -> d.id == homeDoc } }.documents).hasSize(1)
        vm.onEvent(ItemDetailEvent.AttachDocument(homeDoc))
        assertThat(vm.await { !it.showAttach && it.documents.size == 2 }.attachable).isEmpty()
    }

    @AcceptanceCriterion("AC-C37")
    @Test fun aGoodImportFinishingAfterARefusedOneKeepsTheRefusedNotice() = runTest {
        // AC-C37: picks can finish out of order; the refused file's notice stays until dismissed
        val vm = vm(heater())
        vm.onEvent(ItemDetailEvent.DocumentPicked("u/slow.pdf"))
        vm.onEvent(ItemDetailEvent.DocumentPicked("u/notes.txt"))
        assertThat(vm.await { it.documentNotice }.documents).isEmpty()
        slowImport.complete(Unit)
        val done = vm.await { it.documents.size == 1 }
        assertThat(done.documents.single().name).isEqualTo("Slow manual.pdf")
        assertThat(done.documentNotice).isTrue()
        vm.onEvent(ItemDetailEvent.DismissDocumentNotice)
        assertThat(vm.await { !it.documentNotice }.documents).hasSize(1)
    }

    @AcceptanceCriterion("AC-B12")
    @Test fun checkRecallsShowsMatchesNoneOfflineAndNeedsMake() = runTest {
        val vm = vm(heater())
        recallResult = ApiResult.Ok(listOf(com.kurtz.homerecord.core.lookup.RecallInfo("24-100", "Rheem water heaters", "2024-03-01", "Fire", null, null, true)))
        vm.onEvent(ItemDetailEvent.CheckRecalls)
        val done = vm.await { it.recalls is RecallUi.Done }.recalls as RecallUi.Done
        assertThat(done.recalls.single().modelMatch).isTrue()

        recallResult = ApiResult.Err(ApiFailure.Offline)
        vm.onEvent(ItemDetailEvent.CheckRecalls)
        assertThat(vm.await { it.recalls == RecallUi.Offline }.recalls).isEqualTo(RecallUi.Offline)

        val bare = vm(items.save("h1", ItemDraft(subtypeId = "water_heater", roomId = PseudoRooms.WHOLE_HOUSE, name = "Heater")).orEmpty())
        bare.onEvent(ItemDetailEvent.CheckRecalls)
        assertThat(bare.await { it.recalls == RecallUi.NeedsMake }.recalls).isEqualTo(RecallUi.NeedsMake)
    }

    @AcceptanceCriterion("AC-U6")
    @Test fun upkeepDeleteAsksFirstCancelKeepsAndConfirmDeletesThroughProcessDeath() = runTest {
        // AC-C35, AC-C36 (cr:upkeep-delete-confirm): Delete in a form names the record and waits for Delete
        val id = heater()
        val saved = SavedStateHandle()
        val vm = vm(id, saved)
        vm.onEvent(ItemDetailEvent.OpenConsumable(null))
        vm.onEvent(ItemDetailEvent.ChangeConsumable(ConsumableDraft(spec = "16x25x1 MERV 8", quantity = "2")))
        vm.onEvent(ItemDetailEvent.SaveConsumable)
        val cid = vm.await { it.consumableForm == null && it.consumables.size == 1 }.consumables.single().id
        vm.onEvent(ItemDetailEvent.OpenConsumable(cid))
        vm.await { it.consumableForm?.id == cid }
        vm.onEvent(ItemDetailEvent.AskDeleteConsumable(cid))
        assertThat(vm.await { it.confirmUpkeepDelete != null }.confirmUpkeepDelete).isEqualTo(UpkeepDelete.Consumable(cid, "16x25x1 MERV 8"))
        assertThat(vm.state.value.consumables).hasSize(1)
        vm.onEvent(ItemDetailEvent.CancelUpkeepDelete)
        val kept = vm.await { it.confirmUpkeepDelete == null }
        assertThat(kept.consumables).hasSize(1)
        assertThat(kept.consumableForm?.id).isEqualTo(cid)

        // Process death with the confirm open: the restored page shows the same confirm over the same form.
        vm.onEvent(ItemDetailEvent.AskDeleteConsumable(cid))
        vm.await { it.confirmUpkeepDelete != null }
        val restored = vm(id, SavedStateHandle(saved.keys().associateWith { saved.get<Any?>(it) }))
        assertThat(restored.await { it.confirmUpkeepDelete != null }.consumableForm?.id).isEqualTo(cid)
        restored.onEvent(ItemDetailEvent.ConfirmUpkeepDelete)
        val gone = restored.await { it.consumables.isEmpty() && it.consumableForm == null }
        assertThat(gone.confirmUpkeepDelete).isNull()

        restored.onEvent(ItemDetailEvent.OpenService(null))
        restored.onEvent(ItemDetailEvent.ChangeService(ServiceDraft(date = "2026-02-01", description = "Flushed tank")))
        restored.onEvent(ItemDetailEvent.SaveService)
        val sid = restored.await { it.serviceForm == null && it.service.size == 1 }.service.single().id
        restored.onEvent(ItemDetailEvent.OpenService(sid))
        restored.await { it.serviceForm?.id == sid }
        restored.onEvent(ItemDetailEvent.AskDeleteService(sid))
        assertThat(restored.await { it.confirmUpkeepDelete != null }.confirmUpkeepDelete).isEqualTo(UpkeepDelete.Service(sid, "Flushed tank"))
        restored.onEvent(ItemDetailEvent.CloseForm) // closing the form drops its confirm
        assertThat(restored.await { it.serviceForm == null }.confirmUpkeepDelete).isNull()
        assertThat(restored.state.value.service).hasSize(1)
        restored.onEvent(ItemDetailEvent.OpenService(sid))
        restored.onEvent(ItemDetailEvent.AskDeleteService(sid))
        restored.await { it.confirmUpkeepDelete != null }
        restored.onEvent(ItemDetailEvent.ConfirmUpkeepDelete)
        assertThat(restored.await { it.service.isEmpty() }.serviceForm).isNull()
    }

    /** cr:vm-nav-lambdas: the VM asks for navigation through state; it never calls a composition's lambda. */
    @AcceptanceCriterion("AC-H7")
    @Test fun deleteAsksTheRouteToCloseOnceAndTheRequestSurvivesProcessDeath() = runTest {
        val id = heater()
        val saved = SavedStateHandle()
        val vm = vm(id, saved)
        vm.await { it.detail != null }
        vm.onEvent(ItemDetailEvent.AskDelete)
        vm.onEvent(ItemDetailEvent.ConfirmDelete)
        assertThat(vm.await { it.nav != null }.nav).isEqualTo(ItemDetailNav.Closed)
        assertThat(items.get(id)).isNull()
        // Process death before the route acted: a VM restored from the same handle still asks to close.
        val restored = vm(id, SavedStateHandle(saved.keys().associateWith { saved.get<Any?>(it) }))
        assertThat(restored.await { !it.loading }.nav).isEqualTo(ItemDetailNav.Closed)
        restored.onEvent(ItemDetailEvent.NavHandled)
        assertThat(restored.await { it.nav == null }.nav).isNull()
        vm.onEvent(ItemDetailEvent.NavHandled)
        assertThat(vm.await { it.nav == null }.confirmDelete).isFalse()
    }

    @AcceptanceCriterion("AC-H7")
    @Test fun duplicateAsksTheRouteToOpenTheCopyAndHandledClearsIt() = runTest {
        val id = heater()
        val vm = vm(id)
        vm.await { it.detail != null }
        vm.onEvent(ItemDetailEvent.Duplicate)
        val nav = vm.await { it.nav != null }.nav
        assertThat(nav).isInstanceOf(ItemDetailNav.OpenCopy::class.java)
        val copyId = (nav as ItemDetailNav.OpenCopy).id
        assertThat(copyId).isNotEqualTo(id)
        assertThat(items.get(copyId)?.name).isEqualTo("Water heater copy")
        vm.onEvent(ItemDetailEvent.NavHandled)
        assertThat(vm.await { it.nav == null }.detail?.item?.id).isEqualTo(id)
    }

    // AC-C45: the item page picks the shutoff that isolates it; the picker lists the home's other shutoffs and survives process death
    @AcceptanceCriterion("AC-C45")
    @Test fun pickingAShutoffLinksItAndNoShutoffClearsIt() = runTest {
        val valve = items.save("h1", ItemDraft(subtypeId = "fixture_shutoff", roomId = PseudoRooms.WHOLE_HOUSE, name = "Kitchen sink cold valve")).orEmpty()
        val main = items.save("h1", ItemDraft(subtypeId = "water_main", roomId = PseudoRooms.WHOLE_HOUSE, name = "Water main")).orEmpty()
        val id = heater()
        val saved = SavedStateHandle()
        fun vmFor(h: SavedStateHandle) = ItemDetailViewModel(
            items, lookup, UpkeepRepository(db), docs, id, "h1", items.observeDetail(id, "h1", emptyMap()), "copy", h,
            shutoff = items.observeShutoffFor(id), shutoffs = items.observeShutoffs("h1", emptyMap()).let { f -> kotlinx.coroutines.flow.flow { f.collect { s -> emit(s.flatMap { it.shutoffs }) } } },
        ).also { vms += it; it.state.onEach { }.launchIn(kotlinx.coroutines.CoroutineScope(Dispatchers.Main)) }
        val vm = vmFor(saved)
        assertThat(vm.await { it.shutoffChoices.size == 2 }.shutoffChoices.map { it.id }).containsExactly(main, valve).inOrder()
        vm.onEvent(ItemDetailEvent.ShowShutoffPicker)
        vm.await { it.showShutoffPicker }
        // process death keeps the sheet open
        assertThat(vmFor(saved).await { it.detail != null }.showShutoffPicker).isTrue()
        vm.onEvent(ItemDetailEvent.PickShutoff(valve))
        val linked = vm.await { it.shutoff != null && !it.showShutoffPicker }
        assertThat(linked.shutoff?.name).isEqualTo("Kitchen sink cold valve")
        vm.onEvent(ItemDetailEvent.PickShutoff(null))
        vm.await { it.shutoff == null }
        assertThat(checkNotNull(items.get(id)).shutoffItemId).isNull()
    }

    // r13:shutoff-pick-refused-silent: a shutoff deleted on another phone while the picker was open is not linked, and the page says so
    @Test fun pickingAShutoffThatIsGoneShowsANotice() = runTest {
        val valve = items.save("h1", ItemDraft(subtypeId = "fixture_shutoff", roomId = PseudoRooms.WHOLE_HOUSE, name = "Kitchen sink cold valve")).orEmpty()
        val id = heater()
        val vm = ItemDetailViewModel(
            items, lookup, UpkeepRepository(db), docs, id, "h1", items.observeDetail(id, "h1", emptyMap()), "copy", SavedStateHandle(),
            shutoff = items.observeShutoffFor(id), shutoffs = items.observeShutoffs("h1", emptyMap()).let { f -> kotlinx.coroutines.flow.flow { f.collect { s -> emit(s.flatMap { it.shutoffs }) } } },
        ).also { vms += it; it.state.onEach { }.launchIn(kotlinx.coroutines.CoroutineScope(Dispatchers.Main)) }
        vm.await { it.shutoffChoices.size == 1 }
        vm.onEvent(ItemDetailEvent.ShowShutoffPicker)
        items.delete(valve)
        vm.onEvent(ItemDetailEvent.PickShutoff(valve))
        val refused = vm.await { it.shutoffRefused && !it.showShutoffPicker }
        assertThat(refused.shutoff).isNull()
        assertThat(checkNotNull(items.get(id)).shutoffItemId).isNull()
        vm.onEvent(ItemDetailEvent.DismissShutoffNotice)
        vm.await { !it.shutoffRefused }
    }
}
