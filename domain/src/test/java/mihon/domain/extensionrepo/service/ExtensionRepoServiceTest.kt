@file:OptIn(ExperimentalSerializationApi::class)

package mihon.domain.extensionrepo.service

import eu.kanade.tachiyomi.network.NetworkHelper
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.encodeToByteArray
import kotlinx.serialization.json.Json
import kotlinx.serialization.protobuf.ProtoBuf
import mihon.domain.extensionrepo.model.ExtensionRepo
import okhttp3.OkHttpClient
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.net.ServerSocket
import java.util.zip.GZIPOutputStream
import kotlin.concurrent.thread

// ANK -->
class ExtensionRepoServiceTest {

    private val routes = mutableMapOf<String, ByteArray>()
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
                    val body = routes[path]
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
        mockk<NetworkHelper> { every { client } returns OkHttpClient() },
        json,
        ProtoBuf,
    )

    private val extension = NetworkExtensionStore.Extension(
        name = "Aniyomi: Example",
        packageName = "eu.kanade.tachiyomi.animeextension.en.example",
        resources = NetworkExtensionStore.Resources("https://cdn.example/a.apk", "https://cdn.example/a.png"),
        extensionLib = "16",
        versionCode = 3,
        versionName = "16.3",
        contentWarning = NetworkExtensionStore.ContentWarning.NSFW,
        sources = listOf(NetworkExtensionStore.Source(1, "Example", "en")),
    )

    private fun store(list: NetworkExtensionStore.ExtensionList?, listUrl: String?) = NetworkExtensionStore(
        name = "Example store",
        badgeLabel = "EX",
        signingKey = "key",
        contact = NetworkExtensionStore.Contact("https://example.org"),
        extensionList = list,
        extensionListUrl = listUrl,
    )

    private fun gzip(bytes: ByteArray) =
        ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(bytes) } }.toByteArray()

    @Test
    fun `a json store with its list inside is read, with the published enum names`(): Unit = runBlocking {
        routes["/store.json"] = """
            {"name":"Example store","badgeLabel":"EX","signingKey":"key","contact":{"website":"https://example.org"},
             "extensionList":{"extensions":[{"name":"Aniyomi: Example","packageName":"p","extensionLib":"16",
             "resources":{"apkUrl":"https://cdn.example/a.apk","iconUrl":"https://cdn.example/a.png"},
             "versionCode":3,"versionName":"16.3","contentWarning":"CONTENT_WARNING_MIXED","sources":[]}]}}
        """.trimIndent().toByteArray()

        val repo = service.fetchStore("$base/store.json")!!

        repo shouldBe ExtensionRepo(
            baseUrl = "$base/store.json",
            name = "Example store",
            shortName = "EX",
            website = "https://example.org",
            signingKeyFingerprint = "key",
            isLegacy = false,
        )
        service.fetchStoreExtensions(repo).single().contentWarning shouldBe NetworkExtensionStore.ContentWarning.MIXED
    }

    @Test
    fun `a gzipped protobuf store reads its extensions from a separate list`(): Unit = runBlocking {
        routes["/index.pb"] = gzip(ProtoBuf.encodeToByteArray(store(null, "$base/list.pb")))
        routes["/list.pb"] = ProtoBuf.encodeToByteArray(NetworkExtensionStore.ExtensionList(listOf(extension)))

        val repo = service.fetchStore("$base/index.pb")!!

        repo.extensionListUrl shouldBe "$base/list.pb"
        service.fetchStoreExtensions(repo) shouldBe listOf(extension)
    }

    @Test
    fun `a legacy index url becomes a legacy repo, and one that moved becomes its store`(): Unit = runBlocking {
        routes["/old/index.min.json"] = "[]".toByteArray()
        routes["/old/repo.json"] = """{"meta":{"name":"Old","website":"https://o","signingKeyFingerprint":"key"}}""".toByteArray()

        val legacy = service.fetchStore("$base/old/index.min.json")!!
        legacy.baseUrl shouldBe "$base/old"
        legacy.isLegacy shouldBe true

        routes["/index.json"] = json.encodeToString(NetworkExtensionStore.serializer(), store(null, null)).toByteArray()
        routes["/old/repo.json"] =
            """{"meta":{"name":"Old","website":"https://o","signingKeyFingerprint":"key"},"index_v2":"$base/index.json"}"""
                .toByteArray()

        service.refresh(legacy)!!.baseUrl shouldBe "$base/index.json"
    }

    private fun fixture(name: String) = javaClass.getResource("/extensionstore/$name")!!.readBytes()

    @Test
    fun `the published Yuzono store reads in both formats, with quoted source ids and torrents`(): Unit = runBlocking {
        routes["/index.json"] = fixture("yuzono-index.json")
        routes["/index.pb"] = fixture("yuzono-index.pb")

        val fromJson = service.fetchStoreExtensions(service.fetchStore("$base/index.json")!!)
        val store = service.fetchStore("$base/index.pb")!!
        val fromProto = service.fetchStoreExtensions(store)

        store.signingKeyFingerprint shouldBe "cbec121aa82ebb02aaa73806992e0368a97d47b5451ed6524816d03084c45905"
        store.discord shouldBe "https://discord.gg/85MZhUX688"
        fromProto.size shouldBe 248
        fromJson.first().sources.first().id shouldBe 8542735178285060053L
        fromProto.first() shouldBe fromJson.first()
        fromJson.last().isTorrent shouldBe true
        fromProto.count { it.isTorrent } shouldBe 7
    }

    @Test
    fun `the mirror's legacy repo json leads to the store it moved to`(): Unit = runBlocking {
        routes["/mirror/repo.json"] = String(fixture("yuzono-repo.json"))
            .replace("https://github.com/yuzono/anime-repo/raw/repo/index.pb", "$base/index.pb")
            .toByteArray()
        routes["/mirror/index.min.json"] = fixture("yuzono-index.min.json")
        routes["/index.pb"] = fixture("yuzono-index.pb")

        val repo = service.fetchStore("$base/mirror/index.min.json")!!

        repo.isLegacy shouldBe false
        repo.baseUrl shouldBe "$base/index.pb"
    }

    @Test
    fun `a legacy repo whose repo json is gone is tried as a store`(): Unit = runBlocking {
        routes["/store.pb"] = ProtoBuf.encodeToByteArray(store(NetworkExtensionStore.ExtensionList(), null))
        val lostFlag = ExtensionRepo("$base/store.pb", "Example store", "EX", "https://example.org", "key")

        service.refresh(lostFlag)!!.isLegacy shouldBe false
    }
}
// ANK <--
