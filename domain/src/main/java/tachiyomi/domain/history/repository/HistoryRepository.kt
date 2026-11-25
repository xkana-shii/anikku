package tachiyomi.domain.history.repository

import kotlinx.coroutines.flow.Flow
import tachiyomi.domain.history.model.History
import tachiyomi.domain.history.model.HistoryUpdate
import tachiyomi.domain.history.model.HistoryWithRelations

interface HistoryRepository {

    fun getHistory(
        query: String,
        // KMK -->
        unfinishedManga: Boolean?,
        unfinishedChapter: Boolean?,
        nonLibraryEntries: Boolean?,
        // KMK <--
    ): Flow<List<HistoryWithRelations>>

    suspend fun getLastHistory(): HistoryWithRelations?

    suspend fun getTotalReadDuration(): Long

    suspend fun getHistoryByMangaId(mangaId: Long): List<History>

    // KMK -->
    // ANK: [queueForSync] records the removals for the SyncYomi server in the same transaction
    suspend fun resetHistory(historyIds: List<Long>, /* ANK --> */ queueForSync: Boolean = false /* ANK <-- */)

    suspend fun resetHistoryByMangaIds(mangaIds: List<Long>, /* ANK --> */ queueForSync: Boolean = false /* ANK <-- */)
    // KMK <--

    suspend fun deleteAllHistory(/* ANK --> */ queueForSync: Boolean = false /* ANK <-- */): Boolean

    suspend fun upsertHistory(historyUpdate: HistoryUpdate)

    // SY -->
    suspend fun upsertHistory(historyUpdates: List<HistoryUpdate>)
    // SY <--
}
