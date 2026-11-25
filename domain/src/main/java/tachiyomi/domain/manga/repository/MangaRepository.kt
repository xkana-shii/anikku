package tachiyomi.domain.manga.repository

import aniyomi.domain.anime.SeasonAnime
import kotlinx.coroutines.flow.Flow
import tachiyomi.domain.anime.model.Anime
import tachiyomi.domain.library.model.LibraryManga
import tachiyomi.domain.manga.model.CustomMangaInfo
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaUpdate
import tachiyomi.domain.manga.model.MangaWithChapterCount
import tachiyomi.domain.source.model.DeletableAnime

interface MangaRepository {

    suspend fun getMangaById(id: Long): Manga

    suspend fun getMangaByIdAsFlow(id: Long): Flow<Manga>

    suspend fun getMangaByUrlAndSourceId(url: String, sourceId: Long): Manga?

    fun getMangaByUrlAndSourceIdAsFlow(url: String, sourceId: Long): Flow<Manga?>

    suspend fun getFavorites(): List<Manga>

    suspend fun getReadMangaNotInLibrary(): List<Manga>

    suspend fun getLibraryManga(): List<LibraryManga>

    fun getLibraryMangaAsFlow(): Flow<List<LibraryManga>>

    fun getFavoritesBySourceId(sourceId: Long): Flow<List<Manga>>

    suspend fun getDuplicateLibraryManga(id: Long, title: String): List<MangaWithChapterCount>

    suspend fun getUpcomingManga(statuses: Set<Long>): Flow<List<Manga>>

    suspend fun resetViewerFlags(): Boolean

    suspend fun setMangaCategories(mangaId: Long, categoryIds: List<Long>)

    suspend fun update(update: MangaUpdate): Boolean

    suspend fun updateAll(mangaUpdates: List<MangaUpdate>): Boolean

    suspend fun insertNetworkManga(manga: List<Manga>, updateInfo: Boolean = true): List<Manga>

    // SY -->
    suspend fun getMangaBySourceId(sourceId: Long): List<Manga>

    suspend fun getAll(): List<Manga>

    suspend fun deleteManga(mangaId: Long, /* ANK --> */ queueForSync: Boolean = false /* ANK <-- */)

    suspend fun getReadMangaNotInLibraryView(): List<LibraryManga>
    // SY <--

    // AY -->
    suspend fun getAnimeSeasonsById(parentId: Long): List<SeasonAnime>

    fun getAnimeSeasonsByIdAsFlow(parentId: Long): Flow<List<SeasonAnime>>

    suspend fun removeParentIdByIds(animeIds: List<Long>)

    // ANK -->
    /** Stores the user's edits for one entry; null fields are cleared. */
    suspend fun updateCustomInfo(info: CustomMangaInfo)

    /** Stores the edits of several entries in one transaction. */
    suspend fun updateCustomInfoAll(infos: List<CustomMangaInfo>)

    /** Unlinks removed seasons and applies season updates in one transaction. Throws if any step fails. */
    suspend fun syncSeasonsFromSource(removedSeasonIds: List<Long>, seasonUpdates: List<MangaUpdate>)
    // ANK <--

    fun getDeletableParentAnime(): Flow<List<DeletableAnime>>

    suspend fun getChildrenByParentId(parentId: Long): List<Anime>
    // <-- AY

    // ANK -->
    suspend fun getChildrenByParentIds(parentIds: List<Long>): List<Anime>
    // ANK <--
}
