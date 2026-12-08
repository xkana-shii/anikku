// ANK -->
package tachiyomi.domain.sync

import tachiyomi.domain.manga.model.Manga

/** A deletion the server has not acknowledged yet. [removedAt] is epoch milliseconds, 0 when unknown. */
data class PendingDeletion(
    val id: Long,
    val kind: String,
    val key: String,
    val removedAt: Long,
)

/**
 * The SyncYomi item kinds this client produces, named like the server's (`internal/merge/types.go`).
 * Anime travel as the server's manga and episodes as its chapters.
 */
object SyncKind {
    const val ANIME = "manga"
    const val EPISODE = "chapter"
    const val HISTORY = "history"
    const val CATEGORY = "category"
    const val SAVED_SEARCH = "saved_search"

    /** A tracker unlink (SyncYomi #440). */
    const val TRACKING = "tracking"

    /** A feed, as a SyncYomi client-defined item (SyncYomi #382). */
    const val FEED = "anikku.feed"
}

/** The version this device gave a client-defined item, and whether it deleted it since. */
data class SyncItemVersion(val version: Long, val modifiedAt: Long, val payloadHash: String, val deleted: Boolean)

/** An entry a full sync uploads, without its data. */
data class AnimeSyncRef(val id: Long, val source: Long, val url: String, val episodes: Long)

interface SyncRepository {
    /** The entries of [getAnimesToSync], without loading them. */
    suspend fun getAnimeSyncRefs(): List<AnimeSyncRef>

    suspend fun getAnimesByIds(ids: Collection<Long>): List<Manga>

    /** Entries that are or were in the library, plus the seasons of library entries. */
    suspend fun getAnimesToSync(): List<Manga>

    /** The same entries changed at or after [since] (epoch seconds). */
    suspend fun getAnimesModifiedSince(since: Long): List<Manga>

    suspend fun getAllAnime(): List<Manga>

    /** Clears the restore marker every table carries. */
    suspend fun resetSyncing()

    /** Raises every synced row's version above every peer's (force push). */
    suspend fun markForForcePush(version: Long, lastModifiedAt: Long, bumpCategories: Boolean)

    suspend fun deleteAnime(animeId: Long)

    suspend fun queueDeletion(kind: String, key: String, removedAt: Long)

    suspend fun getPendingDeletions(kinds: Collection<String>, afterId: Long, limit: Long): List<PendingDeletion>

    suspend fun countPendingDeletions(kinds: Collection<String>): Long

    suspend fun pendingDeletionKeys(kind: String): Set<String>

    suspend fun clearPendingDeletions(ids: Collection<Long>)

    suspend fun clearPendingDeletionsOfKinds(kinds: Collection<String>)

    suspend fun clearPendingDeletion(kind: String, key: String)

    suspend fun getItemVersions(kind: String): Map<String, SyncItemVersion>

    suspend fun setItemVersions(kind: String, versions: Map<String, SyncItemVersion>)

    /**
     * Removes the feeds another device deleted and remembers them as deleted at that time (key to seconds),
     * without queueing anything.
     */
    suspend fun deleteFeedsFromSync(deletedAt: Map<String, Long>)

    /** Drops the queued deletions of items live again on this device. */
    suspend fun clearPendingDeletions(kind: String, keys: Collection<String>)

    /** Forgets every queued deletion and item version, for another account. */
    suspend fun clearAccountSyncState()
}
// ANK <--
