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
    fun `deleting a feed queues its key and marks its version deleted`() = runBlocking<Unit> {
        sync.setItemVersions(SyncKind.FEED, mapOf("1|7|-" to SyncItemVersion(5, 100, "h", deleted = false)))

        feeds.delete(10)

        sync.pendingDeletionKeys(SyncKind.FEED) shouldBe setOf("1|7|-")
        sync.getItemVersions(SyncKind.FEED)["1|7|-"] shouldBe SyncItemVersion(5, 100, "h", deleted = true)
        feedCount() shouldBe 1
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
        sync.deleteFeedsFromSync(listOf("0|7|+Isekai", "1|9|-"))

        feedCount() shouldBe 1
        sync.pendingDeletionKeys(SyncKind.FEED) shouldBe emptySet()
        sync.getItemVersions(SyncKind.FEED).mapValues { it.value.deleted } shouldBe
            mapOf("0|7|+Isekai" to true, "1|9|-" to true)
    }
}
// ANK <--
