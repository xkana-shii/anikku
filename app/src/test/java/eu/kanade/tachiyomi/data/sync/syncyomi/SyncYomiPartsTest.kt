package eu.kanade.tachiyomi.data.sync.syncyomi

import eu.kanade.tachiyomi.data.backup.models.BackupChapter
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import eu.kanade.tachiyomi.data.sync.service.parseSuggestedParts
import io.kotest.matchers.shouldBe
import kotlinx.serialization.json.Json
import kotlinx.serialization.protobuf.ProtoBuf
import org.junit.jupiter.api.Test

// ANK -->
class SyncYomiPartsTest {

    @Test
    fun `buckets match the server's test vectors`() {
        SyncYomiParts.partOf(2499283573021220255, "/manga/one-piece", 4) shouldBe 3
        SyncYomiParts.partOf(1, "/m", 7) shouldBe 6
    }

    @Test
    fun `the count follows episodes and entries and stays in the server's bounds`() {
        SyncYomiParts.count(suggested = 1, entries = 10, episodes = 100) shouldBe 1
        SyncYomiParts.count(suggested = 1, entries = 1_000, episodes = 100) shouldBe 3
        SyncYomiParts.count(suggested = 1, entries = 10, episodes = 25_000) shouldBe 3
        SyncYomiParts.count(suggested = 5, entries = 10, episodes = 0) shouldBe 5
        SyncYomiParts.count(suggested = 1, entries = 10_000_000, episodes = 0) shouldBe SyncYomiParts.MAX_PARTS
    }

    @Test
    fun `a run keeps the smallest cursor and any full sync request`() {
        val run = FullSyncRun(identity = "a", cursor = 5, count = 3, startedAt = 100)
            .after(answerCursor = 40, answerFullRequested = false)
            .after(answerCursor = 42, answerFullRequested = true)
            .after(answerCursor = 41, answerFullRequested = false)
        run.isFinished shouldBe true
        run.smallestCursor shouldBe 40
        run.fullRequested shouldBe true
    }

    @Test
    fun `a run resumes only for the same account, cursor and day`() {
        val run = FullSyncRun(identity = "a", cursor = 5, count = 3, startedAt = 100).after(40, false)
        run.canResume("a", 5, 200) shouldBe true
        run.canResume("b", 5, 200) shouldBe false
        run.canResume("a", 6, 200) shouldBe false
        run.canResume("a", 5, 100 + SyncYomiParts.MAX_RUN_AGE_SECONDS + 1) shouldBe false
        run.copy(smallestCursor = null).canResume("a", 5, 200) shouldBe false
    }

    @Test
    fun `a part too large doubles the count and starts over, up to the server's limit`() {
        val run = FullSyncRun(identity = "a", cursor = 5, count = 3, startedAt = 100).after(40, true)
        val finer = run.splitFiner()!!
        finer.count shouldBe 6
        finer.nextPart shouldBe 0
        finer.smallestCursor shouldBe null
        finer.fullRequested shouldBe false
        run.copy(count = SyncYomiParts.MAX_PARTS).splitFiner() shouldBe null
    }

    @Test
    fun `a large library is sent in parts of bounded size`() {
        val entries = (1..20_000).map { n ->
            BackupManga(
                source = 1L + n % 7,
                url = "/anime/$n",
                title = "Anime $n",
                description = "x".repeat(200),
                episodes = (1..20).map { BackupChapter(url = "/anime/$n/$it", name = "Episode $it", seen = it < 10) },
            )
        }
        val count = SyncYomiParts.count(suggested = 1, entries = entries.size, episodes = 20L * entries.size)
        fun size(list: List<BackupManga>) =
            ProtoBuf.encodeToByteArray(SyncYomiBackup.serializer(), SyncYomiBackup(backupManga = list)).size.toLong()
        val whole = size(entries)
        val largest = entries.groupBy { SyncYomiParts.partOf(it.source, it.url, count) }.values.maxOf { size(it) }
        println("parts=$count whole=${whole / 1024} KiB largest part=${largest / 1024} KiB")
        count shouldBe 50
        (largest * count < whole * 3 / 2) shouldBe true
    }

    @Test
    fun `capabilities name parts only when the feature is listed`() {
        val json = Json { ignoreUnknownKeys = true }
        parseSuggestedParts(json, """{"version":2,"features":["parts"],"fullSync":{"parts":39}}""") shouldBe 39
        parseSuggestedParts(json, """{"version":2,"merge":true}""") shouldBe 0
        parseSuggestedParts(json, "not json") shouldBe 0
    }
}
// ANK <--
