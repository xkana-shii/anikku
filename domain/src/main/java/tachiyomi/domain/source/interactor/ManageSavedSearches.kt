// ANK -->
package tachiyomi.domain.source.interactor

import dev.zacsweers.metro.Inject
import tachiyomi.domain.source.repository.SavedSearchRepository

/** Rename, update and reorder saved searches (TachiyomiSY 855b12de3, 2e531fd30). */
@Inject
class ManageSavedSearches(
    private val savedSearchRepository: SavedSearchRepository,
) {
    fun subscribeAll() = savedSearchRepository.getAllAsFlow()

    /** False when the name is blank or already used by another search of the source. */
    suspend fun rename(savedSearchId: Long, name: String): Boolean {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return false
        return savedSearchRepository.rename(savedSearchId, trimmed)
    }

    suspend fun update(savedSearchId: Long, query: String?, filtersJson: String?) =
        savedSearchRepository.updateSearch(savedSearchId, query, filtersJson)

    suspend fun reorder(savedSearchIds: List<Long>) = savedSearchRepository.reorder(savedSearchIds)
}
// ANK <--
