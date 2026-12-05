// ANK -->
package eu.kanade.tachiyomi.data.sync.syncyomi

import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupCategory
import eu.kanade.tachiyomi.data.backup.models.BackupExtensionRepos
import eu.kanade.tachiyomi.data.backup.models.BackupFeed
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import eu.kanade.tachiyomi.data.backup.models.BackupPreference
import eu.kanade.tachiyomi.data.backup.models.BackupSavedSearch
import eu.kanade.tachiyomi.data.backup.models.BackupSource
import eu.kanade.tachiyomi.data.backup.models.BackupSourcePreferences
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoBuf
import kotlinx.serialization.protobuf.ProtoNumber
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody
import okio.BufferedSink
import okio.GzipSink
import okio.IOException
import okio.buffer

/*
 * The SyncYomi server models a manga app's backup: entries at root field 1, categories at 2 and so on
 * (syncyomi/syncyomi `proto/syncyomi/backup/v1/backup.proto`). Anikku's backups keep anime at Aniyomi's
 * fields 501-506, which the server would store as one opaque item and merge as a whole.
 *
 * This adapter is the only place that maps between the two. Anime entries are written where the server
 * expects manga, which it merges one by one: the field numbers of BackupManga, BackupChapter (episodes),
 * BackupHistory, BackupTracking and BackupCategory match the server's messages, and the server keeps the
 * fields it does not know (season data, fillers, durations, summaries) inside each item. Ordinary backups
 * are not affected.
 *
 * What changes on the way out:
 * - `id` and `parentId` are device-local database ids and are dropped. A season names its parent by
 *   source and URL instead (BackupManga 12001-12002).
 * - Every entry carries `syncKind` (12000), so entries written by a manga app are recognised and never
 *   restored as anime.
 * - The root carries a library marker (12100). The server keeps it, with the feeds (610), in its opaque
 *   item, which the last writer replaces.
 */

/** Where the server's root keeps explicit deletions (SyncYomi #335). */
private const val DELETIONS_FIELD = 11000

/** Where the server's root keeps client-defined items (SyncYomi #382). */
private const val ITEMS_FIELD = 11001

/**
 * A record the server merges per kind and key without reading it (SyncYomi #382): the higher [version]
 * wins, then the newer [modifiedAt] (seconds). Only sent to a server that lists the `items` feature.
 */
@Serializable
class BackupSyncItem(
    @ProtoNumber(1) val kind: String = "",
    @ProtoNumber(2) val key: String = "",
    @ProtoNumber(3) val version: Long = 0,
    @ProtoNumber(4) val modifiedAt: Long = 0,
    @ProtoNumber(5) val payload: ByteArray = ByteArray(0),
) {
    fun copy(key: String = this.key, payload: ByteArray = this.payload) =
        BackupSyncItem(kind, key, version, modifiedAt, payload)
}

/** One explicit deletion: the server's kind and key, its sequence number and the action time (seconds). */
@Serializable
data class BackupDeletedItem(
    @ProtoNumber(1) val kind: String = "",
    @ProtoNumber(2) val key: String = "",
    @ProtoNumber(3) val seq: Long = 0,
    @ProtoNumber(4) val at: Long = 0,
)

@Serializable
data class SyncYomiLibraryMarker(
    @ProtoNumber(1) val app: String = "",
    @ProtoNumber(2) val format: Int = 0,
)

/** The server's view of a backup, with Anikku's types in the fields the server merges item by item. */
@Serializable
data class SyncYomiBackup(
    @ProtoNumber(1) val backupManga: List<BackupManga> = emptyList(),
    @ProtoNumber(2) val backupCategories: List<BackupCategory> = emptyList(),
    @ProtoNumber(101) val backupSources: List<BackupSource> = emptyList(),
    @ProtoNumber(104) val backupPreferences: List<BackupPreference> = emptyList(),
    @ProtoNumber(105) val backupSourcePreferences: List<BackupSourcePreferences> = emptyList(),
    // The server's extension stores: index URL, name, badge, website and signing key match a repository
    @ProtoNumber(106) val backupExtensionRepos: List<BackupExtensionRepos> = emptyList(),
    @ProtoNumber(600) val backupSavedSearches: List<BackupSavedSearch> = emptyList(),
    @ProtoNumber(610) val backupFeeds: List<BackupFeed> = emptyList(),
    @ProtoNumber(SyncYomiTransport.LIBRARY_MARKER_FIELD) val library: SyncYomiLibraryMarker? = null,
    @ProtoNumber(DELETIONS_FIELD) val deletions: List<BackupDeletedItem> = emptyList(),
    @ProtoNumber(ITEMS_FIELD) val items: List<BackupSyncItem> = emptyList(),
    // What an Anikku protocol v1 upload left in the server's opaque item. Read once, when an account
    // moves to protocol v2, and never written.
    @ProtoNumber(501) val legacyAnime: List<BackupManga> = emptyList(),
    @ProtoNumber(502) val legacyCategories: List<BackupCategory> = emptyList(),
)

/** What a server library holds, judged before anything is uploaded to it or restored from it. */
enum class RemoteLibraryKind {
    /** Nothing stored yet. */
    EMPTY,

    /** Entries written by Anikku over protocol v2. */
    ANIKKU,

    /** Only what Anikku's protocol v1 uploads leave behind (the opaque item). */
    LEGACY_ANIKKU_V1,

    /** Entries or settings from another app. Never merged with the local library. */
    FOREIGN,
}

/** A season whose parent was not in the response and is not in the local library yet. */
data class PendingSeasonLink(
    val source: Long,
    val url: String,
    val parentSource: Long,
    val parentUrl: String,
)

class DecodedRemote(
    /** The response as an Anikku backup, ready for BackupRestorer. */
    val backup: Backup,
    val deletions: List<BackupDeletedItem>,
    val pendingSeasonLinks: List<PendingSeasonLink>,
    /** Client-defined items, for the caller to apply by kind. */
    val items: List<BackupSyncItem> = emptyList(),
)

object SyncYomiTransport {
    const val ENTRY_KIND = "anikku/anime"
    const val APP_ID = "app.anikku"
    const val FORMAT = 1
    const val LIBRARY_MARKER_FIELD = 12100

    /**
     * Builds the request body's content from a backup made by BackupCreator.
     *
     * [localParents] resolves the local id of a season's parent that is not part of this upload (a delta
     * that only carries the season). [customInfoIncluded] is whether custom information is synced, so an
     * absent custom field means it was cleared.
     */
    fun encode(
        backup: Backup,
        localParents: Map<Long, Pair<Long, String>>,
        customInfoIncluded: Boolean,
    ): SyncYomiBackup {
        val keyById = backup.backupManga
            .mapNotNull { manga -> manga.id?.let { it to (manga.source to manga.url) } }
            .toMap()
        val entries = backup.backupManga.map { manga ->
            val parent = manga.parentId?.let { keyById[it] ?: localParents[it] }
            manga.copy(
                id = null,
                parentId = null,
                syncKind = ENTRY_KIND,
                parentSource = parent?.first,
                parentUrl = parent?.second,
                customInfoIncluded = customInfoIncluded,
            )
        }
        return SyncYomiBackup(
            backupManga = entries,
            backupCategories = backup.backupCategories,
            backupSources = backup.backupSources,
            backupPreferences = backup.backupPreferences,
            backupSourcePreferences = backup.backupSourcePreferences,
            backupExtensionRepos = backup.backupExtensionRepo,
            backupSavedSearches = backup.backupSavedSearches,
            backupFeeds = backup.backupFeeds,
            library = SyncYomiLibraryMarker(APP_ID, FORMAT),
        )
    }

    /**
     * Classifies a whole server library (a snapshot, not a delta). Every entry must be an Anikku anime: one
     * without the marker was written by another app (or by something this client does not know), so the
     * account fails closed. Settings or categories without the library marker are not ours either.
     */
    fun classify(remote: SyncYomiBackup?): RemoteLibraryKind {
        if (remote == null) return RemoteLibraryKind.EMPTY
        if (remote.backupManga.any { it.syncKind != ENTRY_KIND }) return RemoteLibraryKind.FOREIGN
        if (remote.backupManga.isNotEmpty()) return RemoteLibraryKind.ANIKKU
        if (remote.library?.app == APP_ID) return RemoteLibraryKind.ANIKKU
        if (remote.legacyAnime.isNotEmpty() || remote.legacyCategories.isNotEmpty()) {
            return RemoteLibraryKind.LEGACY_ANIKKU_V1
        }
        val hasAnything = remote.backupCategories.isNotEmpty() ||
            remote.backupPreferences.isNotEmpty() ||
            remote.backupSourcePreferences.isNotEmpty() ||
            remote.backupSavedSearches.isNotEmpty() ||
            remote.backupExtensionRepos.isNotEmpty() ||
            remote.backupFeeds.isNotEmpty()
        // Settings or categories without any Anikku marker: not ours, and not safe to apply
        return if (hasAnything) RemoteLibraryKind.FOREIGN else RemoteLibraryKind.EMPTY
    }

    /**
     * Whether a merge response carries entries another app wrote. A response is a delta: it leaves out
     * what did not change, the library marker included, so only its entries can be judged.
     */
    fun hasForeignEntries(remote: SyncYomiBackup): Boolean = remote.backupManga.any { it.syncKind != ENTRY_KIND }

    /**
     * Turns a response into an Anikku backup. Entries get negative ids that only group seasons with a
     * parent in the same response; a season whose parent is already local gets the parent's local id,
     * and one whose parent has not arrived yet is returned in [DecodedRemote.pendingSeasonLinks].
     *
     * Call [classify] first: entries without the Anikku marker are dropped here.
     */
    fun decode(remote: SyncYomiBackup, localIds: Map<Pair<Long, String>, Long>): DecodedRemote {
        val entries = remote.backupManga.filter { it.syncKind == ENTRY_KIND }
        val responseIds = entries.withIndex().associate { (index, manga) -> (manga.source to manga.url) to -(index + 1L) }
        val pending = mutableListOf<PendingSeasonLink>()
        val restored = entries.map { manga ->
            val parentSource = manga.parentSource
            val parentUrl = manga.parentUrl
            val parentId = if (parentSource != null && parentUrl != null) {
                val key = parentSource to parentUrl
                (responseIds[key] ?: localIds[key]).also {
                    if (it == null) pending += PendingSeasonLink(manga.source, manga.url, parentSource, parentUrl)
                }
            } else {
                null
            }
            manga.copy(
                id = responseIds[manga.source to manga.url],
                parentId = parentId,
                syncKind = null,
                parentSource = null,
                parentUrl = null,
            )
        }
        return DecodedRemote(
            backup = Backup(
                backupManga = restored,
                backupCategories = remote.backupCategories,
                backupSources = remote.backupSources,
                backupPreferences = remote.backupPreferences,
                backupSourcePreferences = remote.backupSourcePreferences,
                backupExtensionRepo = remote.backupExtensionRepos,
                backupSavedSearches = remote.backupSavedSearches,
                backupFeeds = remote.backupFeeds,
            ),
            deletions = remote.deletions,
            pendingSeasonLinks = pending,
            items = remote.items,
        )
    }

    /** The library an Anikku protocol v1 client stored, to merge in once before the first v2 upload. */
    fun legacyLibrary(remote: SyncYomiBackup): Backup? {
        if (remote.legacyAnime.isEmpty() && remote.legacyCategories.isEmpty()) return null
        return Backup(backupManga = remote.legacyAnime, backupCategories = remote.legacyCategories)
    }
}

/**
 * Streams a request without holding the whole encoded library in memory. Protobuf merges repeated fields
 * written one after another, so each entry is written as its own one-field message, followed by
 * everything else. TachiyomiSY #1648 / Komi-kun `BackupRequestBody`.
 */
internal class SyncYomiRequestBody(
    private val backup: SyncYomiBackup,
    private val protoBuf: ProtoBuf,
    private val gzip: Boolean = true,
) : RequestBody() {

    private val rest: ByteArray = protoBuf.encodeToByteArray(SyncYomiBackup.serializer(), backup.copy(backupManga = emptyList()))

    override fun contentType(): MediaType = "application/octet-stream".toMediaType()

    override fun contentLength(): Long = -1L

    override fun writeTo(sink: BufferedSink) {
        try {
            if (gzip) {
                GzipSink(sink).buffer().use { write(it) }
            } else {
                write(sink)
            }
        } catch (e: OutOfMemoryError) {
            throw IOException("Not enough memory to sync this library", e)
        }
    }

    private fun write(sink: BufferedSink) {
        val serializer = EntryChunk.serializer()
        backup.backupManga.forEach { sink.write(protoBuf.encodeToByteArray(serializer, EntryChunk(it))) }
        sink.write(rest)
    }

    @Serializable
    private class EntryChunk(@ProtoNumber(1) val manga: BackupManga)
}
// ANK <--
