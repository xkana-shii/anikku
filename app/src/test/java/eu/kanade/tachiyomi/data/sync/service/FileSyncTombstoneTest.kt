package eu.kanade.tachiyomi.data.sync.service

import android.content.Context
import eu.kanade.domain.sync.SyncPreferences
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupChapter
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import eu.kanade.tachiyomi.data.sync.SyncManager
import eu.kanade.tachiyomi.data.sync.animeSyncKey
import eu.kanade.tachiyomi.data.sync.episodeSyncKey
import io.kotest.matchers.shouldBe
import io.mockk.mockk
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.InMemoryPreferenceStore
import tachiyomi.core.common.preference.InMemoryPreferenceStore.InMemoryPreference
import tachiyomi.core.common.preference.Preference
import tachiyomi.domain.sync.SyncKind

// ANK -->
class FileSyncTombstoneTest {

    private class FakeFileSync(prefs: SyncPreferences) : SyncService(mockk(relaxed = true), Json, prefs) {
        override suspend fun doSync(syncData: SyncData, full: Boolean) = SyncResult(null)
        fun merge(local: Backup, remote: Backup) = mergeSyncData(SyncData(backup = local), SyncData(backup = remote))
        val deletions get() = mergeDeletions
    }

    private fun anime(url: String, modified: Long, vararg episodes: BackupChapter) =
        BackupManga(source = 1, url = url, title = url, lastModifiedAt = modified, episodes = episodes.toList())

    private fun episode(url: String, modified: Long) = BackupChapter(url = url, name = url, lastModifiedAt = modified)

    private fun prefs(current: SyncManager.SyncService, lastSynced: SyncManager.SyncService, seconds: Long) =
        SyncPreferences(
            InMemoryPreferenceStore(
                sequenceOf(
                    InMemoryPreference("sync_service", current.value, 0),
                    InMemoryPreference(Preference.appStateKey("last_synced_service"), lastSynced.value, -1),
                    InMemoryPreference(Preference.appStateKey("last_sync_timestamp"), seconds * 1000, 0L),
                ),
            ),
        )

    @Test
    fun `an unchanged entry the remote deleted is dropped and deleted here, a new one is kept`() {
        val drive = SyncManager.SyncService.GOOGLE_DRIVE
        val sync = FakeFileSync(prefs(drive, drive, 1_000))
        val local = Backup(backupManga = listOf(anime("old", 900), anime("new", 1_100), anime("both", 900, episode("e1", 900), episode("e2", 900))))
        val remote = Backup(backupManga = listOf(anime("both", 900, episode("e1", 900)), anime("remoteOld", 800)))

        val merged = sync.merge(local, remote).backup!!.backupManga

        merged.map { it.url }.toSet() shouldBe setOf("new", "both")
        merged.single { it.url == "both" }.episodes.map { it.url } shouldBe listOf("e1")
        sync.deletions.map { it.kind to it.key }.toSet() shouldBe setOf(
            SyncKind.ANIME to animeSyncKey(1, "old"),
            SyncKind.EPISODE to episodeSyncKey(1, "both", "e2"),
        )
    }

    @Test
    fun `a last sync through another service drops nothing`() {
        val sync = FakeFileSync(prefs(SyncManager.SyncService.GOOGLE_DRIVE, SyncManager.SyncService.SYNCYOMI, 1_000))

        val merged = sync.merge(Backup(backupManga = listOf(anime("old", 900))), Backup(backupManga = emptyList()))

        merged.backup!!.backupManga.map { it.url } shouldBe listOf("old")
        sync.deletions shouldBe emptyList()
    }
}
// ANK <--
