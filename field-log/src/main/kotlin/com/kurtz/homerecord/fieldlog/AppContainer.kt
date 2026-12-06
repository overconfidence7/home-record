package com.kurtz.homerecord.fieldlog

import android.app.Application
import android.content.Context
import com.kurtz.homerecord.core.auth.AuthRepository
import com.kurtz.homerecord.core.auth.CredentialManagerGoogleSource
import com.kurtz.homerecord.core.auth.EncryptedTokenStore
import com.kurtz.homerecord.core.auth.RetrofitAuthApi
import com.kurtz.homerecord.core.auth.SessionInterceptor
import com.kurtz.homerecord.core.billing.plan
import com.kurtz.homerecord.core.company.CompanyRepository
import com.kurtz.homerecord.core.company.PrefsCompanyCache
import com.kurtz.homerecord.core.company.RetrofitCompanyApi
import androidx.room.Room
import com.kurtz.homerecord.core.auth.AuthState
import com.kurtz.homerecord.core.company.CompanyState
import com.kurtz.homerecord.core.data.HomeRecordDatabase
import com.kurtz.homerecord.core.data.toJobPhoto
import com.kurtz.homerecord.core.geo.AndroidGeocoder
import com.kurtz.homerecord.core.punch.PunchRepository
import com.kurtz.homerecord.fieldlog.jobs.JobGeocoder
import com.kurtz.homerecord.core.sync.AndroidConnectivityMonitor
import com.kurtz.homerecord.core.sync.DeviceIdStore
import com.kurtz.homerecord.core.sync.RetrofitSyncApi
import com.kurtz.homerecord.core.sync.RoomRowStore
import com.kurtz.homerecord.core.sync.SyncCoordinator
import com.kurtz.homerecord.core.sync.SyncEngine
import com.kurtz.homerecord.core.sync.endedTenants
import com.kurtz.homerecord.core.sync.TenantKind
import com.kurtz.homerecord.core.sync.TenantRef
import com.kurtz.homerecord.coreui.shell.TabRequests
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import com.kurtz.homerecord.core.data.toClients
import com.kurtz.homerecord.core.data.toMembers
import com.kurtz.homerecord.core.data.toJobs
import com.kurtz.homerecord.core.data.toPunches
import com.kurtz.homerecord.core.data.toTimesheetApprovals
import com.kurtz.homerecord.core.data.toScheduleEntries
import kotlinx.coroutines.launch
import androidx.glance.appwidget.updateAll
import com.kurtz.homerecord.core.net.LazyCallFactory
import okhttp3.Call
import okhttp3.OkHttpClient

/** Manual DI: one container per process, created in [HomeRecordApplication.onCreate]. */
class AppContainer(private val app: Application) {
    /** Tab ids asked for from outside the UI (the clock widget); held until the tabs are on screen. */
    val tabRequests = TabRequests()

    /** Set by MainActivity while it is resumed so Credential Manager can show its sheet. */
    @Volatile var activityContext: Context? = null

    private val tokens = EncryptedTokenStore(app)
    private val authApi = RetrofitAuthApi.create(BuildConfig.API_BASE_URL)
    val auth = AuthRepository(authApi, tokens, CredentialManagerGoogleSource({ activityContext }, BuildConfig.GOOGLE_WEB_CLIENT_ID), restoreNow = false)

    /** Client for authenticated calls (sync, T010): adds the bearer token and handles refresh and 401. */
    val http: Call.Factory = LazyCallFactory { OkHttpClient.Builder().addInterceptor(SessionInterceptor(auth, tokens)).build() }

    val companyApi = RetrofitCompanyApi.create(BuildConfig.API_BASE_URL, http)
    val company = CompanyRepository(companyApi, PrefsCompanyCache(app)).also { repo ->
        // Sign out drops cached company data (AC-F4).
        auth.addSignOutListener(repo::clear)
    }

    /** Owner purchases for the company (AC-F56); Unavailable until the Field Log RevenueCat key exists (BLOCKERS). */
    val companyBilling: com.kurtz.homerecord.core.billing.CompanyBilling by lazy {
        if (BuildConfig.REVENUECAT_API_KEY.isEmpty()) com.kurtz.homerecord.core.billing.UnavailableCompanyBilling
        else com.kurtz.homerecord.fieldlog.billing.RevenueCatCompanyBilling(app, BuildConfig.REVENUECAT_API_KEY) { activityContext }
    }

    val db = Room.databaseBuilder(app, HomeRecordDatabase::class.java, "homerecord.db").build()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val mediaApi = com.kurtz.homerecord.core.media.RetrofitMediaTransferApi.create(BuildConfig.API_BASE_URL, http)
    val mediaUploader by lazy {
        com.kurtz.homerecord.core.media.MediaUploader(db.mediaUploadDao(), mediaApi, onUploaded = { row, presigned ->
            // Remember where the file lives in R2 so other phones, and this one after Free up, can download it (AC-F20).
            uploadedKeys.record(row.entity, row.entityId, presigned.key.ifEmpty { row.key.orEmpty() }, row.filename)
        })
    }
    private val uploadedKeys by lazy { com.kurtz.homerecord.core.media.UploadedKeys(db, onChange = ::recordChange) }

    val mediaCache by lazy {
        com.kurtz.homerecord.core.media.MediaCache(
            java.io.File(app.cacheDir, "downloads"),
            com.kurtz.homerecord.core.media.PrefsMediaCacheSettings(app.getSharedPreferences("media", Context.MODE_PRIVATE)),
            mediaApi,
        )
    }

    /** Queue a file for upload and ask WorkManager to run the queue once the network is up (AC-F54). */
    suspend fun uploadMedia(tenant: TenantRef, entity: String, entityId: String, filename: String, path: String, mime: String) {
        mediaUploader.enqueue(tenant, entity, entityId, filename, path, mime)
        com.kurtz.homerecord.core.media.MediaUploadWorker.schedule(app)
    }

    val syncEngine by lazy {
        SyncEngine(
        RetrofitSyncApi.create(BuildConfig.API_BASE_URL, http),
        RoomRowStore(db),
        db.outboxDao(),
        db.syncCursorDao(),
        db.syncBaseDao(),
        DeviceIdStore.get(app),
        conflictLog = conflictLog,
        )
    }

    /** What sync kept out, for More > Sync (AC-F53). */
    val conflictLog by lazy { com.kurtz.homerecord.core.sync.SyncConflictLog(db.syncConflictDao(), RoomRowStore(db)) }

    private val companyTenant = company.state.map { s -> (s as? CompanyState.Active)?.let { TenantRef(TenantKind.Company, it.membership.companyId) } }

    val syncCoordinator by lazy {
        SyncCoordinator(
        scope,
        { tenant -> syncEngine.sync(tenant) },
        auth.state.map { it is AuthState.SignedIn },
        companyTenant,
        AndroidConnectivityMonitor(app),
        )
    }

    private val localWipe by lazy {
        com.kurtz.homerecord.core.data.LocalDataWipe(
            clearTables = { db.clearAllTables() },
            dirs = listOf(
                java.io.File(app.filesDir, "media"), java.io.File(app.filesDir, "offline-files"),
                java.io.File(app.cacheDir, "downloads"), java.io.File(app.cacheDir, "exports"),
            ),
            clearPrefs = WIPED_PREFS.map { name -> { app.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit(); Unit } },
            exclusive = { block -> syncEngine.exclusive { block() } },
        )
    }

    /**
     * Sign-out the person asked for (More, Welcome, the no-account prompt): ends the session, then removes the company's
     * data from this phone and refreshes the clock widget (AC-F4). A 401 only ends the session, so unsent work survives
     * an expired token.
     */
    suspend fun signOutAndWipe() {
        // While the session still answers, so this phone stops getting the account's pushes (AC-B30).
        pushRegistrar.unregister()
        auth.signOut()
        localWipe.run()
        runCatching { com.kurtz.homerecord.fieldlog.widget.ClockWidget().updateAll(app) }
    }

    private val accountDeletion by lazy {
        com.kurtz.homerecord.core.auth.AccountDeletion(
            com.kurtz.homerecord.core.auth.RetrofitAccountDeletionApi.create(BuildConfig.API_BASE_URL, http),
        ) {
            // The server already dropped this phone's push token with the account; the session is gone, so no unregister.
            auth.signOut()
            localWipe.run()
            runCatching { com.kurtz.homerecord.fieldlog.widget.ClockWidget().updateAll(app) }
        }
    }

    /** FL-More "Delete account" (T081d): the server deletes the account (and the company, for its Owner), then this phone is cleared. */
    suspend fun deleteAccount(): com.kurtz.homerecord.core.company.ApiResult<Unit> = accountDeletion.delete()

    /** Re-reads `/me` and returns the company's plan now (null when there is no company), for FL-Paywall (AC-F56). */
    suspend fun refreshPlan(): com.kurtz.homerecord.core.billing.FieldLogPlan? {
        company.refresh()
        return (company.state.value as? CompanyState.Active)?.membership?.plan(System.currentTimeMillis())
    }

    fun signOut() {
        scope.launch(Dispatchers.IO) { signOutAndWipe() }
    }

    init {
        // A company left or signed out of starts from scratch next time (cr:sync-global-cursor).
        scope.launch { companyTenant.endedTenants().collect { syncEngine.forgetTenant(it) } }
    }

    /** Repositories call this after each write to a synced row; it queues the row and asks for a sync. */
    suspend fun recordChange(entity: String, id: String) {
        if (entity == "punch") runCatching { com.kurtz.homerecord.fieldlog.widget.ClockWidget().updateAll(app) }
        val tenant = company.current?.let { TenantRef(TenantKind.Company, it.companyId) } ?: return
        syncEngine.recordChange(tenant, entity, id)
        syncCoordinator.requestSync()
    }

    val punches by lazy { PunchRepository(db, onChange = ::recordChange) }

    val jobPhotos by lazy {
        com.kurtz.homerecord.core.photo.JobPhotos(
            db, queueUpload = ::uploadMedia, companyId = { company.current?.companyId }, onChange = ::recordChange,
            authorId = { (auth.state.value as? AuthState.SignedIn)?.token?.let(com.kurtz.homerecord.core.auth.JwtSubject::of) },
        )
    }

    val jobNotes by lazy {
        com.kurtz.homerecord.core.photo.JobNotes(
            db, transcriber = com.kurtz.homerecord.fieldlog.capture.NoTranscriber, queueUpload = ::uploadMedia,
            companyId = { company.current?.companyId }, onChange = ::recordChange,
        )
    }

    val photoAnnotator by lazy {
        com.kurtz.homerecord.fieldlog.photos.PhotoAnnotator(
            db, com.kurtz.homerecord.fieldlog.photos.BitmapAnnotationRenderer, queueUpload = ::uploadMedia,
            companyId = { company.current?.companyId }, onChange = ::recordChange,
        )
    }

    val jobFiles by lazy { com.kurtz.homerecord.core.photo.JobFiles(db, onChange = ::recordChange) }

    /** A job's tasks and punch list (AC-F34), each change queued for sync (AC-F36). */
    val jobMaterials by lazy {
        com.kurtz.homerecord.core.material.JobMaterials(db, onChange = ::recordChange, upload = { id, path ->
            // The receipt image goes to R2 so the office's phone shows it too (T060c).
            company.current?.companyId?.let { uploadMedia(TenantRef(TenantKind.Company, it), "material", id, java.io.File(path).name, path, "image/jpeg") }
        })
    }

    /** The jobs this member may log receipts on: every job for Owner and Office, the jobs a Lead runs (T060c2). */
    private fun jobOptions(companyId: String) = kotlinx.coroutines.flow.combine(db.jobDao().observeFor(companyId), roleGates) { jobs, gates ->
        com.kurtz.homerecord.fieldlog.materials.MaterialsScope.jobs(jobs, gates, { it.id }, { it.name })
    }

    /** FL-Materials (AC-F44). */
    fun materialsDeps(companyId: String) = com.kurtz.homerecord.fieldlog.materials.MaterialsDeps(
        materials = kotlinx.coroutines.flow.combine(jobMaterials.observeForCompany(companyId), roleGates) { rows, gates ->
            com.kurtz.homerecord.fieldlog.materials.MaterialsScope.materials(rows, gates)
        },
        jobs = jobOptions(companyId),
        exporter = com.kurtz.homerecord.fieldlog.materials.AndroidMaterialsExporter(app),
        categoryLabel = { app.getString(com.kurtz.homerecord.fieldlog.materials.categoryLabelRes(it)) },
    )

    fun materialFormDeps(companyId: String, materialId: String?) =
        com.kurtz.homerecord.fieldlog.materials.MaterialFormDeps(
            materialId, jobMaterials, jobOptions(companyId),
            receipts = com.kurtz.homerecord.fieldlog.materials.AndroidReceiptReader(app, com.kurtz.homerecord.housemodel.ui.MlKitTextRecognizer(app)),
            fetchReceipt = { id ->
                if (mediaDownloads.receipt(id) == com.kurtz.homerecord.core.photo.OnPhone.Ready) db.materialDao().get(id)?.receiptPath else null
            },
        )

    val jobSchedule by lazy { com.kurtz.homerecord.core.schedule.JobSchedule(db, onChange = ::recordChange) }

    /** The day a tapped schedule push asks FL-Schedule to show (AC-F42). */
    val scheduleOpenDay = kotlinx.coroutines.flow.MutableStateFlow<java.time.LocalDate?>(null)

    fun scheduleDeps(membership: com.kurtz.homerecord.core.company.CompanyMembership, memberId: String) =
        com.kurtz.homerecord.fieldlog.schedule.ScheduleDeps(
            memberId = memberId,
            members = db.memberDao().observeFor(membership.companyId).map { it.toMembers() },
            jobs = db.jobDao().observeFor(membership.companyId).map { it.toJobs() },
            entries = jobSchedule.observeForCompany(membership.companyId),
            gates = roleGates,
            assign = jobSchedule::assign,
            move = { id, date -> jobSchedule.move(id, date) },
            remove = jobSchedule::remove,
            openDay = scheduleOpenDay,
            consumeOpenDay = { scheduleOpenDay.value = null },
        )

    val jobTasks by lazy { com.kurtz.homerecord.core.task.JobTasks(db, onChange = ::recordChange) }

    /** A job's change orders (AC-F37), each change queued for sync (AC-F52). */
    val jobChangeOrders by lazy { com.kurtz.homerecord.core.changeorder.JobChangeOrders(db, onChange = ::recordChange) }

    /** The job's Changes tab: Owner, Office and the job's Lead write change orders (AC-F3). */
    fun changesDeps(jobId: String) = com.kurtz.homerecord.fieldlog.changes.ChangesDeps(jobId, jobChangeOrders, roleGates.map { it.leads(jobId) })

    /** Sign on phone (AC-F38): the signature is drawn into a PNG in filesDir/media. */
    fun changeOrderSignDeps(jobId: String, changeOrderId: String) = com.kurtz.homerecord.fieldlog.changes.ChangeOrderSignDeps(
        jobId, changeOrderId, jobChangeOrders,
        canManage = roleGates.map { it.leads(jobId) },
        writeImage = com.kurtz.homerecord.fieldlog.changes.AndroidSignatureImage({ java.io.File(app.filesDir, "media") })::write,
    )

    /** The change order form (AC-F37): a new one starts with the job's client; Speak shows when the phone has speech to text. */
    fun changeOrderFormDeps(jobId: String, changeOrderId: String?) = com.kurtz.homerecord.fieldlog.changes.ChangeOrderFormDeps(
        jobId, changeOrderId, jobChangeOrders,
        canManage = roleGates.map { it.leads(jobId) },
        clientName = { db.jobDao().get(jobId)?.clientId?.let { db.clientDao().get(it)?.name } },
        canDictate = android.speech.SpeechRecognizer.isRecognitionAvailable(app),
        photos = db.photoDao().observeForJob(jobId).map { rows ->
            rows.map { com.kurtz.homerecord.fieldlog.changes.CoPhoto(it.id, it.thumbPath ?: it.path, it.createdAt) }
        },
        sharer = changeOrderSharer,
        links = com.kurtz.homerecord.fieldlog.changes.AndroidCoLinks(app, jobId, shareLinks),
        canLink = roleGates.map { it.canEditJobs },
        signatureImage = ::changeOrderSignatureImage,
    )

    /** Share links for job galleries, daily logs and change orders (T058b, AC-B35), each queued for sync. */
    val shareLinks by lazy { com.kurtz.homerecord.core.share.ShareLinks(db, BuildConfig.API_BASE_URL, onChange = ::recordChange) }

    /** Gallery and daily-log share links for the job screens (T058b2, AC-F28, AC-B35). */
    val jobLinks: com.kurtz.homerecord.fieldlog.share.JobLinks by lazy { com.kurtz.homerecord.fieldlog.share.AndroidJobLinks(app, shareLinks, db.jobDao()) }

    private val signatureImages by lazy { com.kurtz.homerecord.fieldlog.changes.AndroidSignatureImage({ java.io.File(app.filesDir, "media") }) }

    /** A Signed order's signature PNG on this phone, drawn once from the synced strokes when it was signed elsewhere. */
    suspend fun changeOrderSignatureImage(id: String): String? = jobChangeOrders.signatureImage(id, signatureImages::write)

    /** Makes a change order's PDF and opens the share sheet (AC-F39). */
    val changeOrderSharer: com.kurtz.homerecord.fieldlog.changes.ChangeOrderSharer by lazy {
        com.kurtz.homerecord.fieldlog.changes.AndroidChangeOrderSharer(app, com.kurtz.homerecord.fieldlog.changes.ChangeOrderPdfMaker(app, db, membership = { company.current }, signatureImage = ::changeOrderSignatureImage))
    }

    /** The job's daily log (AC-F30, AC-F31): drafts from the day's records, weather from the backend proxy. */
    val dailyLogs by lazy {
        com.kurtz.homerecord.core.log.DailyLogRepository(
            db, com.kurtz.homerecord.core.lookup.RetrofitWeatherApi.create(BuildConfig.API_BASE_URL, http), onChange = ::recordChange,
        )
    }

    /** Makes a daily log's PDF and hands it to email or the share sheet (AC-F33). */
    val logSender: com.kurtz.homerecord.fieldlog.log.LogSender by lazy {
        com.kurtz.homerecord.fieldlog.log.AndroidLogSender(app, com.kurtz.homerecord.fieldlog.log.LogPdfMaker(app, db) { company.current })
    }

    /**
     * What this person may do, live: the role from the cached membership (a role change from the office lands on the
     * next /me refresh) and, for a Lead, the jobs they are on. Least privilege while no company is active (AC-F3).
     */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val roleGates: kotlinx.coroutines.flow.Flow<com.kurtz.homerecord.core.company.RoleGates> by lazy {
        combine(
            company.state.map { (it as? CompanyState.Active)?.membership?.role ?: com.kurtz.homerecord.core.company.CompanyRole.Crew },
            auth.state.map { (it as? AuthState.SignedIn)?.token?.let(com.kurtz.homerecord.core.auth.JwtSubject::of) },
        ) { role, memberId -> role to memberId }
            .distinctUntilChanged()
            .flatMapLatest { (role, memberId) ->
                com.kurtz.homerecord.core.company.RoleGates.observe(role, memberId, db.jobCrewDao(), db.assignmentDao())
            }
    }

    /** Room id to name on the job's house; empty until the job has one. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private fun jobRoomNames(companyId: String, jobId: String): kotlinx.coroutines.flow.Flow<Map<String, String>> =
        db.jobDao().observeFor(companyId).map { jobs -> jobs.firstOrNull { it.id == jobId }?.homeId }
            .distinctUntilChanged()
            .flatMapLatest { homeId ->
                if (homeId == null) kotlinx.coroutines.flow.flowOf(emptyMap())
                else db.roomDao().observeForHome(homeId).map { rooms -> rooms.associate { it.id to it.name } }
            }

    /** The job's Tasks tab (AC-F34): Owner, Office and the job's Lead manage, Crew tick their own (AC-F3). */
    fun tasksDeps(companyId: String, jobId: String, me: String?) = com.kurtz.homerecord.fieldlog.tasks.TasksDeps(
        jobId, jobTasks,
        names = db.memberDao().observeFor(companyId).map { rows -> rows.associate { it.id to it.name } },
        rooms = jobRoomNames(companyId, jobId),
        canManage = roleGates.map { it.canManageTasks(jobId) },
        me = me,
    )

    /** The task form (AC-F34): company members with the job's crew first, the job's rooms and photos; Crew's own task read only (R09g). */
    fun taskFormDeps(
        companyId: String, jobId: String, taskId: String?, startFilePin: com.kurtz.homerecord.core.model.TaskFilePin? = null, me: String? = null,
    ) = com.kurtz.homerecord.fieldlog.tasks.TaskFormDeps(
        jobId, taskId, jobTasks,
        me = me,
        startFilePin = startFilePin,
        fileName = { id -> db.jobFileDao().get(id)?.name },
        people = {
            val crew = db.jobCrewDao().listFor(jobId).map { it.memberId }.toSet()
            db.memberDao().listFor(companyId).map { com.kurtz.homerecord.fieldlog.tasks.PersonOption(it.id, it.name, it.id in crew) }
        },
        rooms = {
            val homeId = db.jobDao().get(jobId)?.homeId
            if (homeId == null) emptyList() else db.roomDao().listForHome(homeId).map { com.kurtz.homerecord.fieldlog.tasks.RoomOption(it.id, it.name) }
        },
        photos = {
            db.photoDao().observeForJob(jobId).first().map { com.kurtz.homerecord.fieldlog.tasks.PhotoOption(it.id, it.thumbPath ?: it.path) }
        },
        plan = {
            val homeId = db.jobDao().get(jobId)?.homeId
            if (homeId == null) emptyList()
            else homes.observeFloors(homeId).first().map { com.kurtz.homerecord.fieldlog.tasks.PinFloor(it.id, it.name, homes.loadPlan(it.id).placed) }
        },
        canManage = roleGates.map { it.canManageTasks(jobId) },
    )

    fun filesDeps(jobId: String, authorId: String?) = com.kurtz.homerecord.fieldlog.files.FilesDeps(
        jobId, db.jobFileDao(), jobFiles, authorId,
        uploads = db.mediaUploadDao().observeAllFor("job_file").map { rows ->
            rows.associate { r -> r.entityId to com.kurtz.homerecord.core.photo.UploadStatus.of(r.state) }
        },
        setOffline = jobFileTransfers::setAvailableOffline,
        canManage = roleGates.map { it.canManageFiles(jobId) },
        queueUpload = { f ->
            val path = f.path
            company.current?.companyId?.let { c ->
                if (path != null) uploadMedia(TenantRef(TenantKind.Company, c), "job_file", f.id, path.substringAfterLast('/'), path, f.mime)
            }
        },
    )

    val jobFileTransfers by lazy {
        com.kurtz.homerecord.fieldlog.files.JobFileTransfers(
            db, mediaApi, mediaCache, java.io.File(app.filesDir, "offline-files"),
            tenant = { company.current?.companyId?.let { TenantRef(TenantKind.Company, it) } }, jobFiles = jobFiles,
        )
    }

    /** Photos and voice memos taken on another phone arrive as records only; this fetches their bytes by R2 key (AC-F55). */
    val mediaDownloads by lazy {
        com.kurtz.homerecord.core.media.MediaDownloads(
            db, mediaApi, mediaCache, tenant = { company.current?.companyId?.let { TenantRef(TenantKind.Company, it) } },
        )
    }

    fun fileViewerDeps(fileId: String, me: String?) = com.kurtz.homerecord.fieldlog.files.FileViewerDeps(
        fileId, db.jobFileDao(), ensureOnPhone = jobFileTransfers::ensureOnPhone,
        history = pdfMarkup::history, memberName = { db.memberDao().get(it)?.name },
        canManage = { jobId -> roleGates.map { it.canManageFiles(jobId) } },
        tasks = jobTasks::observeForJob,
        canManageTasks = { jobId -> roleGates.map { it.canManageTasks(jobId) } },
        me = me,
        pinOnFile = jobTasks::pinOnFile,
    )

    /** Marks on a PDF are saved as a new version in filesDir/media and queued for upload (AC-F21). */
    val pdfMarkup by lazy {
        com.kurtz.homerecord.fieldlog.files.PdfMarkup(
            db, com.kurtz.homerecord.fieldlog.files.AndroidMarkedPdfWriter,
            mediaDir = { java.io.File(app.filesDir, "media").also { it.mkdirs() }.path },
            queueUpload = ::uploadMedia, companyId = { company.current?.companyId }, onChange = ::recordChange,
        )
    }

    fun markupDeps(fileId: String, author: String?) = com.kurtz.homerecord.fieldlog.files.MarkupDeps(fileId, db.jobFileDao(), pdfMarkup, author)

    val photoEdits by lazy { com.kurtz.homerecord.core.photo.PhotoEdits(db, onChange = ::recordChange) }

    fun photoDetailDeps(photoId: String) = com.kurtz.homerecord.fieldlog.photos.PhotoDetailDeps(
        photoId, db.photoDao(), db.jobDao(), db.roomDao(), photoEdits, roleGates,
        isOnPhone = mediaDownloads::isOnPhone, download = mediaDownloads::photo,
        memberName = { id -> db.memberDao().get(id)?.name?.takeIf { it.isNotBlank() } },
    )

    fun annotateDeps(photoId: String) = com.kurtz.homerecord.fieldlog.photos.AnnotateDeps(
        photoId, db.photoDao(), photoAnnotator,
        aspectOf = { path ->
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                com.kurtz.homerecord.fieldlog.photos.BitmapAnnotationRenderer.uprightAspect(path)
            }
        },
    )

    fun captureDeps(context: Context, jobId: String): com.kurtz.homerecord.fieldlog.capture.CaptureDeps {
        val prefs = context.getSharedPreferences("capture", Context.MODE_PRIVATE)
        return com.kurtz.homerecord.fieldlog.capture.CaptureDeps(
            jobId = jobId, jobs = db.jobDao(), rooms = db.roomDao(), photos = jobPhotos,
            location = com.kurtz.homerecord.core.location.FusedLocationProvider(context),
            lastTags = { prefs.getString("room_$jobId", null) to prefs.getString("phase_$jobId", null) },
            rememberTags = { room, phase -> prefs.edit().putString("room_$jobId", room).putString("phase_$jobId", phase).apply() },
            notes = jobNotes, recorder = com.kurtz.homerecord.fieldlog.capture.AndroidVoiceRecorder(context),
            newMemoPath = { java.io.File(java.io.File(context.filesDir, "media").also { it.mkdirs() }, "${java.util.UUID.randomUUID()}.m4a").absolutePath },
            hasCameraPermission = { context.checkSelfPermission(android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED },
            appScope = scope,
            isOnPhone = mediaDownloads::isOnPhone, downloadPhoto = mediaDownloads::photo,
        )
    }

    val approvals by lazy { com.kurtz.homerecord.core.punch.TimesheetApprovals(db, onChange = ::recordChange) }
    /** The widget's clock; FL-Clock builds its own in [clockDeps] around the screen's location provider. */
    val clock by lazy { com.kurtz.homerecord.core.punch.ClockController(punches, com.kurtz.homerecord.core.location.FusedLocationProvider(app)) }

    /** What FL-Clock needs; the clock rules come with the cached membership, so every role has them offline too. */
    fun clockDeps(context: Context, membership: com.kurtz.homerecord.core.company.CompanyMembership, memberId: String): com.kurtz.homerecord.fieldlog.clock.ClockDeps {
        val prefs = context.getSharedPreferences("clock", Context.MODE_PRIVATE)
        val location = com.kurtz.homerecord.core.location.FusedLocationProvider(context)
        val controller = com.kurtz.homerecord.core.punch.ClockController(punches, location)
        return com.kurtz.homerecord.fieldlog.clock.ClockDeps(
            companyId = membership.companyId, memberId = memberId,
            controller = controller, punches = punches,
            jobs = db.jobDao(), location = location,
            settings = company.settings,
            permissionAsked = { prefs.getBoolean("location_asked", false) },
            markPermissionAsked = { prefs.edit().putBoolean("location_asked", true).apply() },
            role = membership.role,
            crewClock = com.kurtz.homerecord.core.punch.CrewClock(punches, controller, location),
            members = db.memberDao().observeFor(membership.companyId).map { it.toMembers() },
            approvals = approvals.observe(memberId),
            gates = roleGates,
        )
    }

    fun reportsDeps(membership: com.kurtz.homerecord.core.company.CompanyMembership): com.kurtz.homerecord.fieldlog.reports.ReportsDeps {
        val sharer = com.kurtz.homerecord.fieldlog.reports.TimeExportSharer(app)
        val summaries = com.kurtz.homerecord.fieldlog.reports.JobSummaryPdfMaker(
            app, db,
            delays = { jobId -> dailyLogs.observeDays(jobId).map { logs -> logs.map { com.kurtz.homerecord.core.model.DelayDay(it.jobId, it.day, it.sections.delays) } } },
            membership = { company.current },
        )
        val photoReports = com.kurtz.homerecord.fieldlog.reports.PhotoReportPdfMaker(app, db, membership = { company.current })
        return com.kurtz.homerecord.fieldlog.reports.ReportsDeps(
            members = db.memberDao().observeFor(membership.companyId).map { it.toMembers() },
            punches = db.punchDao().observeFor(membership.companyId).map { it.toPunches() },
            jobs = db.jobDao().observeFor(membership.companyId).map { it.toJobs() },
            clients = db.clientDao().observeFor(membership.companyId).map { it.toClients() },
            settings = company.settings,
            share = { sharer.share(sharer.write(it)) },
            shareJobSummary = { jobId -> summaries.make(jobId)?.let(summaries::share) ?: false },
            // Room re-emits on any photo write; only a new, removed or re-dated photo changes the counts.
            photos = db.photoDao().observeTakenForCompanyJobs(membership.companyId).distinctUntilChanged().map { rows ->
                rows.map { com.kurtz.homerecord.core.log.ReportPhoto(it.id, it.jobId, it.takenAt, path = null) }
            },
            sharePhotoReport = photoReports::share,
            delays = { from, to ->
                dailyLogs.observeRange(from, to).map { logs ->
                    logs.map { com.kurtz.homerecord.core.model.DelayDay(it.jobId, it.day, it.sections.delays) }
                }
            },
        )
    }

    fun timesheetsDeps(membership: com.kurtz.homerecord.core.company.CompanyMembership, memberId: String, startWeek: java.time.LocalDate? = null) =
        com.kurtz.homerecord.fieldlog.timesheets.TimesheetsDeps(
            callerId = memberId,
            callerName = { db.memberDao().get(memberId)?.name ?: membership.companyName },
            punchRepo = punches, approvals = approvals,
            members = db.memberDao().observeFor(membership.companyId).map { it.toMembers() },
            punches = db.punchDao().observeFor(membership.companyId).map { it.toPunches() },
            jobs = db.jobDao().observeFor(membership.companyId).map { it.toJobs() },
            approvalRows = db.timesheetApprovalDao().observeAll().map { it.toTimesheetApprovals() },
            settings = company.settings,
            startWeek = startWeek,
        )

    fun todayDeps(membership: com.kurtz.homerecord.core.company.CompanyMembership, memberId: String) =
        com.kurtz.homerecord.fieldlog.today.TodayDeps(
            memberId = memberId,
            base = com.kurtz.homerecord.fieldlog.today.TodayUiState(membership.companyName, membership.role),
            punches = db.punchDao().observeFor(membership.companyId).map { it.toPunches() },
            members = db.memberDao().observeFor(membership.companyId).map { it.toMembers() },
            jobs = db.jobDao().observeFor(membership.companyId).map { it.toJobs() },
            assignments = db.assignmentDao().observeForCompany(membership.companyId).map { it.toScheduleEntries() },
            refreshMembers = { refreshMembers(membership.companyId) },
            requestSync = syncCoordinator::requestSync,
            tasks = jobTasks.observeAssigned(membership.companyId, memberId),
            setTaskDone = jobTasks::setDone,
            // A few more than the row shows, so photos on archived jobs can drop out and still fill it.
            photos = db.photoDao().observeRecentForCompany(membership.companyId, com.kurtz.homerecord.fieldlog.today.TodayMapper.RECENT_PHOTOS * 2)
                .map { rows -> rows.map { it.toJobPhoto() } },
        )

    /** Caches the team list locally so crew can be picked offline; the list is not synced from here (the server owns members). */
    suspend fun refreshMembers(companyId: String) {
        val result = companyApi.members(companyId) as? com.kurtz.homerecord.core.company.ApiResult.Ok ?: return
        val now = System.currentTimeMillis()
        result.value.forEach { m ->
            db.memberDao().upsert(
                com.kurtz.homerecord.core.data.MemberEntity(
                    id = m.userId, companyId = companyId, userId = m.userId, name = m.displayName, role = m.role.wire,
                    rateCents = m.rateCents, createdAt = now, updatedAt = now,
                ),
            )
        }
    }

    val homes by lazy { com.kurtz.homerecord.housemodel.HomeRepository(
            db, app.resources::getString, onChange = ::recordChange,
            onPlanPhotosChanged = { changes -> scope.launch { wallPhotos.afterPlanChange(changes, wallTextures) } },
        )
    }

    val media: com.kurtz.homerecord.core.media.MediaFiles by lazy { com.kurtz.homerecord.housemodel.ui.AndroidMediaFiles(app) }
    val wallTextures: com.kurtz.homerecord.housemodel.walls.WallTextureMaker = com.kurtz.homerecord.housemodel.walls.AndroidWallTextureMaker()
    /** Behind-the-wall photos go to R2 with the company's other media and come down on the crew's other phones (T048d). */
    val wallPhotos by lazy {
        com.kurtz.homerecord.housemodel.walls.WallPhotoRepository(
            db, com.kurtz.homerecord.core.data.Sources.FIELD_LOG, onChange = ::recordChange,
            upload = ::uploadWallPhoto, fetchMissing = { mediaDownloads.wallPhotos(it) }, sweep = { replacedFiles.sweep(it) },
        )
    }

    /** Deletes the files of replaced or removed wall and overlay photos once no live row uses them (R10c). */
    private val replacedFiles by lazy {
        com.kurtz.homerecord.housemodel.walls.ReplacedFiles(db) { path ->
            kotlinx.coroutines.withContext(Dispatchers.IO) { media.discard(path) }
        }
    }

    private suspend fun uploadWallPhoto(row: com.kurtz.homerecord.core.data.WallPhotoEntity) {
        val tenant = company.current?.let { TenantRef(TenantKind.Company, it.companyId) } ?: return
        val files = com.kurtz.homerecord.core.media.WallPhotoFiles
        uploadMedia(tenant, files.ENTITY, row.id, files.originalName(row.originalPath), row.originalPath, files.mime(row.originalPath))
        row.texturePath?.let { uploadMedia(tenant, files.ENTITY, row.id, files.TEXTURE, it, "image/jpeg") }
    }

    /** Pipes, wires and boxes the crew draws on walls and the plan (AC-C25..C28). */
    val overlays by lazy { com.kurtz.homerecord.housemodel.overlays.OverlayRepository(
            db, com.kurtz.homerecord.core.data.Sources.FIELD_LOG, onChange = ::recordChange, sweep = { replacedFiles.sweep(it) },
        )
    }

    val layers by lazy { com.kurtz.homerecord.housemodel.blueprint.PrefsLayerStore(app) }

    /** Items installed on a job (water heater, panel, fixtures) with make, model and serial; they go to the homeowner in the handoff (AC-F50). */
    val items by lazy { com.kurtz.homerecord.housemodel.items.ItemRepository(
        db, app.resources::getString, onChange = ::recordChange, source = com.kurtz.homerecord.core.data.Sources.FIELD_LOG,
        queuePhotoUpload = { id, path ->
            company.current?.companyId?.let { uploadMedia(TenantRef(TenantKind.Company, it), "photo", id, path.substringAfterLast('/'), path, "image/jpeg") }
        },
    ) }

    /** The job house's `.homerecord` for the handoff (AC-F51). */
    val handoffFiles by lazy {
        com.kurtz.homerecord.fieldlog.handoff.HandoffFiles(
            app, db, com.kurtz.homerecord.core.bundle.RetrofitHandoffApi.create(BuildConfig.API_BASE_URL, http),
            companyId = { company.current?.companyId },
        )
    }

    /** Warranty lookup for installed items (AC-C34, AC-F50); queued offline and run when the network is back. */
    val warrantyLookup by lazy {
        com.kurtz.homerecord.housemodel.items.WarrantyLookupRepository(
            db, com.kurtz.homerecord.core.warranty.RetrofitWarrantyLookupApi.create(BuildConfig.API_BASE_URL, http), onChange = ::recordChange,
            source = com.kurtz.homerecord.core.data.Sources.FIELD_LOG,
        )
    }

    /** Data plate fallback when on-device OCR finds no model (AC-B11). */
    val lookupApi by lazy {
        com.kurtz.homerecord.core.lookup.RetrofitLookupApi.create(BuildConfig.API_BASE_URL, http, com.kurtz.homerecord.core.lookup.PlateImageEncoder::encode)
    }

    val textRecognizer: com.kurtz.homerecord.core.ocr.TextRecognizer by lazy { com.kurtz.homerecord.housemodel.ui.MlKitTextRecognizer(app) }

    /** The automatic warranty attempt after an installed item is first saved (AC-C34); runs past the form closing. */
    fun autoLookupWarranty(itemId: String) {
        scope.launch { warrantyLookup.autoLookup(itemId) }
    }

    val jobHomes by lazy { com.kurtz.homerecord.fieldlog.jobs.JobHomeProvisioner(db.jobDao(), db.homeDao(), db.floorDao(), ::recordChange, app.getString(com.kurtz.homerecord.housemodel.R.string.floor_default_main)) }

    val jobGeocoder by lazy { JobGeocoder(db.jobDao(), AndroidGeocoder(app), ::recordChange) }

    /** Looks up coordinates for addresses just saved; runs on the app scope so leaving the form does not cancel it (AC-F5). */
    fun geocodePending(companyId: String) {
        scope.launch(Dispatchers.IO) { jobGeocoder.resolvePending(companyId) }
    }

    /** More > Sync for the current company only: its conflict lines, and Clear touches only its log (R09e, AC-F53). */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun syncLogDeps() = com.kurtz.homerecord.fieldlog.sync.SyncLogDeps(
        syncEngine.phase, syncEngine.pendingCount,
        companyTenant.flatMapLatest { t -> t?.let(conflictLog::entriesFor) ?: kotlinx.coroutines.flow.flowOf(emptyList()) },
        syncCoordinator::requestSync,
        // Clearing the log also clears the refused changes the Today chip counts; the records stay as they are.
        { company.current?.let { TenantRef(TenantKind.Company, it.companyId) }?.let { conflictLog.clear(it); syncEngine.clearRefused(it) } },
    )

    /**
     * The units lengths show in on this phone (AC-C4); kept across sign out. Built with the container so the stored
     * choice is read on the IO pool during Application.onCreate, before the first frame needs it.
     */
    val unitsStore: com.kurtz.homerecord.core.units.UnitsStore =
        com.kurtz.homerecord.core.units.PrefsUnitsStore({ app.getSharedPreferences("display", Context.MODE_PRIVATE) }, scope)

    fun settingsDeps() = com.kurtz.homerecord.fieldlog.settings.SettingsDeps(
        unitsStore,
        notificationsEnabled = { androidx.core.app.NotificationManagerCompat.from(app).areNotificationsEnabled() },
        storage = jobFileTransfers::storage,
        freeUp = { jobFileTransfers.freeUp() },
    )

    fun moreDeps(membership: com.kurtz.homerecord.core.company.CompanyMembership) = com.kurtz.homerecord.fieldlog.more.MoreDeps(
        membership.companyName, membership.role, syncEngine.pendingCount, unitsStore.units,
        userEmail = membership.userEmail, versionName = BuildConfig.VERSION_NAME,
        plan = com.kurtz.homerecord.core.billing.FieldLogPlan.of(
            membership.entitlement, membership.entitlementExpiresAt, membership.trialEndsAt, System.currentTimeMillis(),
        ),
    )

    init {
        com.kurtz.homerecord.core.media.MediaUploadWorker.provider = { mediaUploader }
        // Keystore-backed prefs are slow to open; keep them off the main thread during cold start.
        scope.launch(Dispatchers.IO) {
            auth.restore()
            syncCoordinator.start()
        }
        // Addresses typed offline get coordinates once the network is back (AC-F5).
        scope.launch(Dispatchers.IO) {
            val connectivity = AndroidConnectivityMonitor(app)
            combine(connectivity.online, company.state) { online, c -> (c as? CompanyState.Active)?.takeIf { online } }
                .collect { active ->
                    active ?: return@collect
                    jobGeocoder.resolvePending(active.membership.companyId)
                    // Warranty lookups queued offline run when connectivity returns (AC-C34, AC-F50).
                    warrantyLookup.runPending()
                }
        }
    }

    /** Firebase for Cloud Messaging only; false (no push) while the build has no Firebase config (AC-B30). */
    private val pushEnabled by lazy { com.kurtz.homerecord.fieldlog.push.FirebasePush.init(app, com.kurtz.homerecord.fieldlog.push.FirebaseConfig.fromBuild()) }

    private val pushStore by lazy { com.kurtz.homerecord.core.push.PrefsPushRegistrationStore(app.getSharedPreferences("push", Context.MODE_PRIVATE)) }

    private val pushRegistrar by lazy {
        com.kurtz.homerecord.core.push.PushRegistrar(
            com.kurtz.homerecord.core.push.RetrofitPushTokenApi.create(BuildConfig.API_BASE_URL, http),
            com.kurtz.homerecord.fieldlog.push.FirebaseTokenSource(pushEnabled), pushStore, app = "field-log",
        )
    }

    /** Turns pushes into notifications (AC-F36, AC-F42). */
    val pushNotifier by lazy { com.kurtz.homerecord.fieldlog.push.PushNotifier(app) }

    /** FCM handed out a new token. */
    fun onPushToken(token: String) {
        scope.launch(Dispatchers.IO) { pushRegistrar.onNewToken(token) }
    }

    /** False after sign out: a push the server sent before it heard about the sign out is not shown. */
    fun pushRegistered(): Boolean = pushStore.read() != null

    init {
        // Register this phone's token for whoever signs in, retry once back online, forget it on sign out (AC-B30).
        scope.launch(Dispatchers.IO) {
            if (!pushEnabled) return@launch
            com.kurtz.homerecord.core.push.pushSessions(auth.state, AndroidConnectivityMonitor(app).online)
                .collect { user -> pushRegistrar.onSession(user) }
        }
    }

    /** A tapped push notification, held until the company's tabs are on screen to open its screen (T047b2). */
    val pendingPush = MutableStateFlow<com.kurtz.homerecord.core.push.PushMessage?>(null)

    private val notificationAskStore by lazy {
        com.kurtz.homerecord.fieldlog.push.NotificationAskStore(app.getSharedPreferences("notifications", Context.MODE_PRIVATE))
    }

    /** True once per install on Android 13+ when push is set up and notifications are not yet allowed; call off the main thread. */
    fun shouldAskNotifications(): Boolean {
        val granted = android.os.Build.VERSION.SDK_INT < 33 ||
            app.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED
        return com.kurtz.homerecord.fieldlog.push.NotificationAsk.shouldAsk(
            android.os.Build.VERSION.SDK_INT, granted, notificationAskStore.askedBefore(), pushEnabled,
        )
    }

    fun markNotificationsAsked() = notificationAskStore.markAsked()

    /** Invite code from a tapped join link, held until the person has signed in and reaches FL-Welcome. */
    val pendingJoinCode = MutableStateFlow<String?>(null)

    fun inviteLink(code: String): String = "${BuildConfig.API_BASE_URL.trimEnd('/')}/join/$code"

    private companion object {
        /** This app's own preferences; `sync` (device id) and the token store are not company data. */
        val WIPED_PREFS = listOf("capture", "clock", "media", "blueprint_layers")
    }
}

class HomeRecordApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
