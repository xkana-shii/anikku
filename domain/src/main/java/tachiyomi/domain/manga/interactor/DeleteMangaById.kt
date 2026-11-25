package tachiyomi.domain.manga.interactor

import dev.zacsweers.metro.Inject
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.sync.SyncDeletionTracker

/* ANK --> */ @Inject /* ANK <-- */
class DeleteMangaById(
    private val mangaRepository: MangaRepository,
    // ANK -->
    private val syncDeletionTracker: SyncDeletionTracker,
    // ANK <--
) {

    suspend fun await(id: Long) {
        return mangaRepository.deleteManga(id, /* ANK --> */ syncDeletionTracker.isTracking() /* ANK <-- */)
    }
}
