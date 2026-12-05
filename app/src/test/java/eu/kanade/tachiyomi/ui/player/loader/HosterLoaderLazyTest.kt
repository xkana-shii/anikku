package eu.kanade.tachiyomi.ui.player.loader

import eu.kanade.tachiyomi.animesource.model.Hoster
import eu.kanade.tachiyomi.animesource.model.Video
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test

// ANK -->
class HosterLoaderLazyTest {

    private class LazySource : AnimeHttpSource() {
        override val name = "Lazy"
        override val baseUrl = "http://localhost"
        override val lang = "en"
        override val supportsLatest = false
        val opened = mutableListOf<String>()

        override suspend fun getVideoList(hoster: Hoster): List<Video> {
            opened += hoster.hosterName
            return if (hoster.hosterName == "Empty") {
                emptyList()
            } else {
                listOf(Video(videoUrl = hoster.hosterUrl, videoTitle = hoster.hosterName))
            }
        }
    }

    private fun lazyHoster(name: String) = Hoster(hosterUrl = "http://localhost/$name", hosterName = name, lazy = true)

    @Test
    fun `with only lazy hosters the first one that has a video is used`() = runBlocking<Unit> {
        val source = LazySource()

        val video = HosterLoader.getBestVideo(source, listOf(lazyHoster("Empty"), lazyHoster("Good"), lazyHoster("Later")))

        video?.videoUrl shouldBe "http://localhost/Good"
        source.opened shouldBe listOf("Empty", "Good")
    }

    @Test
    fun `a ready hoster is used without opening lazy ones`() = runBlocking<Unit> {
        val source = LazySource()
        val ready = Hoster(
            hosterUrl = "",
            hosterName = "Ready",
            videoList = listOf(Video(videoUrl = "http://localhost/ready", videoTitle = "Ready")),
        )

        HosterLoader.getBestVideo(source, listOf(lazyHoster("Good"), ready))?.videoUrl shouldBe "http://localhost/ready"
        source.opened shouldBe emptyList()
    }
}
// ANK <--
