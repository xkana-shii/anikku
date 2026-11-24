package tachiyomi.domain.track.interactor

import dev.zacsweers.metro.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import tachiyomi.domain.track.model.Track
import tachiyomi.domain.track.repository.TrackRepository

/* ANK --> */ @Inject /* ANK <-- */
class GetTracksPerManga(
    private val trackRepository: TrackRepository,
) {

    fun subscribe(): Flow<Map<Long, List<Track>>> {
        return trackRepository.getTracksAsFlow().map { tracks -> tracks.groupBy { it.mangaId } }
    }

    // ANK -->
    // Animiru 812d2cb8b: every track in one query
    suspend fun await(): Map<Long, List<Track>> {
        return trackRepository.getTracks().groupBy { it.mangaId }
    }
    // ANK <--
}
