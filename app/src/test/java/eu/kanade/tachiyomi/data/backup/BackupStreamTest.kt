package eu.kanade.tachiyomi.data.backup

import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupCategory
import eu.kanade.tachiyomi.data.backup.models.BackupChapter
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import eu.kanade.tachiyomi.data.backup.models.BackupSource
import eu.kanade.tachiyomi.data.backup.models.BackupTracking
import eu.kanade.tachiyomi.data.backup.models.LegacyBackup
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import kotlinx.serialization.protobuf.ProtoBuf
import okio.Buffer
import org.junit.jupiter.api.Test

// ANK -->
class BackupStreamTest {

    private val protoBuf = ProtoBuf

    @Test
    fun `a streamed backup is the same message older versions read`() {
        val backup = sample()
        val streamed = Buffer().also { sink ->
            backup.backupManga.forEach { BackupStream.writeEntry(sink, protoBuf, it) }
            BackupStream.writeRest(sink, protoBuf, backup)
        }.readByteArray()

        val decoded = protoBuf.decodeFromByteArray(Backup.serializer(), streamed)
        decoded.backupManga.map { it.url } shouldContainExactly listOf("/a", "/a/s2", "/b")
        decoded.backupManga.first().episodes.single().lastSecondSeen shouldBe 30
        decoded.backupCategories.single().name shouldBe "Watching"
        decoded.backupSources.single().sourceId shouldBe 7
        BackupDetector.isLegacyBackup(streamed) shouldBe false
    }

    @Test
    fun `entries are indexed by header and then read one at a time`() {
        val bytes = protoBuf.encodeToByteArray(Backup.serializer(), sample())

        val index = BackupStream.index(Buffer().write(bytes), protoBuf)
        index.legacy shouldBe false
        index.entries.map { it.url } shouldContainExactly listOf("/a", "/a/s2", "/b")
        index.entries[1].parentId shouldBe 1L
        index.entries[0].tracking.single().syncId shouldBe 2
        index.rest.backupManga shouldBe emptyList()
        index.rest.backupCategories.single().name shouldBe "Watching"

        val read = mutableListOf<Pair<Int, String>>()
        BackupStream.forEachEntry(Buffer().write(bytes), protoBuf) { i, entry -> read += i to entry.url }
        read shouldContainExactly listOf(0 to "/a", 1 to "/a/s2", 2 to "/b")
    }

    @Test
    fun `old Aniyomi backups are recognised and read`() {
        val legacy = LegacyBackup(
            backupManga = listOf(BackupManga(source = 7, url = "/old")),
            backupCategories = listOf(BackupCategory("Old")),
        )
        val bytes = protoBuf.encodeToByteArray(LegacyBackup.serializer(), legacy)

        val index = BackupStream.index(Buffer().write(bytes), protoBuf)
        index.legacy shouldBe true
        index.entries.single().url shouldBe "/old"
        index.rest.backupCategories.single().name shouldBe "Old"
        val urls = mutableListOf<String>()
        BackupStream.forEachEntry(Buffer().write(bytes), protoBuf) { _, entry -> urls += entry.url }
        urls shouldContainExactly listOf("/old")
    }

    private fun sample() = Backup(
        backupManga = listOf(
            BackupManga(
                source = 7,
                url = "/a",
                id = 1,
                episodes = listOf(BackupChapter(url = "/a/1", name = "1", lastSecondSeen = 30)),
                tracking = listOf(BackupTracking(syncId = 2, libraryId = 0)),
            ),
            BackupManga(source = 7, url = "/a/s2", parentId = 1),
            BackupManga(source = 7, url = "/b"),
        ),
        backupCategories = listOf(BackupCategory("Watching")),
        backupSources = listOf(BackupSource("Source", 7)),
    )
}
// ANK <--
