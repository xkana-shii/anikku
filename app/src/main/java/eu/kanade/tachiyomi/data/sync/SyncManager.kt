package eu.kanade.tachiyomi.data.sync

import android.content.Context
import eu.kanade.domain.sync.SyncPreferences
import eu.kanade.domain.sync.models.SyncSettings
import eu.kanade.tachiyomi.data.backup.BackupNotifier
import eu.kanade.tachiyomi.data.backup.create.BackupCreator
import eu.kanade.tachiyomi.data.backup.create.BackupOptions
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupChapter
import eu.kanade.tachiyomi.data.backup.models.BackupFeed
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import eu.kanade.tachiyomi.data.backup.restore.BackupRestorer
import eu.kanade.tachiyomi.data.backup.restore.RestoreOptions
import eu.kanade.tachiyomi.data.backup.restore.restorers.MangaRestorer
import eu.kanade.tachiyomi.data.sync.service.GoogleDriveSyncService
import eu.kanade.tachiyomi.data.sync.service.SyncData
import eu.kanade.tachiyomi.data.sync.service.SyncResult
import eu.kanade.tachiyomi.data.sync.service.SyncService
import eu.kanade.tachiyomi.data.sync.service.SyncYomiSyncService
import eu.kanade.tachiyomi.data.sync.service.WebDavSyncService
import eu.kanade.tachiyomi.data.sync.service.isConnectivityFailure
import eu.kanade.tachiyomi.data.sync.syncyomi.BackupSyncItem
import eu.kanade.tachiyomi.data.sync.syncyomi.DecodedRemote
import eu.kanade.tachiyomi.data.sync.syncyomi.FeedSyncItems
import eu.kanade.tachiyomi.data.sync.syncyomi.FullSyncRun
import eu.kanade.tachiyomi.data.sync.syncyomi.PendingSeasonLink
import eu.kanade.tachiyomi.data.sync.syncyomi.SyncYomiBackup
import eu.kanade.tachiyomi.data.sync.syncyomi.SyncYomiParts
import eu.kanade.tachiyomi.data.sync.syncyomi.SyncYomiTransport
import eu.kanade.tachiyomi.di.appGraph
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import logcat.LogPriority
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.system.logcat
import tachiyomi.data.DatabaseHandler
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.sync.SyncItemVersion
import tachiyomi.domain.sync.SyncKind
import tachiyomi.domain.sync.SyncRepository
import tachiyomi.i18n.ank.AMR
import java.util.Date
import kotlin.system.measureTimeMillis

// ANK -->
/** How a sync run ended, so the job retries an incomplete transfer instead of reporting success (KNS). */
enum class SyncRunOutcome { SUCCESS, RETRY, PERMANENT_FAILURE }

private const val HTTP_PAYLOAD_TOO_LARGE = 413
// ANK <--

/**
 * A manager to handle synchronization tasks in the app, such as updating
 * sync preferences and performing synchronization with a remote server.
 *
 * ANK: SyncYomi protocol v2 with client-side mapping onto the stock server (see SyncYomiTransport),
 * adapted from Komi-kun's SyncManager (Komi-kun #1, #42-#63, #91-#110), which ports TachiyomiSY #1559
 * and #1648. Google Drive, WebDAV and SyncYomi v1 keep the local merge.
 *
 * @property context The application context.
 */
class SyncManager(
    private val context: Context,
) {
    // ANK -->
    private val graph = context.appGraph
    private val handler: DatabaseHandler = graph.databaseHandler
    private val syncPreferences: SyncPreferences = graph.syncPreferences
    private val syncRepository: SyncRepository = graph.syncRepository
    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
    }
    // ANK <--
    private val backupCreator: BackupCreator = graph.backupCreatorFactory.create(false)
    private val notifier: SyncNotifier = SyncNotifier(context)
    private val mangaRestorer: MangaRestorer = graph.mangaRestorerFactory.create(true)

    enum class SyncService(val value: Int) {
        NONE(0),
        SYNCYOMI(1),
        GOOGLE_DRIVE(2),
        // KMK -->
        WebDAV(3),
        // KMK <--
        ;

        companion object {
            fun fromInt(value: Int) = entries.firstOrNull { it.value == value } ?: NONE
        }
    }

    /**
     * Syncs data with a sync service.
     *
     * ANK: [forceFull] uploads and receives the whole library once. [forcePush] is a SyncYomi v2 repair:
     * this device's versions are raised above every peer's, so its entries, episodes and watch progress
     * win the server's merge. An interrupted force push resumes on the next sync.
     */
    suspend fun syncData(
        // ANK -->
        forceFull: Boolean = false,
        forcePush: Boolean = false,
        // ANK <--
    ): SyncRunOutcome {
        // ANK -->
        // Epoch seconds. Everything modified before this instant is in this upload; the next delta starts here.
        val syncStart = System.currentTimeMillis() / 1000

        // A different account must never get this device's cursor or queued state
        if (syncPreferences.syncStateIdentity().get() != syncPreferences.accountIdentity()) {
            syncPreferences.resetV2State()
            syncRepository.clearAccountSyncState()
        }
        // ANK <--

        // Reset isSyncing in case it was left over or failed syncing during restore.
        syncRepository.resetSyncing()

        val syncOptions = syncPreferences.getSyncSettings()
        val backupOptions = backupOptions(syncOptions)

        // Handle sync based on the selected service
        val syncService = when (val syncService = SyncService.fromInt(syncPreferences.syncService().get())) {
            SyncService.SYNCYOMI -> {
                SyncYomiSyncService(
                    context,
                    json,
                    syncPreferences,
                    notifier,
                    graph.protoBuf,
                    syncRepository,
                    TransportMapping(syncOptions).prepare(),
                    graph.trackerManager.trackers.map { it.id },
                )
            }

            SyncService.GOOGLE_DRIVE -> {
                GoogleDriveSyncService(context, json, syncPreferences)
            }

            // KMK -->
            SyncService.WebDAV -> {
                WebDavSyncService(context, json, syncPreferences, notifier)
            }
            // KMK <--

            else -> {
                logcat(LogPriority.ERROR) { "Invalid sync service type: $syncService" }
                null
            }
        } ?: return SyncRunOutcome.PERMANENT_FAILURE

        // ANK -->
        // Deletions only reach a SyncYomi v2 server; another service would never send them
        if (syncService !is SyncYomiSyncService) {
            syncRepository.clearPendingDeletionsOfKinds(ALL_DELETION_KINDS)
        }

        // Earlier versions never delivered merged members outside the library, and the server resends only what
        // is newer than the cursor, even in a full sync: one sync from the start fetches the members a merged
        // entry here still waits for. Unchanged entries are not restored again.
        if (syncService is SyncYomiSyncService && !syncPreferences.mergeMembersRefetched().get()) {
            val waiting = handler.awaitList { mergedQueries.selectAll() }.any { it.anime_id == null }
            if (waiting) syncPreferences.syncCursor().set(0L)
            syncPreferences.mergeMembersRefetched().set(true)
        }

        // A force push resumes only on SyncYomi, where its raised versions mean something
        val effectiveForcePush = forcePush || (syncPreferences.forcePushPending().get() && syncService is SyncYomiSyncService)
        var forcePushV2 = false
        val full = try {
            if (effectiveForcePush && syncService is SyncYomiSyncService) {
                forcePushV2 = syncPreferences.isV2Confirmed() && syncService.supportsV2(forceProbe = true)
            }
            forcePushV2 || forceFull || syncService.needsFullSync()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Failed to probe the sync server" }
            notifier.showSyncError(e.message)
            return SyncRunOutcome.RETRY
        }
        if (effectiveForcePush && !forcePushV2) {
            notifier.showSyncError(context.stringResource(AMR.strings.sync_force_push_requires_v2))
            return SyncRunOutcome.PERMANENT_FAILURE
        }
        if (forcePushV2 && !syncOptions.supportsForcePush) {
            notifier.showSyncError(context.stringResource(AMR.strings.sync_force_push_requires_sections))
            return SyncRunOutcome.PERMANENT_FAILURE
        }

        // A full SyncYomi sync goes part by part when the server can answer in parts (SyncYomi #368)
        if (full && !forcePushV2 && syncService is SyncYomiSyncService && syncPreferences.isV2Confirmed()) {
            val parts = try {
                syncService.partsSuggested()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.ERROR, e) { "Failed to probe the sync server" }
                notifier.showSyncError(e.message)
                return SyncRunOutcome.RETRY
            }
            if (parts > 0) return syncInParts(syncService, parts, syncStart, syncOptions, backupOptions)
        }

        val lastPushedAt = syncPreferences.lastPushedAt().get()
        val databaseManga = if (full) syncRepository.getAnimesToSync() else syncRepository.getAnimesModifiedSince(lastPushedAt)
        // ANK <--

        logcat(LogPriority.DEBUG) { "Begin create backup (full=$full)" }
        // ANK -->
        val backupManga = backupCreator.backupMangas(databaseManga, backupOptions)
            .let { if (full) it else changedSince(it, lastPushedAt) }
        // ANK <--
        val backup = librarySettings(backupOptions, syncOptions, backupManga).copy(backupManga = backupManga)
        logcat(LogPriority.DEBUG) { "End create backup" }

        // ANK -->
        var forceVersion = 0L
        var forceModifiedAt = 0L
        if (forcePushV2) {
            syncService as SyncYomiSyncService
            if (syncOptions.forcePushNeedsSnapshot) {
                // The server's copy of the sections this device does not sync, so the forced entries keep them
                val snapshot = try {
                    syncService.fetchSnapshot()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logcat(LogPriority.ERROR, e) { "Failed to fetch the server library for a force push" }
                    null
                }
                val hadRemoteSync = syncPreferences.syncCursor().get() != 0L || syncPreferences.lastFullSync().get() != 0L
                if (snapshot == null && hadRemoteSync) {
                    notifier.showSyncError(context.stringResource(AMR.strings.sync_force_push_snapshot_unavailable))
                    return SyncRunOutcome.RETRY
                }
                if (snapshot != null) {
                    val remote = TransportMapping(syncOptions).prepare().decode(snapshot).backup
                    if (!syncOptions.categories) backup.backupCategories = remote.backupCategories
                    preserveForcePushSections(backup.backupManga, remote.backupManga, syncOptions)
                }
            }
            forceVersion = System.currentTimeMillis()
            forceModifiedAt = (syncStart - 1).coerceAtLeast(0)
            applyForcePushVersions(backup, forceVersion, forceModifiedAt, syncStart, syncOptions.categories)
            // Persisted before the upload: a run that dies after the server accepted it resumes the repair
            syncPreferences.forcePushPending().set(true)
        }
        // ANK <--

        // Create the SyncData object
        // ANK -->
        val settingsAsDelta = mergesSettingsOnServer(syncService)
        val settingsCoverage = syncOptions.settingsCoverage()
        val settingsRecord = syncPreferences.syncedSettings()
        val localSettings = backup.settingsItems().let { if (settingsAsDelta) it.forServerMerge() else it }
        val settingsUpload = if (settingsAsDelta) {
            settingsUpload(localSettings, settingsRecord.fingerprintsFor(settingsCoverage), graph.protoBuf)
        } else {
            SettingsUpload(localSettings, emptyMap())
        }
        // ANK <--
        val syncData = SyncData(
            deviceId = syncPreferences.uniqueDeviceID(),
            backup = backup.withSettings(settingsUpload.items), // ANK
        )

        // ANK -->
        val result = syncService.doSync(syncData, full)
        result.blockedReason?.let {
            logcat(LogPriority.WARN) { "Sync stopped before uploading: $it" }
            notifier.showSyncError(it)
            return SyncRunOutcome.PERMANENT_FAILURE
        }
        val remoteBackup = result.backup
        if (remoteBackup == null) {
            // A request too large for the server goes again as a full sync in parts, when the server has them
            if (result.failureStatus == HTTP_PAYLOAD_TOO_LARGE && !forcePushV2 && syncService is SyncYomiSyncService) {
                val parts = syncService.partsSuggested()
                if (parts > 0) return syncInParts(syncService, parts, syncStart, syncOptions, backupOptions)
            }
            logcat(LogPriority.DEBUG) { "Skip restore due to network issues" }
            // A null result can mean the server accepted the merge and only the answer was lost, so a force
            // push keeps its resume marker unless the server rejected it for good
            if (forcePushV2 && isPermanentForcePushFailure(result.failureStatus, result.permanentFailure)) {
                syncPreferences.forcePushPending().set(false)
            }
            return if (isPermanentForcePushFailure(result.failureStatus, result.permanentFailure)) {
                SyncRunOutcome.PERMANENT_FAILURE
            } else {
                SyncRunOutcome.RETRY
            }
        }

        if (result.legacyMigration) {
            return migrateLegacyLibrary(remoteBackup, backup, syncOptions)
        }

        if (forcePushV2) {
            // The server has the forced state: keep the local rows above every peer even if the restore fails
            syncRepository.markForForcePush(forceVersion, forceModifiedAt, syncOptions.categories)
        }

        return applyResult(result, backup, full, syncOptions, settingsAsDelta) {
            if (settingsAsDelta && result.protocolV2) {
                settleSettings(settingsRecord, settingsCoverage, settingsUpload.sent, result, localSettings, full, syncOptions)
            }
            commit(result, full, syncStart, forcePushV2)
            notifier.showSyncSuccess("Sync completed successfully")
        }
        // ANK <--
    }

    // ANK -->
    /**
     * Applies a server response over [backup], what this device uploaded: deletions, entries, categories and
     * settings, in one restore. [onApplied] runs once everything is applied; nothing is committed otherwise.
     */
    private suspend fun applyResult(
        result: SyncResult,
        backup: Backup,
        full: Boolean,
        syncOptions: SyncSettings,
        settingsAsDelta: Boolean,
        onApplied: suspend () -> Unit,
    ): SyncRunOutcome {
        val remoteBackup = result.backup!!
        val remoteSettings = remoteSettings(result, settingsAsDelta)
        if (result.hasNothingNew()) {
            logcat(LogPriority.DEBUG) { "Skip restore, nothing new on the remote" }
            onApplied()
            return SyncRunOutcome.SUCCESS
        }

        // Explicit deletions first, so nothing the server deleted elsewhere is restored from this payload
        val tombstones = deletionPlan(result.deletions)
        if (result.deletions.isNotEmpty()) applyDeletions(tombstones, syncOptions)

        val completeEpisodeList = result.protocolV2 && syncOptions.episodes
        val (changedFavorites, nonFavorites) = filterFavoritesAndNonFavorites(remoteBackup, completeEpisodeList)
        // Applying remote non-favorites removes local entries from the library, so only when the library syncs
        if (syncOptions.libraryEntries) updateNonFavorites(nonFavorites)
        // the restore below may not run, so its reset of the sync flag cannot be relied on
        syncRepository.resetSyncing()

        val categories = when {
            !syncOptions.categories -> emptyList()
            // A full v2 response lists every live category
            full && result.protocolV2 -> remoteBackup.backupCategories.ifEmpty { backup.backupCategories }
            result.protocolV2 -> mergeSyncCategories(
                backup.backupCategories.filterNot { it.uid in tombstones.categoryUids || it.name in tombstones.categoryNames },
                remoteBackup.backupCategories,
            )
            else -> remoteBackup.backupCategories.ifEmpty { backup.backupCategories }
        }
        val savedSearches = remoteSettings.savedSearches.filterNot { (it.name to it.source) in tombstones.savedSearches }
        // a feed naming a deleted saved search would recreate it
        val incomingFeeds = remoteFeeds(result, remoteBackup, syncOptions).filterNot { incoming ->
            FeedSyncItems.key(incoming.feed) in tombstones.feeds ||
                incoming.feed.savedSearch?.let { (it.name to incoming.feed.source) in tombstones.savedSearches } == true
        }
        val newSyncData = backup.copy(
            backupManga = withoutDisabledSections(changedFavorites, syncOptions),
            backupCategories = categories,
            // a v2 delta only carries changed sources
            backupSources = remoteSettings.sources.ifEmpty { backup.backupSources },
            backupPreferences = filterSyncableAppPreferences(remoteSettings.preferences, syncOptions.syncPinnedSources),
            backupSourcePreferences = filterSyncableSourcePreferences(remoteSettings.sourcePreferences),
            backupExtensionRepo = remoteSettings.extensionRepos,
            backupSavedSearches = savedSearches,
            backupFeeds = incomingFeeds.map { it.feed },
        )

        // Only a complete category list says a category was deleted elsewhere; an empty one deletes nothing
        if (syncOptions.categories && (full || !result.protocolV2)) {
            pruneCategoriesMissingFromRemote(newSyncData, backup, requireUploaded = result.protocolV2)
        }

        if (newSyncData.hasNothingToRestore()) {
            storePendingLinks(result.pendingSeasonLinks)
            recordFeedItems(result, syncOptions, incomingFeeds)
            onApplied()
            return SyncRunOutcome.SUCCESS
        }

        mangaRestorer.clearsEmptyCategories =
            answerListsEveryCategory(result.protocolV2, syncOptions.categories, syncPreferences.serverFeatures().get())
        // Awaited, so a failed restore fails the sync instead of reporting success with nothing written
        val failures = try {
            graph.backupRestorerFactory.create(graph.backupNotifier, isSync = true, mangaRestorer = mangaRestorer)
                .restoreSync(newSyncData, syncRestoreOptions(syncOptions))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Sync restore failed" }
            -1
        }
        if (failures != 0) {
            logcat(LogPriority.ERROR) { "Sync restore failed for $failures items; nothing was committed" }
            // Nothing is committed: the next run asks the server for everything and tries again
            syncPreferences.fullSyncRequested().set(true)
            notifier.showSyncError("Failed to apply synced data; will retry with a full sync")
            return SyncRunOutcome.RETRY
        }

        storePendingLinks(result.pendingSeasonLinks)
        resolvePendingLinks()
        recordFeedItems(result, syncOptions, incomingFeeds)
        onApplied()
        return SyncRunOutcome.SUCCESS
    }

    /** Whether this sync's feeds travel as SyncYomi items instead of the opaque field. */
    private fun feedsAsItems(result: SyncResult, syncOptions: SyncSettings): Boolean =
        result.protocolV2 && syncOptions.savedSearchesFeeds && syncPreferences.serverSupportsItems().get()

    /**
     * The feeds a response carries. With items, the opaque field is read once per account, to bring in what
     * Anikku wrote there before; after that a stale copy in it would bring back feeds deleted since.
     */
    private suspend fun remoteFeeds(
        result: SyncResult,
        remoteBackup: Backup,
        syncOptions: SyncSettings,
    ): List<FeedSyncItems.Incoming> {
        if (!feedsAsItems(result, syncOptions)) return remoteBackup.backupFeeds.map { FeedSyncItems.Incoming(it, null) }
        val migrated = syncPreferences.feedItemsIdentity().get() == syncPreferences.accountIdentity()
        return FeedSyncItems.incoming(
            graph.protoBuf,
            result.items,
            if (migrated) emptyList() else remoteBackup.backupFeeds,
            feedStates(),
        )
    }

    private suspend fun feedStates() = syncRepository.getItemVersions(SyncKind.FEED)
        .mapValues { (_, it) -> FeedSyncItems.State(it.version, it.modifiedAt, it.payloadHash, it.deleted) }

    /**
     * Once the feeds a response carried are applied, their versions are this device's too. The restore keeps
     * an existing feed's saved search, so a newer one received is written to it first: the stored version
     * then names what this device has.
     */
    private suspend fun recordFeedItems(
        result: SyncResult,
        syncOptions: SyncSettings,
        applied: List<FeedSyncItems.Incoming>,
    ) {
        if (!feedsAsItems(result, syncOptions)) return
        val received = applied.mapNotNull { incoming ->
            val item = incoming.item ?: return@mapNotNull null
            incoming.feed.savedSearch?.let { remote ->
                graph.savedSearchRepository.getBySourceId(incoming.feed.source)
                    .find { it.name == remote.name }
                    ?.takeIf { it.query.orEmpty() != remote.query || it.filtersJson.orEmpty() != remote.filterList }
                    ?.let { local ->
                        graph.savedSearchRepository.updateSearch(
                            local.id,
                            remote.query.ifBlank { null },
                            remote.filterList.ifBlank { null }?.takeUnless { it == "[]" },
                        )
                    }
            }
            item.key to SyncItemVersion(
                item.version,
                item.modifiedAt,
                FeedSyncItems.hash(graph.protoBuf, incoming.feed),
                false,
            )
        }
        syncRepository.setItemVersions(SyncKind.FEED, received.toMap())
        syncPreferences.feedItemsIdentity().set(syncPreferences.accountIdentity())
    }

    /**
     * A full SyncYomi sync part by part (SyncYomi #368, TachiyomiSY #1706). Each part is built from its own
     * entries, sent, decoded and restored before the next, so memory follows the part, not the library. The run
     * is saved after every applied part: an interrupted sync resumes at the next part, and a part answered with
     * 413 doubles the part count. The cursor, the delta start and the full-sync state are committed only once
     * every part is applied.
     */
    private suspend fun syncInParts(
        service: SyncYomiSyncService,
        suggested: Int,
        syncStart: Long,
        syncOptions: SyncSettings,
        backupOptions: BackupOptions,
    ): SyncRunOutcome {
        service.reportSyncEvent("SYNC_STARTED")
        val outcome = try {
            runParts(service, suggested, syncStart, syncOptions, backupOptions)
        } catch (e: CancellationException) {
            service.reportSyncEvent("SYNC_CANCELLED", e.message)
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Error syncing in parts" }
            notifier.showSyncError(e.message)
            service.reportSyncEvent("SYNC_ERROR", e.message)
            // Only a connectivity failure is retried by the job: a 5xx was already sent again by the client
            // (TachiyomiSY #1706)
            if (e.isConnectivityFailure()) {
                SyncRunOutcome.RETRY
            } else {
                SyncRunOutcome.PERMANENT_FAILURE
            }
        } catch (e: OutOfMemoryError) {
            logcat(LogPriority.ERROR) { "Out of memory while syncing in parts" }
            notifier.showSyncError(e.message)
            service.reportSyncEvent("SYNC_ERROR", "OutOfMemoryError")
            SyncRunOutcome.PERMANENT_FAILURE
        }
        if (outcome == SyncRunOutcome.SUCCESS) service.reportSyncEvent("SYNC_SUCCESS")
        return outcome
    }

    private suspend fun runParts(
        service: SyncYomiSyncService,
        suggested: Int,
        syncStart: Long,
        syncOptions: SyncSettings,
        backupOptions: BackupOptions,
    ): SyncRunOutcome {
        val settings = librarySettings(backupOptions, syncOptions, emptyList())
        service.prepareV2()?.let { result ->
            result.blockedReason?.let {
                notifier.showSyncError(it)
                return SyncRunOutcome.PERMANENT_FAILURE
            }
            if (result.legacyMigration) return migrateLegacyLibrary(result.backup!!, settings, syncOptions)
        }

        // ANK: like a single upload, the first part carries only the settings changed since the last agreement
        val settingsCoverage = syncOptions.settingsCoverage()
        val settingsRecord = syncPreferences.syncedSettings()
        val localSettings = settings.settingsItems().forServerMerge()
        val partSettings = settingsUpload(localSettings, settingsRecord.fingerprintsFor(settingsCoverage), graph.protoBuf)

        val refs = syncRepository.getAnimeSyncRefs()
        val identity = syncPreferences.accountIdentity()
        val baseline = syncPreferences.syncCursor().get()
        var run = loadFullSyncRun()?.takeIf { it.canResume(identity, baseline, syncStart) }
            ?.also { logcat(LogPriority.INFO) { "Resuming a full sync at part ${it.nextPart} of ${it.count}" } }
            ?: FullSyncRun(
                identity = identity,
                cursor = baseline,
                count = SyncYomiParts.count(suggested, refs.size, refs.sumOf { it.episodes }),
                startedAt = syncStart,
            )
        saveFullSyncRun(run)

        while (!run.isFinished) {
            notifier.showPartProgress(run.nextPart, run.count)
            val ids = refs.filter { SyncYomiParts.partOf(it.source, it.url, run.count) == run.nextPart }.map { it.id }
            val entries = backupCreator.backupMangas(syncRepository.getAnimesByIds(ids), backupOptions)
            val upload = if (run.nextPart == 0) {
                settings.withSettings(partSettings.items)
                    .copy(backupManga = entries, backupSources = backupCreator.backupSources(entries))
            } else {
                Backup(
                    backupManga = entries,
                    backupCategories = settings.backupCategories,
                    backupSources = backupCreator.backupSources(entries),
                )
            }
            val result = try {
                service.mergePart(upload, run.cursor, run.nextPart, run.count)
            } catch (e: SyncYomiSyncService.SyncYomiException) {
                if (e.statusCode != HTTP_PAYLOAD_TOO_LARGE) throw e
                run = run.splitFiner() ?: throw SyncYomiSyncService.SyncYomiException(
                    context.stringResource(AMR.strings.sync_parts_too_large),
                )
                logcat(LogPriority.WARN) { "A part was too large for the server, retrying in ${run.count} parts" }
                saveFullSyncRun(run)
                continue
            }
            result.blockedReason?.let {
                notifier.showSyncError(it)
                return SyncRunOutcome.PERMANENT_FAILURE
            }
            val applied = applyResult(result, upload, full = true, syncOptions, settingsAsDelta = true) {
                // Settings travel with the first part only, whose answer lists every setting of the server
                if (run.nextPart == 0) {
                    settleSettings(settingsRecord, settingsCoverage, partSettings.sent, result, localSettings, true, syncOptions)
                }
            }
            if (applied != SyncRunOutcome.SUCCESS) return applied
            run = run.after(result.cursor!!, result.fullSyncRequested)
            saveFullSyncRun(run)
        }

        syncPreferences.syncCursor().set(run.smallestCursor!!)
        syncPreferences.fullSyncRequested().set(run.fullRequested)
        syncPreferences.lastFullSync().set(System.currentTimeMillis())
        syncPreferences.lastSyncTimestamp().set(Date().time)
        syncPreferences.lastSyncedService().set(syncPreferences.syncService().get()) // ANK
        // Changes made while the run went on are newer than its start and go with the next delta
        syncPreferences.lastPushedAt().set(run.startedAt)
        syncPreferences.fullSyncRun().delete()
        notifier.showSyncSuccess("Sync completed successfully")
        return SyncRunOutcome.SUCCESS
    }

    private fun loadFullSyncRun(): FullSyncRun? {
        val stored = syncPreferences.fullSyncRun().get().ifEmpty { return null }
        return try {
            json.decodeFromString(FullSyncRun.serializer(), stored)
        } catch (e: IllegalArgumentException) {
            logcat(LogPriority.WARN) { "Dropping an unreadable full sync run: ${e.message}" }
            null
        }
    }

    private fun saveFullSyncRun(run: FullSyncRun) {
        syncPreferences.fullSyncRun().set(json.encodeToString(FullSyncRun.serializer(), run))
    }

    /** Whether the server merges settings per key: a SyncYomi v2 account, where only changed settings go. */
    private fun mergesSettingsOnServer(service: eu.kanade.tachiyomi.data.sync.service.SyncService): Boolean =
        service is SyncYomiSyncService &&
            syncPreferences.isV2Confirmed() &&
            syncPreferences.v2ProbedIdentity().get() == syncPreferences.accountIdentity() &&
            syncPreferences.serverSupportsV2().get()

    private fun SyncResult.hasNothingNew() = ownBackup || (protocolV2 && !changed && deletions.isEmpty())

    private fun remoteSettings(result: SyncResult, settingsAsDelta: Boolean): SettingsItems {
        if (result.hasNothingNew()) return SettingsItems()
        val settings = result.backup?.settingsItems() ?: return SettingsItems()
        return if (settingsAsDelta) settings.forServerMerge() else settings
    }

    /**
     * Records the settings this device and the server now agree on. A setting changed locally while the
     * answer was restored is not recorded as agreed, so it goes with the next sync.
     */
    private suspend fun settleSettings(
        stored: SettingsRecord?,
        covers: Set<String>,
        sent: Map<SettingId, String>,
        result: SyncResult,
        before: SettingsItems,
        full: Boolean,
        syncOptions: SyncSettings,
    ) {
        val protoBuf = graph.protoBuf
        val answered = remoteSettings(result, settingsAsDelta = true)
        val answeredFingerprints = answered.fingerprints(protoBuf)
        val beforeFingerprints = before.fingerprints(protoBuf)
        val afterFingerprints = if (answeredFingerprints.isEmpty()) {
            beforeFingerprints
        } else {
            val now = librarySettings(backupOptions(syncOptions), syncOptions, emptyList()).settingsItems()
            SettingsItems(
                sources = before.sources + answered.sources.filter { s -> before.sources.none { it.sourceId == s.sourceId } },
                preferences = now.preferences,
                sourcePreferences = now.sourcePreferences,
                extensionRepos = now.extensionRepos,
                savedSearches = now.savedSearches,
            ).forServerMerge().fingerprints(protoBuf)
        }
        syncPreferences.setSyncedSettings(
            settledSettings(
                stored = stored,
                covers = covers,
                sent = sent,
                answered = answeredFingerprints,
                before = beforeFingerprints,
                after = afterFingerprints,
                answerIsFull = full && !result.hasNothingNew(),
            ),
        )
    }

    /** Everything a sync uploads besides the entries; device-specific and credential settings never travel. */
    private suspend fun librarySettings(
        backupOptions: BackupOptions,
        syncOptions: SyncSettings,
        backupManga: List<BackupManga>,
    ) = Backup(
        backupManga = emptyList(),
        backupCategories = backupCreator.backupCategories(backupOptions),
        backupSources = backupCreator.backupSources(backupManga),
        backupPreferences = filterSyncableAppPreferences(
            backupCreator.backupAppPreferences(backupOptions),
            syncOptions.syncPinnedSources,
        ),
        backupExtensionRepo = backupCreator.backupExtensionRepos(backupOptions),
        backupSourcePreferences = filterSyncableSourcePreferences(backupCreator.backupSourcePreferences(backupOptions)),
        backupSavedSearches = backupCreator.backupSavedSearches(backupOptions),
        backupFeeds = backupCreator.backupFeeds(backupOptions),
    )
    // ANK <--

    // ANK -->
    private fun backupOptions(syncOptions: SyncSettings) = BackupOptions(
        libraryEntries = syncOptions.libraryEntries,
        categories = syncOptions.categories,
        chapters = syncOptions.episodes,
        tracking = syncOptions.tracking,
        history = syncOptions.history,
        extensionRepoSettings = syncOptions.extensionRepoSettings,
        appSettings = syncOptions.appSettings,
        sourceSettings = syncOptions.sourceSettings,
        privateSettings = syncOptions.privateSettings,

        // SY -->
        customInfo = syncOptions.customInfo,
        readEntries = syncOptions.seenEntries,
        savedSearchesFeeds = syncOptions.savedSearchesFeeds,
        // SY <--
        seasons = syncOptions.seasons,
    )

    private fun syncRestoreOptions(syncOptions: SyncSettings) = RestoreOptions(
        libraryEntries = syncOptions.libraryEntries,
        categories = syncOptions.categories,
        appSettings = syncOptions.appSettings,
        extensionRepoSettings = syncOptions.extensionRepoSettings,
        customButtons = false,
        sourceSettings = syncOptions.sourceSettings,
        extensions = false,
        savedSearchesFeeds = syncOptions.savedSearchesFeeds,
    )

    /**
     * The SyncYomi adapter's view of the local database: a season's parent by source and URL on the way
     * out, local ids on the way in. A season whose parent link is still pending keeps naming its parent.
     */
    private inner class TransportMapping(private val syncOptions: SyncSettings) : SyncYomiSyncService.Mapping {
        private var parents: Map<Long, Pair<Long, String>> = emptyMap()
        private var pendingParents: Map<Pair<Long, String>, Pair<Long, String>> = emptyMap()

        suspend fun prepare() = apply {
            parents = handler.awaitList { syncQueries.getAnimeKeys() }.associate { it._id to (it.source to it.url) }
            pendingParents = handler.awaitList { syncQueries.getPendingLinks(PENDING_SEASON) }
                .associate { (it.source to it.url) to (it.target_source to it.target_url) }
        }

        override suspend fun encode(backup: Backup, items: Boolean): SyncYomiBackup {
            // The removal of a history entry travels as a tombstone, not as a zero row
            dropRemovedHistory(backup.backupManga)
            val encoded = SyncYomiTransport.encode(backup, parents, syncOptions.customInfo)
                .let { if (items && syncOptions.savedSearchesFeeds) it.copy(items = feedItems(backup)) else it }
            if (pendingParents.isEmpty()) return encoded
            return encoded.copy(
                backupManga = encoded.backupManga.map { entry ->
                    val pending = pendingParents[entry.source to entry.url]
                    if (entry.parentUrl == null && pending != null) {
                        entry.copy(parentSource = pending.first, parentUrl = pending.second)
                    } else {
                        entry
                    }
                },
            )
        }

        /**
         * Every live feed as an item. The feeds also stay in their field for Anikku versions that do not know
         * items; this version reads that field only once per account (see [remoteFeeds]).
         */
        private suspend fun feedItems(backup: Backup): List<BackupSyncItem> {
            val states = feedStates()
            val outgoing = FeedSyncItems.outgoing(graph.protoBuf, backup.backupFeeds, states, System.currentTimeMillis() / 1000)
            syncRepository.setItemVersions(
                SyncKind.FEED,
                outgoing.filter { states[it.item.key] != it.state }
                    .associate { it.item.key to SyncItemVersion(it.state.version, it.state.modifiedAt, it.state.hash, false) },
            )
            // A feed deleted and created again here is sent, not deleted
            syncRepository.clearPendingDeletions(SyncKind.FEED, outgoing.map { it.item.key })
            return outgoing.map { it.item }
        }

        override suspend fun decode(remote: SyncYomiBackup): DecodedRemote {
            val keys = handler.awaitList { syncQueries.getAnimeKeys() }
            return SyncYomiTransport.decode(remote, keys.associate { (it.source to it.url) to it._id })
        }
    }

    /**
     * Commits what the server reported once the sync reached it, and only then: the cursor, the server's
     * full-sync request, the delta start and the end of a force push move together.
     */
    private fun commit(result: SyncResult, full: Boolean, syncStart: Long, forcePushCompleted: Boolean) {
        result.cursor?.let { syncPreferences.syncCursor().set(it) }
        syncPreferences.fullSyncRequested().set(result.fullSyncRequested)
        if (full && result.protocolV2) syncPreferences.lastFullSync().set(System.currentTimeMillis())
        syncPreferences.lastSyncTimestamp().set(Date().time)
        syncPreferences.lastSyncedService().set(syncPreferences.syncService().get()) // ANK
        // everything modified before this instant reached the server; the next delta starts here
        syncPreferences.lastPushedAt().set(syncStart)
        if (forcePushCompleted) syncPreferences.forcePushPending().set(false)
    }

    /**
     * Merges what Anikku's protocol v1 left on an account into this device once, like a v1 download, then
     * runs the first v2 sync, which uploads the merged library as individual entries. The v1 data stays on
     * the server untouched.
     */
    private suspend fun migrateLegacyLibrary(legacy: Backup, local: Backup, syncOptions: SyncSettings): SyncRunOutcome {
        logcat(LogPriority.INFO) { "Merging the account's protocol v1 library before the first v2 sync" }
        val (favorites, nonFavorites) = filterFavoritesAndNonFavorites(legacy, completeEpisodeList = false)
        if (syncOptions.libraryEntries) updateNonFavorites(nonFavorites)
        // Only what the server's v1 copy adds: the device's own sections are already here
        val restore = Backup(
            backupManga = withoutDisabledSections(favorites, syncOptions),
            backupCategories = if (syncOptions.categories) {
                mergeSyncCategories(local.backupCategories, legacy.backupCategories)
            } else {
                emptyList()
            },
        )
        val options = RestoreOptions(
            libraryEntries = syncOptions.libraryEntries,
            categories = syncOptions.categories,
            appSettings = false,
            extensionRepoSettings = false,
            customButtons = false,
            sourceSettings = false,
            extensions = false,
            savedSearchesFeeds = false,
        )
        val failures = graph.backupRestorerFactory.create(graph.backupNotifier, isSync = true, mangaRestorer = null)
            .restoreSync(restore, options)
        if (failures != 0) {
            logcat(LogPriority.ERROR) { "Merging the protocol v1 library failed for $failures items; nothing was uploaded" }
            notifier.showSyncError("Failed to merge the previous sync library; nothing was uploaded")
            return SyncRunOutcome.RETRY
        }
        syncPreferences.v2MigratedIdentity().set(syncPreferences.accountIdentity())
        syncPreferences.fullSyncRequested().set(true)
        return syncData(forceFull = true)
    }

    /** Applies a response's explicit deletions to the sections the user syncs. */
    private suspend fun applyDeletions(plan: DeletionPlan, syncOptions: SyncSettings) {
        val needsAnime = plan.anime.isNotEmpty() || plan.episodes.isNotEmpty() || plan.history.isNotEmpty() ||
            plan.trackers.isNotEmpty()
        val localByKey = if (needsAnime) syncRepository.getAllAnime().associateBy { it.source to it.url } else emptyMap()

        if (syncOptions.libraryEntries) {
            plan.anime.forEach { tombstone ->
                val anime = localByKey[tombstone.source to tombstone.url] ?: return@forEach
                if (!animeTombstoneApplies(anime.favorite, anime.favoriteModifiedAt, tombstone.atSeconds)) return@forEach
                deleteAnimeRow(anime)
            }
        }

        if (syncOptions.tracking) {
            // A plain delete, so the unlink is not queued back; the answer's entry is restored afterwards
            plan.trackers.forEach { tombstone ->
                val anime = localByKey[tombstone.source to tombstone.url] ?: return@forEach
                graph.trackRepository.delete(anime.id, tombstone.trackerId)
            }
        }

        applyEpisodeDeletions(plan, syncOptions, localByKey)
        if (syncOptions.categories && (plan.categoryUids.isNotEmpty() || plan.categoryNames.isNotEmpty())) {
            val ids = graph.getCategories.await()
                .filterNot { it.isSystemCategory }
                .filter { (it.uid != 0L && it.uid in plan.categoryUids) || it.name in plan.categoryNames }
                .map { it.id }
            graph.categoryRepository.deleteFromSync(ids)
        }
        if (syncOptions.savedSearchesFeeds && plan.feeds.isNotEmpty()) {
            val states = feedStates()
            syncRepository.deleteFeedsFromSync(
                plan.feeds.filter { (key, at) -> FeedSyncItems.tombstoneApplies(states[key], at) },
            )
        }
        if (syncOptions.savedSearchesFeeds && plan.savedSearches.isNotEmpty()) {
            plan.savedSearches.groupBy({ it.second }, { it.first }).forEach { (source, names) ->
                graph.savedSearchRepository.getBySourceId(source)
                    .filter { it.name in names }
                    .forEach { graph.savedSearchRepository.delete(it.id) }
            }
        }
    }

    /** Episode and history deletions; returning early here never skips the other kinds (ANK). */
    private suspend fun applyEpisodeDeletions(
        plan: DeletionPlan,
        syncOptions: SyncSettings,
        localByKey: Map<Pair<Long, String>, Manga>,
    ) {
        val episodeKeys = plan.episodes + plan.history.map { it.episode }
        if (episodeKeys.isEmpty()) return
        val animeIds = episodeKeys.mapNotNull { localByKey[it.source to it.animeUrl]?.id }.distinct()
        if (animeIds.isEmpty()) return
        val episodes = animeIds.chunked(500).flatMap { ids ->
            handler.awaitList { syncQueries.getEpisodeStatesByAnimeIds(ids) }
        }
        val episodeByKey = episodes.associateBy { it.anime_id to it.url }
        fun idOf(tombstone: EpisodeTombstone): Long? =
            localByKey[tombstone.source to tombstone.animeUrl]?.id?.let { episodeByKey[it to tombstone.episodeUrl]?._id }

        val liveHistoryByEpisode = handler.awaitList { syncQueries.getHistoryByAnimeIds(animeIds) }
            .filter { (it.last_seen?.time ?: 0L) > 0L }
            .associateBy { it.episode_id }

        if (syncOptions.episodes) {
            // An episode cascades its history; without history sync, one with local history stays
            val deletable = plan.episodes.mapNotNull(::idOf).filter { syncOptions.history || it !in liveHistoryByEpisode }
            if (deletable.isNotEmpty()) {
                handler.await(inTransaction = true) { deletable.chunked(500).forEach { episodesQueries.removeEpisodesWithIds(it) } }
            }
        }
        if (syncOptions.history) {
            val historyIds = plan.history.mapNotNull { tombstone ->
                val history = idOf(tombstone.episode)?.let(liveHistoryByEpisode::get) ?: return@mapNotNull null
                history._id.takeIf { historyTombstoneApplies(tombstone.atSeconds, history.last_seen?.time ?: 0L) }
            }
            // A plain reset: queueing it here would send the peer's deletion back as one of ours
            if (historyIds.isNotEmpty()) graph.historyRepository.resetHistory(historyIds, queueForSync = false)
        }
    }

    /** Removes an entry the server deleted, with its downloads, which nothing would name afterwards. */
    private suspend fun deleteAnimeRow(anime: Manga) {
        try {
            graph.downloadManager.deleteManga(anime, graph.sourceManager.getOrStub(anime.source))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) { "Failed to clean up the downloads of ${anime.url}" }
        }
        syncRepository.deleteAnime(anime.id)
    }

    private suspend fun pruneCategoriesMissingFromRemote(restore: Backup, uploaded: Backup, requireUploaded: Boolean) {
        val local = graph.getCategories.await().filterNot { it.isSystemCategory }
        val localBackup = local.map { eu.kanade.tachiyomi.data.backup.models.backupCategoryMapper(it) }
        val missing = categoriesMissingFromRemote(
            local = localBackup,
            remote = restore.backupCategories,
            uploaded = if (requireUploaded) uploaded.backupCategories else localBackup,
        )
        if (missing.isEmpty()) return
        val ids = local.filter { category -> missing.any { it.uid == category.uid && it.name == category.name } }.map { it.id }
        graph.categoryRepository.deleteFromSync(ids)
        // deleted here because a peer deleted them: the server already knows, so nothing is queued
    }

    private suspend fun storePendingLinks(links: List<PendingSeasonLink>) {
        if (links.isEmpty()) return
        handler.await(inTransaction = true) {
            links.forEach {
                syncQueries.addPendingLink(PENDING_SEASON, it.source, it.url, it.parentSource, it.parentUrl, "")
            }
        }
    }

    /** Seasons and merged members whose other half arrived in this or an earlier sync. */
    private suspend fun resolvePendingLinks() {
        val links = handler.awaitList { syncQueries.getResolvablePendingLinks() }
        handler.await(inTransaction = true) {
            links.forEach { link ->
                if (link.kind == PENDING_SEASON) syncQueries.setParentFromSync(link.targetId, link.animeId)
                syncQueries.deletePendingLink(link.kind, link.source, link.url, link.target_source, link.target_url)
            }
            syncQueries.resolveMergedMembers()
            animesQueries.resetIsSyncing()
        }
    }

    // SY -->
    private fun Backup.hasNothingToRestore() = backupManga.isEmpty() &&
        backupCategories.isEmpty() &&
        backupSources.isEmpty() &&
        backupPreferences.isEmpty() &&
        backupSourcePreferences.isEmpty() &&
        backupExtensionRepo.isEmpty() &&
        backupSavedSearches.isEmpty() &&
        backupFeeds.isEmpty()
    // SY <--
    // ANK <--

    /**
     * Retrieves all manga from the local database.
     *
     * @return a list of all manga stored in the database
     */
    private suspend fun getAllMangaFromDB(): List<Manga> {
        return syncRepository.getAllAnime()
    }

    /**
     * Filters the favorite and non-favorite manga from the backup and checks
     * if the favorite manga is different from the local database.
     * @param backup the Backup object containing the backup data.
     * @return a Pair of lists, where the first list contains different favorite manga
     * and the second list contains non-favorite manga.
     */
    private suspend fun filterFavoritesAndNonFavorites(
        backup: Backup,
        // ANK: a v2 response carries an entry's complete episode list
        completeEpisodeList: Boolean,
    ): Pair<List<BackupManga>, List<BackupManga>> {
        val favorites = mutableListOf<BackupManga>()
        val nonFavorites = mutableListOf<BackupManga>()
        val logTag = "filterFavoritesAndNonFavorites"

        val elapsedTimeMillis = measureTimeMillis {
            // ANK: an entry is its source and URL; the title changes with every metadata update
            val localMangaMap = getAllMangaFromDB().associateBy { it.source to it.url }
            val seasonParents = backup.backupManga.mapNotNullTo(HashSet()) { it.parentId }
            // ANK: members of a merged entry are outside the library, but the merged entry needs them
            val waitingMembers = handler.awaitList { mergedQueries.selectAll() }
                .filter { it.anime_id == null }
                .map { it.anime_source to it.anime_url }
            val mergeMembers = mergeMemberKeys(backup.backupManga, waitingMembers)

            backup.backupManga.forEach { remoteManga ->
                val localManga = localMangaMap[remoteManga.source to remoteManga.url]
                when {
                    // ANK: a season travels with its parent's restore, favorite or not
                    remoteManga.favorite || remoteManga.parentId != null || remoteManga.id in seasonParents ||
                        (remoteManga.source to remoteManga.url) in mergeMembers -> {
                        // ANK -->
                        // Removed from the library here more recently than the remote added it: keep it removed
                        val localFavTime = localManga?.favoriteModifiedAt
                        val remoteFavTime = remoteManga.favoriteModifiedAt
                        val localUnfavoritedMoreRecently = localManga != null && remoteManga.favorite &&
                            !localManga.favorite && localFavTime != null &&
                            (remoteFavTime == null || localFavTime > remoteFavTime)
                        if (!localUnfavoritedMoreRecently &&
                            (localManga == null || isMangaDifferent(localManga, remoteManga, completeEpisodeList))
                        ) {
                            favorites.add(remoteManga)
                        }
                        // ANK <--
                    }
                    else -> nonFavorites.add(remoteManga)
                }
            }
        }

        logcat(LogPriority.DEBUG, tag = logTag) {
            "Filtering completed in ${elapsedTimeMillis}ms. Favorites found: ${favorites.size}, " +
                "Non-favorites found: ${nonFavorites.size}"
        }

        return Pair(favorites, nonFavorites)
    }

    private suspend fun isMangaDifferent(localManga: Manga, remoteManga: BackupManga, completeEpisodeList: Boolean): Boolean {
        if (localManga.favorite != remoteManga.favorite || localManga.version != remoteManga.version) return true
        if (localManga.chapterFlags != remoteManga.episodeFlags.toLong() || localManga.notes != remoteManga.notes) return true
        val localEpisodes = handler.awaitList { syncQueries.getEpisodeStatesByAnimeIds(listOf(localManga.id)) }
        if (areEpisodesDifferent(localEpisodes.map { it.url to it.version }, remoteManga.episodes, completeEpisodeList)) {
            return true
        }
        // A v2 delta leaves out categories that did not change; an absent list is not a change
        if (remoteManga.categories.isNotEmpty()) {
            val localCategories = graph.getCategories.await(localManga.id).map { it.order }
            if (localCategories.toSet() != remoteManga.categories.toSet()) return true
        }
        // A device that watched further must win even when nothing else about the entry moved
        if (remoteManga.history.isNotEmpty()) {
            val lastSeenByUrl = handler.awaitList { syncQueries.getHistoryByAnimeIds(listOf(localManga.id)) }
                .associate { it.url to (it.last_seen?.time ?: 0L) }
            if (remoteManga.history.any { it.lastRead > (lastSeenByUrl[it.url] ?: 0L) }) return true
        }
        // Included custom information is the entry's complete set, so any difference is a change
        return remoteManga.customInfoIncluded && (
            localManga.customTitle != remoteManga.customTitle ||
                localManga.customAuthor != remoteManga.customAuthor ||
                localManga.customArtist != remoteManga.customArtist ||
                localManga.customThumbnailUrl != remoteManga.customThumbnailUrl ||
                localManga.customDescription != remoteManga.customDescription ||
                localManga.customGenre != remoteManga.customGenre ||
                (localManga.customStatus ?: 0L) != remoteManga.customStatus.toLong()
            )
    }

    private fun areEpisodesDifferent(
        local: List<Pair<String, Long>>,
        remote: List<BackupChapter>,
        completeEpisodeList: Boolean,
    ): Boolean {
        if (!completeEpisodeList && remote.isEmpty()) return false
        val localVersions = local.toMap()
        if (completeEpisodeList && local.size != remote.size) return true
        return remote.any { localVersions[it.url] != it.version }
    }

    /**
     * Updates the non-favorite manga in the local database with their favorite status from the backup.
     * @param nonFavorites the list of non-favorite BackupManga objects from the backup.
     */
    private suspend fun updateNonFavorites(nonFavorites: List<BackupManga>) {
        val localMangaMap = getAllMangaFromDB().associateBy { it.source to it.url }

        nonFavorites.forEach { nonFavorite ->
            val localManga = localMangaMap[nonFavorite.source to nonFavorite.url] ?: return@forEach
            if (!localManga.favorite) return@forEach
            // ANK -->
            // Only a removal newer than the local addition removes the entry here (Komi-kun)
            val remoteFavTime = nonFavorite.favoriteModifiedAt
            val localFavTime = localManga.favoriteModifiedAt
            val shouldUnfavorite = when {
                remoteFavTime != null && localFavTime != null -> remoteFavTime > localFavTime
                remoteFavTime != null -> remoteFavTime > localManga.dateAdded / 1000
                else -> nonFavorite.version >= localManga.version
            }
            if (shouldUnfavorite) {
                mangaRestorer.updateManga(
                    localManga.copy(favorite = false, version = maxOf(localManga.version, nonFavorite.version)),
                )
                remoteFavTime?.let { handler.await { syncQueries.setFavoriteModifiedAtFromSync(it, localManga.id) } }
            }
            // ANK <--
        }
        syncRepository.resetSyncing()
    }

    // ANK -->
    companion object {
        private const val PENDING_SEASON = "season"
        private val ALL_DELETION_KINDS =
            listOf(
                SyncKind.ANIME,
                SyncKind.EPISODE,
                SyncKind.HISTORY,
                SyncKind.CATEGORY,
                SyncKind.FEED,
                SyncKind.TRACKING,
            )
    }
    // ANK <--
}
