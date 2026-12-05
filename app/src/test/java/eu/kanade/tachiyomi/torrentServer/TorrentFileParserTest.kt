package eu.kanade.tachiyomi.torrentServer

import eu.kanade.tachiyomi.torrentServer.model.FileStat
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

// ANK -->
class TorrentFileParserTest {

    private fun parse(content: String) = TorrentFileParser.parse(content.byteInputStream())

    @Test
    fun `a single-file torrent gives its name, size, trackers and info hash`() {
        val torrent = parse(
            "d8:announce19:udp://t.example:1/a4:infod6:lengthi18e4:name8:clip.mkv" +
                "12:piece lengthi16384e6:pieces20:aaaaaaaaaaaaaaaaaaaaee",
        )
        torrent.title shouldBe "clip.mkv"
        torrent.hash shouldBe "4d4864dc17ced099552fe39a6be8984ae433e4ba"
        torrent.torrent_size shouldBe 18
        torrent.trackers shouldBe listOf("udp://t.example:1/a")
        torrent.file_stats shouldBe listOf(FileStat(null, "clip.mkv", 18))
    }

    @Test
    fun `a multi-file torrent numbers its files from 1 and joins their paths`() {
        val torrent = parse(
            "d8:announce19:udp://t.example:1/a13:announce-listll19:udp://t.example:1/ael20:https://t2.example/aee" +
                "4:infod5:filesld6:lengthi4e4:pathl2:S16:e1.mkveed6:lengthi2e4:pathl6:e2.mkveee4:name4:Show" +
                "12:piece lengthi16384e6:pieces20:aaaaaaaaaaaaaaaaaaaaee",
        )
        torrent.hash shouldBe "c692b30021f848cbe3295b9576633422ec892225"
        torrent.torrent_size shouldBe 6
        torrent.trackers shouldBe listOf("udp://t.example:1/a", "udp://t.example:1/a", "https://t2.example/a")
        torrent.file_stats shouldBe listOf(FileStat(1, "S1/e1.mkv", 4), FileStat(2, "e2.mkv", 2))
    }

    @Test
    fun `anything else is refused`() {
        shouldThrow<IllegalArgumentException> { parse("d4:infod4:name1:xee") }
        shouldThrow<IllegalArgumentException> { parse("<html></html>") }
    }
}
// ANK <--
