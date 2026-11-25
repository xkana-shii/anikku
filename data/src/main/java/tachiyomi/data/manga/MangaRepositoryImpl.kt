package tachiyomi.data.manga

import aniyomi.domain.anime.SeasonAnime
import app.cash.sqldelight.async.coroutines.awaitAsOne
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.flow.Flow
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.data.Database
import tachiyomi.data.DatabaseHandler
import tachiyomi.data.FetchTypeColumnAdapter
import tachiyomi.data.StringListColumnAdapter
import tachiyomi.data.UpdateStrategyColumnAdapter
import tachiyomi.domain.library.model.LibraryManga
import tachiyomi.domain.manga.model.CustomMangaInfo
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaUpdate
import tachiyomi.domain.manga.model.MangaWithChapterCount
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.source.model.DeletableAnime
import java.time.LocalDate
import java.time.ZoneId

/* ANK --> */ @Inject /* ANK <-- */
class MangaRepositoryImpl(
    private val handler: DatabaseHandler,
) : MangaRepository {

    override suspend fun getMangaById(id: Long): Manga {
        return handler.awaitOne { animesQueries.getAnimeById(id, MangaMapper::mapManga) }
    }

    override suspend fun getMangaByIdAsFlow(id: Long): Flow<Manga> {
        return handler.subscribeToOne { animesQueries.getAnimeById(id, MangaMapper::mapManga) }
    }

    override suspend fun getMangaByUrlAndSourceId(url: String, sourceId: Long): Manga? {
        return handler.awaitOneOrNull {
            animesQueries.getAnimeByUrlAndSource(
                url,
                sourceId,
                MangaMapper::mapManga,
            )
        }
    }

    override fun getMangaByUrlAndSourceIdAsFlow(url: String, sourceId: Long): Flow<Manga?> {
        return handler.subscribeToOneOrNull {
            animesQueries.getAnimeByUrlAndSource(
                url,
                sourceId,
                MangaMapper::mapManga,
            )
        }
    }

    override suspend fun getFavorites(): List<Manga> {
        return handler.awaitList { animesQueries.getFavorites(MangaMapper::mapManga) }
    }

    override suspend fun getReadMangaNotInLibrary(): List<Manga> {
        return handler.awaitList { animesQueries.getSeenAnimeNotInLibrary(MangaMapper::mapManga) }
    }

    override suspend fun getLibraryManga(): List<LibraryManga> {
        return handler.awaitList { libraryViewQueries.library(MangaMapper::mapLibraryManga) }
    }

    override fun getLibraryMangaAsFlow(): Flow<List<LibraryManga>> {
        return handler.subscribeToList { libraryViewQueries.library(MangaMapper::mapLibraryManga) }
    }

    override fun getFavoritesBySourceId(sourceId: Long): Flow<List<Manga>> {
        return handler.subscribeToList { animesQueries.getFavoriteBySourceId(sourceId, MangaMapper::mapManga) }
    }

    override suspend fun getDuplicateLibraryManga(id: Long, title: String): List<MangaWithChapterCount> {
        return handler.awaitList {
            animesQueries.getDuplicateLibraryAnime(id, title, MangaMapper::mapMangaWithChapterCount)
        }
    }

    override suspend fun getUpcomingManga(statuses: Set<Long>): Flow<List<Manga>> {
        val epochMillis = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toEpochSecond() * 1000
        return handler.subscribeToList {
            animesQueries.getUpcomingAnime(epochMillis, statuses, MangaMapper::mapManga)
        }
    }

    override suspend fun resetViewerFlags(): Boolean {
        return try {
            handler.await { animesQueries.resetViewerFlags() }
            true
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e)
            false
        }
    }

    override suspend fun setMangaCategories(mangaId: Long, categoryIds: List<Long>) {
        handler.await(inTransaction = true) {
            animes_categoriesQueries.deleteAnimeCategoryByAnimeId(mangaId)
            categoryIds.map { categoryId ->
                animes_categoriesQueries.insert(mangaId, categoryId)
            }
        }
    }

    override suspend fun update(update: MangaUpdate): Boolean {
        return try {
            partialUpdate(update)
            true
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e)
            false
        }
    }

    override suspend fun updateAll(mangaUpdates: List<MangaUpdate>): Boolean {
        return try {
            partialUpdate(*mangaUpdates.toTypedArray())
            true
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e)
            false
        }
    }

    override suspend fun insertNetworkManga(manga: List<Manga>, updateInfo: Boolean): List<Manga> {
        return handler.await(inTransaction = true) {
            manga.map {
                animesQueries.insertNetworkAnime(
                    source = it.source,
                    url = it.url,
                    // SY -->
                    title = it.ogTitle,
                    artist = it.ogArtist,
                    author = it.ogAuthor,
                    thumbnailUrl = it.ogThumbnailUrl,
                    description = it.ogDescription,
                    genre = it.ogGenre,
                    status = it.ogStatus,
                    // SY <--
                    // AY -->
                    backgroundUrl = it.backgroundUrl,
                    // <-- AY
                    favorite = it.favorite,
                    lastUpdate = it.lastUpdate,
                    nextUpdate = it.nextUpdate,
                    calculateInterval = it.fetchInterval.toLong(),
                    initialized = it.initialized,
                    viewerFlags = it.viewerFlags,
                    chapterFlags = it.chapterFlags,
                    coverLastModified = it.coverLastModified,
                    // AY -->
                    backgroundLastModified = it.backgroundLastModified,
                    // <-- AY
                    dateAdded = it.dateAdded,
                    updateStrategy = it.updateStrategy,
                    version = it.version,
                    // AY -->
                    fetchType = it.fetchType,
                    parentId = it.parentId,
                    seasonFlags = it.seasonFlags,
                    seasonNumber = it.seasonNumber,
                    seasonSourceOrder = it.seasonSourceOrder,
                    // <-- AY
                    // SY -->
                    updateTitle = it.ogTitle.isNotBlank(),
                    updateCover = !it.ogThumbnailUrl.isNullOrBlank(),
                    // SY <--
                    updateDetails = it.initialized,
                    // KMK -->
                    updateInfo = updateInfo,
                    // KMK <--
                    mapper = MangaMapper::mapManga,
                )
                    .awaitAsOne()
            }
        }
    }

    // AY -->
    override suspend fun getAnimeSeasonsById(parentId: Long): List<SeasonAnime> {
        return handler.awaitList { animeseasonsViewQueries.getAnimeSeasonsById(parentId, MangaMapper::mapSeasonAnime) }
    }

    override fun getAnimeSeasonsByIdAsFlow(parentId: Long): Flow<List<SeasonAnime>> {
        return handler.subscribeToList {
            animeseasonsViewQueries.getAnimeSeasonsById(parentId, MangaMapper::mapSeasonAnime)
        }
    }

    override suspend fun removeParentIdByIds(animeIds: List<Long>) {
        try {
            handler.await { animesQueries.removeParentIdByIds(animeIds) }
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e)
        }
    }

    // ANK -->
    override suspend fun updateCustomInfo(info: CustomMangaInfo) {
        handler.await { writeCustomInfo(info) }
    }

    override suspend fun updateCustomInfoAll(infos: List<CustomMangaInfo>) {
        handler.await(inTransaction = true) { infos.forEach { writeCustomInfo(it) } }
    }

    private suspend fun Database.writeCustomInfo(info: CustomMangaInfo) {
        animesQueries.updateCustomInfo(
            title = info.title,
            author = info.author,
            artist = info.artist,
            thumbnailUrl = info.thumbnailUrl,
            description = info.description,
            genre = info.genre,
            status = info.status,
            animeId = info.id,
        )
    }

    // Animiru 48fb087f2: a season sync lands together or not at all
    override suspend fun syncSeasonsFromSource(removedSeasonIds: List<Long>, seasonUpdates: List<MangaUpdate>) {
        handler.await(inTransaction = true) {
            if (removedSeasonIds.isNotEmpty()) {
                animesQueries.removeParentIdByIds(removedSeasonIds)
            }
            if (seasonUpdates.isNotEmpty()) {
                partialUpdate(*seasonUpdates.toTypedArray())
            }
        }
    }
    // ANK <--

    override fun getDeletableParentAnime(): Flow<List<DeletableAnime>> {
        return handler.subscribeToList {
            animedeletableViewQueries.getDeletableParentAnime(MangaMapper::mapDeletableAnime)
        }
    }

    override suspend fun getChildrenByParentId(parentId: Long): List<Manga> {
        return handler.awaitList { animesQueries.getChildrenByParentId(parentId, MangaMapper::mapManga) }
    }
    // <-- AY

    // ANK -->
    override suspend fun getChildrenByParentIds(parentIds: List<Long>): List<Manga> {
        return handler.awaitList { animesQueries.getChildrenByParentIds(parentIds, MangaMapper::mapManga) }
    }
    // ANK <--

    private suspend fun partialUpdate(vararg mangaUpdates: MangaUpdate) {
        handler.await(inTransaction = true) {
            mangaUpdates.forEach { value ->
                animesQueries.update(
                    source = value.source,
                    url = value.url,
                    artist = value.artist,
                    author = value.author,
                    description = value.description,
                    genre = value.genre,
                    title = value.title,
                    status = value.status,
                    thumbnailUrl = value.thumbnailUrl,
                    // AY -->
                    backgroundUrl = value.backgroundUrl,
                    // <-- AY
                    favorite = value.favorite,
                    lastUpdate = value.lastUpdate,
                    nextUpdate = value.nextUpdate,
                    calculateInterval = value.fetchInterval?.toLong(),
                    initialized = value.initialized,
                    viewer = value.viewerFlags,
                    episodeFlags = value.chapterFlags,
                    coverLastModified = value.coverLastModified,
                    // AY -->
                    backgroundLastModified = value.backgroundLastModified,
                    // <-- AY
                    dateAdded = value.dateAdded,
                    animeId = value.id,
                    updateStrategy = value.updateStrategy,
                    version = value.version,
                    // ANK: left as is; forcing 0 made a sync restore's later writes count as local changes
                    isSyncing = null,
                    notes = value.notes,
                    // AY -->
                    fetchType = value.fetchType,
                    parentId = value.parentId,
                    seasonFlags = value.seasonFlags,
                    seasonNumber = value.seasonNumber,
                    seasonSourceOrder = value.seasonSourceOrder,
                    // <-- AY
                )
            }
        }
    }

    // SY -->
    override suspend fun getMangaBySourceId(sourceId: Long): List<Manga> {
        return handler.awaitList { animesQueries.getBySource(sourceId, MangaMapper::mapManga) }
    }

    override suspend fun getAll(): List<Manga> {
        return handler.awaitList { animesQueries.getAll(MangaMapper::mapManga) }
    }

    override suspend fun deleteManga(mangaId: Long, queueForSync: Boolean) {
        // ANK -->
        handler.await(inTransaction = true) {
            if (queueForSync) syncQueries.queueAnimeDeletionsByIds(System.currentTimeMillis(), listOf(mangaId))
            animesQueries.deleteById(mangaId)
        }
        // ANK <--
    }

    override suspend fun getReadMangaNotInLibraryView(): List<LibraryManga> {
        return handler.awaitList { libraryViewQueries.seenAnimeNonLibrary(MangaMapper::mapLibraryManga) }
    }
    // SY <--
}
