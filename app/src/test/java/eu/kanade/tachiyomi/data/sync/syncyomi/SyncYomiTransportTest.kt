package eu.kanade.tachiyomi.data.sync.syncyomi

import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupCategory
import eu.kanade.tachiyomi.data.backup.models.BackupChapter
import eu.kanade.tachiyomi.data.backup.models.BackupExtensionRepos
import eu.kanade.tachiyomi.data.backup.models.BackupHistory
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import eu.kanade.tachiyomi.data.backup.models.BackupTracking
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoBuf
import kotlinx.serialization.protobuf.ProtoNumber
import okio.Buffer
import okio.GzipSource
import okio.buffer
import org.junit.jupiter.api.Test

// ANK -->
/**
 * The adapter against a Kotlin mirror of the server's `proto/syncyomi/backup/v1/backup.proto` (syncyomi
 * `d13f97e`). This proves field numbers and wire types line up; it is not a test against a running server.
 */
@OptIn(ExperimentalSerializationApi::class)
class SyncYomiTransportTest {

    private val protoBuf = ProtoBuf

    @Test
    fun `entries reach the server's manga fields with their anime data kept`() {
        val upload = SyncYomiTransport.encode(sampleBackup(), localParents = emptyMap(), customInfoIncluded = true)
        val bytes = protoBuf.encodeToByteArray(SyncYomiBackup.serializer(), upload)

        val server = protoBuf.decodeFromByteArray(ServerBackup.serializer(), bytes)

        server.backupManga.map { it.url } shouldContainExactly listOf("/show", "/show/s2")
        val show = server.backupManga.first()
        show.source shouldBe 7L
        show.title shouldBe "Show"
        show.version shouldBe 12L
        show.favoriteModifiedAt shouldBe 1_700_000_000L
        show.customTitle shouldBe "My show"
        show.categories shouldContainExactly listOf(1L)
        show.tracking.single().mediaId shouldBe 99L
        show.history.single().lastRead shouldBe 1_700_000_100_000L
        val episode = show.chapters.single()
        episode.url shouldBe "/show/1"
        episode.read shouldBe true
        // The watched position travels where the server keeps the page number
        episode.lastPageRead shouldBe 600L
        episode.version shouldBe 3L

        server.backupCategories.single().uid shouldBe 4242L
        server.backupCategories.single().version shouldBe 2L
        server.backupExtensionStores.single().indexUrl shouldBe "https://repo.example/index.min.json"
        // Nothing reaches the root fields the server stores as one opaque item, except the marker and feeds
        server.legacyAnime shouldBe emptyList()
    }

    @Test
    fun `anime-only fields survive the server's decode and encode`() {
        val upload = SyncYomiTransport.encode(sampleBackup(), localParents = emptyMap(), customInfoIncluded = true)
        val bytes = protoBuf.encodeToByteArray(SyncYomiBackup.serializer(), upload)

        // The server re-encodes each entry from its stored payload, which keeps the fields it does not
        // know. A round trip through the Anikku model of the same bytes stands in for that here.
        val back = SyncYomiTransport.decode(
            protoBuf.decodeFromByteArray(SyncYomiBackup.serializer(), bytes),
            localIds = emptyMap(),
        ).backup

        val season = back.backupManga.single { it.url == "/show/s2" }
        season.seasonNumber shouldBe 2.0
        season.fetchType shouldBe eu.kanade.tachiyomi.animesource.model.FetchType.Episodes
        val episode = back.backupManga.first().episodes.single()
        episode.totalSeconds shouldBe 1_440L
        episode.fillermark shouldBe true
        episode.summary shouldBe "Recap"
        back.backupManga.first().backgroundUrl shouldBe "https://img/bg.jpg"
        back.backupManga.first().customInfoIncluded shouldBe true
    }

    @Test
    fun `local ids stay on the device and seasons name their parent by source and URL`() {
        val upload = SyncYomiTransport.encode(sampleBackup(), localParents = emptyMap(), customInfoIncluded = false)

        upload.backupManga.forEach {
            it.id.shouldBeNull()
            it.parentId.shouldBeNull()
            it.syncKind shouldBe SyncYomiTransport.ENTRY_KIND
        }
        val season = upload.backupManga.single { it.url == "/show/s2" }
        season.parentSource shouldBe 7L
        season.parentUrl shouldBe "/show"
    }

    @Test
    fun `a season whose parent is only local names it through the local key`() {
        val seasonOnly = Backup(backupManga = listOf(season(parentId = 55)))
        val upload = SyncYomiTransport.encode(seasonOnly, localParents = mapOf(55L to (7L to "/show")), customInfoIncluded = false)

        upload.backupManga.single().parentUrl shouldBe "/show"
    }

    @Test
    fun `decoded seasons are grouped with a parent in the response or linked to the local one`() {
        val remote = SyncYomiTransport.encode(sampleBackup(), emptyMap(), customInfoIncluded = false)

        val grouped = SyncYomiTransport.decode(remote, localIds = emptyMap())
        val parent = grouped.backup.backupManga.single { it.url == "/show" }
        grouped.backup.backupManga.single { it.url == "/show/s2" }.parentId shouldBe parent.id
        (parent.id!! < 0) shouldBe true
        grouped.pendingSeasonLinks shouldBe emptyList()

        val seasonOnly = remote.copy(backupManga = remote.backupManga.filter { it.url == "/show/s2" })
        SyncYomiTransport.decode(seasonOnly, localIds = mapOf((7L to "/show") to 31L))
            .backup.backupManga.single().parentId shouldBe 31L

        val pending = SyncYomiTransport.decode(seasonOnly, localIds = emptyMap())
        pending.backup.backupManga.single().parentId.shouldBeNull()
        pending.pendingSeasonLinks shouldContainExactly listOf(PendingSeasonLink(7, "/show/s2", 7, "/show"))
    }

    @Test
    fun `libraries are classified before anything is uploaded or restored`() {
        SyncYomiTransport.classify(null) shouldBe RemoteLibraryKind.EMPTY
        SyncYomiTransport.classify(SyncYomiBackup()) shouldBe RemoteLibraryKind.EMPTY

        val ours = SyncYomiTransport.encode(sampleBackup(), emptyMap(), customInfoIncluded = false)
        SyncYomiTransport.classify(ours) shouldBe RemoteLibraryKind.ANIKKU

        // A manga app's entries carry no marker
        val mangaApp = protoBuf.decodeFromByteArray(
            SyncYomiBackup.serializer(),
            protoBuf.encodeToByteArray(ServerBackup.serializer(), ServerBackup(backupManga = listOf(ServerManga(source = 1, url = "/manga")))),
        )
        SyncYomiTransport.classify(mangaApp) shouldBe RemoteLibraryKind.FOREIGN
        SyncYomiTransport.classify(ours.copy(backupManga = ours.backupManga + mangaApp.backupManga)) shouldBe RemoteLibraryKind.FOREIGN

        // Settings without any Anikku marker are not applied either
        SyncYomiTransport.classify(SyncYomiBackup(backupCategories = listOf(BackupCategory("Reading")))) shouldBe
            RemoteLibraryKind.FOREIGN
    }

    @Test
    fun `a delta with only a changed category is not another app's library`() {
        // Found on the emulator: a delta leaves out the unchanged library marker
        val delta = SyncYomiBackup(backupCategories = listOf(BackupCategory("Renamed", uid = 7, version = 2)))
        SyncYomiTransport.hasForeignEntries(delta) shouldBe false
        val ours = SyncYomiTransport.encode(sampleBackup(), emptyMap(), customInfoIncluded = false)
        SyncYomiTransport.hasForeignEntries(ours.copy(library = null)) shouldBe false
        val mangaApp = ours.copy(backupManga = ours.backupManga + BackupManga(source = 1, url = "/manga"))
        SyncYomiTransport.hasForeignEntries(mangaApp) shouldBe true
    }

    @Test
    fun `an Anikku protocol v1 library is recognised in the server's opaque item`() {
        // What the server renders after an Anikku v1 upload: the aniyomi root fields as unknown root data
        val v1 = protoBuf.encodeToByteArray(Backup.serializer(), sampleBackup())
        val rendered = protoBuf.decodeFromByteArray(SyncYomiBackup.serializer(), v1)

        SyncYomiTransport.classify(rendered) shouldBe RemoteLibraryKind.LEGACY_ANIKKU_V1
        SyncYomiTransport.legacyLibrary(rendered)!!.backupManga.map { it.url } shouldContainExactly listOf("/show", "/show/s2")
    }

    @Test
    fun `the streamed request decodes to the same backup`() {
        val upload = SyncYomiTransport.encode(sampleBackup(), emptyMap(), customInfoIncluded = true)
        val buffer = Buffer()
        SyncYomiRequestBody(upload, protoBuf, gzip = true).writeTo(buffer)

        val bytes = GzipSource(buffer).buffer().readByteArray()
        // Some backup models compare by identity, so compare what they encode to
        val decoded = protoBuf.decodeFromByteArray(SyncYomiBackup.serializer(), bytes)
        protoBuf.encodeToByteArray(SyncYomiBackup.serializer(), decoded) shouldBe
            protoBuf.encodeToByteArray(SyncYomiBackup.serializer(), upload)
    }

    @Test
    fun `zero values a proto3 server leaves out still decode, and backups keep writing them`() {
        // Found against a real server: Go omits zero values, which Anikku's models used to require
        val serverTracking = protoBuf.encodeToByteArray(ServerTracking.serializer(), ServerTracking(syncId = 2, mediaId = 5))
        protoBuf.decodeFromByteArray(BackupTracking.serializer(), serverTracking).libraryId shouldBe 0L
        val localSource = protoBuf.encodeToByteArray(ServerManga.serializer(), ServerManga(source = 0, url = "/local"))
        protoBuf.decodeFromByteArray(BackupManga.serializer(), localSource).source shouldBe 0L

        // Older Anikku versions still require the fields, so they are written even when zero
        val written = protoBuf.encodeToByteArray(BackupTracking.serializer(), BackupTracking(syncId = 0, libraryId = 0))
        written.toList() shouldBe listOf<Byte>(0x08, 0x00, 0x10, 0x00)
    }

    private fun sampleBackup() = Backup(
        backupManga = listOf(
            BackupManga(
                source = 7,
                url = "/show",
                title = "Show",
                version = 12,
                favoriteModifiedAt = 1_700_000_000,
                categories = listOf(1),
                customTitle = "My show",
                backgroundUrl = "https://img/bg.jpg",
                id = 55,
                episodes = listOf(
                    BackupChapter(
                        url = "/show/1",
                        name = "Episode 1",
                        seen = true,
                        lastSecondSeen = 600,
                        totalSeconds = 1_440,
                        version = 3,
                        fillermark = true,
                        summary = "Recap",
                    ),
                ),
                tracking = listOf(BackupTracking(syncId = 2, libraryId = 0, mediaId = 99)),
                history = listOf(BackupHistory("/show/1", 1_700_000_100_000, 600)),
            ),
            season(parentId = 55),
        ),
        backupCategories = listOf(BackupCategory("Watching", order = 1, uid = 4242, version = 2)),
        backupExtensionRepo = listOf(
            BackupExtensionRepos("https://repo.example/index.min.json", "Repo", null, "https://repo.example", "ab:cd"),
        ),
    )

    private fun season(parentId: Long) = BackupManga(
        source = 7,
        url = "/show/s2",
        title = "Show S2",
        parentId = parentId,
        seasonNumber = 2.0,
    )

    // The server's messages, field for field (proto/syncyomi/backup/v1/backup.proto)
    @Serializable
    private data class ServerBackup(
        @ProtoNumber(1) val backupManga: List<ServerManga> = emptyList(),
        @ProtoNumber(2) val backupCategories: List<ServerCategory> = emptyList(),
        @ProtoNumber(106) val backupExtensionStores: List<ServerExtensionStore> = emptyList(),
        @ProtoNumber(501) val legacyAnime: List<ServerManga> = emptyList(),
    )

    @Serializable
    private data class ServerManga(
        @ProtoNumber(1) val source: Long = 0,
        @ProtoNumber(2) val url: String = "",
        @ProtoNumber(3) val title: String = "",
        @ProtoNumber(16) val chapters: List<ServerChapter> = emptyList(),
        @ProtoNumber(17) val categories: List<Long> = emptyList(),
        @ProtoNumber(18) val tracking: List<ServerTracking> = emptyList(),
        @ProtoNumber(104) val history: List<ServerHistory> = emptyList(),
        @ProtoNumber(107) val favoriteModifiedAt: Long? = null,
        @ProtoNumber(109) val version: Long = 0,
        @ProtoNumber(800) val customTitle: String? = null,
    )

    @Serializable
    private data class ServerChapter(
        @ProtoNumber(1) val url: String = "",
        @ProtoNumber(4) val read: Boolean = false,
        @ProtoNumber(6) val lastPageRead: Long = 0,
        @ProtoNumber(12) val version: Long = 0,
    )

    @Serializable
    private data class ServerHistory(
        @ProtoNumber(1) val url: String = "",
        @ProtoNumber(2) val lastRead: Long = 0,
    )

    @Serializable
    private data class ServerTracking(
        @ProtoNumber(1) val syncId: Int = 0,
        @ProtoNumber(100) val mediaId: Long = 0,
    )

    @Serializable
    private data class ServerCategory(
        @ProtoNumber(1) val name: String = "",
        @ProtoNumber(601) val version: Long = 0,
        @ProtoNumber(602) val uid: Long = 0,
    )

    @Serializable
    private data class ServerExtensionStore(
        @ProtoNumber(1) val indexUrl: String = "",
    )
}
// ANK <--
