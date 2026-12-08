package tachiyomi.domain.track.interactor

import dev.zacsweers.metro.Inject
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.sync.SyncDeletionTracker
import tachiyomi.domain.track.repository.TrackRepository

/* ANK --> */ @Inject /* ANK <-- */
class DeleteTrack(
    private val trackRepository: TrackRepository,
    // ANK
    private val syncDeletionTracker: SyncDeletionTracker,
) {

    suspend fun await(mangaId: Long, trackerId: Long) {
        try {
            trackRepository.delete(mangaId, trackerId, syncDeletionTracker.isTracking())
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e)
        }
    }

    suspend fun awaitOrThrow(mangaId: Long, trackerId: Long) {
        trackRepository.delete(mangaId, trackerId, syncDeletionTracker.isTracking())
    }
}
