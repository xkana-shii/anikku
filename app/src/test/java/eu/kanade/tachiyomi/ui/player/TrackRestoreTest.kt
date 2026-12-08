package eu.kanade.tachiyomi.ui.player

import eu.kanade.tachiyomi.animesource.model.Track
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

// ANK -->
class TrackRestoreTest {

    private val english = TrackNode(id = 1, type = "audio", lang = "eng", title = "English")
    private val japanese = TrackNode(id = 2, type = "audio", lang = "jpn", title = "Japanese")
    private val externalNode = TrackNode(id = 3, type = "audio", title = "${VideoTrack.TRACK_TITLE_TAG}=0")
    private val externalTrack = Track("https://example.org/dub.m4a", "Dub")

    @Test
    fun `an embedded track is found again in the reloaded file`() {
        val key = TrackRestore.keyOf(2, "audio", listOf(english, japanese), emptyList())
        val candidates = listOf(VideoTrack.Internal(english), VideoTrack.Internal(japanese))

        TrackRestore.choose(key, candidates) { candidates.first() } shouldBe VideoTrack.Internal(japanese)
    }

    @Test
    fun `an external track is named by its url, not its per-load id`() {
        val key = TrackRestore.keyOf(3, "audio", listOf(english, externalNode), listOf(externalTrack.url))
        val candidates = listOf(VideoTrack.Internal(english), VideoTrack.External(externalTrack, 0))

        TrackRestore.choose(key, candidates) { null } shouldBe VideoTrack.External(externalTrack, 0)
    }

    @Test
    fun `a track switched off stays off`() {
        val key = TrackRestore.keyOf(null, "audio", listOf(english), emptyList())

        key shouldBe TrackRestore.NONE
        TrackRestore.choose(key, listOf(VideoTrack.Internal(english))) { VideoTrack.Internal(english) } shouldBe null
    }

    @Test
    fun `the preferred track is used when nothing was saved or the saved one is gone`() {
        val candidates = listOf(VideoTrack.Internal(english))

        TrackRestore.choose(null, candidates) { candidates.first() } shouldBe candidates.first()
        TrackRestore.choose("i:9|kor|Korean", candidates) { candidates.first() } shouldBe candidates.first()
    }

    @Test
    fun `a selection mpv has not listed yet is not saved`() {
        TrackRestore.keyOf(5, "audio", listOf(english), emptyList()) shouldBe null
    }

    @Test
    fun `a video or subtitle track sharing the id is never taken for the audio track`() {
        val video = TrackNode(id = 1, type = "video")
        val subtitle = TrackNode(id = 1, type = "sub", lang = "eng", title = "English")

        TrackRestore.keyOf(1, "audio", listOf(video, subtitle, english), emptyList()) shouldBe "i:1|eng|English"
        TrackRestore.keyOf(1, "sub", listOf(video, english, subtitle), emptyList()) shouldBe "i:1|eng|English"
        TrackRestore.keyOf(1, "audio", listOf(video, subtitle), emptyList()) shouldBe null
    }

    @Test
    fun `a renumbered track is found by its language and title only when they name one track`() {
        val moved = VideoTrack.Internal(japanese.copy(id = 5))
        val twin = VideoTrack.Internal(japanese.copy(id = 6))

        TrackRestore.choose("i:2|jpn|Japanese", listOf(VideoTrack.Internal(english), moved)) { null } shouldBe moved
        TrackRestore.choose("i:2|jpn|Japanese", listOf(moved, twin)) { null } shouldBe null
        TrackRestore.choose("i:2||", listOf(VideoTrack.Internal(TrackNode(id = 5, type = "audio")))) { null } shouldBe null
    }
}
// ANK <--
