package tachiyomi.data.download

import dev.zacsweers.metro.Inject
import tachiyomi.data.DatabaseHandler
import tachiyomi.domain.download.model.PendingDownloadDeletion
import tachiyomi.domain.download.repository.PendingDownloadDeletionRepository
import kotlin.time.Instant

// ANK -->
@Inject
class PendingDownloadDeletionRepositoryImpl(
    private val handler: DatabaseHandler,
) : PendingDownloadDeletionRepository {

    override suspend fun insertAll(rows: List<PendingDownloadDeletion>) {
        if (rows.isEmpty()) return
        handler.await(inTransaction = true) {
            rows.forEach {
                pending_download_deletionQueries.insert(
                    it.chapterId,
                    it.mangaId,
                    it.firstHiddenAt.toEpochMilliseconds(),
                    it.chapterUrl,
                )
            }
        }
    }

    // An empty IN () can't be bound, and large lists are split below SQLite's variable limit
    override suspend fun deleteByChapterIds(chapterIds: Collection<Long>) {
        if (chapterIds.isEmpty()) return
        handler.await(inTransaction = true) {
            chapterIds.chunked(CHUNK).forEach { pending_download_deletionQueries.deleteByChapterIds(it) }
        }
    }

    override suspend fun deleteByMangaIds(mangaIds: Collection<Long>) {
        if (mangaIds.isEmpty()) return
        handler.await(inTransaction = true) {
            mangaIds.chunked(CHUNK).forEach { pending_download_deletionQueries.deleteByMangaIds(it) }
        }
    }

    override suspend fun deleteAll() {
        handler.await { pending_download_deletionQueries.deleteAll() }
    }

    override suspend fun selectExpired(cutoff: Instant): List<PendingDownloadDeletion> {
        return handler.awaitList {
            pending_download_deletionQueries.selectExpired(cutoff.toEpochMilliseconds(), ::map)
        }
    }

    override suspend fun selectAll(): List<PendingDownloadDeletion> {
        return handler.awaitList { pending_download_deletionQueries.selectAll(::map) }
    }

    private fun map(chapterId: Long, mangaId: Long, firstHiddenAt: Long, chapterUrl: String) =
        PendingDownloadDeletion(chapterId, mangaId, Instant.fromEpochMilliseconds(firstHiddenAt), chapterUrl)

    private companion object {
        const val CHUNK = 500
    }
}
// ANK <--
