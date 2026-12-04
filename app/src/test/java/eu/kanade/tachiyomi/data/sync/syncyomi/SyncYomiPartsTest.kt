package eu.kanade.tachiyomi.data.sync.syncyomi

import eu.kanade.tachiyomi.data.backup.models.BackupCategory
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import eu.kanade.tachiyomi.data.backup.models.BackupPreference
import eu.kanade.tachiyomi.data.backup.models.StringPreferenceValue
import eu.kanade.tachiyomi.data.sync.service.parseSuggestedParts
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test

// ANK -->
class SyncYomiPartsTest {

    @Test
    fun `buckets match the server's test vectors`() {
        SyncYomiParts.partOf("2499283573021220255|/manga/one-piece", 4) shouldBe 3
        SyncYomiParts.partOf("1|/m", 7) shouldBe 6
    }

    @Test
    fun `parts hold every entry once, categories in each, settings only in part zero`() {
        val entries = (1..50).map { BackupManga(source = 1, url = "/a/$it", title = "") }
        val full = SyncYomiBackup(
            backupManga = entries,
            backupCategories = listOf(BackupCategory(name = "C", order = 0)),
            backupPreferences = listOf(BackupPreference("k", StringPreferenceValue("v"))),
        )
        val parts = (0 until 4).map { SyncYomiParts.split(full, it, 4) }

        parts.flatMap { it.backupManga }.map { it.url } shouldContainExactlyInAnyOrder entries.map { it.url }
        parts.forEach { it.backupCategories.size shouldBe 1 }
        parts[0].backupPreferences.size shouldBe 1
        parts.drop(1).forEach { it.backupPreferences.shouldBeEmpty() }
        parts.forEachIndexed { index, part ->
            part.backupManga.forEach { SyncYomiParts.partOf(SyncYomiParts.key(it.source, it.url), 4) shouldBe index }
        }
    }

    @Test
    fun `the count grows with the library and stays in the server's bounds`() {
        SyncYomiParts.count(suggested = 1, entries = 10) shouldBe 1
        SyncYomiParts.count(suggested = 1, entries = 1_000) shouldBe 3
        SyncYomiParts.count(suggested = 5, entries = 10) shouldBe 5
        SyncYomiParts.count(suggested = 1, entries = 10_000_000) shouldBe SyncYomiParts.MAX_PARTS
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
