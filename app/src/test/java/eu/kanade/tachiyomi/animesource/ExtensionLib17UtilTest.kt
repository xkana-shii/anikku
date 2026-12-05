package eu.kanade.tachiyomi.animesource

import eu.kanade.tachiyomi.animesource.model.AnimeRelation
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import eu.kanade.tachiyomi.util.parallelCatchingFlatMapBlocking
import eu.kanade.tachiyomi.util.parallelMapBlocking
import eu.kanade.tachiyomi.util.parallelMapNotNullBlocking
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test

// ANK -->
/** The lib 17 helpers extensions call at runtime: order is kept, and a failing item only drops out where caught. */
class ExtensionLib17UtilTest {

    @Test
    fun `parallel helpers keep the input order`() {
        listOf(3, 1, 2).parallelMapBlocking { it * 10 } shouldBe listOf(30, 10, 20)
        listOf(1, 2, 3).parallelMapNotNullBlocking { it.takeIf { n -> n != 2 } } shouldBe listOf(1, 3)
        listOf(1, 2, 3).parallelCatchingFlatMapBlocking {
            if (it == 2) error("broken") else listOf(it, it)
        } shouldBe listOf(1, 1, 3, 3)
    }

    @Test
    fun `lib 17 runtime classes and methods exist with the lib's JVM names`() {
        val utils = Class.forName("eu.kanade.tachiyomi.util.CoroutinesExtensionsKt")
        listOf("parallelMap", "parallelMapNotNull", "parallelFlatMap", "parallelCatchingFlatMap").forEach { name ->
            utils.methods.any { it.name == name } shouldBe true
            utils.methods.any { it.name == name + "Blocking" } shouldBe true
        }
        val torrent = Class.forName("eu.kanade.tachiyomi.torrentutils.TorrentUtils")
        torrent.methods.filter { it.name == "getTorrentInfo" }.map { it.parameterCount }.sorted() shouldBe listOf(2, 3)
    }

    @Test
    fun `related entries of a lib 17 source come from its own call, named, without a page request`() = runBlocking<Unit> {
        val sequel = SAnime.create().apply {
            url = "/2"
            title = "Sequel"
        }
        val source = object : AnimeHttpSource() {
            override val name = "Related"
            override val baseUrl = "http://localhost"
            override val lang = "en"
            override val supportsLatest = false
            override val supportsRelatedAnime = true
            override suspend fun getRelatedAnimeList(anime: SAnime) =
                listOf(AnimeRelation("Sequel", listOf(sequel)), AnimeRelation("Empty", emptyList()))
        }
        val pushed = mutableListOf<Pair<String, List<SAnime>>>()

        source.getRelatedAnimeListByExtension(SAnime.create().apply { url = "/1" }) { result, _ -> pushed += result }

        pushed shouldBe listOf("Sequel" to listOf(sequel))
    }
}
// ANK <--
