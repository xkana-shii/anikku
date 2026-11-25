package tachiyomi.domain.history.interactor

import dev.zacsweers.metro.Inject
import tachiyomi.domain.history.repository.HistoryRepository
import tachiyomi.domain.sync.SyncDeletionTracker

/* ANK --> */ @Inject /* ANK <-- */
class RemoveHistory(
    private val repository: HistoryRepository,
    // ANK -->
    private val syncDeletionTracker: SyncDeletionTracker,
    // ANK <--
) {

    suspend fun awaitAll(): Boolean {
        return repository.deleteAllHistory(/* ANK --> */ syncDeletionTracker.isTracking() /* ANK <-- */)
    }

    // KMK -->
    suspend fun await(historyIds: List<Long>) {
        repository.resetHistory(historyIds, /* ANK --> */ syncDeletionTracker.isTracking() /* ANK <-- */)
    }

    suspend fun awaitManga(mangaIds: List<Long>) {
        repository.resetHistoryByMangaIds(mangaIds, /* ANK --> */ syncDeletionTracker.isTracking() /* ANK <-- */)
    }
    // KMK <--
}
