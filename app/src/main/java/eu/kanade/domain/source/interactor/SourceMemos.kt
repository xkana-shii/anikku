package eu.kanade.domain.source.interactor

import dev.zacsweers.metro.Inject
import eu.kanade.domain.episode.model.toSEpisode
import eu.kanade.domain.manga.model.toSManga
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.animesource.model.SEpisode
import eu.kanade.tachiyomi.di.applicationGraph
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.getChapterList
import eu.kanade.tachiyomi.source.getMangaDetails
import eu.kanade.tachiyomi.source.getSeasons
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import mihon.core.common.extensions.toJsonObjectOrEmpty
import tachiyomi.domain.episode.model.Episode
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.PendingSourceMemos
import tachiyomi.domain.manga.repository.SourceMemoRepository

// ANK -->
/**
 * Extension lib 17 memos: the state an extension returns with an entry or an episode is stored here and handed
 * back on the next call. A returned empty memo leaves the stored one alone, since older extensions never set it.
 */
@Inject
class SourceMemos(
    private val repository: SourceMemoRepository,
) {

    /** [anime] with the memo stored for [manga], or the one its browse result carried. */
    suspend fun attach(manga: Manga, anime: SAnime): SAnime {
        val memo = repository.getAnimeMemo(manga.id)
            ?: PendingSourceMemos.take(manga.source, manga.url)?.also { repository.setAnimeMemo(manga.id, it) }
        memo?.let { anime.memo = it.toJsonObjectOrEmpty() }
        return anime
    }

    /** The source copy of [manga] with its memo, for a call into the source. */
    suspend fun sourceCopy(manga: Manga): SAnime = attach(manga, manga.toSManga())

    suspend fun attach(episodeId: Long, episode: SEpisode): SEpisode {
        repository.getEpisodeMemo(episodeId)?.let { episode.memo = it.toJsonObjectOrEmpty() }
        return episode
    }

    suspend fun save(animeId: Long, anime: SAnime) {
        if (anime.memo.isNotEmpty()) repository.setAnimeMemo(animeId, anime.memo.toString())
    }

    /** Saves the memos of [episodes] for the stored episodes with the same url. */
    suspend fun saveEpisodes(animeId: Long, episodes: List<SEpisode>, idsByUrl: Map<String, Long>) {
        val memos = episodes.filter { it.memo.isNotEmpty() }
            .mapNotNull { episode -> idsByUrl[episode.url]?.let { it to episode.memo.toString() } }
            .toMap()
        repository.setEpisodeMemos(animeId, memos)
    }
}

/** The source's details for [manga], with its stored memo; the returned memo is saved. */
suspend fun Source.getRemoteDetails(manga: Manga): SManga {
    val memos = applicationGraph.sourceMemos
    return getMangaDetails(memos.sourceCopy(manga)).also { memos.save(manga.id, it) }
}

/** The source's episodes for [manga], with its stored memo; their memos are saved by the episode sync. */
suspend fun Source.getRemoteEpisodes(manga: Manga): List<SChapter> =
    getChapterList(applicationGraph.sourceMemos.sourceCopy(manga))

suspend fun Source.getRemoteSeasons(manga: Manga): List<SManga> =
    getSeasons(applicationGraph.sourceMemos.sourceCopy(manga))

/** The source copy of [episode] with its stored memo, for a hoster or video call. */
suspend fun Episode.toSourceEpisode(): SEpisode = applicationGraph.sourceMemos.attach(id, toSEpisode())
// ANK <--
