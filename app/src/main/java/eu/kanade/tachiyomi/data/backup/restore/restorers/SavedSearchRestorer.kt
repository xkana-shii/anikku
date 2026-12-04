package eu.kanade.tachiyomi.data.backup.restore.restorers

import eu.kanade.tachiyomi.data.backup.models.BackupSavedSearch
import exh.util.nullIfBlank
import tachiyomi.data.DatabaseHandler
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class SavedSearchRestorer(
    private val handler: DatabaseHandler = Injekt.get(),
) {
    suspend fun restoreSavedSearches(backupSavedSearches: List<BackupSavedSearch>) {
        if (backupSavedSearches.isEmpty()) return

        // KMK -->
        handler.await(true) {
            // KMK <--
            val currentSavedSearches = handler.awaitList {
                // KMK -->
                // saved_searchQueries.selectNamesAndSources()
                saved_searchQueries.selectAll()
                // KMK <--
            }

            // ANK -->
            // Keyed by source and name: a changed query or filter updates the search (Komi-kun #43)
            val currentByKey = currentSavedSearches.associateBy { it.source to it.name }
            backupSavedSearches.forEach { backupSavedSearch ->
                val query = backupSavedSearch.query.nullIfBlank()
                val filtersJson = backupSavedSearch.filterList.nullIfBlank()?.takeUnless { it == "[]" }
                val existing = currentByKey[backupSavedSearch.source to backupSavedSearch.name]
                if (existing == null) {
                    saved_searchQueries.insert(
                        source = backupSavedSearch.source,
                        name = backupSavedSearch.name,
                        query = query,
                        filtersJson = filtersJson,
                    )
                } else if (existing.query != query || existing.filters_json != filtersJson) {
                    saved_searchQueries.update(query = query, filtersJson = filtersJson, id = existing._id)
                }
            }
            // ANK <--
        }
    }
}
