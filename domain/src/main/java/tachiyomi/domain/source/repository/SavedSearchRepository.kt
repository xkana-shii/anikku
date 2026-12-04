package tachiyomi.domain.source.repository

import kotlinx.coroutines.flow.Flow
import tachiyomi.domain.source.model.SavedSearch

interface SavedSearchRepository {

    suspend fun getById(savedSearchId: Long): SavedSearch?

    suspend fun getBySourceId(sourceId: Long): List<SavedSearch>

    fun getBySourceIdAsFlow(sourceId: Long): Flow<List<SavedSearch>>

    suspend fun delete(savedSearchId: Long)

    suspend fun insert(savedSearch: SavedSearch): Long?

    suspend fun insertAll(savedSearch: List<SavedSearch>)

    // ANK -->
    /** False when the source already has a search with that name. */
    suspend fun rename(savedSearchId: Long, name: String): Boolean

    // ANK: every saved search, by source and stored order
    fun getAllAsFlow(): Flow<List<SavedSearch>>

    suspend fun updateSearch(savedSearchId: Long, query: String?, filtersJson: String?)

    /** Stores [savedSearchIds] as the order of their source's searches. */
    suspend fun reorder(savedSearchIds: List<Long>)
    // ANK <--
}
