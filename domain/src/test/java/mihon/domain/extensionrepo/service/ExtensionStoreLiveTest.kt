@file:OptIn(ExperimentalSerializationApi::class)

package mihon.domain.extensionrepo.service

import eu.kanade.tachiyomi.network.NetworkHelper
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.protobuf.ProtoBuf
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.net.ServerSocket
import kotlin.concurrent.thread

// ANK -->
/**
 * Reads the published Yuzono store (yuzono/anime-extensions, served from mojuru/anime-repo) as it is today.
 * Opt-in, as it needs the network: `ANIKKU_LIVE_TESTS=true ./gradlew :domain:testDebugUnitTest
 * --tests "*ExtensionStoreLiveTest"`. The indexes are downloaded into a JUnit temporary directory, never
 * into the repository, and served to the app's code from there. Nothing here depends on the catalog's size.
 */
@EnabledIfEnvironmentVariable(named = "ANIKKU_LIVE_TESTS", matches = "true")
class ExtensionStoreLiveTest {

    private val upstream = "https://raw.githubusercontent.com/mojuru/anime-repo/repo"
    private val signingKey = "cbec121aa82ebb02aaa73806992e0368a97d47b5451ed6524816d03084c45905"

    @TempDir
    lateinit var dir: File

    private val http = OkHttpClient()
    private val socket = ServerSocket(0)
    private val base = "http://127.0.0.1:${socket.localPort}"

    init {
        thread(isDaemon = true) {
            while (!socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                client.use {
                    val reader = it.getInputStream().bufferedReader()
                    val path = reader.readLine().orEmpty().split(" ").getOrElse(1) { "" }
                    generateSequence { reader.readLine() }.takeWhile { line -> line.isNotEmpty() }.count()
                    val file = File(dir, path.trimStart('/')).takeIf { f -> path.isNotEmpty() && f.isFile }
                    val body = file?.readBytes()
                    val status = if (body == null) "404 Not Found" else "200 OK"
                    it.getOutputStream().apply {
                        write("HTTP/1.1 $status\r\nContent-Length: ${body?.size ?: 0}\r\nConnection: close\r\n\r\n".toByteArray())
                        body?.let(::write)
                        flush()
                    }
                }
            }
        }
    }

    @AfterEach
    fun stop() = socket.close()

    private val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }
    private val service = ExtensionRepoService(
        mockk<NetworkHelper> { every { client } returns http },
        json,
        ProtoBuf,
    )

    private fun download(url: String, name: String): File {
        val bytes = http.newCall(Request.Builder().url(url).build()).execute().use {
            check(it.isSuccessful) { "$url: HTTP ${it.code}" }
            it.body.bytes()
        }
        return File(dir, name).apply {
            parentFile?.mkdirs()
            writeBytes(bytes)
        }
    }

    @Test
    fun `the published store reads in every format, with matching ids and its signing key`(): Unit = runBlocking {
        val repoJson = download("$upstream/repo.json", "mirror/repo.json").readText()
        val indexV2 = json.parseToJsonElement(repoJson).jsonObject["index_v2"]!!.jsonPrimitive.content
        download(indexV2, "index.pb")
        download(indexV2.replace(".pb", ".json"), "index.json")
        val legacy = download("$upstream/index.min.json", "mirror/index.min.json")
        File(dir, "mirror/repo.json").writeText(repoJson.replace(indexV2, "$base/index.pb"))

        val store = service.fetchStore("$base/index.pb")!!
        val fromProto = service.fetchStoreExtensions(store)
        val fromJson = service.fetchStoreExtensions(service.fetchStore("$base/index.json")!!)

        store.signingKeyFingerprint shouldBe signingKey
        fromProto.shouldNotBeEmpty()
        fromProto shouldBe fromJson
        fromProto.forEach { extension ->
            extension.sources.shouldNotBeEmpty()
            extension.versionName.substringBeforeLast('.').toInt() shouldBe extension.extensionLib.toInt()
        }

        // The legacy index publishes the same source ids, as quoted int64 strings
        val storeIds = fromProto.associate { it.packageName to it.sources.map { s -> s.id }.toSet() }
        val legacyIds = json.parseToJsonElement(legacy.readText()).jsonArray.associate { entry ->
            val obj = entry.jsonObject
            obj["pkg"]!!.jsonPrimitive.content to
                obj["sources"]!!.jsonArray.map { it.jsonObject["id"]!!.jsonPrimitive.content.toLong() }.toSet()
        }
        legacyIds.keys.intersect(storeIds.keys).shouldNotBeEmpty()
        legacyIds.filterKeys { it in storeIds }.forEach { (pkg, ids) -> ids shouldBe storeIds[pkg] }

        // A mirror still on the legacy layout leads to the store
        val mirror = service.fetchStore("$base/mirror/index.min.json")!!
        mirror.isLegacy shouldBe false
        mirror.baseUrl shouldBe "$base/index.pb"
    }
}
// ANK <--
