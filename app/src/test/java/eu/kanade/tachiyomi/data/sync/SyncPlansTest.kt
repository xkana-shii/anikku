package eu.kanade.tachiyomi.data.sync

import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.sync.models.SyncSettings
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupCategory
import eu.kanade.tachiyomi.data.backup.models.BackupChapter
import eu.kanade.tachiyomi.data.backup.models.BackupHistory
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import eu.kanade.tachiyomi.data.backup.models.BackupMergedMangaReference
import eu.kanade.tachiyomi.data.backup.models.BackupPreference
import eu.kanade.tachiyomi.data.backup.models.BackupSourcePreferences
import eu.kanade.tachiyomi.data.backup.models.BooleanPreferenceValue
import eu.kanade.tachiyomi.data.backup.models.StringPreferenceValue
import eu.kanade.tachiyomi.data.sync.service.acknowledgedDeletions
import eu.kanade.tachiyomi.data.sync.service.deletionItems
import eu.kanade.tachiyomi.data.sync.syncyomi.BackupDeletedItem
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.Preference
import tachiyomi.domain.sync.PendingDeletion
import tachiyomi.domain.sync.SyncKind

// ANK -->
class SyncPlansTest {

    @Test
    fun `the members of a merged entry are restored with it, and those a merged entry waits for`() {
        val merged = BackupManga(source = 6969, url = "/m").apply {
            mergedMangaReferences = listOf(
                BackupMergedMangaReference(mergeUrl = "/m", mangaUrl = "/m", mangaSourceId = 6969),
                BackupMergedMangaReference(mergeUrl = "/m", mangaUrl = "/a", mangaSourceId = 1),
            )
        }
        mergeMemberKeys(listOf(merged), listOf(2L to "/b")) shouldBe setOf(1L to "/a", 2L to "/b")
    }

    @Test
    fun `credentials never travel in a sync`() {
        val secret = StringPreferenceValue("secret")
        val prefs = listOf(
            BackupPreference(Preference.privateKey("track_token_1"), secret),
            BackupPreference(Preference.privateKey("pref_mangasync_password_2"), secret),
            BackupPreference(Preference.privateKey("pref_webhook_discord_url"), secret),
            BackupPreference(Preference.privateKey("sync_client_extra_headers"), secret),
            BackupPreference("connection_sync_client_api_key", secret),
            BackupPreference("pref_player_speed", secret),
        )
        filterSyncableAppPreferences(prefs, syncPinnedSources = true).map { it.key } shouldContainExactly
            listOf("pref_player_speed")

        val source = listOf(
            BackupSourcePreferences("source_1", listOf(BackupPreference(Preference.privateKey("login"), secret))),
            BackupSourcePreferences("source_2", listOf(BackupPreference("quality", secret), BackupPreference(Preference.privateKey("token"), secret))),
        )
        filterSyncableSourcePreferences(source).map { it.sourceKey to it.prefs.map { p -> p.key } } shouldContainExactly
            listOf("source_2" to listOf("quality"))
    }

    @Test
    fun `only a server that keeps unstated lists clears the categories of an entry`() {
        answerListsEveryCategory(true, true, setOf("items", "keeps-unstated-lists")) shouldBe true
        answerListsEveryCategory(true, true, setOf("items", "known-fields")) shouldBe false
        answerListsEveryCategory(false, true, setOf("keeps-unstated-lists")) shouldBe false
        answerListsEveryCategory(true, false, setOf("keeps-unstated-lists")) shouldBe false
    }

    @Test
    fun `a delta keeps changed entries with only their changed episodes`() {
        val entries = listOf(
            entry("/a", modified = 50, episodes = listOf(episode("/a/1", 10), episode("/a/2", 60))),
            entry("/b", modified = 10, episodes = listOf(episode("/b/1", 70))),
            entry("/c", modified = 10, history = listOf(BackupHistory("/c/1", 80_000))),
            entry("/d", modified = 10),
        )

        val delta = changedSince(entries, since = 40)

        delta.map { it.url } shouldContainExactly listOf("/a", "/b", "/c")
        delta[0].episodes.map { it.url } shouldContainExactly listOf("/a/2")
        delta[1].episodes.map { it.url } shouldContainExactly listOf("/b/1")
    }

    @Test
    fun `removed history travels as a tombstone, not as a zero row`() {
        val entry = entry("/a", modified = 0, history = listOf(BackupHistory("/a/1", 0), BackupHistory("/a/2", 5)))
        dropRemovedHistory(listOf(entry))
        entry.history.map { it.url } shouldContainExactly listOf("/a/2")
    }

    @Test
    fun `an empty category delta keeps the local categories`() {
        val local = listOf(BackupCategory("Watching", order = 0, uid = 1))
        mergeSyncCategories(local, emptyList()) shouldBe local
    }

    @Test
    fun `remote categories replace local ones by uid, then by name, and never duplicate a name`() {
        val local = listOf(
            BackupCategory("Watching", order = 0, uid = 1),
            BackupCategory("Planned", order = 1, uid = 2),
        )
        val remote = listOf(
            BackupCategory("Now watching", order = 0, uid = 1, version = 3),
            BackupCategory("planned", order = 1, uid = 9),
            BackupCategory("Dropped", order = 2, uid = 3),
        )

        val merged = mergeSyncCategories(local, remote)

        merged.map { it.name to it.uid } shouldContainExactly listOf("Now watching" to 1L, "planned" to 9L, "Dropped" to 3L)
    }

    @Test
    fun `only uploaded categories missing from a complete list are deleted`() {
        val local = listOf(
            BackupCategory("Kept", uid = 1),
            BackupCategory("Deleted elsewhere", uid = 2),
            BackupCategory("Created during the sync", uid = 3),
        )
        val uploaded = local.take(2)
        val remote = listOf(BackupCategory("Kept", uid = 1))

        categoriesMissingFromRemote(local, remote, uploaded).map { it.uid } shouldContainExactly listOf(2L)
        categoriesMissingFromRemote(local, emptyList(), uploaded).shouldBeEmpty()
    }

    @Test
    fun `a delayed history removal does not beat a newer watch`() {
        // Removed at 1000 s; watched again at 1001 s on another device
        historyTombstoneApplies(atSeconds = 1_000, localReadAtMillis = 1_001_000) shouldBe false
        // Watched at 999 s, removed later
        historyTombstoneApplies(atSeconds = 1_000, localReadAtMillis = 999_500) shouldBe true
        // The same second counts as before the removal, as on the server
        historyTombstoneApplies(atSeconds = 1_000, localReadAtMillis = 1_000_900) shouldBe true
        historyTombstoneApplies(atSeconds = 0, localReadAtMillis = 5_000_000) shouldBe true
    }

    @Test
    fun `an anime tombstone never removes a library entry added after the deletion`() {
        animeTombstoneApplies(favorite = false, favoriteModifiedAt = 2_000, atSeconds = 1_000) shouldBe true
        animeTombstoneApplies(favorite = true, favoriteModifiedAt = 2_000, atSeconds = 1_000) shouldBe false
        animeTombstoneApplies(favorite = true, favoriteModifiedAt = 500, atSeconds = 1_000) shouldBe true
        animeTombstoneApplies(favorite = true, favoriteModifiedAt = 500, atSeconds = 0) shouldBe false
    }

    @Test
    fun `tombstones are read by kind and settings sections are never deleted`() {
        val plan = deletionPlan(
            listOf(
                BackupDeletedItem("manga", "7|/a", at = 5),
                BackupDeletedItem("chapter", "7|/a\u001f/a/1"),
                BackupDeletedItem("history", "7|/a\u001f/a/2", at = 9),
                BackupDeletedItem("category", "uid:42"),
                BackupDeletedItem("category", "name:Old"),
                BackupDeletedItem("saved_search", "Popular|7"),
                BackupDeletedItem("app_pref", "theme"),
                BackupDeletedItem("chapter", "unreadable"),
            ),
        )

        plan.anime shouldContainExactly listOf(AnimeTombstone(7, "/a", 5))
        plan.episodes shouldContainExactly listOf(EpisodeTombstone(7, "/a", "/a/1"))
        plan.history shouldContainExactly listOf(HistoryTombstone(EpisodeTombstone(7, "/a", "/a/2"), 9))
        plan.categoryUids shouldContainExactly listOf(42L)
        plan.categoryNames shouldContainExactly listOf("Old")
        plan.savedSearches shouldContainExactly listOf("Popular" to 7L)
        plan.skippedKinds shouldBe setOf("app_pref")
    }

    @Test
    fun `keys match the server's byte for byte`() {
        animeSyncKey(7, "/a") shouldBe "7|/a"
        episodeSyncKey(7, "/a", "/a/1") shouldBe "7|/a\u001f/a/1"
    }

    @Test
    fun `device settings and credentials never travel`() {
        val prefs = listOf(
            pref("pref_try_hwdec"),
            pref("connection_sync_client_api_key"),
            pref("connection_webdav_password"),
            pref(SourcePreferences.PINNED_SOURCES_PREF_KEY),
            pref("sync_pinned_sources"),
            pref("pref_player_speed"),
            // local category ids and, as before, the source exclusions
            pref("pref_webhook_excluded_categories"),
            pref("discord_rpc_incognito_categories"),
            pref("animelib_update_sources_exclude"),
        )

        filterSyncableAppPreferences(prefs, syncPinnedSources = false).map { it.key } shouldContainExactly
            listOf("pref_player_speed")
        filterSyncableAppPreferences(prefs, syncPinnedSources = true).map { it.key } shouldContainExactly
            listOf(SourcePreferences.PINNED_SOURCES_PREF_KEY, "pref_player_speed")
    }

    @Test
    fun `a force push keeps the server's values for sections that are not synced`() {
        val local = entry("/a", modified = 0, history = listOf(BackupHistory("/a/1", 1)))
        local.customTitle = "Local"
        val remote = entry("/a", modified = 0, history = listOf(BackupHistory("/a/1", 99)))
        remote.customTitle = "Server"

        preserveForcePushSections(listOf(local), listOf(remote), SyncSettings(history = false, customInfo = false))

        local.history.single().lastRead shouldBe 99
        local.customTitle shouldBe "Server"
    }

    @Test
    fun `force push versions are raised in the upload only`() {
        val backup = Backup(
            backupManga = listOf(entry("/a", modified = 5, episodes = listOf(episode("/a/1", 5)))),
            backupCategories = listOf(BackupCategory("C", version = 1)),
        )

        applyForcePushVersions(backup, version = 1_000, modifiedAt = 50, favoriteAt = 60, bumpCategories = false)

        backup.backupManga.single().version shouldBe 1_000
        backup.backupManga.single().episodes.single().version shouldBe 1_000
        backup.backupManga.single().favoriteModifiedAt shouldBe 60
        backup.backupCategories.single().version shouldBe 1
    }

    @Test
    fun `sections the user does not sync are not restored`() {
        val remote = entry("/a", modified = 0, episodes = listOf(episode("/a/1", 1)), history = listOf(BackupHistory("/a/1", 1)))
        remote.customTitle = "Remote"
        remote.customInfoIncluded = true

        withoutDisabledSections(listOf(remote), SyncSettings(history = false, customInfo = false))

        remote.history.shouldBeEmpty()
        remote.customTitle shouldBe null
        remote.customInfoIncluded shouldBe false
        remote.episodes.size shouldBe 1
    }

    @Test
    fun `deletions are acknowledged only as far as the server applied them`() {
        val page = listOf(
            PendingDeletion(1, SyncKind.EPISODE, "7|/a\u001f/a/1", 0),
            PendingDeletion(2, SyncKind.HISTORY, "7|/a\u001f/a/2", 1_234_000),
            PendingDeletion(3, SyncKind.ANIME, "7|/b", 0),
        )

        acknowledgedDeletions("""{"acknowledged":4,"applied":2}""", page) shouldBe page
        // A server before SyncYomi #335 only reads the episode keys
        acknowledgedDeletions("""{"acknowledged":1}""", page).map { it.id } shouldContainExactly listOf(1L)
        acknowledgedDeletions("not json", page).map { it.id } shouldContainExactly listOf(1L)
    }

    @Test
    fun `history deletions carry their time and anime deletions go last`() {
        val items = deletionItems(
            listOf(
                PendingDeletion(1, SyncKind.ANIME, "7|/b", 0),
                PendingDeletion(2, SyncKind.HISTORY, "7|/a\u001f/a/2", 1_234_567),
                PendingDeletion(3, SyncKind.EPISODE, "7|/a\u001f/a/1", 99_000),
            ),
        )

        items.map { it.kind } shouldContainExactly listOf(SyncKind.HISTORY, SyncKind.EPISODE, SyncKind.ANIME)
        items[0].at shouldBe 1_234L
        items[1].at shouldBe null
    }

    @Test
    fun `a rejected force push is dropped only when retrying cannot help`() {
        isPermanentForcePushFailure(413, permanent = false) shouldBe true
        isPermanentForcePushFailure(429, permanent = false) shouldBe false
        isPermanentForcePushFailure(503, permanent = false) shouldBe false
        isPermanentForcePushFailure(null, permanent = false) shouldBe false
        isPermanentForcePushFailure(null, permanent = true) shouldBe true
    }

    private fun entry(
        url: String,
        modified: Long,
        episodes: List<BackupChapter> = emptyList(),
        history: List<BackupHistory> = emptyList(),
    ) = BackupManga(source = 7, url = url, lastModifiedAt = modified, episodes = episodes, history = history)

    private fun episode(url: String, modified: Long) = BackupChapter(url = url, name = url, lastModifiedAt = modified)

    private fun pref(key: String) = BackupPreference(key, BooleanPreferenceValue(true))

    // ANK -->
    @Test
    fun `a tracker unlink names the entry and the tracker`() {
        val plan = deletionPlan(
            listOf(
                BackupDeletedItem(kind = "tracking", key = "7|/a|b2"),
                BackupDeletedItem(kind = "tracking", key = "7|/a"),
            ),
        )

        plan.trackers shouldBe listOf(TrackTombstone(7, "/a|b", 2))
        plan.skippedKinds shouldBe emptySet()
    }
    // ANK <--
}
// ANK <--
