package eu.kanade.tachiyomi.torrentutils

import eu.kanade.tachiyomi.network.GET
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.awaitSuccess
import eu.kanade.tachiyomi.torrentServer.TorrentFileParser
import eu.kanade.tachiyomi.torrentServer.TorrentServerApi
import eu.kanade.tachiyomi.torrentServer.model.Torrent
import eu.kanade.tachiyomi.torrentutils.model.DeadTorrentException
import eu.kanade.tachiyomi.torrentutils.model.TorrentFile
import eu.kanade.tachiyomi.torrentutils.model.TorrentInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.net.SocketTimeoutException

object TorrentUtils {
    // ANK --> lib 17 made this suspend; the blocking form stays for lib 16 and older
    suspend fun getTorrentInfo(url: String, title: String): TorrentInfo = withContext(Dispatchers.IO) {
        // Aniyomi 122a773b2b: a .torrent file holds its details, so only a magnet needs the server
        val fromFile = if (url.startsWith("magnet")) null else readTorrentFile(url)
        fromFile?.let { toTorrentInfo(it, title) } ?: getTorrentInfoBlocking(url, title)
    }

    @Deprecated("Lib 16 and older", level = DeprecationLevel.HIDDEN)
    @JvmName("getTorrentInfo")
    fun getTorrentInfoLegacy(url: String, title: String): TorrentInfo = runBlocking { getTorrentInfo(url, title) }

    /** The file's details, or null to let the server try, which also takes urls this cannot read. */
    private suspend fun readTorrentFile(url: String): Torrent? = try {
        Injekt.get<NetworkHelper>().client.newCall(GET(url)).awaitSuccess().use { response ->
            TorrentFileParser.parse(response.body.byteStream())
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private fun toTorrentInfo(torrent: Torrent, title: String) = TorrentInfo(
        title,
        torrent.file_stats?.map { file ->
            TorrentFile(file.path, file.id ?: 0, file.length, torrent.hash!!, torrent.trackers ?: emptyList())
        } ?: emptyList(),
        torrent.hash!!,
        torrent.torrent_size ?: -1,
        torrent.trackers ?: emptyList(),
    )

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
