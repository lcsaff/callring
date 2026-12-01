package com.greatwall.callring.bootstrap

import com.greatwall.callring.platform.diagnostics.DiagnosticEvent
import com.greatwall.callring.platform.runtime.AndroidRuntimeProbe
import com.greatwall.callring.platform.runtime.UiNotificationEntryPoints

import com.greatwall.callring.application.mapping.toSnapshot
import android.content.Context
import com.greatwall.callring.application.CallringBackend
import com.greatwall.callring.application.recording.IncomingRecordingSession
import com.greatwall.callring.application.recording.findRecordingCall
import com.greatwall.callring.application.conversation.query.QueryService
import com.greatwall.callring.contracts.CallringUiApi
import com.greatwall.callring.contracts.runtime.*
import com.greatwall.callring.data.database.SqliteCoreStorageResource
import com.greatwall.callring.platform.*
import com.greatwall.callring.platform.calling.AndroidCallWorkLease
import com.greatwall.callring.platform.calling.BackendIncomingCallEngine
import com.greatwall.callring.platform.calling.IncomingCallCoordinator
import com.greatwall.callring.RecordingJobService
import java.io.Closeable

/** Total assembly and lifetime only; construction does not open persistence or media. */
class BackendGraph(
    private val backupOwner: BackupGraphOwner,
    context: Context,
    val configuration: BackendConfiguration,
    notifications: UiNotificationEntryPoints,
) : Closeable {
    val coordinator = com.greatwall.callring.application.coordination.BusinessRevisionCoordinator()
    private val application = context.applicationContext
    private val lifetime = Any()
    private val backupAccess = com.greatwall.callring.platform.ownership.OwnedFileAccess()
    private val recoveryLifetime = Any()
    @Volatile private var closed = false
    @Volatile private var persistenceClosed = false
    private val ui = UiBridgeAssembly(application, notifications)
    val notifications get() = ui.notifications
    private val store = StorageResources {
        SqliteCoreStorageResource(application, configuration.databaseName, configuration.sqlAccessProbe)
    }
    private val core: CoreAssembly = CoreAssembly(application, configuration, coordinator, store, ui,
        ::ensureOpen, { !closed }, { !persistenceClosed }, { recordings }, { conversation }, { update }, { backup })
    private val conversation: ConversationAssembly = ConversationAssembly(application, configuration, core,
        { recordings }, ui, { api }, ::ensureOpen, lifetime)
    internal val fullSnapshotReader: com.greatwall.callring.application.ports.store.FullSnapshotReader get() = store
    val playbackState get() = core.playbackState
    val playbackCommands get() = core.playbackCommands
    val callLogSource get() = core.callLogSource
    val diagnostics get() = core.diagnostics
    val audio get() = synchronized(lifetime) { ensureOpen(); core.audio }
    val syncScheduler get() = core.syncScheduler
    val backend: CallringBackend get() = synchronized(lifetime) { ensureOpen(); core.backend }
    val recordingSession = IncomingRecordingSession()
    private val recordingDelegate = lazy {
        ensureOpen()
        RecordingAssembly(application, configuration.databaseName,
            findCall = { id -> findRecordingCall(store, id) },
            numberRules = { store.readNumberRule { it.numberRule().toSnapshot() } },
            numberMatcher = configuration.numberMatcher,
            findCalls = { number, at -> com.greatwall.callring.application.recording.findSystemRecordingCalls(store,number,at) },
            activeCallId = { recordingSession.activeCandidate(configuration.clock.millis()) },
            schedule = { delay -> RecordingJobService.schedule(application, delay) }, coordinator = coordinator, operationActive = { !closed }, enrichment = com.greatwall.callring.application.callers.CallerEnrichmentService(store, coordinator) { !closed })
    }
    val recordings get() = synchronized(lifetime) { ensureOpen(); recordingDelegate.value }
    val queries: QueryService get() = conversation.queries
    fun businessReadCounters(): Map<String, Long> = mapOf(
        "coreOpens" to store.coreOpens.get(),
        "completeCaptures" to store.completeCaptures.get(), "sourceQueries" to conversation.sourceQueries(),
        "classifications" to com.greatwall.callring.domain.calling.WorkClassifier.evaluations.get(),
        "runtimeProbes" to AndroidRuntimeProbe.observations.get(), "quietReads" to 0L, "quietWrites" to 0L,
    ) + store.narrowAccessCounts()
    private val updateDelegate = lazy { ensureOpen(); com.greatwall.callring.platform.update.AndroidAppUpdate(application) }
    val update: AppUpdateApi get() = synchronized(lifetime) { ensureOpen(); updateDelegate.value }
    private val backupDelegate = lazy { ensureOpen(); com.greatwall.callring.application.backup.BackupService(
        com.greatwall.callring.data.backup.AndroidBackupArchivePort(application, this, configuration, backupOwner), configuration.dispatcher, { !closed }) }
    val backup get() = synchronized(lifetime) { ensureOpen(); backupDelegate.value }
    internal fun acquireBackupReadLease(): java.io.Closeable { ensureOpen(); return backupAccess.acquire() }
    internal fun prepareBackupStorage() { ensureOpen(); store.prepareBackupStorage(); recordings.store.archiveStamp() }
    val api: CallringUiApi get() = backend
    suspend fun reobservePlatform() = kotlinx.coroutines.withContext(configuration.dispatcher) {
        ensureOpen()
        backend.runtime.getStatus()
        if (recordingDelegate.isInitialized()) recordingDelegate.value.reobserveFolder()
    }
    private val callWorkLease = AndroidCallWorkLease(application)
    private val recovery = com.greatwall.callring.platform.calling.AndroidIncomingRecovery(
        application, configuration.clock, { syncScheduler }, { !closed }, recoveryLifetime)
    private val incomingDelegate = lazy {
        ensureOpen()
        val recording = recordings
        val engine = BackendIncomingCallEngine(backend::decisionSnapshot, backend::refreshDecisionSnapshot,
            backend::recordIncoming, backend::updateDecision)
        com.greatwall.callring.platform.calling.IncomingCallController(engine,
            { callWorkLease.acquire() },
            { id, number, at, account, match -> recording.service.observeIncoming(id, number, at, account, match) },
            { id, call -> recording.service.linkStatistics(id, call) }, recordingSession, configuration.clock,
            { com.greatwall.callring.CallCaptureService.phoneState(application, true, this) },
            recovery::recover, { diagnostics.enqueue(DiagnosticEvent.CALL_RECORD_FAILED) }).coordinator
    }
    private val overlayDelegate = lazy {
        com.greatwall.callring.platform.calling.AndroidIncomingOverlay(application) { number ->
            val result = api.callers.getOverview(com.greatwall.callring.contracts.callers.OverviewQuery(number))
            (result as? com.greatwall.callring.contracts.common.ApiResult.Success)?.value?.let {
                it.profile.name to it.rollingScore.points
            }
        }
    }
    internal val incomingOverlay get() = synchronized(lifetime) { ensureOpen(); overlayDelegate.value }
    internal fun activeOverlay() = synchronized(lifetime) {
        if (!closed && overlayDelegate.isInitialized()) overlayDelegate.value else null
    }
    val incomingCalls: IncomingCallCoordinator get() = synchronized(lifetime) { ensureOpen(); incomingDelegate.value }
    fun acceptsOperations(): Boolean = !closed
    private fun ensureOpen() { check(!closed) { "backend.closed" } }
    override fun close() {
        val incoming = synchronized(recoveryLifetime) {
            synchronized(lifetime) {
                if (closed) return
                closed = true
                if (incomingDelegate.isInitialized()) incomingDelegate.value else null
            }
        }
        if (overlayDelegate.isInitialized()) overlayDelegate.value.close()
        backupAccess.seal()
        if (recordingDelegate.isInitialized()) recordingDelegate.value.cancelPendingWork()
        synchronized(coordinator.fence) { /* drain guarded preference commits after sealing */ }
        try {
            try { conversation.close() }
            finally { if (updateDelegate.isInitialized()) updateDelegate.value.close() }
        } finally {
            try { incoming?.close() } finally {
                backupAccess.close()
                persistenceClosed = true
                try { core.close() } finally {
                    try { if (recordingDelegate.isInitialized()) recordingDelegate.value.close() }
                    finally { store.close() }
                }
            }
        }
    }
}
