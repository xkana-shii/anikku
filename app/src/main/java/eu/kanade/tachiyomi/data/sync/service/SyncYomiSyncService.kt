package eu.kanade.tachiyomi.data.sync.service

import android.content.Context
import android.os.Build
import eu.kanade.domain.sync.SyncPreferences
import eu.kanade.domain.sync.models.SyncSettings
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.data.backup.BackupDetector
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import eu.kanade.tachiyomi.data.backup.models.LegacyBackup
import eu.kanade.tachiyomi.data.sync.SyncNotifier
import eu.kanade.tachiyomi.data.sync.syncyomi.DecodedRemote
import eu.kanade.tachiyomi.data.sync.syncyomi.RemoteLibraryKind
import eu.kanade.tachiyomi.data.sync.syncyomi.SyncYomiBackup
import eu.kanade.tachiyomi.data.sync.syncyomi.SyncYomiParts
import eu.kanade.tachiyomi.data.sync.syncyomi.SyncYomiRequestBody
import eu.kanade.tachiyomi.data.sync.syncyomi.SyncYomiTransport
import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.POST
import eu.kanade.tachiyomi.network.PUT
import eu.kanade.tachiyomi.network.await
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.protobuf.ProtoBuf
import kotlinx.serialization.protobuf.ProtoNumber
import logcat.LogPriority
import okhttp3.Headers
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.apache.http.HttpStatus
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.sync.PendingDeletion
import tachiyomi.domain.sync.SyncKind
import tachiyomi.domain.sync.SyncRepository
import tachiyomi.i18n.MR
import tachiyomi.i18n.ank.AMR
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.days

class SyncYomiSyncService(
    context: Context,
    json: Json,
    syncPreferences: SyncPreferences,
    private val notifier: SyncNotifier,
    private val protoBuf: ProtoBuf,
    // ANK -->
    private val syncRepository: SyncRepository,
    /** Maps between Anikku's backups and the server's layout; see [SyncYomiTransport]. */
    private val mapping: Mapping,
    /** The trackers this build can store, announced so the server never drops one it is not sent. */
    private val knownTrackerIds: List<Long> = emptyList(),
    // ANK <--
) : SyncService(context, json, syncPreferences) {

    // ANK -->
    interface Mapping {
        /** [items] is whether the server merges client-defined items. */
        suspend fun encode(backup: Backup, items: Boolean): SyncYomiBackup
        suspend fun decode(remote: SyncYomiBackup): DecodedRemote
    }
    // ANK <--

    class SyncYomiException(
        message: String?,
        // ANK: the HTTP status, so a permanent rejection is told from a transient failure (Komi-kun)
        val statusCode: Int? = null,
    ) : Exception(message)

    // ANK -->
    // SyncYomi #250: devices report what they are doing, so the server's dashboard can show it
    @Serializable
    private data class SyncEvent(
        val event: String,
        @SerialName("device_id") val deviceId: String,
        @SerialName("device_name") val deviceName: String,
        val message: String? = null,
    )

    // Komi-kun #118: a merge, snapshot or deletions page may import or render the whole library on the
    // server, which allows ten minutes; giving up at 30 s re-sent the whole delta on the next attempt.
    // Only the capabilities probe and status events stay short, so a hung server is noticed at once.
    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(SYNC_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(SYNC_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            // TachiyomiSY #1706: a redirect would carry the API token to wherever it points
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    private val quickClient: OkHttpClient by lazy {
        client.newBuilder()
            .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build()
    }

    /** The part count the server suggested in this run's probe; 0 when it cannot answer in parts. */
    private var suggestedParts = 0

    /** The server's suggested part count, probing it now; 0 when the server cannot answer in parts. */
    suspend fun partsSuggested(): Int {
        if (suggestedParts == 0 && !supportsV2(forceProbe = true)) return 0
        return suggestedParts
    }

    private fun host() = syncPreferences.clientHost().get().trimEnd('/')

    // ANK: set when this run's deletions were not delivered
    private var deletionsFailed = false

    private fun baseHeaders(): Headers.Builder = Headers.Builder()
        .add("X-API-Token", syncPreferences.clientAPIKey().get().trim())
        .add("X-Device-ID", syncPreferences.uniqueDeviceID())
        .add("X-Device-Name", Build.MODEL ?: "Android")
        // TachiyomiSY #1731: the server and its notifications name the app
        .add("X-App-Name", SYNC_APP_NAME)
        .add("X-App-Version", BuildConfig.VERSION_NAME)
        .apply {
            if (syncPreferences.clientExtraHeadersEnabled().get()) {
                // The message never repeats the header: it may hold a secret
                val extra = parseExtraHeaders(syncPreferences.clientExtraHeaders().get())
                    ?: throw SyncYomiException(context.stringResource(AMR.strings.sync_extra_header_invalid))
                reservedExtraHeader(extra)?.let {
                    throw SyncYomiException(context.stringResource(AMR.strings.sync_extra_header_reserved, it))
                }
                extra.forEach { (name, value) -> add(name, value) }
            }
        }

    override suspend fun doSync(syncData: SyncData, full: Boolean): SyncResult {
        var v2 = false
        reportSyncEvent("SYNC_STARTED")
        return try {
            v2 = syncPreferences.isV2Confirmed() && supportsV2()
            val result = if (v2) doSyncV2(syncData, full) else doSyncV1(syncData)
            reportSyncEvent(if (result.backup != null || result.ownBackup) "SYNC_SUCCESS" else "SYNC_FAILED")
            result
        } catch (e: CancellationException) {
            reportSyncEvent("SYNC_CANCELLED", e.message)
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Error syncing" }
            notifier.showSyncError(e.message)
            reportSyncEvent("SYNC_ERROR", e.message)
            SyncResult(null, protocolV2 = v2, failureStatus = (e as? SyncYomiException)?.statusCode)
        } catch (e: OutOfMemoryError) {
            logcat(LogPriority.ERROR) { "Out of memory while syncing" }
            notifier.showSyncError(e.message)
            reportSyncEvent("SYNC_ERROR", "OutOfMemoryError")
            SyncResult(null, protocolV2 = v2, permanentFailure = true)
        }
    }

    /**
     * A full library is needed on the first v2 sync, when the server or a failed restore asks for it,
     * and once a week as a safety net. Protocol v1 always uploads everything.
     */
    override suspend fun needsFullSync(): Boolean {
        if (!syncPreferences.isV2Confirmed() || !supportsV2()) return true
        if (syncPreferences.syncCursor().get() == 0L || syncPreferences.fullSyncRequested().get()) return true
        // Only a full answer lists every setting of the server, which a device without a record adopts first
        if (!syncPreferences.hasSettingsRecord()) return true
        val lastFull = syncPreferences.lastFullSync().get()
        return lastFull == 0L || System.currentTimeMillis() - lastFull > FULL_SYNC_INTERVAL_MS
    }

    /**
     * Probes the account's server for protocol v2 once (`GET /api/sync/v2/capabilities`): 200 means v2,
     * 404 an older server. Any other answer is a transient failure and is not remembered.
     */
    suspend fun supportsV2(forceProbe: Boolean = false): Boolean {
        val identity = syncPreferences.accountIdentity()
        // A probe already made for this account is reused; parts are only learnt by probing, so a full sync
        // probes again (cheap: one fixed-size request).
        if (!forceProbe &&
            syncPreferences.v2ProbedIdentity().get() == identity &&
            syncPreferences.capabilitiesProbeVersion().get() == CAPABILITIES_PROBE_VERSION &&
            // A server upgraded since is noticed within a day (TachiyomiSY #1722)
            System.currentTimeMillis() - syncPreferences.lastCapabilitiesProbe().get() in 0..<PROBE_INTERVAL_MS
        ) {
            return syncPreferences.serverSupportsV2().get()
        }
        val response = quickClient.newCall(GET("${host()}/api/sync/v2/capabilities", baseHeaders().build())).await()
        var features = emptySet<String>()
        val supported = response.use { resp ->
            when (resp.code) {
                HttpStatus.SC_OK -> {
                    val body = resp.body.string()
                    suggestedParts = parseSuggestedParts(json, body)
                    features = parseFeatures(json, body)
                    true
                }
                HttpStatus.SC_NOT_FOUND -> false
                else -> throw SyncYomiException("Failed to probe server capabilities: ${resp.code}", resp.code)
            }
        }
        syncPreferences.serverSupportsV2().set(supported)
        syncPreferences.serverSupportsItems().set(FEATURE_ITEMS in features)
        syncPreferences.serverFeatures().set(features)
        syncPreferences.lastCapabilitiesProbe().set(System.currentTimeMillis())
        syncPreferences.capabilitiesProbeVersion().set(CAPABILITIES_PROBE_VERSION)
        syncPreferences.v2ProbedIdentity().set(identity)
        logcat(LogPriority.INFO) { "SyncYomi server supports protocol v2: $supported" }
        return supported
    }

    /** Whether the server merges client-defined items, as the last capabilities probe found. */
    fun itemsSupported(): Boolean = syncPreferences.serverSupportsItems().get()

    /**
     * The server's whole library in its own layout, or null when it holds nothing (404 or an empty body).
     * Used before the first v2 upload and by a force push.
     */
    suspend fun fetchSnapshot(): SyncYomiBackup? {
        val response = client.newCall(GET("${host()}/api/sync/v2/snapshot", baseHeaders().build())).await()
        response.use { resp ->
            if (resp.code == HttpStatus.SC_NOT_FOUND) return null
            if (!resp.isSuccessful) throw SyncYomiException("Failed to fetch the server library: ${resp.code}", resp.code)
            val bytes = resp.body.bytes()
            if (bytes.isEmpty()) return null
            return protoBuf.decodeFromByteArray(SyncYomiBackup.serializer(), bytes)
        }
    }

    /**
     * Checks a server library before this device writes to it. A library from another app blocks the
     * account until its settings change; Anikku's protocol v1 data is handed back once to be merged.
     */
    suspend fun checkRemoteLibrary(): RemoteCheck {
        val identity = syncPreferences.accountIdentity()
        val snapshot = fetchSnapshot()
        return when (SyncYomiTransport.classify(snapshot)) {
            RemoteLibraryKind.FOREIGN -> {
                syncPreferences.v2BlockedIdentity().set(identity)
                RemoteCheck.Foreign
            }
            RemoteLibraryKind.LEGACY_ANIKKU_V1 -> {
                if (syncPreferences.v2MigratedIdentity().get() == identity) {
                    RemoteCheck.Compatible(snapshot)
                } else {
                    RemoteCheck.Legacy(SyncYomiTransport.legacyLibrary(snapshot!!)!!)
                }
            }
            RemoteLibraryKind.EMPTY, RemoteLibraryKind.ANIKKU -> RemoteCheck.Compatible(snapshot)
        }
    }

    sealed interface RemoteCheck {
        data class Compatible(val snapshot: SyncYomiBackup?) : RemoteCheck
        data class Legacy(val library: Backup) : RemoteCheck
        data object Foreign : RemoteCheck
    }

    /**
     * Protocol v2: the server merges. This device uploads what changed since its last successful sync
     * (everything when [full]) and restores whatever the server says it is missing. The cursor and the
     * other state are only committed by SyncManager after the restore succeeded.
     */
    private suspend fun doSyncV2(syncData: SyncData, full: Boolean): SyncResult {
        val backup = syncData.backup ?: return SyncResult(null, protocolV2 = true)
        prepareV2()?.let { return it }
        submitPendingDeletions()
        val answer = postMergeWithRetry(mapping.encode(backup, itemsSupported()), syncPreferences.syncCursor().get(), full, part = null)
        return toResult(answer) ?: blocked()
    }

    /**
     * What must happen before the first upload to an account: never merge into another app's library, and
     * bring in what Anikku's protocol v1 left there. Returns the result that ends the sync, or null to go on.
     */
    suspend fun prepareV2(): SyncResult? {
        deletionsFailed = false
        val identity = syncPreferences.accountIdentity()
        if (syncPreferences.v2BlockedIdentity().get() == identity) return blocked()
        if (syncPreferences.syncCursor().get() == 0L || syncPreferences.v2MigratedIdentity().get() != identity) {
            when (val check = checkRemoteLibrary()) {
                RemoteCheck.Foreign -> return blocked()
                is RemoteCheck.Legacy -> return SyncResult(check.library, protocolV2 = false, changed = true, legacyMigration = true)
                is RemoteCheck.Compatible -> syncPreferences.v2MigratedIdentity().set(identity)
            }
        }
        return null
    }

    private fun blocked() = SyncResult(
        null,
        protocolV2 = true,
        blockedReason = context.stringResource(AMR.strings.sync_v2_foreign_library),
    )

    /**
     * One part of a full sync in parts: the queued deletions first, then the part's content, sent with the run's
     * [baseline] cursor. The answer is decoded on its own, so only one part is held at a time. A server that
     * does not echo the part did not answer in parts and is refused (TachiyomiSY #1706: fail closed).
     */
    suspend fun mergePart(backup: Backup, baseline: Long, index: Int, count: Int): SyncResult {
        // A queue the server just refused is not sent again with every part (TachiyomiSY #1706); it stays
        // queued for the next sync
        if (!deletionsFailed) submitPendingDeletions()
        val part = "$index/$count"
        val answer = postMergeWithRetry(mapping.encode(backup, itemsSupported()), baseline, full = true, part = part)
        if (answer.part != part) throw SyncYomiException("The server did not answer part $part as a part")
        return toResult(answer) ?: blocked()
    }

    /** The answer as a result for SyncManager, or null when it holds another app's entries. */
    private suspend fun toResult(answer: MergeAnswer): SyncResult? {
        if (SyncYomiTransport.hasForeignEntries(answer.remote)) {
            syncPreferences.v2BlockedIdentity().set(syncPreferences.accountIdentity())
            return null
        }
        val decoded = mapping.decode(answer.remote)
        logcat(LogPriority.DEBUG) {
            "SyncYomi v2 merge ${answer.part ?: ""}: cursor=${answer.cursor} changed=${answer.changed} " +
                "fullRequested=${answer.fullRequested} entries=${decoded.backup.backupManga.size} " +
                "deletions=${decoded.deletions.size}"
        }
        return SyncResult(
            backup = decoded.backup,
            changed = answer.changed,
            protocolV2 = true,
            cursor = answer.cursor,
            fullSyncRequested = answer.fullRequested,
            deletions = decoded.deletions,
            pendingSeasonLinks = decoded.pendingSeasonLinks,
            items = decoded.items,
        )
    }

    private class MergeAnswer(
        val remote: SyncYomiBackup,
        val cursor: Long,
        val changed: Boolean,
        val fullRequested: Boolean,
        val part: String?,
    )

    /**
     * One merge request. Parts are idempotent on the server, so a dropped connection or a 5xx is retried on
     * its own with a growing pause; a 4xx is the request's fault and is not.
     */
    private suspend fun postMergeWithRetry(upload: SyncYomiBackup, cursor: Long, full: Boolean, part: String?): MergeAnswer {
        var attempt = 0
        while (true) {
            try {
                return postMerge(upload, cursor, full, part)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val status = (e as? SyncYomiException)?.statusCode
                // Running out of memory is not cured by sending again (TachiyomiSY #1706)
                val transient = (status == null && e.isConnectivityFailure()) || (status != null && status >= 500)
                if (!transient || ++attempt >= MERGE_ATTEMPTS) throw e
                logcat(LogPriority.WARN, e) { "SyncYomi v2 merge ${part ?: ""} failed, retry $attempt" }
                kotlinx.coroutines.delay(RETRY_BASE_MS shl (attempt - 1))
            }
        }
    }

    private suspend fun postMerge(upload: SyncYomiBackup, cursor: Long, full: Boolean, part: String?): MergeAnswer {
        val headers = baseHeaders()
            .add("X-Sync-Cursor", cursor.toString())
            .add("X-Sync-Full", full.toString())
            .apply { if (part != null) add("X-Sync-Part", part) }
            .apply {
                listHeaders(syncPreferences.serverFeatures().get(), syncPreferences.getSyncSettings(), knownTrackerIds)
                    .forEach { (name, value) -> add(name, value) }
            }
            .add("Content-Encoding", "gzip")
            .build()
        val body = SyncYomiRequestBody(upload, protoBuf, gzip = true)
        val response = client.newCall(POST("${host()}/api/sync/v2/merge", headers, body)).await()
        response.use { resp ->
            if (!resp.isSuccessful) {
                // Only the start of an error page: it may be large, and messages reach notifications
                val message = resp.peekBody(ERROR_PREVIEW_BYTES).string().take(ERROR_PREVIEW_CHARS)
                logcat(LogPriority.ERROR) { "SyncYomi v2 merge failed (${resp.code}): $message" }
                throw SyncYomiException("Failed to sync: ${resp.code} $message", resp.code)
            }
            return MergeAnswer(
                remote = resp.body.source().inputStream().use {
                    protoBuf.decodeFromByteArray(SyncYomiBackup.serializer(), it.readBytes())
                },
                cursor = resp.headers["X-Sync-Cursor"]?.toLongOrNull() ?: throw SyncYomiException("Missing X-Sync-Cursor"),
                changed = resp.headers["X-Sync-Changed"]?.toBoolean() ?: true,
                fullRequested = resp.headers["X-Sync-Full-Requested"]?.toBoolean() ?: false,
                part = resp.headers["X-Sync-Part"]?.takeIf { it == part },
            )
        }
    }

    /**
     * Sends the queued deletions to `POST /api/sync/v2/deletions` before the merge, in pages of
     * [DELETION_BATCH] (Komi-kun #106-#110, SyncYomi #335/#338/#340). A page leaves the queue only once
     * the server confirmed it; a failure keeps it, and every later page, for the next sync. Sections the
     * user does not sync keep their deletions queued instead of deleting the server's rows.
     */
    private suspend fun submitPendingDeletions() {
        val settings = syncPreferences.getSyncSettings()
        val unlinks = FEATURE_TRACKER_UNLINKS in syncPreferences.serverFeatures().get()
        // An older server takes the uploaded tracker list as it is, which already carries the unlink
        if (!unlinks) syncRepository.clearPendingDeletionsOfKinds(listOf(SyncKind.TRACKING))
        val kinds = buildList {
            if (settings.tracking && unlinks) add(SyncKind.TRACKING)
            if (settings.episodes) add(SyncKind.EPISODE)
            if (settings.history) add(SyncKind.HISTORY)
            if (settings.libraryEntries) add(SyncKind.ANIME)
            if (settings.categories) add(SyncKind.CATEGORY)
            if (settings.savedSearchesFeeds && itemsSupported()) add(SyncKind.FEED)
        }
        if (kinds.isEmpty()) return

        var afterId = 0L
        while (true) {
            val page = syncRepository.getPendingDeletions(kinds, afterId, DELETION_BATCH.toLong())
            if (page.isEmpty()) return
            val responseBody = postDeletions(page) ?: return
            val acknowledged = acknowledgedDeletions(responseBody, page)
            syncRepository.clearPendingDeletions(acknowledged.map { it.id })
            if (acknowledged.size < page.size) {
                // An older server ignores everything but episode keys: the rest stays for a newer one
                logcat(LogPriority.DEBUG) {
                    "SyncYomi v2 deletions: ${page.size - acknowledged.size} stay queued, the server did not apply them"
                }
                return
            }
            afterId = page.last().id
        }
    }

    private suspend fun postDeletions(page: List<PendingDeletion>): String? {
        val request = DeletionRequest(
            items = deletionItems(page),
            // The shape servers before SyncYomi #335 read; current ones merge both
            deletedChapters = page.filter { it.kind == SyncKind.EPISODE }.map { it.key },
        )
        val body = json.encodeToString(DeletionRequest.serializer(), request)
            .toRequestBody("application/json; charset=utf-8".toMediaType())
        val response = try {
            client.newCall(POST("${host()}/api/sync/v2/deletions", baseHeaders().build(), body)).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) { "SyncYomi v2 deletions not sent" }
            deletionsFailed = true
            return null
        }
        return response.use { resp ->
            if (!resp.isSuccessful) {
                logcat(LogPriority.WARN) { "SyncYomi v2 deletions not applied: ${resp.code}" }
                deletionsFailed = true
                null
            } else {
                try {
                    resp.body.string()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
            }
        }
    }

    /** Protocol v1: download, merge locally, upload the merged library (unchanged ETag flow). */
    private suspend fun doSyncV1(syncData: SyncData): SyncResult {
        val (remoteData, etag) = pullSyncData() ?: return SyncResult(
            null,
            blockedReason = context.stringResource(AMR.strings.sync_v2_account_moved),
        )

        val finalSyncData = if (remoteData != null) {
            assert(etag.isNotEmpty()) { "ETag should never be empty if remote data is not null" }
            logcat(LogPriority.DEBUG, tag = "SyncService") { "Try update remote data with ETag($etag)" }
            mergeSyncData(syncData, remoteData)
        } else {
            logcat(LogPriority.DEBUG) { "Try overwrite remote data with ETag($etag)" }
            syncData
        }

        val pushed = pushSyncData(finalSyncData, etag)
        if (!pushed) return SyncResult(null)
        return SyncResult(
            backup = finalSyncData.backup,
            ownBackup = remoteData == null,
            changed = remoteData != null,
        )
    }

    /** Null when the account already holds a protocol v2 Anikku library, which v1 must not touch. */
    private suspend fun pullSyncData(): Pair<SyncData?, String>? {
        val headersBuilder = Headers.Builder().add("X-API-Token", syncPreferences.clientAPIKey().get())
        val lastETag = syncPreferences.lastSyncEtag().get()
        if (lastETag != "") {
            headersBuilder.add("If-None-Match", lastETag)
        }
        val response = client.newCall(GET("${host()}/api/sync/content", headersBuilder.build())).await()

        if (response.code == HttpStatus.SC_NOT_MODIFIED) {
            response.close()
            logcat(LogPriority.INFO) { "Remote server not modified" }
            return Pair(null, lastETag)
        } else if (response.code == HttpStatus.SC_NOT_FOUND) {
            response.close()
            return Pair(null, "")
        }

        if (response.isSuccessful) {
            val newETag = response.headers["ETag"]
                .takeIf { it?.isNotEmpty() == true } ?: throw SyncYomiException("Missing ETag")
            val byteArray = response.body.bytes()

            return try {
                // ANK -->
                // A server rendering another device's protocol v2 library: merging its stale v1 part and
                // uploading it would only hide the real library from this device, so stop instead
                val asServer = runCatching { protoBuf.decodeFromByteArray(SyncYomiBackup.serializer(), byteArray) }
                    .getOrNull()
                if (asServer != null && asServer.backupManga.any { it.syncKind == SyncYomiTransport.ENTRY_KIND }) {
                    return null
                }
                val backup = if (BackupDetector.isLegacyBackup(byteArray)) {
                    protoBuf.decodeFromByteArray(LegacyBackup.serializer(), byteArray).toBackup()
                } else {
                    protoBuf.decodeFromByteArray(Backup.serializer(), byteArray)
                }
                // ANK <--
                Pair(SyncData(backup = backup), newETag)
            } catch (_: SerializationException) {
                logcat(LogPriority.INFO) { "Bad content responsed from server" }
                Pair(null, "")
            }
        } else {
            val responseBody = response.body.string()
            notifier.showSyncError("Failed to download sync data: $responseBody")
            logcat(LogPriority.ERROR) { "SyncError: $responseBody" }
            throw SyncYomiException("Failed to download sync data: $responseBody", response.code)
        }
    }

    /** True when the upload was stored. */
    private suspend fun pushSyncData(syncData: SyncData, eTag: String): Boolean {
        val backup = syncData.backup ?: return true

        val headersBuilder = Headers.Builder().add("X-API-Token", syncPreferences.clientAPIKey().get())
        if (eTag.isNotEmpty()) {
            headersBuilder.add("If-Match", eTag)
        }

        val byteArray = protoBuf.encodeToByteArray(Backup.serializer(), backup)
        if (byteArray.isEmpty()) {
            throw IllegalStateException(context.stringResource(MR.strings.empty_backup_error))
        }
        val body = byteArray.toRequestBody("application/octet-stream".toMediaType())

        client.newCall(PUT("${host()}/api/sync/content", headersBuilder.build(), body)).await().use { response ->
            return if (response.isSuccessful) {
                val newETag = response.headers["ETag"]
                    .takeIf { it?.isNotEmpty() == true } ?: throw SyncYomiException("Missing ETag")
                syncPreferences.lastSyncEtag().set(newETag)
                logcat(LogPriority.DEBUG) { "SyncYomi sync completed" }
                true
            } else if (response.code == HttpStatus.SC_PRECONDITION_FAILED) {
                // other clients updated remote data, will try next time
                logcat(LogPriority.DEBUG) { "SyncYomi sync failed with 412" }
                false
            } else {
                val responseBody = response.body.string()
                notifier.showSyncError("Failed to upload sync data: $responseBody")
                logcat(LogPriority.ERROR) { "SyncError: $responseBody" }
                false
            }
        }
    }

    suspend fun reportSyncEvent(event: String, message: String? = null) {
        withContext(NonCancellable) {
            try {
                val body = json.encodeToString(
                    SyncEvent.serializer(),
                    SyncEvent(event, syncPreferences.uniqueDeviceID(), Build.MODEL ?: "Android", message),
                ).toRequestBody("application/json; charset=utf-8".toMediaType())
                quickClient.newCall(POST("${host()}/api/sync/event", baseHeaders().build(), body)).await().close()
            } catch (e: Exception) {
                logcat(LogPriority.DEBUG) { "Failed to report sync event: ${e.message}" }
            }
        }
    }

    companion object {
        private const val TIMEOUT_SECONDS = 30L

        /** The server bounds one sync request at ten minutes. */
        private const val SYNC_TIMEOUT_SECONDS = 10 * 60L
        private const val MERGE_ATTEMPTS = 3
        private const val ERROR_PREVIEW_BYTES = 64 * 1024L
        private const val ERROR_PREVIEW_CHARS = 200
        private const val RETRY_BASE_MS = 2_000L
        // TachiyomiSY #1708: a week, since a full sync of a large library is costly and deltas carry the rest
        private val FULL_SYNC_INTERVAL_MS = 7.days.inWholeMilliseconds

        /** Raised when the probe learns something new, so accounts probed before learn it too. */
        private const val CAPABILITIES_PROBE_VERSION = 2

        private const val FEATURE_ITEMS = "items"
        private val PROBE_INTERVAL_MS = 1.days.inWholeMilliseconds

        /** Deletions per request: "clear all history" can queue a whole library. */
        internal const val DELETION_BATCH = 500
    }
    // ANK <--
}

// ANK -->
private const val FEATURE_KNOWN_FIELDS = "known-fields"
private const val FEATURE_TRACKER_UNLINKS = "tracker-unlinks"
private const val CATEGORIES_FIELD = 17
private const val TRACKING_FIELD = 18

/**
 * What a merge declares about the lists it carries (SyncYomi #437-#440). A server from 1.9 keeps an entry's
 * stored categories and tracking when an upload has none, so removing an entry from every category only
 * reaches it when field 17 is declared, and unlinking a tracker only as an explicit deletion. A section the
 * user does not sync is left undeclared, which keeps the server's copy.
 */
@OptIn(ExperimentalSerializationApi::class)
internal fun listHeaders(
    features: Set<String>,
    settings: SyncSettings,
    knownTrackerIds: List<Long>,
): List<Pair<String, String>> = buildList {
    if (FEATURE_KNOWN_FIELDS in features) {
        val descriptor = BackupManga.serializer().descriptor
        val fields = (0..<descriptor.elementsCount)
            .mapNotNull { descriptor.getElementAnnotations(it).filterIsInstance<ProtoNumber>().firstOrNull()?.number }
            .filterNot { it == CATEGORIES_FIELD && !settings.categories }
            .filterNot { it == TRACKING_FIELD && !settings.tracking }
        add("X-Sync-Known-Fields" to "manga=" + fields.sorted().joinToString(","))
    }
    if (FEATURE_TRACKER_UNLINKS in features && settings.tracking && knownTrackerIds.isNotEmpty()) {
        add("X-Sync-Known-Trackers" to knownTrackerIds.filter { it > 0 }.sorted().joinToString(","))
    }
}

/** One entry of `POST /api/sync/v2/deletions`. History and tracker unlinks carry their action time (`at`, seconds). */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
internal data class DeletionItem(
    val kind: String,
    val key: String,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val at: Long? = null,
)

@Serializable
internal data class DeletionRequest(
    val items: List<DeletionItem> = emptyList(),
    val deletedChapters: List<String> = emptyList(),
)

/** `applied` only exists on servers that read [DeletionRequest.items] (SyncYomi #335). */
@Serializable
internal data class DeletionResponse(
    val acknowledged: Long = 0,
    val applied: Long? = null,
)

private val deletionResponseJson = Json { ignoreUnknownKeys = true }

internal fun deletionItems(page: List<PendingDeletion>): List<DeletionItem> =
    // Episodes and history before anime: an anime deletion removes them with it on the server
    page.sortedBy { if (it.kind == SyncKind.ANIME) 1 else 0 }.map {
        DeletionItem(
            kind = it.kind,
            key = it.key,
            at = if (it.kind == SyncKind.HISTORY || it.kind == SyncKind.TRACKING) {
                (it.removedAt / 1000).takeIf { at -> at > 0 }
            } else {
                null
            },
        )
    }

/**
 * The queued deletions a 2xx response confirms. Episode keys travel in the legacy shape too, so any 2xx
 * applies them. Every other kind needs a server that reports `applied`, which processed the whole page.
 */
internal fun acknowledgedDeletions(responseBody: String, page: List<PendingDeletion>): List<PendingDeletion> {
    val response = try {
        deletionResponseJson.decodeFromString(DeletionResponse.serializer(), responseBody)
    } catch (_: IllegalArgumentException) {
        null
    }
    return if (response?.applied != null) page else page.filter { it.kind == SyncKind.EPISODE }
}

/** The `features` a capabilities answer lists. */
internal fun parseFeatures(json: Json, body: String): Set<String> {
    val root = try {
        json.parseToJsonElement(body) as? JsonObject
    } catch (_: SerializationException) {
        null
    } ?: return emptySet()
    return (root["features"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty().toSet()
}

/** `fullSync.parts` of a capabilities answer when it lists the `parts` feature (SyncYomi #368), else 0. */
internal fun parseSuggestedParts(json: Json, body: String): Int {
    val root = try {
        json.parseToJsonElement(body) as? JsonObject
    } catch (_: SerializationException) {
        null
    } ?: return 0
    val features = (root["features"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
    if ("parts" !in features) return 0
    val parts = ((root["fullSync"] as? JsonObject)?.get("parts") as? JsonPrimitive)?.intOrNull ?: 1
    return parts.coerceIn(1, SyncYomiParts.MAX_PARTS)
}
// ANK <--

// ANK -->
/**
 * User-defined `Name: value` headers separated by commas (TachiyomiSY #1711), or null when one of them could
 * not be sent. Empty items are skipped; a value may itself contain colons.
 */
internal fun parseExtraHeaders(text: String): List<Pair<String, String>>? {
    val pairs = text.split(',').map { it.trim() }.filter { it.isNotEmpty() }.map { item ->
        val separator = item.indexOf(':')
        if (separator <= 0) return null
        item.substring(0, separator).trim() to item.substring(separator + 1).trim()
    }
    return try {
        Headers.Builder().apply { pairs.forEach { (name, value) -> add(name, value) } }
        pairs
    } catch (_: IllegalArgumentException) {
        null
    }
}
// ANK <--

// ANK -->
internal const val SYNC_APP_NAME = "Anikku"

/** Headers the client sets itself, which an extra header must not send a second time or override. */
private val CLIENT_HEADER_NAMES = setOf(
    "X-API-Token",
    "X-Device-ID",
    "X-Device-Name",
    "X-App-Name",
    "X-App-Version",
    "Content-Encoding",
    "Content-Type",
    "Content-Length",
    "Accept-Encoding",
    "If-Match",
    "If-None-Match",
    "Host",
)
private const val CLIENT_HEADER_PREFIX = "X-Sync-"

/** The name of the first extra header the client sets itself, or null. Only the name is ever shown. */
internal fun reservedExtraHeader(headers: List<Pair<String, String>>): String? = headers.firstOrNull { (name, _) ->
    CLIENT_HEADER_NAMES.any { it.equals(name, ignoreCase = true) } || name.startsWith(CLIENT_HEADER_PREFIX, ignoreCase = true)
}?.first
// ANK <--

// ANK -->
/** A dropped or refused connection, worth sending again; not one that ran out of memory. */
internal fun Throwable.isConnectivityFailure(): Boolean =
    this is java.io.IOException && generateSequence(this as Throwable) { it.cause }.none { it is OutOfMemoryError }
// ANK <--
