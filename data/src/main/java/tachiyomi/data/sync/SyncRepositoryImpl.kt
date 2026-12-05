// ANK -->
package tachiyomi.data.sync

import dev.zacsweers.metro.Inject
import tachiyomi.data.DatabaseHandler
import tachiyomi.data.manga.MangaMapper
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.sync.AnimeSyncRef
import tachiyomi.domain.sync.PendingDeletion
import tachiyomi.domain.sync.SyncItemVersion
import tachiyomi.domain.sync.SyncKind
import tachiyomi.domain.sync.SyncRepository

@Inject
class SyncRepositoryImpl(
    private val handler: DatabaseHandler,
) : SyncRepository {

    override suspend fun getAnimesToSync(): List<Manga> =
        handler.awaitList { syncQueries.getAnimesToSync(MangaMapper::mapManga) }

    override suspend fun getAnimeSyncRefs(): List<AnimeSyncRef> =
        handler.awaitList { syncQueries.getAnimeSyncRefs { id, source, url, episodes -> AnimeSyncRef(id, source, url, episodes) } }

    // SQLite binds at most 999 values per statement on older devices
    override suspend fun getAnimesByIds(ids: Collection<Long>): List<Manga> = ids.chunked(900).flatMap { chunk ->
        handler.awaitList { syncQueries.getAnimesByIds(chunk, MangaMapper::mapManga) }
    }

    override suspend fun getAnimesModifiedSince(since: Long): List<Manga> =
        handler.awaitList { syncQueries.getAnimesModifiedSince(since, MangaMapper::mapManga) }

    override suspend fun getAllAnime(): List<Manga> =
        handler.awaitList { animesQueries.getAllAnime(MangaMapper::mapManga) }

    override suspend fun resetSyncing() {
        handler.await(inTransaction = true) {
            animesQueries.resetIsSyncing()
            episodesQueries.resetIsSyncing()
            categoriesQueries.resetIsSyncing()
        }
    }

    override suspend fun markForForcePush(version: Long, lastModifiedAt: Long, bumpCategories: Boolean) {
        handler.await(inTransaction = true) {
            syncQueries.forcePushAnimeVersions(version, lastModifiedAt)
            syncQueries.forcePushEpisodeVersions(version, lastModifiedAt)
            if (bumpCategories) categoriesQueries.forcePushVersions(version, lastModifiedAt)
            animesQueries.resetIsSyncing()
            episodesQueries.resetIsSyncing()
            categoriesQueries.resetIsSyncing()
        }
    }

    override suspend fun deleteAnime(animeId: Long) {
        handler.await { animesQueries.deleteById(animeId) }
    }

    override suspend fun queueDeletion(kind: String, key: String, removedAt: Long) {
        handler.await { syncQueries.queueDeletion(kind, key, removedAt) }
    }

    override suspend fun getPendingDeletions(
        kinds: Collection<String>,
        afterId: Long,
        limit: Long,
    ): List<PendingDeletion> = handler.awaitList {
        syncQueries.getPendingDeletions(kinds, afterId, limit) { id, kind, key, removedAt ->
            PendingDeletion(id, kind, key, removedAt)
        }
    }

    override suspend fun countPendingDeletions(kinds: Collection<String>): Long =
        handler.awaitOne { syncQueries.countPendingDeletions(kinds) }

    override suspend fun pendingDeletionKeys(kind: String): Set<String> =
        handler.awaitList { syncQueries.getPendingDeletionKeys(kind) }.toSet()

    override suspend fun clearPendingDeletions(ids: Collection<Long>) {
        if (ids.isEmpty()) return
        handler.await(inTransaction = true) {
            ids.chunked(500).forEach { syncQueries.clearPendingDeletions(it) }
        }
    }

    override suspend fun clearPendingDeletionsOfKinds(kinds: Collection<String>) {
        handler.await { syncQueries.clearPendingDeletionsByKind(kinds) }
    }

    override suspend fun clearPendingDeletion(kind: String, key: String) {
        handler.await { syncQueries.clearPendingDeletion(kind, key) }
    }

    override suspend fun getItemVersions(kind: String): Map<String, SyncItemVersion> =
        handler.awaitList { syncQueries.getItemVersions(kind) }
            .associate { it.item_key to SyncItemVersion(it.version, it.modified_at, it.payload_hash, it.deleted) }

    override suspend fun setItemVersions(kind: String, versions: Map<String, SyncItemVersion>) {
        if (versions.isEmpty()) return
        handler.await(inTransaction = true) {
            versions.forEach { (key, state) ->
                syncQueries.setItemVersion(kind, key, state.version, state.modifiedAt, state.payloadHash, state.deleted)
            }
        }
    }

    override suspend fun deleteFeedsFromSync(deletedAt: Map<String, Long>) {
        if (deletedAt.isEmpty()) return
        handler.await(inTransaction = true) {
            deletedAt.keys.chunked(500).forEach { syncQueries.deleteFeedsFromSync(it) }
            deletedAt.forEach { (key, at) -> syncQueries.markItemDeleted(SyncKind.FEED, key, at * 1000) }
        }
    }

    override suspend fun clearPendingDeletions(kind: String, keys: Collection<String>) {
        if (keys.isEmpty()) return
        handler.await(inTransaction = true) {
            keys.chunked(500).forEach { syncQueries.clearPendingDeletionKeys(kind, it) }
        }
    }

    override suspend fun clearAccountSyncState() {
        handler.await(inTransaction = true) { syncQueries.clearAccountSyncState().await() }
    }
}
// ANK <--
