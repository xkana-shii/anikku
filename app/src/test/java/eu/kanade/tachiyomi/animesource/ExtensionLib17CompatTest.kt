package eu.kanade.tachiyomi.animesource

import eu.kanade.tachiyomi.animesource.model.AnimeFilterList
import eu.kanade.tachiyomi.animesource.model.AnimesPage
import eu.kanade.tachiyomi.animesource.model.Hoster
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.animesource.model.SAnimeEpisodeUpdate
import eu.kanade.tachiyomi.animesource.model.SEpisode
import eu.kanade.tachiyomi.animesource.model.Video
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import eu.kanade.tachiyomi.source.getChapterList
import eu.kanade.tachiyomi.source.getMangaDetails
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Test
import java.lang.reflect.Modifier
import kotlin.coroutines.Continuation

// ANK -->
/**
 * Extension lib 17 next to lib 12-16: a lib 17 extension may implement only the combined calls and keep its
 * state in memos, while older extensions only implement the separate calls and build Video and Hoster with
 * the constructors that had no memo.
 */
class ExtensionLib17CompatTest {

    private fun Class<*>.hasMethod(name: String, vararg params: Class<*>) =
        (methods + declaredMethods).any { it.name == name && it.parameterTypes.contentEquals(params) }

    private fun anime(url: String) = SAnime.create().apply {
        this.url = url
        title = url
    }

    private fun episode(url: String) = SEpisode.create().apply {
        this.url = url
        name = url
    }

    /** Implements only what lib 17 requires. */
    private class Lib17Source : AnimeSource {
        override val id = 1L
        override val name = "Lib 17"
        override val supportsLatest = false
        override suspend fun getPopularAnime(page: Int) = AnimesPage(emptyList(), false)
        override suspend fun getLatestUpdates(page: Int) = AnimesPage(emptyList(), false)
        override suspend fun getSearchAnime(page: Int, query: String, filters: AnimeFilterList) =
            AnimesPage(emptyList(), false)

        override suspend fun getAnimeEpisodeUpdate(
            anime: SAnime,
            episodes: List<SEpisode>,
            fetchDetails: Boolean,
            fetchEpisodes: Boolean,
        ): SAnimeEpisodeUpdate {
            // The memo it gets back decides what it fetches
            val key = anime.memo["key"]?.jsonPrimitive?.content ?: "none"
            val details = SAnime.create().apply {
                url = anime.url
                title = "Details for $key"
                memo = JsonObject(mapOf("key" to JsonPrimitive("stored")))
            }
            val list = SEpisode.create().apply {
                url = "/ep/$key"
                name = "1"
                memo = JsonObject(mapOf("ep" to JsonPrimitive(1)))
            }
            return SAnimeEpisodeUpdate(if (fetchDetails) details else anime, if (fetchEpisodes) listOf(list) else episodes)
        }
    }

    /** Implements only the separate calls of lib 12-16. */
    private class Lib16Source : AnimeSource {
        override val id = 2L
        override val name = "Lib 16"
        override suspend fun getAnimeDetails(anime: SAnime) = anime.also { it.title = "Old details" }
        override suspend fun getEpisodeList(anime: SAnime) = listOf(SEpisode.create().apply { url = "/old" })
        override suspend fun getSeasonList(anime: SAnime) = emptyList<SAnime>()
    }

    @Test
    fun `the app's calls reach a lib 17 source and hand its memo back`() = runBlocking<Unit> {
        val source = Lib17Source()

        val details = source.getMangaDetails(anime("/a"))
        details.title shouldBe "Details for none"

        // The app stores the memo and sends it back on the next call
        val next = anime("/a").apply { memo = details.memo }
        source.getMangaDetails(next).title shouldBe "Details for stored"
        source.getChapterList(next).map { it.url } shouldBe listOf("/ep/stored")
        source.getChapterList(next).single().memo["ep"]?.jsonPrimitive?.content shouldBe "1"
    }

    @Test
    fun `the combined calls fall back to the separate calls of older extensions`() = runBlocking<Unit> {
        val source = Lib16Source()

        source.getMangaDetails(anime("/a")).title shouldBe "Old details"
        source.getChapterList(anime("/a")).map { it.url } shouldBe listOf("/old")
        source.getAnimeSeasonUpdate(anime("/a"), emptyList(), fetchDetails = false, fetchSeasons = true)
            .seasons shouldBe emptyList()
    }

    @Test
    fun `the lib 17 members exist with the signatures extensions call`() {
        val cont = Continuation::class.java
        val source = AnimeSource::class.java
        val bool = Boolean::class.javaPrimitiveType!!
        source.hasMethod("getAnimeEpisodeUpdate", SAnime::class.java, List::class.java, bool, bool, cont) shouldBe true
        source.hasMethod("getAnimeSeasonUpdate", SAnime::class.java, List::class.java, bool, bool, cont) shouldBe true
        source.hasMethod("getRelatedAnimeList", SAnime::class.java, cont) shouldBe true
        source.hasMethod("getSupportsRelatedAnime") shouldBe true
        source.hasMethod("getPopularAnime", Int::class.javaPrimitiveType!!, cont) shouldBe true
        source.hasMethod("getFilterList") shouldBe true
        SAnime::class.java.hasMethod("setMemo", JsonObject::class.java) shouldBe true
        SEpisode::class.java.hasMethod("setMemo", JsonObject::class.java) shouldBe true
        AnimeHttpSource::class.java.hasMethod("getHomeUrl") shouldBe true
        // Extensions read JsonObject.EMPTY through this static getter
        Class.forName("mihon.core.common.extensions.JsonObjectKt").getMethod("getJsonObjectEmpty")
    }

    @Test
    fun `a lib 17 http source does not have to implement the old request and parse helpers`() {
        AnimeHttpSource::class.java.declaredMethods
            .filter { Modifier.isAbstract(it.modifiers) }
            .map { it.name } shouldContainExactlyInAnyOrder listOf("getBaseUrl")
    }

    @Test
    fun `lib 16 extensions still find the constructors and copies without a memo`() {
        // Kotlin calls a constructor with defaults through a synthetic one taking a bit mask and a marker
        val marker = Class.forName("kotlin.jvm.internal.DefaultConstructorMarker")
        Video::class.java.declaredConstructors.any {
            it.parameterCount == 16 && it.parameterTypes.last() == marker
        } shouldBe true
        Video::class.java.declaredConstructors.any { it.parameterCount == 14 && it.parameterTypes[0] == String::class.java } shouldBe true
        Video::class.java.declaredMethods.any { it.name == "copy\$default" && it.parameterCount == 17 } shouldBe true
        Hoster::class.java.declaredConstructors.any { it.parameterCount == 5 } shouldBe true
        Hoster::class.java.declaredConstructors.any { it.parameterCount == 7 && it.parameterTypes.last() == marker } shouldBe true
        Hoster::class.java.declaredMethods.any { it.name == "copy\$default" && it.parameterCount == 8 } shouldBe true

        Video("url", "title").memo shouldBe JsonObject(emptyMap())
    }
}
// ANK <--
