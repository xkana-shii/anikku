package eu.kanade.tachiyomi.util

import fi.iki.elonen.NanoHTTPD
import fi.iki.elonen.NanoHTTPD.IHTTPSession
import fi.iki.elonen.NanoHTTPD.Response
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Collections
import java.util.UUID

// ANK -->
/**
 * Lets a Cast device play streams it can't fetch itself: ones that need the source's request headers,
 * and ones served by an extension's HTTP server on this device's localhost (Animiru 22ebf4cca1, adapted).
 *
 * Only URLs registered here are fetched, under a random token, so the server is no open proxy to the
 * network. An HLS playlist registers the URLs it lists (variants, segments, keys, maps and media) the
 * same way, with the playlist's headers.
 */
object CastProxy {

    data class Target(val url: String, val headers: Headers)

    private const val MAX_TARGETS = 20_000
    const val PATH = "/proxy/"

    private val targets: MutableMap<String, Target> = Collections.synchronizedMap(
        object : LinkedHashMap<String, Target>(256, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Target>) = size > MAX_TARGETS
        },
    )

    /** Registers [url] and returns the path the Cast device asks for. */
    fun register(url: String, headers: Headers = Headers.headersOf()): String {
        val token = UUID.randomUUID().toString().replace("-", "")
        targets[token] = Target(url, headers)
        return PATH + token
    }

    fun target(path: String): Target? = targets[path.removePrefix(PATH).substringBefore('/')]

    fun clear() = targets.clear()

    fun isPlaylist(url: String, contentType: String?): Boolean {
        val type = contentType.orEmpty().lowercase()
        return "mpegurl" in type || url.substringBefore('?').endsWith(".m3u8", ignoreCase = true)
    }

    private val uriAttribute = Regex("""URI="([^"]+)"""")

    /** Points every URL in an HLS [playlist] at the proxy, resolved against [baseUrl]. */
    fun rewritePlaylist(playlist: String, baseUrl: String, headers: Headers): String {
        val base = baseUrl.toHttpUrlOrNull()
        fun proxied(reference: String): String {
            val absolute = base?.resolve(reference)?.toString() ?: reference
            return register(absolute, headers)
        }
        return playlist.lineSequence().joinToString("\n") { line ->
            val trimmed = line.trim()
            when {
                trimmed.isEmpty() -> line
                trimmed.startsWith("#") -> uriAttribute.replace(line) { "URI=\"${proxied(it.groupValues[1])}\"" }
                else -> proxied(trimmed)
            }
        }
    }

    /** Answers a Cast device's request for a registered target, passing its range through. */
    fun serve(session: IHTTPSession, client: OkHttpClient): Response {
        val target = target(session.uri)
            ?: return NanoHTTPD.newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "Unknown stream")
        val request = Request.Builder()
            .url(target.url)
            .headers(target.headers)
            .apply { session.headers["range"]?.let { header("Range", it) } }
            .build()
        val upstream = try {
            client.newCall(request).execute()
        } catch (e: Exception) {
            return NanoHTTPD.newFixedLengthResponse(Response.Status.BAD_REQUEST, "text/plain", e.message.orEmpty())
        }
        val status = Response.Status.lookup(upstream.code) ?: Response.Status.INTERNAL_ERROR
        val contentType = upstream.header("Content-Type")
        if (upstream.isSuccessful && isPlaylist(target.url, contentType)) {
            val text = upstream.use { it.body.string() }
            val finalUrl = upstream.request.url.toString()
            return NanoHTTPD.newFixedLengthResponse(
                status,
                "application/vnd.apple.mpegurl",
                rewritePlaylist(text, finalUrl, target.headers),
            )
        }
        val body = upstream.body
        val length = body.contentLength()
        val mime = contentType ?: "application/octet-stream"
        val response = if (length >= 0) {
            NanoHTTPD.newFixedLengthResponse(status, mime, body.byteStream(), length)
        } else {
            NanoHTTPD.newChunkedResponse(status, mime, body.byteStream())
        }
        listOf("Content-Range", "Accept-Ranges").forEach { name ->
            upstream.header(name)?.let { response.addHeader(name, it) }
        }
        response.addHeader("Access-Control-Allow-Origin", "*")
        return response
    }
}
// ANK <--
