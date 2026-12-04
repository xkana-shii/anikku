package eu.kanade.tachiyomi.data.sync.service

import android.content.Context
import android.os.Build
import eu.kanade.domain.sync.SyncPreferences
import eu.kanade.tachiyomi.data.backup.BackupDetector
import eu.kanade.tachiyomi.data.backup.models.Backup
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
    // ANK <--
) : SyncService(context, json, syncPreferences) {

    // ANK -->
    interface Mapping {
        fun encode(backup: Backup): SyncYomiBackup
        suspend fun decode(remote: SyncYomiBackup): DecodedRemote
    }
    // ANK <--

    private class SyncYomiException(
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

    private fun host() = syncPreferences.clientHost().get().trimEnd('/')

    private fun baseHeaders(): Headers.Builder = Headers.Builder()
        .add("X-API-Token", syncPreferences.clientAPIKey().get())
        .add("X-Device-ID", syncPreferences.uniqueDeviceID())
        .add("X-Device-Name", Build.MODEL ?: "Android")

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
        if (!forceProbe && syncPreferences.v2ProbedIdentity().get() == identity) {
            return syncPreferences.serverSupportsV2().get()
        }
        val response = quickClient.newCall(GET("${host()}/api/sync/v2/capabilities", baseHeaders().build())).await()
        val supported = response.use { resp ->
            when (resp.code) {
                HttpStatus.SC_OK -> {
                    suggestedParts = parseSuggestedParts(json, resp.body.string())
                    true
                }
                HttpStatus.SC_NOT_FOUND -> false
                else -> throw SyncYomiException("Failed to probe server capabilities: ${resp.code}", resp.code)
            }
        }
        syncPreferences.serverSupportsV2().set(supported)
        syncPreferences.v2ProbedIdentity().set(identity)
        logcat(LogPriority.INFO) { "SyncYomi server supports protocol v2: $supported" }
        return supported
    }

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
        val identity = syncPreferences.accountIdentity()
        if (syncPreferences.v2BlockedIdentity().get() == identity) {
            return SyncResult(null, protocolV2 = true, blockedReason = context.stringResource(AMR.strings.sync_v2_foreign_library))
        }

        // Before the first upload to an account, look at what it holds: never merge into another app's
        // library, and bring in what Anikku's protocol v1 left there.
        if (syncPreferences.syncCursor().get() == 0L || syncPreferences.v2MigratedIdentity().get() != identity) {
            when (val check = checkRemoteLibrary()) {
                RemoteCheck.Foreign -> return SyncResult(
                    null,
                    protocolV2 = true,
                    blockedReason = context.stringResource(AMR.strings.sync_v2_foreign_library),
                )
                is RemoteCheck.Legacy -> return SyncResult(check.library, protocolV2 = false, changed = true, legacyMigration = true)
                is RemoteCheck.Compatible -> syncPreferences.v2MigratedIdentity().set(identity)
            }
        }

        submitPendingDeletions()

        val baseline = syncPreferences.syncCursor().get()
        val upload = mapping.encode(backup)
        if (full && suggestedParts == 0) supportsV2(forceProbe = true)
        val count = if (full && suggestedParts > 0) {
            SyncYomiParts.count(suggestedParts, upload.backupManga.size)
        } else {
            1
        }

        val answers = ArrayList<MergeAnswer>(count)
        if (count == 1) {
            answers += postMergeWithRetry(upload, baseline, full, part = null)
        } else {
            for (index in 0 until count) {
                val answer = postMergeWithRetry(SyncYomiParts.split(upload, index, count), baseline, true, "$index/$count")
                answers += answer
                // A server that does not echo the header answered with the whole library: nothing is left
                if (answer.part == null) {
                    logcat(LogPriority.WARN) { "SyncYomi v2 merge: the server ignored X-Sync-Part, sending no more parts" }
                    if (index != 0) throw SyncYomiException("The server stopped answering in parts")
                    break
                }
            }
        }

        val remote = SyncYomiParts.combine(answers.map { it.remote })
        if (SyncYomiTransport.hasForeignEntries(remote)) {
            syncPreferences.v2BlockedIdentity().set(identity)
            return SyncResult(
                null,
                protocolV2 = true,
                blockedReason = context.stringResource(AMR.strings.sync_v2_foreign_library),
            )
        }
        // The smallest cursor of a run: a larger one may be newer than changes other devices made to parts
        // already answered (SyncYomi #368)
        val cursor = answers.minOf { it.cursor }
        val changed = answers.any { it.changed }
        val fullRequested = answers.any { it.fullRequested }
        val decoded = mapping.decode(remote)
        logcat(LogPriority.DEBUG) {
            "SyncYomi v2 merge: parts=$count cursor=$cursor changed=$changed fullRequested=$fullRequested " +
                "entries=${decoded.backup.backupManga.size} deletions=${decoded.deletions.size}"
        }
        return SyncResult(
            backup = decoded.backup,
            changed = changed,
            protocolV2 = true,
            cursor = cursor,
            fullSyncRequested = fullRequested,
            deletions = decoded.deletions,
            pendingSeasonLinks = decoded.pendingSeasonLinks,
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
                val transient = (status == null && e is java.io.IOException) || (status != null && status >= 500)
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
            .add("Content-Encoding", "gzip")
            .build()
        val body = SyncYomiRequestBody(upload, protoBuf, gzip = true)
        val response = client.newCall(POST("${host()}/api/sync/v2/merge", headers, body)).await()
        response.use { resp ->
            if (!resp.isSuccessful) {
                val message = resp.body.string()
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
        val kinds = buildList {
            if (settings.episodes) add(SyncKind.EPISODE)
            if (settings.history) add(SyncKind.HISTORY)
            if (settings.libraryEntries) add(SyncKind.ANIME)
            if (settings.categories) add(SyncKind.CATEGORY)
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
            return null
        }
        return response.use { resp ->
            if (!resp.isSuccessful) {
                logcat(LogPriority.WARN) { "SyncYomi v2 deletions not applied: ${resp.code}" }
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

    private suspend fun reportSyncEvent(event: String, message: String? = null) {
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
        private const val RETRY_BASE_MS = 2_000L
        // TachiyomiSY #1708: a week, since a full sync of a large library is costly and deltas carry the rest
        private val FULL_SYNC_INTERVAL_MS = 7.days.inWholeMilliseconds

        /** Deletions per request: "clear all history" can queue a whole library. */
        internal const val DELETION_BATCH = 500
    }
    // ANK <--
}

// ANK -->
/** One entry of `POST /api/sync/v2/deletions`. Only history carries its action time (`at`, seconds). */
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
            at = if (it.kind == SyncKind.HISTORY) (it.removedAt / 1000).takeIf { at -> at > 0 } else null,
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
