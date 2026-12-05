package tachiyomi.data.sync

import app.cash.sqldelight.async.coroutines.synchronous
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import tachiyomi.data.AndroidDatabaseHandler
import tachiyomi.data.Animes
import tachiyomi.data.Database
import tachiyomi.data.DateColumnAdapter
import tachiyomi.data.FetchTypeColumnAdapter
import tachiyomi.data.History
import tachiyomi.data.StringListColumnAdapter
import tachiyomi.data.UpdateStrategyColumnAdapter
import tachiyomi.data.source.FeedSavedSearchRepositoryImpl
import tachiyomi.data.source.SavedSearchRepositoryImpl
import tachiyomi.domain.sync.SyncItemVersion
import tachiyomi.domain.sync.SyncKind

// ANK -->
/** Feed deletions as SyncYomi item tombstones: queued with the key the sync sends, and kept versioned. */
class FeedSyncDeletionTest {

    private val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { Database.Schema.synchronous().create(it) }
    private val database = Database(
        driver = driver,
        historyAdapter = History.Adapter(last_seenAdapter = DateColumnAdapter),
        animesAdapter = Animes.Adapter(
            genreAdapter = StringListColumnAdapter,
            update_strategyAdapter = UpdateStrategyColumnAdapter,
            fetch_typeAdapter = FetchTypeColumnAdapter,
            custom_genreAdapter = StringListColumnAdapter,
        ),
    )
    private val handler = AndroidDatabaseHandler(database)
    private val feeds = FeedSavedSearchRepositoryImpl(handler)
    private val savedSearches = SavedSearchRepositoryImpl(handler)
    private val sync = SyncRepositoryImpl(handler)

    @AfterEach
    fun close() = driver.close()

    private fun exec(sql: String) = driver.execute(null, sql.trimIndent(), 0)

    private fun feedCount() = database.feed_saved_searchQueries.selectAll().executeAsList().size

    init {
        exec("PRAGMA foreign_keys = ON")
        exec("INSERT INTO saved_search(_id, source, name, query, filters_json) VALUES (1, 7, 'Isekai', 'isekai', NULL)")
        exec("INSERT INTO feed_saved_search(_id, source, saved_search, global, feed_order) VALUES (10, 7, NULL, 1, 1)")
        exec("INSERT INTO feed_saved_search(_id, source, saved_search, global, feed_order) VALUES (11, 7, 1, 0, 2)")
    }

    @Test
    fun `deleting a feed queues its key and versions the deletion at its time`() = runBlocking<Unit> {
        val start = System.currentTimeMillis() / 1000
        sync.setItemVersions(SyncKind.FEED, mapOf("1|7|-" to SyncItemVersion(5, 100, "h", deleted = false)))

        feeds.delete(10)

        sync.pendingDeletionKeys(SyncKind.FEED) shouldBe setOf("1|7|-")
        val state = sync.getItemVersions(SyncKind.FEED).getValue("1|7|-")
        state.deleted shouldBe true
        (state.version >= start) shouldBe true
        (state.modifiedAt >= start) shouldBe true
        feedCount() shouldBe 1
    }

    @Test
    fun `renaming a saved search deletes its feeds' old keys elsewhere`() = runBlocking<Unit> {
        savedSearches.rename(1, "Isekai 2") shouldBe true

        sync.pendingDeletionKeys(SyncKind.FEED) shouldBe setOf("0|7|+Isekai")
        sync.getItemVersions(SyncKind.FEED)["0|7|+Isekai"]?.deleted shouldBe true
        feedCount() shouldBe 2

        // The same name again changes nothing
        savedSearches.rename(1, "Isekai 2") shouldBe true
        sync.pendingDeletionKeys(SyncKind.FEED) shouldBe setOf("0|7|+Isekai")
    }

    @Test
    fun `a feed live again drops its queued deletion, another account drops everything`() = runBlocking<Unit> {
        feeds.delete(10)
        sync.clearPendingDeletions(SyncKind.FEED, listOf("1|7|-"))
        sync.pendingDeletionKeys(SyncKind.FEED) shouldBe emptySet()

        savedSearches.delete(1)
        sync.clearAccountSyncState()
        sync.pendingDeletionKeys(SyncKind.FEED) shouldBe emptySet()
        sync.getItemVersions(SyncKind.FEED) shouldBe emptyMap()
    }

    @Test
    fun `deleting a saved search queues the feeds it takes with it`() = runBlocking<Unit> {
        savedSearches.delete(1)

        sync.pendingDeletionKeys(SyncKind.FEED) shouldBe setOf("0|7|+Isekai")
        sync.getItemVersions(SyncKind.FEED)["0|7|+Isekai"]?.deleted shouldBe true
        feedCount() shouldBe 1
    }

    @Test
    fun `a feed another device deleted is removed without queueing it back`() = runBlocking<Unit> {
        sync.deleteFeedsFromSync(mapOf("0|7|+Isekai" to 1_800_000_000L, "1|9|-" to 0L))

        feedCount() shouldBe 1
        sync.pendingDeletionKeys(SyncKind.FEED) shouldBe emptySet()
        sync.getItemVersions(SyncKind.FEED) shouldBe mapOf(
            "0|7|+Isekai" to SyncItemVersion(1_800_000_000L, 1_800_000_000L, "", deleted = true),
            "1|9|-" to SyncItemVersion(0, 0, "", deleted = true),
        )

        // A second tombstone for a deleted feed keeps the first deletion
        sync.deleteFeedsFromSync(mapOf("0|7|+Isekai" to 1_900_000_000L))
        sync.getItemVersions(SyncKind.FEED)["0|7|+Isekai"]?.version shouldBe 1_800_000_000L
    }
}
// ANK <--
