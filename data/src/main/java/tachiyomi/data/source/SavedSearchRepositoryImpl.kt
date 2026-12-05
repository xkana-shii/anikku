package tachiyomi.data.source

import app.cash.sqldelight.async.coroutines.awaitAsList
import app.cash.sqldelight.async.coroutines.awaitAsOneOrNull
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.flow.Flow
import tachiyomi.data.DatabaseHandler
import tachiyomi.domain.source.model.SavedSearch
import tachiyomi.domain.source.repository.SavedSearchRepository

/* ANK --> */ @Inject /* ANK <-- */
class SavedSearchRepositoryImpl(
    private val handler: DatabaseHandler,
) : SavedSearchRepository {

    override suspend fun getById(savedSearchId: Long): SavedSearch? {
        return handler.awaitOneOrNull { saved_searchQueries.selectById(savedSearchId, SavedSearchMapper::map) }
    }

    override suspend fun getBySourceId(sourceId: Long): List<SavedSearch> {
        return handler.awaitList { saved_searchQueries.selectBySource(sourceId, SavedSearchMapper::map) }
    }

    override fun getBySourceIdAsFlow(sourceId: Long): Flow<List<SavedSearch>> {
        return handler.subscribeToList { saved_searchQueries.selectBySource(sourceId, SavedSearchMapper::map) }
    }

    // ANK -->
    override fun getAllAsFlow(): Flow<List<SavedSearch>> =
        handler.subscribeToList { saved_searchQueries.selectAll(SavedSearchMapper::map) }
    // ANK <--

    override suspend fun delete(savedSearchId: Long) {
        // ANK: its feeds go with it, on the other devices too
        handler.await(inTransaction = true) {
            syncQueries.queueFeedDeletionsBySavedSearch(removedAt = System.currentTimeMillis(), savedSearchId = savedSearchId)
                .await()
            saved_searchQueries.deleteById(savedSearchId)
        }
    }

    override suspend fun insert(savedSearch: SavedSearch): Long {
        // KMK -->
        return handler.await(true) {
            val currentSavedSearches = handler.awaitList {
                saved_searchQueries.selectAll(SavedSearchMapper::map)
            }
            val existedSavedSearchId = currentSavedSearches.find { currentSavedSearch ->
                currentSavedSearch.source == savedSearch.source &&
                    currentSavedSearch.name == savedSearch.name &&
                    currentSavedSearch.query == savedSearch.query &&
                    currentSavedSearch.filtersJson == savedSearch.filtersJson
            }?.id

            existedSavedSearchId
                // KMK <--
                ?: handler.awaitOneExecutable(true) {
                    saved_searchQueries.insertReturningId(
                        savedSearch.source,
                        savedSearch.name,
                        savedSearch.query,
                        savedSearch.filtersJson,
                    )
                }
        }
    }

    // ANK -->
    override suspend fun rename(savedSearchId: Long, name: String): Boolean {
        return handler.await(true) {
            val search = saved_searchQueries.selectById(savedSearchId).awaitAsOneOrNull() ?: return@await false
            val taken = saved_searchQueries.selectBySource(search.source).awaitAsList()
                .any { it._id != savedSearchId && it.name == name }
            if (!taken && search.name != name) {
                // Its feeds' keys name it: the old keys are deleted on the other devices, the new ones sent
                syncQueries.queueFeedDeletionsBySavedSearch(
                    removedAt = System.currentTimeMillis(),
                    savedSearchId = savedSearchId,
                ).await()
                saved_searchQueries.rename(name = name, id = savedSearchId)
            }
            !taken
        }
    }

    override suspend fun updateSearch(savedSearchId: Long, query: String?, filtersJson: String?) {
        handler.await { saved_searchQueries.update(query = query, filtersJson = filtersJson, id = savedSearchId) }
    }

    override suspend fun reorder(savedSearchIds: List<Long>) {
        handler.await(true) {
            savedSearchIds.forEachIndexed { index, id -> saved_searchQueries.updateOrder(order = index + 1L, id = id) }
        }
    }
    // ANK <--

    override suspend fun insertAll(savedSearch: List<SavedSearch>) {
        handler.await(true) {
            savedSearch.forEach {
                saved_searchQueries.insert(
                    it.source,
                    it.name,
                    it.query,
                    it.filtersJson,
                )
            }
        }
    }
}
