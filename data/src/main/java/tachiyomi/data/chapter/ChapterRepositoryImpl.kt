package tachiyomi.data.chapter

import app.cash.sqldelight.async.coroutines.awaitAsOne
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.flow.Flow
import logcat.LogPriority
import tachiyomi.core.common.util.lang.toLong
import tachiyomi.core.common.util.system.logcat
import tachiyomi.data.Database
import tachiyomi.data.DatabaseHandler
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.chapter.model.ChapterUpdate
import tachiyomi.domain.chapter.repository.ChapterRepository
import tachiyomi.domain.manga.model.Manga

/* ANK --> */ @Inject /* ANK <-- */
class ChapterRepositoryImpl(
    private val handler: DatabaseHandler,
) : ChapterRepository {

    override suspend fun addAll(chapters: List<Chapter>): List<Chapter> {
        return try {
            handler.await(inTransaction = true) {
                chapters.map { insertChapter(it) }
            }
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e)
            emptyList()
        }
    }

    override suspend fun update(chapterUpdate: ChapterUpdate) {
        partialUpdate(chapterUpdate)
    }

    override suspend fun updateAll(chapterUpdates: List<ChapterUpdate>) {
        partialUpdate(*chapterUpdates.toTypedArray())
    }

    private suspend fun partialUpdate(vararg chapterUpdates: ChapterUpdate) {
        handler.await(inTransaction = true) {
            chapterUpdates.forEach { updateChapter(it) }
        }
    }

    // ANK -->
    override suspend fun getWatchTime(mangaIds: List<Long>): Long {
        // Stays well under SQLite's bound-parameter limit
        return mangaIds.chunked(500).sumOf { ids ->
            handler.awaitOne { episodesQueries.getWatchTimeByAnimeIds(ids) }
        }
    }

    // Animiru 48fb087f2 / Mihon: one sync is applied atomically
    override suspend fun syncFromSource(
        removedChapterIds: List<Long>,
        chaptersToAdd: List<Chapter>,
        chapterUpdates: List<ChapterUpdate>,
        queueRemovalsForSync: Boolean,
    ): List<Chapter> {
        return handler.await(inTransaction = true) {
            if (removedChapterIds.isNotEmpty()) {
                // ANK --> queued first: the keys are read from the rows being removed
                if (queueRemovalsForSync) {
                    removedChapterIds.chunked(500).forEach {
                        syncQueries.queueEpisodeDeletionsByIds(System.currentTimeMillis(), it)
                    }
                }
                // ANK <--
                episodesQueries.removeEpisodesWithIds(removedChapterIds)
            }
            val added = chaptersToAdd.map { insertChapter(it) }
            // ANK: stamped, or a delta sync leaves the new episodes out until the next full sync
            added.map { it.id }.chunked(500).forEach { episodesQueries.markAddedFromSource(it) }
            chapterUpdates.forEach { updateChapter(it) }
            added
        }
    }

    private suspend fun Database.insertChapter(chapter: Chapter): Chapter {
        val id = episodesQueries.insertReturningId(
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
        ).awaitAsOne()
        return chapter.copy(id = id)
    }

    private suspend fun Database.updateChapter(chapterUpdate: ChapterUpdate) {
        episodesQueries.update(
            animeId = chapterUpdate.mangaId,
            url = chapterUpdate.url,
            name = chapterUpdate.name,
            scanlator = chapterUpdate.scanlator,
            seen = chapterUpdate.read,
            bookmark = chapterUpdate.bookmark,
            // AY -->
            fillermark = chapterUpdate.fillermark,
            // <-- AY
            lastSecondSeen = chapterUpdate.lastPageRead,
            totalSeconds = chapterUpdate.totalPages,
            episodeNumber = chapterUpdate.chapterNumber,
            sourceOrder = chapterUpdate.sourceOrder,
            dateFetch = chapterUpdate.dateFetch,
            dateUpload = chapterUpdate.dateUpload,
            episodeId = chapterUpdate.id,
            version = chapterUpdate.version,
            // ANK: left as is; forcing 0 made a sync restore's later writes count as local changes
            isSyncing = null,
            // AY -->
            summary = chapterUpdate.summary,
            previewUrl = chapterUpdate.previewUrl,
            // <-- AY
        )
    }
    // ANK <--

    override suspend fun removeChaptersWithIds(chapterIds: List<Long>) {
        try {
            handler.await { episodesQueries.removeEpisodesWithIds(chapterIds) }
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e)
        }
    }

    override suspend fun getChapterByMangaId(mangaId: Long, applyFilter: Boolean): List<Chapter> {
        return handler.awaitList {
            episodesQueries.getEpisodesByAnimeId(
                mangaId,
                applyFilter.toLong(),
                // KMK -->
                Manga.EPISODE_SHOW_NOT_BOOKMARKED,
                Manga.EPISODE_SHOW_BOOKMARKED,
                // KMK <--
                ChapterMapper::mapChapter,
            )
        }
    }

    override suspend fun getScanlatorsByMangaId(mangaId: Long): List<String> {
        return handler.awaitList {
            episodesQueries.getScanlatorsByAnimeId(mangaId) { it.orEmpty() }
        }
    }

    override fun getScanlatorsByMangaIdAsFlow(mangaId: Long): Flow<List<String>> {
        return handler.subscribeToList {
            episodesQueries.getScanlatorsByAnimeId(mangaId) { it.orEmpty() }
        }
    }

    override suspend fun getBookmarkedChaptersByMangaId(mangaId: Long): List<Chapter> {
        return handler.awaitList {
            episodesQueries.getBookmarkedEpisodesByAnimeId(
                mangaId,
                ChapterMapper::mapChapter,
            )
        }
    }

    override suspend fun getChapterById(id: Long): Chapter? {
        return handler.awaitOneOrNull { episodesQueries.getEpisodeById(id, ChapterMapper::mapChapter) }
    }

    override suspend fun getChapterByMangaIdAsFlow(mangaId: Long, applyFilter: Boolean): Flow<List<Chapter>> {
        return handler.subscribeToList {
            episodesQueries.getEpisodesByAnimeId(
                mangaId,
                applyFilter.toLong(),
                // KMK -->
                Manga.EPISODE_SHOW_NOT_BOOKMARKED,
                Manga.EPISODE_SHOW_BOOKMARKED,
                // KMK <--
                ChapterMapper::mapChapter,
            )
        }
    }

    override suspend fun getChapterByUrlAndMangaId(url: String, mangaId: Long): Chapter? {
        return handler.awaitOneOrNull {
            episodesQueries.getEpisodeByUrlAndAnimeId(
                url,
                mangaId,
                ChapterMapper::mapChapter,
            )
        }
    }

    // SY -->
    override suspend fun getChapterByUrl(url: String): List<Chapter> {
        return handler.awaitList { episodesQueries.getEpisodeByUrl(url, ChapterMapper::mapChapter) }
    }

    override suspend fun getMergedChapterByMangaId(mangaId: Long, applyFilter: Boolean): List<Chapter> {
        return handler.awaitList {
            episodesQueries.getMergedEpisodesByAnimeId(
                mangaId,
                applyFilter.toLong(),
                // KMK -->
                Manga.EPISODE_SHOW_NOT_BOOKMARKED,
                Manga.EPISODE_SHOW_BOOKMARKED,
                // KMK <--
                ChapterMapper::mapChapter,
            )
        }
    }

    override suspend fun getMergedChapterByMangaIdAsFlow(
        mangaId: Long,
        applyFilter: Boolean,
    ): Flow<List<Chapter>> {
        return handler.subscribeToList {
            episodesQueries.getMergedEpisodesByAnimeId(
                mangaId,
                applyFilter.toLong(),
                // KMK -->
                Manga.EPISODE_SHOW_NOT_BOOKMARKED,
                Manga.EPISODE_SHOW_BOOKMARKED,
                // KMK <--
                ChapterMapper::mapChapter,
            )
        }
    }

    override suspend fun getScanlatorsByMergeId(mangaId: Long): List<String> {
        return handler.awaitList {
            episodesQueries.getScanlatorsByMergeId(mangaId) { it.orEmpty() }
        }
    }

    override fun getScanlatorsByMergeIdAsFlow(mangaId: Long): Flow<List<String>> {
        return handler.subscribeToList {
            episodesQueries.getScanlatorsByMergeId(mangaId) { it.orEmpty() }
        }
    }
    // SY <--
}
