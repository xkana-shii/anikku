package eu.kanade.tachiyomi.data.backup.restore.restorers

import app.cash.sqldelight.async.coroutines.synchronous
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import eu.kanade.tachiyomi.data.backup.models.BackupFeed
import eu.kanade.tachiyomi.data.backup.models.BackupSavedSearch
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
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

// ANK -->
class FeedRestorerTest {

    private val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also {
        Database.Schema.synchronous().create(it)
    }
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
    private val restorer = FeedRestorer(AndroidDatabaseHandler(database))

    @AfterEach
    fun close() = driver.close()

    private fun feeds() = database.feed_saved_searchQueries.selectAllFeedWithSavedSearch().executeAsList()
        .map { Triple(it.source, it.global, it.name) }

    private fun search(name: String) = BackupSavedSearch(name = name, source = 1)

    @Test
    fun `a saved-search feed and the source's own feed are told apart, and none is added twice`() =
        runBlocking<Unit> {
            restorer.restoreFeeds(listOf(BackupFeed(source = 1, global = true, savedSearch = search("Recent"))))

            val backup = listOf(
                BackupFeed(source = 1, global = true),
                BackupFeed(source = 1, global = true, savedSearch = search("Recent")),
                BackupFeed(source = 1, global = false),
            )
            restorer.restoreFeeds(backup)
            restorer.restoreFeeds(backup)

            feeds() shouldContainExactlyInAnyOrder listOf(
                Triple(1L, true, "Recent"),
                Triple(1L, true, null),
                Triple(1L, false, null),
            )
        }
}
// ANK <--
