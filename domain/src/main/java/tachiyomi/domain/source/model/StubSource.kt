package tachiyomi.domain.source.model

import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.animesource.model.SEpisode
import eu.kanade.tachiyomi.animesource.model.Video
import eu.kanade.tachiyomi.source.Source

class StubSource(
    override val id: Long,
    override val lang: String,
    override val name: String,
) : Source {

    override suspend fun getAnimeDetails(anime: SAnime): SAnime =
        throw SourceNotInstalledException()

    override suspend fun getEpisodeList(anime: SAnime): List<SEpisode> =
        throw SourceNotInstalledException()

    // AY -->
    override suspend fun getSeasonList(anime: SAnime): List<SAnime> =
        throw SourceNotInstalledException()
    // <-- AY

    override suspend fun getVideoList(episode: SEpisode): List<Video> =
        throw SourceNotInstalledException()

    // KMK -->
    override suspend fun getRelatedAnimeList(
        anime: SAnime,
        exceptionHandler: (Throwable) -> Unit,
        pushResults: suspend (relatedAnime: Pair<String, List<SAnime>>, completed: Boolean) -> Unit,
    ) = throw SourceNotInstalledException()
    // KMK <--

    // ANK --> a backup carries only the source's name, so a restored stub has no language; the name reads better
    // than the id until the extension is installed and replaces the stub (Komi-kun #74)
    override fun toString(): String = when {
        name.isBlank() -> id.toString()
        lang.isBlank() -> name
        else -> "$name (${lang.uppercase()})"
    }
    // ANK <--

    companion object {
        fun from(source: Source): StubSource {
            return StubSource(id = source.id, lang = source.lang, name = source.name)
        }
    }
}

class SourceNotInstalledException : Exception()
