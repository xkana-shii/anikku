package eu.kanade.tachiyomi.util

import fi.iki.elonen.NanoHTTPD
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldStartWith
import io.mockk.every
import io.mockk.mockk
import okhttp3.Headers
import okhttp3.OkHttpClient
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.net.ServerSocket
import kotlin.concurrent.thread

// ANK -->
class CastProxyTest {

    private val socket = ServerSocket(0)
    private val base = "http://127.0.0.1:${socket.localPort}"
    private val seenHeaders = mutableListOf<String>()

    init {
        thread(isDaemon = true) {
            while (!socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                client.use {
                    val reader = it.getInputStream().bufferedReader()
                    val path = reader.readLine().orEmpty().split(" ").getOrElse(1) { "" }
                    generateSequence { reader.readLine() }.takeWhile { line -> line.isNotEmpty() }
                        .forEach { line -> synchronized(seenHeaders) { seenHeaders += line } }
                    val (type, body) = if (path.endsWith(".m3u8")) {
                        "application/vnd.apple.mpegurl" to "#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"key.bin\"\nseg/1.ts\n"
                    } else {
                        "video/mp2t" to "0123456789"
                    }
                    val status = if (seenHeaders.any { h -> h.startsWith("Range:", true) } && !path.endsWith(".m3u8")) {
                        "206 Partial Content\r\nContent-Range: bytes 2-11/12"
                    } else {
                        "200 OK"
                    }
                    it.getOutputStream().apply {
                        write("HTTP/1.1 $status\r\nContent-Type: $type\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body".toByteArray())
                        flush()
                    }
                }
            }
        }
    }

    @AfterEach
    fun stop() {
        socket.close()
        CastProxy.clear()
    }

    private fun session(path: String, range: String? = null) = mockk<NanoHTTPD.IHTTPSession> {
        every { uri } returns path
        every { headers } returns buildMap { range?.let { put("range", it) } }
    }

    private val client = OkHttpClient()

    @Test
    fun `an unregistered path is refused, so the server is no open proxy`() {
        CastProxy.serve(session("/proxy/nothing"), client).status shouldBe NanoHTTPD.Response.Status.NOT_FOUND
    }

    @Test
    fun `a playlist is rewritten to registered targets that keep its headers`() {
        val headers = Headers.headersOf("Referer", "https://site.example/")
        val path = CastProxy.register("$base/hls/index.m3u8", headers)

        val playlist = CastProxy.serve(session(path), client).data.bufferedReader().readText()

        val lines = playlist.lines()
        lines[0] shouldBe "#EXTM3U"
        val keyPath = Regex("URI=\"([^\"]+)\"").find(lines[1])!!.groupValues[1]
        keyPath shouldStartWith CastProxy.PATH
        CastProxy.target(keyPath) shouldBe CastProxy.Target("$base/hls/key.bin", headers)
        CastProxy.target(lines[2]) shouldBe CastProxy.Target("$base/hls/seg/1.ts", headers)
        synchronized(seenHeaders) { seenHeaders.any { it == "Referer: https://site.example/" } } shouldBe true
    }

    @Test
    fun `a range request is passed through with the upstream content range`() {
        val path = CastProxy.register("$base/video.mp4")

        val response = CastProxy.serve(session(path, range = "bytes=2-"), client)

        response.status shouldBe NanoHTTPD.Response.Status.PARTIAL_CONTENT
        response.getHeader("Content-Range") shouldBe "bytes 2-11/12"
        response.data.bufferedReader().readText() shouldBe "0123456789"
    }
}
// ANK <--
