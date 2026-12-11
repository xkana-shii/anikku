package eu.kanade.tachiyomi.data.backup.restore.restorers

import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import eu.kanade.domain.manga.interactor.UpdateManga
import eu.kanade.tachiyomi.data.backup.models.BackupCategory
import eu.kanade.tachiyomi.data.backup.models.BackupChapter
import eu.kanade.tachiyomi.data.backup.models.BackupHistory
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import eu.kanade.tachiyomi.data.backup.models.BackupMergedMangaReference
import eu.kanade.tachiyomi.data.backup.models.BackupTracking
import eu.kanade.tachiyomi.data.backup.models.mergeByEpisode
import exh.source.MERGED_SOURCE_ID
import tachiyomi.data.DatabaseHandler
import tachiyomi.data.FetchTypeColumnAdapter
import tachiyomi.data.UpdateStrategyColumnAdapter
import tachiyomi.data.manga.MangaMapper
import tachiyomi.data.manga.MergedMangaMapper
import tachiyomi.domain.category.interactor.GetCategories
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.history.model.History
import tachiyomi.domain.manga.interactor.FetchInterval
import tachiyomi.domain.manga.interactor.GetMangaByUrlAndSourceId
import tachiyomi.domain.manga.interactor.SetCustomMangaInfo
import tachiyomi.domain.manga.model.CustomMangaInfo
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.sync.SyncKind
import tachiyomi.domain.track.interactor.GetTracks
import tachiyomi.domain.track.interactor.InsertTrack
import tachiyomi.domain.track.model.Track
import java.time.ZonedDateTime
import java.util.Date
import kotlin.math.max
import kotlin.math.min

// ANK: Metro
@AssistedInject
class MangaRestorer(
    @Assisted private var isSync: Boolean,

    private val handler: DatabaseHandler,
    private val getCategories: GetCategories,
    private val getMangaByUrlAndSourceId: GetMangaByUrlAndSourceId,
    private val getChaptersByMangaId: GetChaptersByMangaId,
    private val updateManga: UpdateManga,
    private val getTracks: GetTracks,
    private val insertTrack: InsertTrack,
    fetchInterval: FetchInterval,
    // SY -->
    private val setCustomMangaInfo: SetCustomMangaInfo,
    // SY <--
) {
    // ANK -->
    /**
     * Whether an entry a sync answer lists without categories is in none. Only a SyncYomi v2 server that keeps
     * the fields an upload leaves out says so (TachiyomiSY c66aa2299): elsewhere an entry last uploaded by a
     * device that does not sync categories also comes back without any.
     */
    var clearsEmptyCategories: Boolean = false
    // ANK <--

    // ANK -->
    @AssistedFactory
    fun interface Factory {
        fun create(isSync: Boolean): MangaRestorer
    }
    // ANK <--

    private var now = ZonedDateTime.now()
    private var currentFetchWindow = fetchInterval.getWindow(now)

    init {
        now = ZonedDateTime.now()
        currentFetchWindow = fetchInterval.getWindow(now)
    }

    suspend fun sortByNew(backupMangas: List<BackupManga>): List<BackupManga> {
        val urlsBySource = handler.awaitList { animesQueries.getAllAnimeSourceAndUrl() }
            .groupBy({ it.source }, { it.url })

        return backupMangas
            .sortedWith(
                // KMK -->
                compareBy<BackupManga> { it.source == MERGED_SOURCE_ID }
                    // KMK <--
                    .then(compareBy { it.url in urlsBySource[it.source].orEmpty() })
                    .then(compareByDescending { it.lastModifiedAt }),
            )
    }

    /**
     * Restore a single manga
     */
    suspend fun restore(
        backupManga: BackupManga,
        backupCategories: List<BackupCategory>,
        // AY -->
        backupSeasons: List<BackupManga>,
        // <-- AY
    ) {
        handler.await(inTransaction = true) {
            val dbManga = findExistingManga(backupManga)
            val manga = backupManga.getMangaImpl()
            // ANK -->
            val remoteWins = dbManga == null || !isSync || manga.version >= dbManga.version
            // ANK <--
            val restoredManga = if (dbManga == null) {
                restoreNewManga(manga)
            } else {
                restoreExistingManga(manga, dbManga)
            }
            // ANK -->
            val restoredIds = mutableListOf(restoredManga.id)
            if (keepsBackupFavoriteTime(remoteWins, dbManga)) setSyncedFavoriteTime(restoredManga.id, backupManga, dbManga)
            // ANK <--

            // AY -->
            backupSeasons.forEach { bs ->
                val dbAnime = findExistingManga(bs)
                val anime = bs.getMangaImpl().copy(
                    parentId = restoredManga.id,
                )
                val restoredSeason = if (dbAnime == null) {
                    restoreNewManga(anime)
                } else {
                    restoreExistingManga(anime, dbAnime)
                }
                // ANK -->
                restoredIds += restoredSeason.id
                val seasonWins = dbAnime == null || !isSync || anime.version >= dbAnime.version
                if (keepsBackupFavoriteTime(seasonWins, dbAnime)) setSyncedFavoriteTime(restoredSeason.id, bs, dbAnime)
                // A synced season carries its own episodes, history and tracks
                if (isSync) {
                    restoreMangaDetails(
                        manga = restoredSeason,
                        chapters = bs.episodes,
                        categories = bs.categories,
                        backupCategories = backupCategories,
                        history = bs.history,
                        tracks = bs.tracking,
                        excludedScanlators = bs.excludedScanlators,
                        mergedMangaReferences = bs.mergedMangaReferences,
                        customManga = bs.getCustomMangaInfo(),
                        remoteWins = seasonWins,
                        customInfoIncluded = bs.customInfoIncluded,
                        memo = bs.memo,
                    )
                }
                // ANK <--
            }
            // <-- AY

            restoreMangaDetails(
                manga = restoredManga,
                chapters = backupManga.episodes,
                categories = backupManga.categories,
                backupCategories = backupCategories,
                history = backupManga.history,
                tracks = backupManga.tracking,
                excludedScanlators = backupManga.excludedScanlators,
                // SY -->
                mergedMangaReferences = backupManga.mergedMangaReferences,
                customManga = backupManga.getCustomMangaInfo(),
                // SY <--
                // ANK -->
                remoteWins = remoteWins,
                customInfoIncluded = backupManga.customInfoIncluded,
                memo = backupManga.memo,
                // ANK <--
            )

            // ANK -->
            // Only this entry's rows: resetting whole tables per entry made large restores quadratic, and an
            // ordinary restore left the marker set until the next sync, so local edits did not bump versions
            syncQueries.resetIsSyncingForEpisodesOfAnimes(restoredIds)
            syncQueries.resetIsSyncingForAnimes(restoredIds)
            // ANK <--
        }
    }

    // ANK -->
    /**
     * A sync keeps the winning side's favorite time; an ordinary restore keeps the backup's for entries
     * that have none here yet, instead of stamping the time of the restore.
     */
    private fun keepsBackupFavoriteTime(remoteWins: Boolean, dbManga: Manga?): Boolean =
        if (isSync) remoteWins else dbManga?.favoriteModifiedAt == null

    /** The remote favorite time instead of the time of the restore (Komi-kun, deferred from Phase 4). */
    private suspend fun setSyncedFavoriteTime(animeId: Long, backupManga: BackupManga, dbManga: Manga?) {
        val time = backupManga.favoriteModifiedAt ?: dbManga?.favoriteModifiedAt ?: return
        handler.await { syncQueries.setFavoriteModifiedAtFromSync(time, animeId) }
    }
    // ANK <--

    private suspend fun findExistingManga(backupManga: BackupManga): Manga? {
        return getMangaByUrlAndSourceId.await(backupManga.url, backupManga.source)
    }

    private suspend fun restoreExistingManga(manga: Manga, dbManga: Manga): Manga {
        // ANK -->
        // The SyncYomi server already decided: an equal version is one it resolved in the remote's favour.
        // The remote's flags, notes and season data apply too, and a losing remote changes nothing.
        if (isSync) {
            if (manga.version < dbManga.version) return dbManga
            return updateManga(
                dbManga.copyFrom(manga).copy(
                    id = dbManga.id,
                    viewerFlags = manga.viewerFlags,
                    chapterFlags = manga.chapterFlags,
                    notes = manga.notes,
                    updateStrategy = manga.updateStrategy,
                    seasonFlags = manga.seasonFlags,
                    seasonNumber = manga.seasonNumber,
                    seasonSourceOrder = manga.seasonSourceOrder,
                    parentId = manga.parentId,
                ),
            )
        }
        // ANK <--
        return if (manga.version > dbManga.version) {
            updateManga(
                dbManga.copyFrom(manga).copy(id = dbManga.id, /* AY --> */ parentId = manga.parentId /* <-- AY */),
            )
        } else {
            updateManga(
                manga.copyFrom(dbManga).copy(id = dbManga.id, /* AY --> */ parentId = manga.parentId /* <-- AY */),
            )
        }
    }

    private fun Manga.copyFrom(newer: Manga): Manga {
        return this.copy(
            favorite = this.favorite || newer.favorite,
            // ANK -->
            // The source's own values: the plain getters include custom info, which then stuck as the
            // original and made every sync see a change (TachiyomiSY #1594)
            ogTitle = newer.ogTitle,
            ogAuthor = newer.ogAuthor,
            ogArtist = newer.ogArtist,
            ogDescription = newer.ogDescription,
            ogGenre = newer.ogGenre,
            ogThumbnailUrl = newer.ogThumbnailUrl,
            ogStatus = newer.ogStatus,
            // Settings of the entry go with the newer copy too (Komi-kun #43)
            viewerFlags = newer.viewerFlags,
            chapterFlags = newer.chapterFlags,
            notes = newer.notes,
            updateStrategy = newer.updateStrategy,
            favoriteModifiedAt = maxOf(this.favoriteModifiedAt ?: 0L, newer.favoriteModifiedAt ?: 0L).takeIf { it > 0L },
            // ANK <--
            initialized = this.initialized || newer.initialized,
            version = newer.version,
            // AY -->
            fetchType = newer.fetchType,
            parentId = newer.parentId,
            // <-- AY
        )
    }

    suspend fun updateManga(manga: Manga): Manga {
        handler.await(true) {
            animesQueries.update(
                source = manga.source,
                url = manga.url,
                // SY -->
                artist = manga.ogArtist,
                author = manga.ogAuthor,
                description = manga.ogDescription,
                genre = manga.ogGenre,
                title = manga.ogTitle,
                status = manga.ogStatus,
                thumbnailUrl = manga.ogThumbnailUrl,
                // SY <--
                favorite = manga.favorite,
                lastUpdate = manga.lastUpdate,
                nextUpdate = null,
                calculateInterval = null,
                initialized = manga.initialized,
                viewer = manga.viewerFlags,
                episodeFlags = manga.chapterFlags,
                coverLastModified = manga.coverLastModified,
                dateAdded = manga.dateAdded,
                animeId = manga.id,
                updateStrategy = manga.updateStrategy,
                version = manga.version,
                isSyncing = 1,
                notes = manga.notes,
                // AY -->
                fetchType = manga.fetchType,
                parentId = manga.parentId,
                seasonFlags = manga.seasonFlags,
                seasonNumber = manga.seasonNumber,
                seasonSourceOrder = manga.seasonSourceOrder,
                backgroundUrl = manga.backgroundUrl,
                backgroundLastModified = manga.backgroundLastModified,
                // <-- AY
            )
        }
        return manga
    }

    private suspend fun restoreNewManga(
        manga: Manga,
    ): Manga {
        // ANK -->
        val id = insertManga(manga)
        // A restored entry is not a local change: the rest of this restore must not bump it
        if (isSync) handler.await { syncQueries.markAnimeSyncing(id) }
        return manga.copy(id = id)
        // ANK <--
    }

    private suspend fun restoreChapters(manga: Manga, backupChapters: List<BackupChapter>) {
        // ANK: nothing to compare, so the entry's episodes are not read
        if (backupChapters.isEmpty()) return
        val dbChaptersByUrl = getChaptersByMangaId.await(manga.id)
            .associateBy { it.url }

        val (existingChapters, newChapters) = backupChapters
            .mapNotNull { backupChapter ->
                val chapter = backupChapter.toChapterImpl().copy(mangaId = manga.id)
                val dbChapter = dbChaptersByUrl[chapter.url]

                when {
                    dbChapter == null -> chapter // New chapter
                    // ANK: the same state at another version still takes the version, or the next sync sees a
                    // change again (TachiyomiSY #1594)
                    chapter.forComparison() == dbChapter.forComparison() ->
                        if (isSync && chapter.version != dbChapter.version) chapter.copy(id = dbChapter.id) else null
                    else -> updateChapterBasedOnSyncState(chapter, dbChapter) // Update existed chapter
                }
            }
            .partition { it.id > 0 }

        insertNewChapters(newChapters)
        updateExistingChapters(existingChapters)
    }

    private fun updateChapterBasedOnSyncState(chapter: Chapter, dbChapter: Chapter): Chapter {
        return if (isSync) {
            // ANK: a remote episode older than the local one changes nothing (version first, as the server)
            // At equal versions the later change wins (Komi-kun #43)
            if (chapter.version < dbChapter.version ||
                (chapter.version == dbChapter.version && chapter.lastModifiedAt < dbChapter.lastModifiedAt)
            ) {
                return dbChapter.copy(
                    sourceOrder = max(chapter.sourceOrder, dbChapter.sourceOrder),
                    dateUpload = min(chapter.dateUpload, dbChapter.dateUpload),
                )
            }
            chapter.copy(
                id = dbChapter.id,
                // ANK: the newer side decides, so a mark removed on another device stays removed
                bookmark = chapter.bookmark,
                // AY -->
                fillermark = chapter.fillermark,
                // <-- AY
                read = chapter.read,
                lastPageRead = chapter.lastPageRead,
                // KMK -->
                sourceOrder = max(chapter.sourceOrder, dbChapter.sourceOrder),
                dateUpload = min(chapter.dateUpload, dbChapter.dateUpload),
                // KMK <--
            )
        } else {
            chapter.copyFrom(dbChapter)
                // KMK -->
                .copy(
                    id = dbChapter.id,
                    bookmark = chapter.bookmark || dbChapter.bookmark,
                    sourceOrder = max(chapter.sourceOrder, dbChapter.sourceOrder),
                    dateUpload = min(chapter.dateUpload, dbChapter.dateUpload),
                    // AY -->
                    fillermark = chapter.fillermark || dbChapter.fillermark,
                    // <-- AY
                )
                // KMK <--
                .let {
                    when {
                        dbChapter.read && !it.read -> it.copy(read = true, lastPageRead = dbChapter.lastPageRead)
                        it.lastPageRead == 0L && dbChapter.lastPageRead != 0L -> it.copy(
                            lastPageRead = dbChapter.lastPageRead,
                        )
                        else -> it
                    }
                }
        }
    }

    private fun Chapter.forComparison() =
        this.copy(
            id = 0L,
            mangaId = 0L,
            dateFetch = 0L,
            // KMK -->
            // dateUpload = 0L, some time source loses dateUpload so we overwrite with backup
            // sourceOrder = 0L, although sourceOrder will be updated on refresh, we want to avoid order mixed up anyway
            // KMK <--
            lastModifiedAt = 0L,
            version = 0L,
        )

    private suspend fun insertNewChapters(chapters: List<Chapter>) {
        handler.await(true) {
            chapters.forEach { chapter ->
                episodesQueries.insert(
                    chapter.mangaId,
                    chapter.url,
                    chapter.name,
                    chapter.scanlator,
                    chapter.read,
                    chapter.bookmark,
                    // AY -->
                    chapter.fillermark,
                    // <-- AY
                    chapter.lastPageRead,
                    chapter.totalPages,
                    chapter.chapterNumber,
                    chapter.sourceOrder,
                    chapter.dateFetch,
                    chapter.dateUpload,
                    chapter.version,
                    // AY -->
                    chapter.summary,
                    chapter.previewUrl,
                    // <-- AY
                )
            }
        }
    }

    private suspend fun updateExistingChapters(chapters: List<Chapter>) {
        handler.await(true) {
            chapters.forEach { chapter ->
                // ANK: metadata follows the merged episode too, not only the watch state (Komi-kun #58)
                episodesQueries.updateFromBackup(
                    name = chapter.name,
                    scanlator = chapter.scanlator,
                    episodeNumber = chapter.chapterNumber,
                    summary = chapter.summary,
                    previewUrl = chapter.previewUrl,
                    seen = chapter.read,
                    bookmark = chapter.bookmark,
                    fillermark = chapter.fillermark,
                    lastSecondSeen = chapter.lastPageRead,
                    totalSeconds = chapter.totalPages,
                    sourceOrder = chapter.sourceOrder,
                    dateUpload = chapter.dateUpload,
                    // An older backup must not move the episode back in Updates
                    dateFetch = if (isSync) chapter.dateFetch else null,
                    version = chapter.version,
                    episodeId = chapter.id,
                )
            }
        }
    }

    /**
     * Inserts manga and returns id
     *
     * @return id of [Manga], null if not found
     */
    private suspend fun insertManga(manga: Manga): Long {
        return handler.awaitOneExecutable(true) {
            animesQueries.insertReturningId(
                source = manga.source,
                url = manga.url,
                // SY -->
                artist = manga.ogArtist,
                author = manga.ogAuthor,
                description = manga.ogDescription,
                genre = manga.ogGenre,
                title = manga.ogTitle,
                status = manga.ogStatus,
                thumbnailUrl = manga.ogThumbnailUrl,
                // SY <--
                favorite = manga.favorite,
                lastUpdate = manga.lastUpdate,
                nextUpdate = 0L,
                calculateInterval = 0L,
                initialized = manga.initialized,
                viewerFlags = manga.viewerFlags,
                episodeFlags = manga.chapterFlags,
                coverLastModified = manga.coverLastModified,
                dateAdded = manga.dateAdded,
                updateStrategy = manga.updateStrategy,
                version = manga.version,
                notes = manga.notes,
                // AY -->
                fetchType = manga.fetchType,
                parentId = manga.parentId,
                seasonFlags = manga.seasonFlags,
                seasonNumber = manga.seasonNumber,
                seasonSourceOrder = manga.seasonSourceOrder,
                backgroundUrl = manga.backgroundUrl,
                backgroundLastModified = manga.backgroundLastModified,
                // <-- AY
            )
        }
    }

    private suspend fun restoreMangaDetails(
        manga: Manga,
        chapters: List<BackupChapter>,
        categories: List<Long>,
        backupCategories: List<BackupCategory>,
        history: List<BackupHistory>,
        tracks: List<BackupTracking>,
        excludedScanlators: List<String>,
        // SY -->
        mergedMangaReferences: List<BackupMergedMangaReference>,
        customManga: CustomMangaInfo?,
        // SY <--
        // ANK -->
        remoteWins: Boolean = true,
        customInfoIncluded: Boolean = false,
        memo: String = "",
        // ANK <--
    ): Manga {
        // ANK: entry-level state only follows a remote that won; episodes and history decide per row
        if (remoteWins) restoreCategories(manga, categories, backupCategories)
        restoreChapters(manga, chapters)
        // ANK --> extension lib 17 memos follow the copy that won
        if (remoteWins) restoreMemos(manga.id, memo, chapters)
        // ANK <--
        restoreTracking(manga, tracks, /* ANK --> */ remoteWins /* ANK <-- */)
        restoreHistory(manga, history)
        restoreExcludedScanlators(manga, excludedScanlators, /* ANK --> */ remoteWins /* ANK <-- */)
        updateManga.awaitUpdateFetchInterval(manga, now, currentFetchWindow)
        // SY -->
        restoreMergedMangaReferencesForManga(manga.id, mergedMangaReferences)
        // ANK -->
        if (isSync && customInfoIncluded) {
            // The payload is the entry's complete custom information, so an absent field was cleared
            if (remoteWins) {
                restoreEditedInfo(customManga?.copy(id = manga.id) ?: CustomMangaInfo(id = manga.id, title = null))
            }
        } else {
            restoreEditedInfo(customManga?.copy(id = manga.id))
        }
        // ANK <--
        // SY <--

        return manga
    }

    /**
     * Restores the categories a manga is in.
     * Only if [backupCategories] is provided and user chooses to restore it.
     *
     * @param manga the manga whose categories have to be restored.
     * @param categories the categories to restore.
     */
    // ANK -->
    private suspend fun restoreMemos(animeId: Long, memo: String, chapters: List<BackupChapter>) {
        val episodeMemos = chapters.filter { it.memo.isNotBlank() }
        if (memo.isBlank() && episodeMemos.isEmpty()) return
        handler.await(inTransaction = true) {
            if (memo.isNotBlank()) memosQueries.setAnimeMemo(animeId, memo)
            episodeMemos.forEach { memosQueries.setEpisodeMemoByUrl(it.memo, animeId, it.url) }
        }
    }
    // ANK <--

    private suspend fun restoreCategories(
        manga: Manga,
        categories: List<Long>,
        backupCategories: List<BackupCategory>,
    ) {
        val dbCategories = getCategories.await()
        val dbCategoriesByName = dbCategories.associateBy { it.name }
        // ANK: the uid first, so a category renamed on another device still matches
        val dbCategoriesByUid = dbCategories.filter { it.uid != 0L }.associateBy { it.uid }

        val backupCategoriesByOrder = backupCategories.associateBy { it.order }

        val mangaCategoriesToUpdate = categories.mapNotNull { backupCategoryOrder ->
            backupCategoriesByOrder[backupCategoryOrder]?.let { backupCategory ->
                (dbCategoriesByUid[backupCategory.uid] ?: dbCategoriesByName[backupCategory.name])?.let { dbCategory ->
                    Pair(manga.id, dbCategory.id)
                }
            }
        }

        // ANK: a synced entry moved out of every category is moved out here too
        val replaceEmpty = isSync && clearsEmptyCategories && backupCategories.isNotEmpty() && categories.isEmpty()
        if (replaceEmpty) {
            handler.await { animes_categoriesQueries.deleteAnimeCategoryByAnimeId(manga.id) }
        }
        if (mangaCategoriesToUpdate.isNotEmpty()) {
            handler.await(true) {
                animes_categoriesQueries.deleteAnimeCategoryByAnimeId(manga.id)
                mangaCategoriesToUpdate.forEach { (mangaId, categoryId) ->
                    animes_categoriesQueries.insert(mangaId, categoryId)
                }
            }
        }
    }

    private suspend fun restoreHistory(manga: Manga, backupHistory: List<BackupHistory>) {
        // ANK -->
        // Mihon 553762fae: a backup holds one entry per copy of a duplicated episode, so group them by episode
        // before comparing with the stored row. Otherwise watch time is added once per copy and the last watched
        // date can move backwards.
        // ANK -->
        // A removal this device has not sent yet wins over the remote read, or the entry would come back
        val pendingRemovals = if (isSync && backupHistory.isNotEmpty()) {
            handler.awaitList { syncQueries.getPendingDeletionKeys(SyncKind.HISTORY) }.toSet()
        } else {
            emptySet()
        }
        val keyPrefix = "${manga.source}|${manga.url}\u001f"
        // ANK <--
        val toUpdate = backupHistory
            .mergeByEpisode()
            // ANK -->
            .filterNot { (url, _) -> pendingRemovals.isNotEmpty() && (keyPrefix + url) in pendingRemovals }
            // ANK <--
            .mapNotNull { (url, merged) ->
                val readAt = merged.readAt
                val readDuration = merged.readDuration
                // KMK -->
                val dbHistory = handler.awaitList { historyQueries.getHistoryByEpisodeUrl(manga.id, url) }
                    .firstOrNull()
                // KMK <--

                if (dbHistory == null) {
                    // KMK -->
                    val chapter = handler.awaitList { episodesQueries.getEpisodeByUrlAndAnimeId(url, manga.id) }
                        .firstOrNull()
                    // KMK <--
                    return@mapNotNull if (chapter == null) {
                        // Chapter doesn't exist; skip
                        null
                    } else {
                        // New history entry
                        History.create().copy(chapterId = chapter._id, readAt = Date(readAt), readDuration = readDuration)
                    }
                }

                // Update history entry
                History.create().copy(
                    id = dbHistory._id,
                    chapterId = dbHistory.episode_id,
                    // A removed entry keeps its 0 instead of becoming null
                    readAt = Date(max(readAt, dbHistory.last_seen?.time ?: 0L)),
                    readDuration = max(readDuration, dbHistory.time_watch) - dbHistory.time_watch,
                )
            }
        // ANK <--

        if (toUpdate.isNotEmpty()) {
            handler.await(true) {
                toUpdate.forEach {
                    historyQueries.upsert(
                        it.chapterId,
                        it.readAt,
                        it.readDuration,
                    )
                }
            }
        }
    }

    private suspend fun restoreTracking(
        manga: Manga,
        backupTracks: List<BackupTracking>,
        // ANK -->
        remoteWins: Boolean = true,
        // ANK <--
    ) {
        val dbTrackByTrackerId = getTracks.await(manga.id).associateBy { it.trackerId }
        // ANK -->
        // A tracker unlinked here that the server has not heard about yet must not be linked again
        val unlinked = if (isSync && backupTracks.isNotEmpty()) {
            handler.awaitList { syncQueries.getPendingDeletionKeys(SyncKind.TRACKING) }.toSet()
        } else {
            emptySet()
        }
        // ANK <--

        val (existingTracks, newTracks) = backupTracks
            // ANK
            .filterNot { "${manga.source}|${manga.url}\u001f${it.syncId}" in unlinked }
            .mapNotNull {
                val track = it.getTrackImpl()
                val dbTrack = dbTrackByTrackerId[track.trackerId]
                    ?: // New track
                    return@mapNotNull track.copy(
                        id = 0, // Let DB assign new ID
                        mangaId = manga.id,
                    )

                if (track.forComparison() == dbTrack.forComparison()) {
                    // Same state; skip
                    return@mapNotNull null
                }

                // ANK -->
                // A synced entry that won carries its tracker state too: status, score and dates changed on
                // another device used to be dropped. Progress never goes back.
                if (isSync) {
                    if (!remoteWins) {
                        // The local entry is newer: keep its status and score, but progress, total and
                        // dates only ever move one way (Komi-kun #43)
                        val merged = dbTrack.copy(
                            lastChapterRead = max(dbTrack.lastChapterRead, track.lastChapterRead),
                            totalChapters = max(dbTrack.totalChapters, track.totalChapters),
                            startDate = listOf(dbTrack.startDate, track.startDate).filter { it > 0 }.minOrNull()
                                ?: dbTrack.startDate,
                            finishDate = max(dbTrack.finishDate, track.finishDate),
                        )
                        return@mapNotNull merged.takeUnless { it == dbTrack }
                    }
                    return@mapNotNull track.copy(
                        id = dbTrack.id,
                        mangaId = dbTrack.mangaId,
                        lastChapterRead = max(dbTrack.lastChapterRead, track.lastChapterRead),
                    )
                }
                // ANK <--
                // Update to an existing track
                dbTrack.copy(
                    remoteId = track.remoteId,
                    libraryId = track.libraryId,
                    lastChapterRead = max(dbTrack.lastChapterRead, track.lastChapterRead),
                )
            }
            .partition { it.id > 0 }

        if (newTracks.isNotEmpty()) {
            insertTrack.awaitAll(newTracks)
        }
        if (existingTracks.isNotEmpty()) {
            handler.await(true) {
                existingTracks.forEach { track ->
                    anime_syncQueries.update(
                        track.mangaId,
                        track.trackerId,
                        track.remoteId,
                        track.libraryId,
                        track.title,
                        track.lastChapterRead,
                        track.totalChapters,
                        track.status,
                        track.score,
                        track.remoteUrl,
                        track.startDate,
                        track.finishDate,
                        track.private,
                        track.id,
                    )
                }
            }
        }
    }

    // SY -->
    /**
     * Restore the categories from Json
     *
     * @param mergeMangaId the merge manga for the references
     * @param backupMergedMangaReferences the list of backup manga references for the merged manga
     */
    private suspend fun restoreMergedMangaReferencesForManga(
        mergeMangaId: Long,
        backupMergedMangaReferences: List<BackupMergedMangaReference>,
    ) {
        // Get merged manga references from file and from db
        val dbMergedMangaReferences = handler.awaitList {
            mergedQueries.selectAll(MergedMangaMapper::map)
        }

        // Iterate over them
        backupMergedMangaReferences.forEach { backupMergedMangaReference ->
            // If the backupMergedMangaReference isn't in the db,
            // remove the id and insert a new backupMergedMangaReference
            // Store the inserted id in the backupMergedMangaReference
            if (dbMergedMangaReferences.none {
                    backupMergedMangaReference.mergeUrl == it.mergeUrl &&
                        backupMergedMangaReference.mangaUrl == it.mangaUrl
                }
            ) {
                // Let the db assign the id
                // KMK -->
                val mergedManga = handler.awaitList {
                    // KMK <--
                    animesQueries.getAnimeByUrlAndSource(
                        backupMergedMangaReference.mangaUrl,
                        backupMergedMangaReference.mangaSourceId,
                        MangaMapper::mapManga,
                    )
                    // KMK -->
                }.firstOrNull()
                    // KMK <--
                    // ANK: a sync may deliver the member later; the row waits for it with no member id
                    ?: if (isSync) null else return@forEach
                backupMergedMangaReference.getMergedMangaReference().run {
                    handler.await {
                        mergedQueries.insert(
                            infoAnime = isInfoManga,
                            getEpisodeUpdates = getChapterUpdates,
                            episodeSortMode = chapterSortMode.toLong(),
                            episodePriority = chapterPriority.toLong(),
                            downloadEpisodes = downloadChapters,
                            mergeId = mergeMangaId,
                            mergeUrl = mergeUrl,
                            animeId = mergedManga?.id,
                            animeUrl = mangaUrl,
                            animeSource = mangaSourceId,
                        )
                    }
                }
            }
        }
    }

    private suspend fun restoreEditedInfo(mangaJson: CustomMangaInfo?) {
        mangaJson ?: return
        setCustomMangaInfo.set(mangaJson)
    }

    private fun BackupManga.getCustomMangaInfo(): CustomMangaInfo? {
        if (customTitle != null ||
            customArtist != null ||
            customAuthor != null ||
            customThumbnailUrl != null ||
            customDescription != null ||
            customGenre != null ||
            customStatus != 0
        ) {
            return CustomMangaInfo(
                id = 0L,
                title = customTitle,
                author = customAuthor,
                artist = customArtist,
                thumbnailUrl = customThumbnailUrl,
                description = customDescription,
                genre = customGenre,
                status = customStatus.takeUnless { it == 0 }?.toLong(),
            )
        }
        return null
    }
    // SY <--

    private fun Track.forComparison() = this.copy(id = 0L, mangaId = 0L)

    /**
     * Restores the excluded scanlators for the manga.
     *
     * @param manga the manga whose excluded scanlators have to be restored.
     * @param excludedScanlators the excluded scanlators to restore.
     */
    private suspend fun restoreExcludedScanlators(
        manga: Manga,
        excludedScanlators: List<String>,
        // ANK -->
        remoteWins: Boolean,
        // ANK <--
    ) {
        // ANK -->
        if (excludedScanlators.isEmpty() && !isSync) return
        // ANK <--
        val existingExcludedScanlators = handler.awaitList {
            excluded_scanlatorsQueries.getExcludedScanlatorsByAnimeId(manga.id)
            // KMK -->
        }.toSet()
        // ANK -->
        val (toInsert, toRemove) = excludedScanlatorChanges(existingExcludedScanlators, excludedScanlators, isSync, remoteWins)
        if (toInsert.isNotEmpty() || toRemove.isNotEmpty()) {
            handler.await(inTransaction = true) {
                // KMK <--
                toInsert.forEach {
                    excluded_scanlatorsQueries.insert(manga.id, it)
                }
                if (toRemove.isNotEmpty()) excluded_scanlatorsQueries.remove(manga.id, toRemove)
            }
        }
        // ANK <--
    }
}

// ANK -->
/**
 * The scanlators to add and to remove. A sync payload that won carries the whole filter, an empty one when the
 * user cleared it, so it replaces the local set. A losing payload changes nothing: adding its scanlators would
 * bring back ones a newer edit removed. A backup only adds (Komi-kun #60).
 */
internal fun excludedScanlatorChanges(
    existing: Set<String>,
    incoming: List<String>,
    isSync: Boolean,
    remoteWins: Boolean,
): Pair<Set<String>, Set<String>> {
    val wanted = incoming.toSet()
    return when {
        !isSync -> wanted - existing to emptySet()
        remoteWins -> wanted - existing to existing - wanted
        else -> emptySet<String>() to emptySet()
    }
}
// ANK <--
