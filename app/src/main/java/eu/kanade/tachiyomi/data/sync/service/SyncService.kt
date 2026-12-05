package eu.kanade.tachiyomi.data.sync.service

import android.content.Context
import eu.kanade.domain.sync.SyncPreferences
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupCategory
import eu.kanade.tachiyomi.data.backup.models.BackupChapter
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import eu.kanade.tachiyomi.data.backup.models.BackupPreference
import eu.kanade.tachiyomi.data.backup.models.BackupSavedSearch
import eu.kanade.tachiyomi.data.backup.models.BackupSource
import eu.kanade.tachiyomi.data.backup.models.BackupSourcePreferences
import eu.kanade.tachiyomi.data.sync.animeSyncKey
import eu.kanade.tachiyomi.data.sync.episodeSyncKey
import eu.kanade.tachiyomi.data.sync.syncyomi.BackupDeletedItem
import eu.kanade.tachiyomi.data.sync.syncyomi.BackupSyncItem
import eu.kanade.tachiyomi.data.sync.syncyomi.PendingSeasonLink
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import logcat.LogPriority
import logcat.logcat
import tachiyomi.domain.sync.SyncKind

@Serializable
data class SyncData(
    val deviceId: String = "",
    val backup: Backup? = null,
)

// ANK -->
/**
 * What a sync service returned. [backup] is the remote state to restore, null when the sync failed.
 * The v2 fields are only set by SyncYomi protocol v2; SyncManager commits them only after the restore
 * succeeded, so a failed or cancelled restore never advances the sync state.
 */
data class SyncResult(
    val backup: Backup?,
    /** The remote state is the merged upload itself, so there is nothing to restore. */
    val ownBackup: Boolean = false,
    val changed: Boolean = true,
    val protocolV2: Boolean = false,
    val cursor: Long? = null,
    val fullSyncRequested: Boolean = false,
    val deletions: List<BackupDeletedItem> = emptyList(),
    val pendingSeasonLinks: List<PendingSeasonLink> = emptyList(),
    /** HTTP status of a failed request, to tell a permanent rejection from a transient failure. */
    val failureStatus: Int? = null,
    val permanentFailure: Boolean = false,
    /** Why the sync stopped before uploading, shown to the user. */
    val blockedReason: String? = null,
    /**
     * [backup] is what Anikku's protocol v1 left on an account moving to v2. It is merged in like a v1
     * download, after which the first v2 sync runs.
     */
    val legacyMigration: Boolean = false,
    /** SyncYomi client-defined items the server returned (SyncYomi #382). */
    val items: List<BackupSyncItem> = emptyList(),
)
// ANK <--

abstract class SyncService(
    val context: Context,
    val json: Json,
    val syncPreferences: SyncPreferences,
) {
    // ANK -->
    /** Syncs [syncData]. [full] asks a delta-capable service for the whole library both ways. */
    abstract suspend fun doSync(syncData: SyncData, full: Boolean): SyncResult

    /** Whether this run has to upload the whole library. Services without deltas always do. */
    open suspend fun needsFullSync(): Boolean = true
    // ANK <--

    /**
     * Merges the local and remote sync data into a single JSON string.
     *
     * @param localSyncData The SData containing the local sync data.
     * @param remoteSyncData The SData containing the remote sync data.
     * @return The JSON string containing the merged sync data.
     */
    // ANK -->
    // Epoch seconds of the last sync through this same service, or 0 when there is none: a sync through
    // another service says nothing about what this remote file has seen
    // The local entries and episodes the last mergeSyncData dropped because the remote had deleted them, as
    // deletions SyncManager applies like a SyncYomi server's, so the deletion reaches this device too
    protected var mergeDeletions: List<BackupDeletedItem> = emptyList()
        private set

    private fun tombstoneSince(): Long {
        val service = syncPreferences.syncService().get()
        if (syncPreferences.lastSyncedService().get() != service) return 0L
        return syncPreferences.lastSyncTimestamp().get() / 1000
    }
    // ANK <--

    protected fun mergeSyncData(localSyncData: SyncData, remoteSyncData: SyncData): SyncData {
        // ANK -->
        mergeDeletions = emptyList()
        // Komi-kun #43: a section this device does not sync is absent from its backup, so merging it would
        // drop the remote copy on upload (a WebDAV or Drive wipe). The remote copy is kept as it is.
        val settings = syncPreferences.getSyncSettings()
        val remote = remoteSyncData.backup
        val mergedCategoriesList = if (!settings.categories) {
            remote?.backupCategories.orEmpty()
        } else {
            mergeCategoriesLists(localSyncData.backup?.backupCategories, remote?.backupCategories)
        }

        val mergedMangaList = if (!settings.libraryEntries) {
            remote?.backupManga.orEmpty()
        } else {
            mergeMangaLists(
                localSyncData.backup?.backupManga,
                remote?.backupManga,
                localSyncData.backup?.backupCategories ?: emptyList(),
                remote?.backupCategories ?: emptyList(),
                mergedCategoriesList,
            )
        }

        val mergedSourcesList =
            mergeSourcesLists(localSyncData.backup?.backupSources, remote?.backupSources)
        val mergedPreferencesList = if (!settings.appSettings) {
            remote?.backupPreferences.orEmpty()
        } else {
            mergePreferencesLists(localSyncData.backup?.backupPreferences, remote?.backupPreferences)
        }
        val mergedSourcePreferencesList = if (!settings.sourceSettings) {
            remote?.backupSourcePreferences.orEmpty()
        } else {
            mergeSourcePreferencesLists(localSyncData.backup?.backupSourcePreferences, remote?.backupSourcePreferences)
        }

        // SY -->
        val mergedSavedSearchesList = if (!settings.savedSearchesFeeds) {
            remote?.backupSavedSearches.orEmpty()
        } else {
            mergeSavedSearchesLists(localSyncData.backup?.backupSavedSearches, remote?.backupSavedSearches)
        }
        // SY <--
        // ANK <--

        // Create the merged Backup object
        val mergedBackup = Backup(
            backupManga = mergedMangaList,
            backupCategories = mergedCategoriesList,
            backupSources = mergedSourcesList,
            backupPreferences = mergedPreferencesList,
            backupSourcePreferences = mergedSourcePreferencesList,
            // ANK -->
            // Repositories and feeds were left out of the merge, so the next upload removed them remotely
            backupExtensionRepo = if (!settings.extensionRepoSettings) {
                remote?.backupExtensionRepo.orEmpty()
            } else {
                (localSyncData.backup?.backupExtensionRepo.orEmpty() + remote?.backupExtensionRepo.orEmpty())
                    .distinctBy { it.baseUrl }
            },
            backupFeeds = if (!settings.savedSearchesFeeds) {
                remote?.backupFeeds.orEmpty()
            } else {
                (remote?.backupFeeds.orEmpty() + localSyncData.backup?.backupFeeds.orEmpty())
                    .distinctBy { Triple(it.source, it.global, it.savedSearch?.name) }
            },
            // ANK <--

            // SY -->
            backupSavedSearches = mergedSavedSearchesList,
            // SY <--
        )

        // Create the merged SData object
        return SyncData(
            deviceId = syncPreferences.uniqueDeviceID(),
            backup = mergedBackup,
        )
    }

    /**
     * Merges two lists of BackupManga objects, selecting the most recent manga based on the lastModifiedAt value.
     * If lastModifiedAt is null for a manga, it treats that manga as the oldest possible for comparison purposes.
     * This function is designed to reconcile local and remote manga lists, ensuring the most up-to-date manga is retained.
     *
     * @param localMangaList The list of local BackupManga objects or null.
     * @param remoteMangaList The list of remote BackupManga objects or null.
     * @return A list of BackupManga objects, each representing the most recent version of the manga from either local or remote sources.
     */
    private fun mergeMangaLists(
        localMangaList: List<BackupManga>?,
        remoteMangaList: List<BackupManga>?,
        localCategories: List<BackupCategory>,
        remoteCategories: List<BackupCategory>,
        mergedCategories: List<BackupCategory>,
    ): List<BackupManga> {
        val logTag = "MergeMangaLists"

        val localMangaListSafe = localMangaList.orEmpty()
        val remoteMangaListSafe = remoteMangaList.orEmpty()

        logcat(LogPriority.DEBUG, logTag) {
            "Starting merge. Local list size: ${localMangaListSafe.size}, Remote list size: ${remoteMangaListSafe.size}"
        }

        // ANK: an entry is its source and URL; a renamed title or author is the same entry (Komi-kun)
        fun mangaCompositeKey(manga: BackupManga): String {
            return "${manga.source}|${manga.url}"
        }

        // Create maps using composite keys
        val localMangaMap = localMangaListSafe.associateBy { mangaCompositeKey(it) }
        val remoteMangaMap = remoteMangaListSafe.associateBy { mangaCompositeKey(it) }

        val localCategoriesMapByOrder = localCategories.associateBy { it.order }
        val remoteCategoriesMapByOrder = remoteCategories.associateBy { it.order }
        val mergedCategoriesMapByName = mergedCategories.associateBy { it.name }

        fun updateCategories(theManga: BackupManga, theMap: Map<Long, BackupCategory>): BackupManga {
            return theManga.copy(
                categories = theManga.categories.mapNotNull {
                    theMap[it]?.let { category ->
                        mergedCategoriesMapByName[category.name]?.order
                    }
                },
            )
        }

        logcat(LogPriority.DEBUG, logTag) {
            "Starting merge. Local list size: ${localMangaListSafe.size}, Remote list size: ${remoteMangaListSafe.size}"
        }

        // ANK -->
        // Timestamp tombstones (TachiyomiSY, Komi-kun #43): an entry on one side only, unchanged since the
        // last sync, was deleted on the other side, so it is dropped instead of coming back.
        val since = tombstoneSince()
        val syncingEpisodes = syncPreferences.getSyncSettings().episodes
        val dropped = mutableListOf<BackupDeletedItem>()
        // ANK <--

        val mergedList = (localMangaMap.keys + remoteMangaMap.keys).distinct().mapNotNull { compositeKey ->
            val local = localMangaMap[compositeKey]
            val remote = remoteMangaMap[compositeKey]

            // New version comparison logic
            when {
                // ANK -->
                local != null && remote == null -> if (isKept(local.lastModifiedAt, since)) {
                    updateCategories(local, localCategoriesMapByOrder)
                } else {
                    dropped += BackupDeletedItem(SyncKind.ANIME, animeSyncKey(local.source, local.url), at = since)
                    null
                }
                local == null && remote != null ->
                    remote.takeIf { isKept(it.lastModifiedAt, since) }?.let { updateCategories(it, remoteCategoriesMapByOrder) }
                // ANK <--
                local != null && remote != null -> {
                    // ANK -->
                    // An equal version goes to the newer change, as the SyncYomi server decides
                    val localWins = local.version > remote.version ||
                        (local.version == remote.version && local.lastModifiedAt >= remote.lastModifiedAt)
                    val (winner, winnerMap) = if (localWins) local to localCategoriesMapByOrder else remote to remoteCategoriesMapByOrder
                    val (other, otherMap) = if (localWins) remote to remoteCategoriesMapByOrder else local to localCategoriesMapByOrder
                    logcat(LogPriority.DEBUG, logTag) {
                        "Keeping ${if (localWins) "local" else "remote"} version of ${winner.title} with merged episodes."
                    }
                    val episodes = mergeChapters(local.episodes, remote.episodes, since, syncingEpisodes) {
                        dropped += episodeDeletion(local, it, since)
                    }
                    val merged = updateCategories(winner.copy(episodes = episodes), winnerMap)
                    // A library update raises an entry's version without touching its library state, so the
                    // version alone could undo an add or a removal made later on the other device: the library
                    // state comes from the side that changed it last (Komikku 578a861506)
                    if ((other.favoriteModifiedAt ?: 0L) > (winner.favoriteModifiedAt ?: 0L)) {
                        merged.copy(
                            favorite = other.favorite,
                            favoriteModifiedAt = other.favoriteModifiedAt,
                            dateAdded = other.dateAdded,
                            categories = updateCategories(other, otherMap).categories,
                        )
                    } else {
                        merged
                    }
                    // ANK <--
                }
                else -> null // No manga found for key
            }
        }

        // ANK
        mergeDeletions = dropped

        // Counting favorites and non-favorites
        val (favorites, nonFavorites) = mergedList.partition { it.favorite }

        logcat(LogPriority.DEBUG, logTag) {
            "Merge completed. Total merged anime: ${mergedList.size}, Favorites: ${favorites.size}, " +
                "Non-Favorites: ${nonFavorites.size}"
        }

        return mergedList
    }

/**
     * Merges two lists of BackupChapter objects, selecting the most recent chapter based on the lastModifiedAt value.
     * If lastModifiedAt is null for a chapter, it treats that chapter as the oldest possible for comparison purposes.
     * This function is designed to reconcile local and remote chapter lists, ensuring the most up-to-date chapter is retained.
     *
     * @param localChapters The list of local BackupChapter objects.
     * @param remoteChapters The list of remote BackupChapter objects.
     * @return A list of BackupChapter objects, each representing the most recent version of the chapter from either local or remote sources.
     *
     * - This function is used in scenarios where local and remote chapter lists need to be synchronized.
     * - It iterates over the union of the URLs from both local and remote chapters.
     * - For each URL, it compares the corresponding local and remote chapters based on the lastModifiedAt value.
     * - If only one source (local or remote) has the chapter for a URL, that chapter is used.
     * - If both sources have the chapter, the one with the more recent lastModifiedAt value is chosen.
     * - If lastModifiedAt is null or missing, the chapter is considered the oldest for safety, ensuring that any chapter with a valid timestamp is preferred.
     * - The resulting list contains the most recent chapters from the combined set of local and remote chapters.
     */
    private fun mergeChapters(
        localChapters: List<BackupChapter>,
        remoteChapters: List<BackupChapter>,
        // ANK -->
        since: Long,
        syncingEpisodes: Boolean,
        onLocalDropped: (BackupChapter) -> Unit,
        // ANK <--
    ): List<BackupChapter> {
        val logTag = "MergeChapters"
        // ANK: episodes this device does not sync stay as the remote has them
        if (!syncingEpisodes) return remoteChapters

        // ANK: an episode is its URL; a renamed or renumbered episode is the same one (Komi-kun)
        fun chapterCompositeKey(chapter: BackupChapter): String {
            return chapter.url
        }

        val localChapterMap = localChapters.associateBy { chapterCompositeKey(it) }
        val remoteChapterMap = remoteChapters.associateBy { chapterCompositeKey(it) }

        logcat(LogPriority.DEBUG, logTag) {
            "Starting episode merge. Local episodes: ${localChapters.size}, Remote episodes: ${remoteChapters.size}"
        }

        // Merge both chapter maps based on version numbers
        val mergedChapters = (localChapterMap.keys + remoteChapterMap.keys).distinct().mapNotNull { compositeKey ->
            val localChapter = localChapterMap[compositeKey]
            val remoteChapter = remoteChapterMap[compositeKey]

            logcat(LogPriority.DEBUG, logTag) {
                "Processing episode key: $compositeKey. Local episode: ${localChapter != null}, " +
                    "Remote episode: ${remoteChapter != null}"
            }

            when {
                // ANK: an episode on one side only, unchanged since the last sync, was removed on the other
                localChapter != null && remoteChapter == null -> if (isKept(localChapter.lastModifiedAt, since)) {
                    localChapter
                } else {
                    onLocalDropped(localChapter)
                    null
                }
                localChapter == null && remoteChapter != null -> remoteChapter.takeIf { isKept(it.lastModifiedAt, since) }
                localChapter != null && remoteChapter != null -> {
                    // Use version number to decide which chapter to keep
                    // ANK -->
                    val localWins = localChapter.version > remoteChapter.version ||
                        (
                            localChapter.version == remoteChapter.version &&
                                localChapter.lastModifiedAt >= remoteChapter.lastModifiedAt
                            )
                    // ANK <--
                    val chosenChapter = if (localWins) {
                        // If there mare more chapter on remote, local sourceOrder will need to be updated to maintain correct source order.
                        if (localChapters.size < remoteChapters.size) {
                            localChapter.copy(sourceOrder = remoteChapter.sourceOrder)
                        } else {
                            localChapter
                        }
                    } else {
                        remoteChapter
                    }
                    logcat(LogPriority.DEBUG, logTag) {
                        "Merging episode: ${chosenChapter.name}. Chosen version from: ${
                            if (localWins) "Local" else "Remote"
                        }, Local version: ${localChapter.version}, Remote version: ${remoteChapter.version}."
                    }
                    chosenChapter
                }
                else -> {
                    logcat(LogPriority.DEBUG, logTag) {
                        "No episode found for composite key: $compositeKey. Skipping."
                    }
                    null
                }
            }
        }

        logcat(LogPriority.DEBUG, logTag) { "Episode merge completed. Total merged episodes: ${mergedChapters.size}" }

        return mergedChapters
    }

    /**
     * Merges two lists of SyncCategory objects, prioritizing the category with the most recent order value.
     *
     * @param localCategoriesList The list of local SyncCategory objects.
     * @param remoteCategoriesList The list of remote SyncCategory objects.
     * @return The merged list of SyncCategory objects.
     */
    private fun mergeCategoriesLists(
        localCategoriesList: List<BackupCategory>?,
        remoteCategoriesList: List<BackupCategory>?,
    ): List<BackupCategory> {
        if (localCategoriesList == null) return remoteCategoriesList ?: emptyList()
        if (remoteCategoriesList == null) return localCategoriesList
        // ANK: one category per name; the version decides a rename-free conflict, then the old order rule
        val localCategoriesMap = localCategoriesList.associateBy { it.name }
        val remoteCategoriesMap = remoteCategoriesList.associateBy { it.name }

        val mergedCategoriesMap = mutableMapOf<String, BackupCategory>()

        localCategoriesMap.forEach { (name, localCategory) ->
            val remoteCategory = remoteCategoriesMap[name]
            if (remoteCategory != null) {
                // Compare and merge local and remote categories
                val mergedCategory = if (
                    localCategory.version > remoteCategory.version ||
                    (localCategory.version == remoteCategory.version && localCategory.order > remoteCategory.order)
                ) {
                    localCategory
                } else {
                    remoteCategory
                }
                mergedCategoriesMap[name] = mergedCategory
            } else {
                // If the category is only in the local list, add it to the merged list
                mergedCategoriesMap[name] = localCategory
            }
        }

        // Add any categories from the remote list that are not in the local list
        remoteCategoriesMap.forEach { (name, remoteCategory) ->
            if (!mergedCategoriesMap.containsKey(name)) {
                mergedCategoriesMap[name] = remoteCategory
            }
        }

        return mergedCategoriesMap.values.toList()
    }

    private fun mergeSourcesLists(
        localSources: List<BackupSource>?,
        remoteSources: List<BackupSource>?,
    ): List<BackupSource> {
        val logTag = "MergeSources"

        // Create maps using sourceId as key
        val localSourceMap = localSources?.associateBy { it.sourceId } ?: emptyMap()
        val remoteSourceMap = remoteSources?.associateBy { it.sourceId } ?: emptyMap()

        logcat(LogPriority.DEBUG, logTag) {
            "Starting source merge. Local sources: ${localSources?.size}, Remote sources: ${remoteSources?.size}"
        }

        // Merge both source maps
        val mergedSources = (localSourceMap.keys + remoteSourceMap.keys).distinct().mapNotNull { sourceId ->
            val localSource = localSourceMap[sourceId]
            val remoteSource = remoteSourceMap[sourceId]

            logcat(LogPriority.DEBUG, logTag) {
                "Processing source ID: $sourceId. Local source: ${localSource != null}, " +
                    "Remote source: ${remoteSource != null}"
            }

            when {
                localSource != null && remoteSource == null -> {
                    logcat(LogPriority.DEBUG, logTag) { "Using local source: ${localSource.name}." }
                    localSource
                }
                remoteSource != null && localSource == null -> {
                    logcat(LogPriority.DEBUG, logTag) { "Using remote source: ${remoteSource.name}." }
                    remoteSource
                }
                else -> {
                    logcat(LogPriority.DEBUG, logTag) { "Remote and local is not empty: $sourceId. Skipping." }
                    null
                }
            }
        }

        logcat(LogPriority.DEBUG, logTag) { "Source merge completed. Total merged sources: ${mergedSources.size}" }

        return mergedSources
    }

    private fun mergePreferencesLists(
        localPreferences: List<BackupPreference>?,
        remotePreferences: List<BackupPreference>?,
    ): List<BackupPreference> {
        val logTag = "MergePreferences"

        // Create maps using key as the unique identifier
        val localPreferencesMap = localPreferences?.associateBy { it.key } ?: emptyMap()
        val remotePreferencesMap = remotePreferences?.associateBy { it.key } ?: emptyMap()

        logcat(LogPriority.DEBUG, logTag) {
            "Starting preferences merge. Local preferences: ${localPreferences?.size}, " +
                "Remote preferences: ${remotePreferences?.size}"
        }

        // Merge both preferences maps
        val mergedPreferences = (localPreferencesMap.keys + remotePreferencesMap.keys).distinct().mapNotNull { key ->
            val localPreference = localPreferencesMap[key]
            val remotePreference = remotePreferencesMap[key]

            logcat(LogPriority.DEBUG, logTag) {
                "Processing preference key: $key. Local preference: ${localPreference != null}, " +
                    "Remote preference: ${remotePreference != null}"
            }

            when {
                localPreference != null && remotePreference == null -> {
                    logcat(LogPriority.DEBUG, logTag) { "Using local preference: ${localPreference.key}." }
                    localPreference
                }
                remotePreference != null && localPreference == null -> {
                    logcat(LogPriority.DEBUG, logTag) { "Using remote preference: ${remotePreference.key}." }
                    remotePreference
                }
                else -> {
                    logcat(LogPriority.DEBUG, logTag) { "Both remote and local have keys. Skipping: $key" }
                    null
                }
            }
        }

        logcat(LogPriority.DEBUG, logTag) {
            "Preferences merge completed. Total merged preferences: ${mergedPreferences.size}"
        }

        return mergedPreferences
    }

    private fun mergeSourcePreferencesLists(
        localPreferences: List<BackupSourcePreferences>?,
        remotePreferences: List<BackupSourcePreferences>?,
    ): List<BackupSourcePreferences> {
        val logTag = "MergeSourcePreferences"

        // Create maps using sourceKey as the unique identifier
        val localPreferencesMap = localPreferences?.associateBy { it.sourceKey } ?: emptyMap()
        val remotePreferencesMap = remotePreferences?.associateBy { it.sourceKey } ?: emptyMap()

        logcat(LogPriority.DEBUG, logTag) {
            "Starting source preferences merge. Local source preferences: ${localPreferences?.size}, " +
                "Remote source preferences: ${remotePreferences?.size}"
        }

        // Merge both source preferences maps
        val mergedSourcePreferences = (localPreferencesMap.keys + remotePreferencesMap.keys).distinct()
            .mapNotNull { sourceKey ->
                val localSourcePreference = localPreferencesMap[sourceKey]
                val remoteSourcePreference = remotePreferencesMap[sourceKey]

                logcat(LogPriority.DEBUG, logTag) {
                    "Processing source preference key: $sourceKey. " +
                        "Local source preference: ${localSourcePreference != null}, " +
                        "Remote source preference: ${remoteSourcePreference != null}"
                }

                when {
                    localSourcePreference != null && remoteSourcePreference == null -> {
                        logcat(LogPriority.DEBUG, logTag) {
                            "Using local source preference: ${localSourcePreference.sourceKey}."
                        }
                        localSourcePreference
                    }
                    remoteSourcePreference != null && localSourcePreference == null -> {
                        logcat(LogPriority.DEBUG, logTag) {
                            "Using remote source preference: ${remoteSourcePreference.sourceKey}."
                        }
                        remoteSourcePreference
                    }
                    localSourcePreference != null && remoteSourcePreference != null -> {
                        // Merge the individual preferences within the source preferences
                        val mergedPrefs =
                            mergeIndividualPreferences(localSourcePreference.prefs, remoteSourcePreference.prefs)
                        BackupSourcePreferences(sourceKey, mergedPrefs)
                    }
                    else -> null
                }
            }

        logcat(LogPriority.DEBUG, logTag) {
            "Source preferences merge completed. Total merged source preferences: ${mergedSourcePreferences.size}"
        }

        return mergedSourcePreferences
    }

    private fun mergeIndividualPreferences(
        localPrefs: List<BackupPreference>,
        remotePrefs: List<BackupPreference>,
    ): List<BackupPreference> {
        val mergedPrefsMap = (localPrefs + remotePrefs).associateBy { it.key }
        return mergedPrefsMap.values.toList()
    }

    // SY -->
    private fun mergeSavedSearchesLists(
        localSearches: List<BackupSavedSearch>?,
        remoteSearches: List<BackupSavedSearch>?,
    ): List<BackupSavedSearch> {
        val logTag = "MergeSavedSearches"

        // Define a function to create a composite key from a BackupSavedSearch
        fun searchCompositeKey(search: BackupSavedSearch): String {
            return "${search.name}|${search.source}"
        }

        // Create maps using the composite key
        val localSearchMap = localSearches?.associateBy { searchCompositeKey(it) } ?: emptyMap()
        val remoteSearchMap = remoteSearches?.associateBy { searchCompositeKey(it) } ?: emptyMap()

        logcat(LogPriority.DEBUG, logTag) {
            "Starting saved searches merge. Local saved searches: ${localSearches?.size}, " +
                "Remote saved searches: ${remoteSearches?.size}"
        }

        // Merge both saved searches maps
        val mergedSearches = (localSearchMap.keys + remoteSearchMap.keys).distinct().mapNotNull { compositeKey ->
            val localSearch = localSearchMap[compositeKey]
            val remoteSearch = remoteSearchMap[compositeKey]

            logcat(LogPriority.DEBUG, logTag) {
                "Processing saved search key: $compositeKey. Local search: ${localSearch != null}, " +
                    "Remote search: ${remoteSearch != null}"
            }

            when {
                localSearch != null && remoteSearch == null -> {
                    logcat(LogPriority.DEBUG, logTag) { "Using local saved search: ${localSearch.name}." }
                    localSearch
                }
                remoteSearch != null && localSearch == null -> {
                    logcat(LogPriority.DEBUG, logTag) { "Using remote saved search: ${remoteSearch.name}." }
                    remoteSearch
                }

                else -> {
                    logcat(LogPriority.DEBUG, logTag) {
                        "No saved search found for composite key: $compositeKey. Skipping."
                    }
                    null
                }
            }
        }

        logcat(LogPriority.DEBUG, logTag) {
            "Saved searches merge completed. Total merged saved searches: ${mergedSearches.size}"
        }

        return mergedSearches
    }
    // SY <--
}

// ANK -->
/** Kept unless it was there at the last sync [since] (epoch seconds) and is unchanged since. */
private fun episodeDeletion(anime: BackupManga, episode: BackupChapter, since: Long) =
    BackupDeletedItem(SyncKind.EPISODE, episodeSyncKey(anime.source, anime.url, episode.url), at = since)

internal fun isKept(lastModifiedAt: Long, since: Long): Boolean = since == 0L || lastModifiedAt == 0L || lastModifiedAt > since
// ANK <--
