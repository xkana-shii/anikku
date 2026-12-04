package eu.kanade.tachiyomi.network

import io.kotest.matchers.shouldBe
import okhttp3.OkHttpClient
import org.junit.jupiter.api.Test
import java.net.ServerSocket
import kotlin.concurrent.thread

// ANK -->
// The native downloader resumes a part through a Range request (Animiru #236)
class ResumableProgressCallTest {

    private class OneShotServer(private val status: String, private val body: String) : AutoCloseable {
        private val socket = ServerSocket(0)
        var rangeHeader: String? = null
        val url get() = "http://127.0.0.1:${socket.localPort}/video"

        private val worker = thread {
            socket.accept().use { client ->
                val reader = client.getInputStream().bufferedReader()
                generateSequence { reader.readLine() }.takeWhile { it.isNotEmpty() }.forEach { line ->
                    if (line.startsWith("Range:", ignoreCase = true)) rangeHeader = line.substringAfter(":").trim()
                }
                val bytes = body.toByteArray()
                client.getOutputStream().apply {
                    write("HTTP/1.1 $status\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
                    write(bytes)
                    flush()
                }
            }
        }

        override fun close() {
            worker.join(5_000)
            socket.close()
        }
    }

    private class Progress : ProgressListener {
        var last = 0L to 0L
        override fun update(bytesRead: Long, contentLength: Long, done: Boolean) {
            last = bytesRead to contentLength
        }
    }

    @Test
    fun `a partial answer continues the count from the bytes already on disk`() {
        OneShotServer("206 Partial Content", "6789").use { server ->
            val progress = Progress()
            val text = OkHttpClient().newCachelessCallWithProgress(GET(server.url), progress, existingSize = 6)
                .execute().use { it.body.string() }

            text shouldBe "6789"
            server.rangeHeader shouldBe "bytes=6-"
            progress.last shouldBe (10L to 10L)
        }
    }

    @Test
    fun `a server that ignores the range starts the count again`() {
        OneShotServer("200 OK", "0123456789").use { server ->
            val progress = Progress()
            OkHttpClient().newCachelessCallWithProgress(GET(server.url), progress, existingSize = 6)
                .execute().use { it.body.string() }

            progress.last shouldBe (10L to 10L)
        }
    }

    @Test
    fun `a new download sends no range`() {
        OneShotServer("200 OK", "abc").use { server ->
            OkHttpClient().newCachelessCallWithProgress(GET(server.url), Progress()).execute().use { it.body.string() }

            server.rangeHeader shouldBe null
        }
    }
}
// ANK <--
