package eu.kanade.tachiyomi.source

import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga

typealias Source = eu.kanade.tachiyomi.animesource.AnimeSource

// ANK -->
// Through the combined lib 17 calls: a lib 17 extension may implement only those, and their defaults call the
// separate ones older extensions implement
suspend fun Source.getMangaDetails(manga: SManga): SManga =
    getAnimeEpisodeUpdate(manga, emptyList(), fetchDetails = true, fetchEpisodes = false).anime

suspend fun Source.getChapterList(manga: SManga): List<SChapter> =
    getAnimeEpisodeUpdate(manga, emptyList(), fetchDetails = false, fetchEpisodes = true).episodes

suspend fun Source.getSeasons(manga: SManga): List<SManga> =
    getAnimeSeasonUpdate(manga, emptyList(), fetchDetails = false, fetchSeasons = true).seasons
// ANK <--
