package tachiyomi.domain.download.repository

import tachiyomi.domain.download.model.PendingDownloadDeletion
import kotlin.time.Instant

// ANK -->
interface PendingDownloadDeletionRepository {

    /** Queues [rows]; an episode already queued keeps its first time. */
    suspend fun insertAll(rows: List<PendingDownloadDeletion>)

    suspend fun deleteByChapterIds(chapterIds: Collection<Long>)

    suspend fun deleteByMangaIds(mangaIds: Collection<Long>)

    suspend fun deleteAll()

    /** The rows first seen hidden at or before [cutoff]. */
    suspend fun selectExpired(cutoff: Instant): List<PendingDownloadDeletion>

    suspend fun selectAll(): List<PendingDownloadDeletion>
}
// ANK <--
