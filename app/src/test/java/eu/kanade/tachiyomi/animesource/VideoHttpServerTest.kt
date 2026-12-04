package eu.kanade.tachiyomi.animesource

import eu.kanade.tachiyomi.animesource.model.Track
import eu.kanade.tachiyomi.animesource.model.Video
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

// ANK -->
class VideoHttpServerTest {

    @Test
    fun `only the placeholder host asks for the server`() {
        Video("https://cdn.example/a.m3u8", "1080p").usesHttpServer() shouldBe false
        Video("http://localhost:1080/a.m3u8", "1080p").usesHttpServer() shouldBe false
        Video("http://localhost:1/a.m3u8", "1080p").usesHttpServer() shouldBe true
        Video(
            "https://cdn.example/a.m3u8",
            "1080p",
            subtitleTracks = listOf(Track("http://localhost:1/sub.vtt", "en")),
        ).usesHttpServer() shouldBe true
    }

    @Test
    fun `the placeholder is replaced by the server's port everywhere`() {
        val video = Video(
            "http://localhost:1/a.m3u8",
            "1080p",
            subtitleTracks = listOf(Track("http://localhost:1/sub.vtt", "en")),
            audioTracks = listOf(Track("https://cdn.example/audio.m4a", "ja"), Track("http://localhost:1/b", "en")),
        ).copyHttpServer(41234)

        video.videoUrl shouldBe "http://localhost:41234/a.m3u8"
        video.subtitleTracks.single().url shouldBe "http://localhost:41234/sub.vtt"
        video.audioTracks.map { it.url } shouldBe listOf("https://cdn.example/audio.m4a", "http://localhost:41234/b")
        video.usesHttpServer() shouldBe false
    }
}
// ANK <--
