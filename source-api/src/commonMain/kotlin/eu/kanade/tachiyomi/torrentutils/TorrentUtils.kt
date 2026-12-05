package eu.kanade.tachiyomi.torrentutils

import eu.kanade.tachiyomi.torrentServer.TorrentServerApi
import eu.kanade.tachiyomi.torrentutils.model.DeadTorrentException
import eu.kanade.tachiyomi.torrentutils.model.TorrentFile
import eu.kanade.tachiyomi.torrentutils.model.TorrentInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.SocketTimeoutException

object TorrentUtils {
    // ANK --> lib 17 made this suspend; the blocking form stays for lib 16 and older
    suspend fun getTorrentInfo(url: String, title: String): TorrentInfo = withContext(Dispatchers.IO) {
        getTorrentInfoBlocking(url, title)
    }

    @Deprecated("Lib 16 and older", level = DeprecationLevel.HIDDEN)
    @JvmName("getTorrentInfo")
    fun getTorrentInfoLegacy(url: String, title: String): TorrentInfo = getTorrentInfoBlocking(url, title)

    private fun getTorrentInfoBlocking(
        // ANK <--
        url: String,
        title: String,
    ): TorrentInfo {
        @Suppress("SwallowedException")
        try {
            val torrent = TorrentServerApi.addTorrent(url, title, "", "", false)
            return TorrentInfo(
                torrent.title,
                torrent.file_stats?.map { file ->
                    TorrentFile(file.path, file.id ?: 0, file.length, torrent.hash!!, torrent.trackers ?: emptyList())
                } ?: emptyList(),
                torrent.hash!!,
                // ANK: a magnet has no size until its metadata arrives (Aniyomi 4b5b90a374)
                torrent.torrent_size ?: -1,
                torrent.trackers ?: emptyList(),
            )
        } catch (e: SocketTimeoutException) {
            throw DeadTorrentException()
        }
    }
}
