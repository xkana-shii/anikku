package eu.kanade.tachiyomi.data.sync.syncyomi

import eu.kanade.tachiyomi.animesource.model.FetchType
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupCategory
import eu.kanade.tachiyomi.data.backup.models.BackupChapter
import eu.kanade.tachiyomi.data.backup.models.BackupFeed
import eu.kanade.tachiyomi.data.backup.models.BackupHistory
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import eu.kanade.tachiyomi.data.backup.models.BackupMergedMangaReference
import eu.kanade.tachiyomi.data.backup.models.BackupSavedSearch
import eu.kanade.tachiyomi.data.backup.models.BackupTracking
import eu.kanade.tachiyomi.data.sync.service.DeletionItem
import eu.kanade.tachiyomi.data.sync.service.DeletionRequest
import eu.kanade.tachiyomi.data.sync.service.parseFeatures
import eu.kanade.tachiyomi.data.sync.service.parseSuggestedParts
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import kotlinx.serialization.json.Json
import kotlinx.serialization.protobuf.ProtoBuf
import okhttp3.Headers
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.MethodOrderer
import org.junit.jupiter.api.Order
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestMethodOrder
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import java.io.File
import java.util.UUID

// ANK -->
/**
 * Runs the transport adapter against a real, disposable SyncYomi server. Skipped unless
 * `SYNCYOMI_TEST_URL` and `SYNCYOMI_TEST_KEYS` (a directory with `key-anikku-a.json`, `key-manga-app.json`
 * and `key-legacy.json` as `POST /api/keys` returns them) are set. Every run uses a fresh library namespace
 * by URL prefix, so it can be repeated against the same server.
 */
@EnabledIfEnvironmentVariable(named = "SYNCYOMI_TEST_URL", matches = ".+")
@TestMethodOrder(MethodOrderer.OrderAnnotation::class)
class SyncYomiServerIntegrationTest {

    private val host = System.getenv("SYNCYOMI_TEST_URL").trimEnd('/')
    private val keys = File(System.getenv("SYNCYOMI_TEST_KEYS"))
    private val json = Json { ignoreUnknownKeys = true }
    private val protoBuf = ProtoBuf
    private val client = OkHttpClient()

    private fun key(name: String) = json.decodeFromString(Key.serializer(), File(keys, "key-$name.json").readText()).key

    @kotlinx.serialization.Serializable
    private data class Key(val key: String)

    private inner class Device(val apiKey: String) {
        val id = UUID.randomUUID().toString()
        var cursor = 0L

        fun headers() = Headers.Builder().add("X-API-Token", apiKey).add("X-Device-ID", id).add("X-Device-Name", "test")

        fun merge(backup: Backup, full: Boolean): Pair<SyncYomiBackup, Boolean> =
            merge(SyncYomiTransport.encode(backup, emptyMap(), customInfoIncluded = true), full)

        fun merge(upload: SyncYomiBackup, full: Boolean): Pair<SyncYomiBackup, Boolean> {
            val body = SyncYomiRequestBody(upload, protoBuf)
            val request = Request.Builder().url("$host/api/sync/v2/merge")
                .headers(headers().add("X-Sync-Cursor", cursor.toString()).add("X-Sync-Full", full.toString()).add("Content-Encoding", "gzip").build())
                .post(body)
                .build()
            client.newCall(request).execute().use { response ->
                response.code shouldBe 200
                cursor = response.header("X-Sync-Cursor")!!.toLong()
                val changed = response.header("X-Sync-Changed")?.toBoolean() ?: true
                return protoBuf.decodeFromByteArray(SyncYomiBackup.serializer(), response.body.bytes()) to changed
            }
        }

        /** One part of a full sync (SyncYomi #368); returns the answer, its cursor and the echoed part. */
        fun mergePart(upload: SyncYomiBackup, baseline: Long, part: String): Triple<SyncYomiBackup, Long, String?> {
            val request = Request.Builder().url("$host/api/sync/v2/merge")
                .headers(
                    headers().add("X-Sync-Cursor", baseline.toString()).add("X-Sync-Full", "true")
                        .add("X-Sync-Part", part).add("Content-Encoding", "gzip").build(),
                )
                .post(SyncYomiRequestBody(upload, protoBuf))
                .build()
            client.newCall(request).execute().use { response ->
                response.code shouldBe 200
                val remote = protoBuf.decodeFromByteArray(SyncYomiBackup.serializer(), response.body.bytes())
                return Triple(remote, response.header("X-Sync-Cursor")!!.toLong(), response.header("X-Sync-Part"))
            }
        }

        fun capabilities(): String {
            val request = Request.Builder().url("$host/api/sync/v2/capabilities").headers(headers().build()).get().build()
            client.newCall(request).execute().use { response ->
                response.code shouldBe 200
                return response.body.string()
            }
        }

        fun snapshot(): SyncYomiBackup? {
            val request = Request.Builder().url("$host/api/sync/v2/snapshot").headers(headers().build()).get().build()
            client.newCall(request).execute().use { response ->
                if (response.code == 404) return null
                response.code shouldBe 200
                val bytes = response.body.bytes()
                return if (bytes.isEmpty()) null else protoBuf.decodeFromByteArray(SyncYomiBackup.serializer(), bytes)
            }
        }

        fun delete(items: List<DeletionItem>): String {
            val body = json.encodeToString(DeletionRequest.serializer(), DeletionRequest(items = items, deletedChapters = items.filter { it.kind == "chapter" }.map { it.key }))
                .toRequestBody("application/json".toMediaType())
            val request = Request.Builder().url("$host/api/sync/v2/deletions").headers(headers().build()).post(body).build()
            client.newCall(request).execute().use { response ->
                response.code shouldBe 200
                return response.body.string().trim()
            }
        }

        fun putV1(bytes: ByteArray) {
            val request = Request.Builder().url("$host/api/sync/content")
                .headers(Headers.Builder().add("X-API-Token", apiKey).build())
                .put(bytes.toRequestBody("application/octet-stream".toMediaType()))
                .build()
            client.newCall(request).execute().use { (it.code in 200..299) shouldBe true }
        }
    }

    private val run = UUID.randomUUID().toString().take(8)
    private val now = System.currentTimeMillis() / 1000

    private fun library(): Backup {
        val parent = BackupManga(
            source = 7,
            url = "/$run/show",
            title = "Show",
            version = 3,
            lastModifiedAt = now - 100,
            favoriteModifiedAt = now - 100,
            categories = listOf(0),
            customTitle = "My show",
            backgroundUrl = "https://img/bg.jpg",
            fetchType = FetchType.Seasons,
            id = 1,
            episodes = listOf(
                BackupChapter(url = "/$run/show/1", name = "Episode 1", seen = true, lastSecondSeen = 600, totalSeconds = 1_440, version = 2, lastModifiedAt = now - 100, fillermark = true, summary = "Recap", previewUrl = "https://img/p.jpg"),
                BackupChapter(url = "/$run/show/2", name = "Episode 2", version = 1, lastModifiedAt = now - 100),
            ),
            tracking = listOf(BackupTracking(syncId = 2, libraryId = 0, mediaId = 99, status = 1, score = 8f, lastEpisodeSeen = 1f, totalEpisodes = 12)),
            history = listOf(BackupHistory("/$run/show/1", (now - 50) * 1000, 600)),
        )
        val season = BackupManga(source = 7, url = "/$run/show/s2", title = "Show S2", parentId = 1, seasonNumber = 2.0, seasonSourceOrder = 1, seasonFlags = 4, favorite = false, version = 1, lastModifiedAt = now - 100)
        val merged = BackupManga(
            source = 6969,
            url = "/$run/merged",
            title = "Merged",
            version = 1,
            lastModifiedAt = now - 100,
            mergedMangaReferences = listOf(BackupMergedMangaReference(true, true, 0, 0, true, "/$run/merged", "/$run/show", 7)),
        )
        return Backup(
            backupManga = listOf(parent, season, merged),
            backupCategories = listOf(BackupCategory("Watching $run", order = 0, uid = (now % 100000) + 7_000_000, version = 1, lastModifiedAt = now - 100)),
        )
    }

    @Test
    @Order(1)
    fun `the server speaks protocol v2`() {
        val request = Request.Builder().url("$host/api/sync/v2/capabilities").headers(Device(key("anikku-a")).headers().build()).get().build()
        client.newCall(request).execute().use { it.code shouldBe 200 }
    }

    @Test
    @Order(2)
    fun `two devices sync every anime field through the stock server`() {
        val a = Device(key("anikku-a"))
        val b = Device(key("anikku-a"))
        a.merge(library(), full = true)

        // A second device with its own ids receives the library from scratch
        val (received, _) = b.merge(Backup(), full = true)
        SyncYomiTransport.classify(received) shouldBe RemoteLibraryKind.ANIKKU
        val decoded = SyncYomiTransport.decode(received, localIds = emptyMap())
        val entries = decoded.backup.backupManga.filter { it.url.startsWith("/$run/") }.associateBy { it.url }
        entries.keys shouldContainExactlyInAnyOrder setOf("/$run/show", "/$run/show/s2", "/$run/merged")

        val show = entries.getValue("/$run/show")
        show.customTitle shouldBe "My show"
        show.customInfoIncluded shouldBe true
        show.backgroundUrl shouldBe "https://img/bg.jpg"
        show.fetchType shouldBe FetchType.Seasons
        show.tracking.single().let {
            it.mediaId shouldBe 99
            it.status shouldBe 1
            it.score shouldBe 8f
        }
        show.history.single().lastRead shouldBe (now - 50) * 1000
        val episode = show.episodes.single { it.url == "/$run/show/1" }
        episode.seen shouldBe true
        episode.lastSecondSeen shouldBe 600
        episode.totalSeconds shouldBe 1_440
        episode.fillermark shouldBe true
        episode.summary shouldBe "Recap"
        episode.previewUrl shouldBe "https://img/p.jpg"

        val season = entries.getValue("/$run/show/s2")
        season.seasonNumber shouldBe 2.0
        season.seasonFlags shouldBe 4
        season.seasonSourceOrder shouldBe 1
        // The season is linked to its parent in the same response, not by the other device's id
        season.parentId shouldBe show.id
        entries.getValue("/$run/merged").mergedMangaReferences.single().mangaUrl shouldBe "/$run/show"

        // The category arrives under its uid and the entry still names it
        val category = received.backupCategories.single { it.name == "Watching $run" }
        category.uid shouldBe library().backupCategories.single().uid
        show.categories.single() shouldBe category.order
    }

    @Test
    @Order(3)
    fun `a delta carries only what changed and absence deletes nothing`() {
        val a = Device(key("anikku-a"))
        val b = Device(key("anikku-a"))
        a.merge(library(), full = true)
        b.merge(Backup(), full = true)

        // B watches episode 2 further: a delta with just that entry and episode
        val changed = library().backupManga.first().copy(
            episodes = listOf(BackupChapter(url = "/$run/show/2", name = "Episode 2", lastSecondSeen = 300, version = 2, lastModifiedAt = now)),
            history = emptyList(),
        )
        b.merge(Backup(backupManga = listOf(changed)), full = false)

        val (delta, isChanged) = a.merge(Backup(), full = false)
        isChanged shouldBe true
        val show = SyncYomiTransport.decode(delta, emptyMap()).backup.backupManga.single { it.url == "/$run/show" }
        // A changed episode is delivered with the entry's complete episode list
        show.episodes.single { it.url == "/$run/show/2" }.lastSecondSeen shouldBe 300
        show.episodes.single { it.url == "/$run/show/1" }.seen shouldBe true

        // The season and the merged entry were absent from B's delta and are still on the server
        val all = a.snapshot()!!.backupManga.map { it.url }
        all shouldContain "/$run/show/s2"
        all shouldContain "/$run/merged"
    }

    @Test
    @Order(4)
    fun `an equal version goes to the newer change`() {
        val a = Device(key("anikku-a"))
        val b = Device(key("anikku-a"))
        a.merge(library(), full = true)
        b.merge(Backup(), full = true)

        val older = library().backupManga.first().copy(notes = "older", lastModifiedAt = now - 90, episodes = emptyList(), history = emptyList())
        val newer = library().backupManga.first().copy(notes = "newer", lastModifiedAt = now - 10, episodes = emptyList(), history = emptyList())
        b.merge(Backup(backupManga = listOf(newer)), full = false)
        a.merge(Backup(backupManga = listOf(older)), full = false)

        a.snapshot()!!.backupManga.single { it.url == "/$run/show" }.notes shouldBe "newer"
    }

    @Test
    @Order(5)
    fun `history deletions respect newer watching and reach the other device`() {
        val a = Device(key("anikku-a"))
        val b = Device(key("anikku-a"))
        a.merge(library(), full = true)
        b.merge(Backup(), full = true)
        val historyKey = "7|/$run/show\u001f/$run/show/1"

        // A deletion recorded before the last watch (now - 50) does not remove it
        val early = a.delete(listOf(DeletionItem("history", historyKey, at = now - 80)))
        early shouldBe """{"acknowledged":1,"applied":0}"""
        a.snapshot()!!.backupManga.single { it.url == "/$run/show" }.history.map { it.url } shouldContain "/$run/show/1"

        // One recorded after it does, and the other device receives it as a tombstone
        val late = a.delete(listOf(DeletionItem("history", historyKey, at = now)))
        late shouldBe """{"acknowledged":1,"applied":1}"""
        val (delta, _) = b.merge(Backup(), full = false)
        delta.deletions.map { it.kind to it.key } shouldContain ("history" to historyKey)
        delta.deletions.single { it.key == historyKey }.at shouldBe now
        a.snapshot()!!.backupManga.single { it.url == "/$run/show" }.history.map { it.url } shouldNotContain "/$run/show/1"

        // Sending the same deletion again is acknowledged without changing anything
        a.delete(listOf(DeletionItem("history", historyKey, at = now))) shouldBe """{"acknowledged":1,"applied":0}"""
    }

    @Test
    @Order(6)
    fun `episode and category deletions are tombstoned`() {
        val a = Device(key("anikku-a"))
        val b = Device(key("anikku-a"))
        a.merge(library(), full = true)
        b.merge(Backup(), full = true)
        val uid = library().backupCategories.single().uid
        val episodeKey = "7|/$run/show\u001f/$run/show/2"

        a.delete(listOf(DeletionItem("chapter", episodeKey), DeletionItem("category", "uid:$uid")))

        val (delta, _) = b.merge(Backup(), full = false)
        delta.deletions.map { it.kind to it.key } shouldContain ("chapter" to episodeKey)
        delta.deletions.map { it.kind to it.key } shouldContain ("category" to "uid:$uid")
        val snapshot = a.snapshot()!!
        snapshot.backupCategories.map { it.uid } shouldNotContain uid
        snapshot.backupManga.single { it.url == "/$run/show" }.episodes.map { it.url } shouldNotContain "/$run/show/2"
    }

    @Test
    @Order(7)
    fun `cleared custom information is cleared on the other device`() {
        val a = Device(key("anikku-a"))
        val b = Device(key("anikku-a"))
        a.merge(library(), full = true)
        b.merge(Backup(), full = true)

        val cleared = library().backupManga.first().copy(customTitle = null, version = 4, lastModifiedAt = now, episodes = emptyList(), history = emptyList())
        a.merge(Backup(backupManga = listOf(cleared)), full = false)

        val (delta, _) = b.merge(Backup(), full = false)
        val show = SyncYomiTransport.decode(delta, emptyMap()).backup.backupManga.single { it.url == "/$run/show" }
        show.customTitle.shouldBeNull()
        show.customInfoIncluded shouldBe true
    }

    @Test
    @Order(8)
    fun `a manga app's library is recognised as foreign`() {
        val mangaApp = Device(key("manga-app"))
        // What Mihon's v1 upload looks like to the server: entries at field 1, no Anikku marker
        val mihonLike = protoBuf.encodeToByteArray(
            SyncYomiBackup.serializer(),
            SyncYomiBackup(backupManga = listOf(BackupManga(source = 1, url = "/manga/$run", title = "Manga"))),
        )
        mangaApp.putV1(mihonLike)

        SyncYomiTransport.classify(mangaApp.snapshot()) shouldBe RemoteLibraryKind.FOREIGN
    }

    @Test
    @Order(9)
    fun `an Anikku protocol v1 library is found for the move to v2`() {
        val legacy = Device(key("legacy"))
        legacy.putV1(protoBuf.encodeToByteArray(Backup.serializer(), library()))

        val snapshot = legacy.snapshot()
        snapshot.shouldNotBeNull()
        SyncYomiTransport.classify(snapshot) shouldBe RemoteLibraryKind.LEGACY_ANIKKU_V1
        SyncYomiTransport.legacyLibrary(snapshot)!!.backupManga.map { it.url } shouldContain "/$run/show"
    }

    @Test
    @Order(10)
    fun `an older Anikku version uploading v1 does not touch the v2 entries`() {
        val a = Device(key("anikku-a"))
        a.merge(library(), full = true)

        // An old client's upload: the aniyomi layout, with a stale copy of the entry
        val stale = library().copy(backupManga = listOf(library().backupManga.first().copy(notes = "stale v1")))
        a.putV1(protoBuf.encodeToByteArray(Backup.serializer(), stale))

        val snapshot = a.snapshot()!!
        SyncYomiTransport.classify(snapshot) shouldBe RemoteLibraryKind.ANIKKU
        snapshot.backupManga.single { it.url == "/$run/show" }.notes shouldBe ""
    }

    @Test
    @Order(11)
    fun `a full sync in parts uploads and returns every entry once`() {
        val a = Device(key("anikku-a"))
        assumeTrue(parseSuggestedParts(json, a.capabilities()) > 0, "the server does not answer in parts")
        val count = 4
        val entries = (1..30).map {
            BackupManga(source = 7, url = "/$run/parts/$it", title = "Part $it", version = 1, lastModifiedAt = now - 100)
        }
        val upload = SyncYomiTransport.encode(
            Backup(backupManga = entries, backupCategories = library().backupCategories),
            emptyMap(),
            customInfoIncluded = true,
        )
        val cursors = (0 until count).map { index ->
            val (_, cursor, echo) = a.mergePart(upload.copy(backupManga = upload.backupManga.filter { SyncYomiParts.partOf(it.source, it.url, count) == index }), 0, "$index/$count")
            echo shouldBe "$index/$count"
            cursor
        }
        cursors.min() shouldBe cursors.first()

        // A second device with nothing receives the run's entries, each in its own part
        val b = Device(key("anikku-a"))
        val received = (0 until count).flatMap { index ->
            val (answer, _, echo) = b.mergePart(SyncYomiBackup(backupCategories = upload.backupCategories), 0, "$index/$count")
            echo shouldBe "$index/$count"
            answer.backupManga.filter { it.url.startsWith("/$run/parts/") }.onEach {
                SyncYomiParts.partOf(it.source, it.url, count) shouldBe index
            }
        }
        received.map { it.url } shouldContainExactlyInAnyOrder entries.map { it.url }
    }

    @Test
    @Order(12)
    fun `an interrupted run resumes and still receives a concurrent change`() {
        val a = Device(key("anikku-a"))
        assumeTrue(parseSuggestedParts(json, a.capabilities()) > 0, "the server does not answer in parts")
        val count = 4
        val entries = (1..24).map {
            BackupManga(source = 7, url = "/$run/resume/$it", title = "Resume $it", version = 1, lastModifiedAt = now - 100)
        }
        val upload = SyncYomiTransport.encode(
            Backup(backupManga = entries, backupCategories = library().backupCategories),
            emptyMap(),
            customInfoIncluded = true,
        )
        fun part(index: Int) = upload.copy(backupManga = upload.backupManga.filter { SyncYomiParts.partOf(it.source, it.url, count) == index })
        val baseline = a.cursor
        val cursors = mutableListOf<Long>()
        // The run stops after two parts
        (0..1).forEach { cursors += a.mergePart(part(it), baseline, "$it/$count").second }

        // Another device changes an entry of a part not sent yet
        val late = entries.first { SyncYomiParts.partOf(it.source, it.url, count) == 3 }
        val b = Device(key("anikku-a"))
        b.merge(Backup(backupManga = listOf(late.copy(notes = "from b", version = 5, lastModifiedAt = now))), full = false)
        val bCursor = b.cursor

        // The resumed run sends the same baseline and gets the newer copy back with its part
        val answers = (2..3).map { a.mergePart(part(it), baseline, "$it/$count").also { answer -> cursors += answer.second } }
        answers.flatMap { it.first.backupManga }.single { it.url == late.url }.notes shouldBe "from b"
        cursors.min() shouldBe cursors.first()
        (cursors.min() <= bCursor) shouldBe true

        val stored = a.snapshot()!!.backupManga.filter { it.url.startsWith("/$run/resume/") }
        stored.map { it.url } shouldContainExactlyInAnyOrder entries.map { it.url }
    }

    @Test
    @Order(30)
    fun `feeds sync per record as client-defined items, with tombstones`() {
        val a = Device(key("anikku-a"))
        val b = Device(key("anikku-a"))
        assumeTrue("items" in parseFeatures(json, a.capabilities()), "the server does not merge client-defined items")
        b.merge(Backup(), full = true)

        val source = 7_000_000L + now % 100_000
        val feed = BackupFeed(source = source, global = false, savedSearch = BackupSavedSearch("Feed $run", "q", "[]", source))
        val key = FeedSyncItems.key(feed)
        fun items(vararg feeds: BackupFeed, versionAt: Long) = FeedSyncItems.outgoing(protoBuf, feeds.toList(), emptyMap(), versionAt)
            .map { it.item }

        // A adds a feed; B's delta receives it as an item and nothing in the opaque field
        a.merge(SyncYomiBackup(items = items(feed, versionAt = now)), full = true)
        val (delta, changed) = b.merge(SyncYomiBackup(), full = false)
        changed shouldBe true
        val received = delta.items.single { it.key == key }
        FeedSyncItems.decode(protoBuf, received) shouldBe feed

        // A deletes it; B learns of the tombstone, and an outdated copy from B does not bring it back
        a.delete(listOf(DeletionItem(FeedSyncItems.KIND, key, at = now + 1)))
        val (afterDelete, _) = b.merge(SyncYomiBackup(), full = false)
        afterDelete.deletions.map { it.kind to it.key } shouldContain (FeedSyncItems.KIND to key)
        val (stale, _) = b.merge(SyncYomiBackup(items = listOf(received)), full = false)
        stale.deletions.map { it.key } shouldContain key
        a.snapshot()!!.items.map { it.key } shouldNotContain key

        // Created again with a higher version, it is live again for the other device
        a.merge(SyncYomiBackup(items = items(feed, versionAt = now + 10)), full = false)
        val (recreated, _) = b.merge(SyncYomiBackup(), full = false)
        recreated.items.single { it.key == key }.version shouldBe now + 10
    }
}
// ANK <--
