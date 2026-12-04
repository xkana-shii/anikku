package eu.kanade.tachiyomi.animesource

import eu.kanade.tachiyomi.animesource.model.Hoster
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.animesource.model.SEpisode
import eu.kanade.tachiyomi.animesource.model.ThumbnailInfo
import eu.kanade.tachiyomi.animesource.model.TileInfo
import eu.kanade.tachiyomi.animesource.model.Video
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import io.kotest.matchers.collections.shouldContainAll
import io.kotest.matchers.shouldBe
import okhttp3.Headers
import org.junit.jupiter.api.Test
import kotlin.coroutines.Continuation

// ANK -->
/**
 * The members yuzono/anime-extensions call or override (lib 14 to 16 and its keiyoushi.source.AniSource
 * base, including the @AnikkuOnly related-anime API). An extension built against them fails with
 * NoSuchMethodError or AbstractMethodError if one goes missing here. See AGENTS.md.
 */
class ExtensionLibContractTest {

    private fun Class<*>.methodNames() = (methods + declaredMethods).map { it.name }.toSet()

    private fun Class<*>.hasMethod(name: String, vararg params: Class<*>) =
        (methods + declaredMethods).any { it.name == name && it.parameterTypes.contentEquals(params) }

    @Test
    fun `the source interfaces keep the lib members`() {
        AnimeSource::class.java.methodNames() shouldContainAll listOf(
            "getId",
            "getName",
            "getLang",
            "getAnimeDetails",
            "getEpisodeList",
            "getSeasonList",
            "getHosterList",
            "getVideoList",
        )
        AnimeCatalogueSource::class.java.methodNames() shouldContainAll listOf(
            "getSupportsLatest", "getPopularAnime", "getSearchAnime", "getLatestUpdates", "getFilterList",
            // @AnikkuOnly
            "getSupportsRelatedAnimes", "getDisableRelatedAnimesBySearch", "getDisableRelatedAnimes",
            "getRelatedAnimeList", "getRelatedAnimeListByExtension", "fetchRelatedAnimeList",
            "stripKeywordForRelatedAnimes", "getRelatedAnimeListBySearch",
        )
    }

    @Test
    fun `the http source keeps the request and parse hooks extensions override`() {
        val http = AnimeHttpSource::class.java
        http.methodNames() shouldContainAll listOf(
            "getBaseUrl", "getClient", "getHeaders", "headersBuilder", "getVersionId",
            "popularAnimeRequest", "popularAnimeParse", "searchAnimeRequest", "searchAnimeParse",
            "latestUpdatesRequest", "latestUpdatesParse", "animeDetailsRequest", "animeDetailsParse",
            "relatedAnimeListRequest", "relatedAnimeListParse", "episodeListRequest", "episodeListParse",
            "seasonListRequest", "seasonListParse", "hosterListRequest", "hosterListParse",
            "videoListRequest", "videoListParse", "videoUrlRequest", "videoUrlParse", "getVideoUrl",
            "getAnimeUrl", "getEpisodeUrl", "prepareNewEpisode", "sortVideos", "setUrlWithoutDomain",
        )
        http.hasMethod("getHosterList", SEpisode::class.java, Continuation::class.java) shouldBe true
        http.hasMethod("getVideoList", Hoster::class.java, Continuation::class.java) shouldBe true
        http.hasMethod("getSeasonList", SAnime::class.java, Continuation::class.java) shouldBe true
        // Seek thumbnails (lib 17): yuzono's AniSource overrides both
        http.hasMethod("getVideoThumbnails", Video::class.java, Continuation::class.java) shouldBe true
        http.hasMethod("getImageTile", String::class.java, Continuation::class.java) shouldBe true
        ThumbnailInfo::class.java.constructors.any { it.parameterCount == 2 } shouldBe true
        TileInfo::class.java.constructors.any { it.parameterCount == 6 } shouldBe true
    }

    @Test
    fun `the video constructor extensions call keeps its parameters`() {
        val primary = listOf(
            String::class.java, String::class.java, Integer::class.java, Integer::class.java, Headers::class.java,
            Boolean::class.javaPrimitiveType, List::class.java, List::class.java, List::class.java, List::class.java,
            List::class.java, List::class.java, String::class.java, Boolean::class.javaPrimitiveType,
        )
        Video::class.java.constructors.any { it.parameterTypes.toList() == primary } shouldBe true
        // The deprecated (url, quality, videoUrl, headers, subtitleTracks, audioTracks) one older extensions use
        val legacy = listOf(
            String::class.java,
            String::class.java,
            String::class.java,
            Headers::class.java,
            List::class.java,
            List::class.java,
        )
        Video::class.java.constructors.any { it.parameterTypes.toList() == legacy } shouldBe true
    }
}
// ANK <--
