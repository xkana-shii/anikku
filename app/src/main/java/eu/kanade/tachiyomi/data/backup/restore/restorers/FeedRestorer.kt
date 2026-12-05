package eu.kanade.tachiyomi.data.backup.restore.restorers

import dev.zacsweers.metro.Inject
import eu.kanade.tachiyomi.data.backup.models.BackupFeed
import exh.util.nullIfBlank
import tachiyomi.data.DatabaseHandler

// ANK: Metro
@Inject
class FeedRestorer(
    private val handler: DatabaseHandler,
) {
    suspend fun restoreFeeds(backupFeeds: List<BackupFeed>) {
        if (backupFeeds.isEmpty()) return

        handler.await(true) {
            val currentFeeds = handler.awaitList {
                feed_saved_searchQueries.selectAllFeedWithSavedSearch()
            }
            val currentSavedSearches = handler.awaitList {
                saved_searchQueries.selectAll()
            }

            backupFeeds.filter { backupFeed ->
                // ANK: a feed is its source, whether it is global, and its saved search (by name, unique per
                // source; TachiyomiSY 0a33d238fb). A saved-search feed no longer hides the source's
                // Popular/Latest feed, and that feed is not added twice (Komi-kun #59)
                currentFeeds.none { currentFeed ->
                    currentFeed.source == backupFeed.source &&
                        currentFeed.global == backupFeed.global &&
                        if (backupFeed.savedSearch == null) {
                            currentFeed.saved_search == null
                        } else {
                            currentFeed.saved_search != null && currentFeed.name == backupFeed.savedSearch.name
                        }
                }
            }.forEach { backupFeed ->
                val savedSearchId = backupFeed.savedSearch?.let {
                    val existedSavedSearchId = currentSavedSearches.find { currentSavedSearch ->
                        // ANK: the restored saved search of that name wins over the copy in the feed
                        currentSavedSearch.source == backupFeed.source &&
                            currentSavedSearch.name == backupFeed.savedSearch.name
                    }?._id

                    existedSavedSearchId ?: handler.awaitOneExecutable(true) {
                        // Just in case, trying to create the associated saved_search
                        saved_searchQueries.insertReturningId(
                            source = backupFeed.source,
                            name = backupFeed.savedSearch.name,
                            query = backupFeed.savedSearch.query.nullIfBlank(),
                            filtersJson = backupFeed.savedSearch.filterList.nullIfBlank()
                                ?.takeUnless { it == "[]" },
                        )
                    }
                }

                feed_saved_searchQueries.insert(
                    sourceId = backupFeed.source,
                    savedSearch = savedSearchId,
                    global = backupFeed.global,
                )
            }
        }
    }
}
