// ANK -->
package eu.kanade.tachiyomi.torrentServer

import eu.kanade.tachiyomi.torrentServer.bencode.BencodeParser
import eu.kanade.tachiyomi.torrentServer.bencode.BencodeValue
import eu.kanade.tachiyomi.torrentServer.bencode.BencodeWriter
import eu.kanade.tachiyomi.torrentServer.model.FileStat
import eu.kanade.tachiyomi.torrentServer.model.Torrent
import okio.HashingSink
import okio.blackholeSink
import okio.buffer
import java.io.InputStream

/** Reads a .torrent file's details without the torrent server (Aniyomi 122a773b2b). */
object TorrentFileParser {

    fun parse(content: InputStream): Torrent {
        try {
            val root = BencodeParser.parse(content) as BencodeValue.Dictionary
            val info = root.getByString("info") as BencodeValue.Dictionary
            val title = (info.getByString("name") as BencodeValue.ByteString).toUTF8String()

            val trackers = buildList {
                root.getByString("announce")?.let { add((it as BencodeValue.ByteString).toUTF8String()) }
                (root.getByString("announce-list") as BencodeValue.List?)?.value?.forEach { tier ->
                    (tier as BencodeValue.List).value.forEach { add((it as BencodeValue.ByteString).toUTF8String()) }
                }
            }

            val length = info.getByString("length") as BencodeValue.Integer?
            val files = info.getByString("files") as BencodeValue.List?
            val fileStats = when {
                length != null && files == null -> listOf(FileStat(null, title, length.value))
                files != null && length == null -> files.value.mapIndexed { i, file ->
                    file as BencodeValue.Dictionary
                    FileStat(
                        // The server numbers files from 1
                        id = i + 1,
                        path = (file.getByString("path") as BencodeValue.List).value
                            .joinToString("/") { (it as BencodeValue.ByteString).toUTF8String() },
                        length = (file.getByString("length") as BencodeValue.Integer).value,
                    )
                }
                else -> throw IllegalArgumentException("Invalid torrent file")
            }

            return Torrent(
                title = title,
                hash = infoHash(info),
                torrent_size = fileStats.sumOf { it.length },
                trackers = trackers,
                file_stats = fileStats,
            )
        } catch (e: ClassCastException) {
            throw IllegalArgumentException("Invalid torrent file", e)
        }
    }

    private fun infoHash(info: BencodeValue): String {
        val sink = HashingSink.sha1(blackholeSink())
        sink.buffer().outputStream().use { BencodeWriter.write(info, it) }
        return sink.hash.hex()
    }
}
// ANK <--
