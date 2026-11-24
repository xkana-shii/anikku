package tachiyomi.domain.chapter.interactor

import dev.zacsweers.metro.Inject
import tachiyomi.domain.chapter.repository.ChapterRepository

// ANK -->
/** Total watched seconds across the given entries, read in one query per 500 entries. */
@Inject
class GetWatchTime(
    private val chapterRepository: ChapterRepository,
) {
    suspend fun await(mangaIds: List<Long>): Long = chapterRepository.getWatchTime(mangaIds)
}
// ANK <--
