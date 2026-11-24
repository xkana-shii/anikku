package eu.kanade.tachiyomi.data.backup.models

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

// ANK -->
class BackupHistoryTest {

    @Test
    fun `copies of one episode keep the latest date and add their watch time`() {
        val merged = listOf(
            BackupHistory(url = "/ep/1", lastRead = 2_000, readDuration = 30),
            BackupHistory(url = "/ep/1", lastRead = 1_000, readDuration = 45),
            BackupHistory(url = "/ep/2", lastRead = 5_000, readDuration = 10),
        ).mergeByEpisode()

        merged shouldBe mapOf(
            "/ep/1" to MergedBackupHistory(readAt = 2_000, readDuration = 75),
            "/ep/2" to MergedBackupHistory(readAt = 5_000, readDuration = 10),
        )
    }

    @Test
    fun `removed history keeps its zero date`() {
        listOf(BackupHistory(url = "/ep/1", lastRead = 0, readDuration = 0)).mergeByEpisode() shouldBe
            mapOf("/ep/1" to MergedBackupHistory(readAt = 0, readDuration = 0))
    }
}
// ANK <--
