package tachiyomi.data.sync

import app.cash.sqldelight.async.coroutines.synchronous
import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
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
import tachiyomi.data.category.CategoryRepositoryImpl
import tachiyomi.data.chapter.ChapterRepositoryImpl
import tachiyomi.data.history.HistoryRepositoryImpl
import tachiyomi.domain.sync.SyncKind

// ANK -->
/** The schema 51 sync triggers and the deletion queue, against SQLDelight's generated schema. */
class SyncSchemaTest {

    private val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also {
        Database.Schema.synchronous().create(it)
        it.execute(null, "PRAGMA foreign_keys = ON", 0)
    }
    private val handler = AndroidDatabaseHandler(
        Database(
            driver = driver,
            historyAdapter = History.Adapter(last_seenAdapter = DateColumnAdapter),
            animesAdapter = Animes.Adapter(
                genreAdapter = StringListColumnAdapter,
                update_strategyAdapter = UpdateStrategyColumnAdapter,
                fetch_typeAdapter = FetchTypeColumnAdapter,
                custom_genreAdapter = StringListColumnAdapter,
            ),
        ),
    )
    private val sync = SyncRepositoryImpl(handler)

    @AfterEach
    fun close() = driver.close()

    @Test
    fun `categories get a uid, and only local changes bump their version`() {
        exec("INSERT INTO categories(name, sort, flags, hidden) VALUES ('Watching', 0, 0, 0)")
        long("SELECT uid FROM categories WHERE name = 'Watching'") shouldNotBe 0L
        long("SELECT uid FROM categories WHERE _id = 0") shouldBe 0L

        exec("UPDATE categories SET name = 'Now' WHERE name = 'Watching'")
        long("SELECT version FROM categories WHERE name = 'Now'") shouldBe 1L

        exec("UPDATE categories SET name = 'Later', version = 7, is_syncing = 1 WHERE name = 'Now'")
        long("SELECT version FROM categories WHERE name = 'Later'") shouldBe 7L
    }

    @Test
    fun `restore writes neither stamp nor bump the entry`() {
        insertAnime(1)
        exec("UPDATE animes SET last_modified_at = 5, version = 3 WHERE _id = 1")

        exec("UPDATE animes SET is_syncing = 1, notes = 'Remote', version = 9 WHERE _id = 1")
        exec("UPDATE animes SET is_syncing = 0 WHERE _id = 1")
        long("SELECT version FROM animes WHERE _id = 1") shouldBe 9L
        long("SELECT last_modified_at FROM animes WHERE _id = 1") shouldBe 5L

        exec("UPDATE animes SET notes = 'Local' WHERE _id = 1")
        long("SELECT version FROM animes WHERE _id = 1") shouldBe 10L
        long("SELECT last_modified_at > 5 FROM animes WHERE _id = 1") shouldBe 1L
    }

    @Test
    fun `custom information and tracks bump the entry, watching only the episode`() {
        insertAnime(1)
        insertEpisode(id = 11, animeId = 1, url = "/e/1")

        exec("UPDATE animes SET custom_title = 'Mine' WHERE _id = 1")
        long("SELECT version FROM animes WHERE _id = 1") shouldBe 1L

        exec(
            """
            INSERT INTO anime_sync(anime_id, sync_id, remote_id, title, last_episode_seen, total_episodes, status,
                score, remote_url, start_date, finish_date)
            VALUES (1, 2, 3, 'T', 0, 12, 1, 0, '', 0, 0)
            """,
        )
        long("SELECT version FROM animes WHERE _id = 1") shouldBe 2L

        exec("UPDATE episodes SET seen = 1, fillermark = 1 WHERE _id = 11")
        long("SELECT version FROM episodes WHERE _id = 11") shouldBe 1L
        long("SELECT version FROM animes WHERE _id = 1") shouldBe 2L
    }

    @Test
    fun `history removals are queued with the server's key and cancelled by a new watch`() = runBlocking<Unit> {
        insertAnime(1)
        insertEpisode(id = 11, animeId = 1, url = "/e/1")
        exec("INSERT INTO history(_id, episode_id, last_seen, time_watch) VALUES (100, 11, 1700000000000, 60)")
        val history = HistoryRepositoryImpl(handler)

        history.resetHistory(listOf(100), queueForSync = true)

        val queued = sync.getPendingDeletions(listOf(SyncKind.HISTORY), 0, 10)
        queued.map { it.key } shouldContainExactly listOf("1|/a/1\u001f/e/1")
        queued.single().removedAt shouldNotBe 0L

        exec("UPDATE history SET last_seen = 1800000000000 WHERE _id = 100")
        sync.countPendingDeletions(listOf(SyncKind.HISTORY)) shouldBe 0L
    }

    @Test
    fun `a queued deletion outlives its rows`() = runBlocking<Unit> {
        insertAnime(1)
        insertEpisode(id = 11, animeId = 1, url = "/e/1")
        exec("INSERT INTO history(_id, episode_id, last_seen, time_watch) VALUES (100, 11, 1700000000000, 60)")
        HistoryRepositoryImpl(handler).resetHistoryByMangaIds(listOf(1), queueForSync = true)

        exec("DELETE FROM animes WHERE _id = 1")

        sync.pendingDeletionKeys(SyncKind.HISTORY) shouldContainExactly setOf("1|/a/1\u001f/e/1")
    }

    @Test
    fun `episodes a source removed are queued, and one it brings back is not`() = runBlocking<Unit> {
        insertAnime(1)
        insertEpisode(id = 11, animeId = 1, url = "/e/1")
        insertEpisode(id = 12, animeId = 1, url = "/e/2")
        val episodes = ChapterRepositoryImpl(handler)

        episodes.syncFromSource(listOf(11, 12), emptyList(), emptyList(), queueRemovalsForSync = true)
        sync.pendingDeletionKeys(SyncKind.EPISODE) shouldContainExactlyInAnyOrder setOf("1|/a/1\u001f/e/1", "1|/a/1\u001f/e/2")

        insertEpisode(id = 13, animeId = 1, url = "/e/2")
        sync.pendingDeletionKeys(SyncKind.EPISODE) shouldContainExactly setOf("1|/a/1\u001f/e/1")
    }

    @Test
    fun `nothing is queued unless asked`() = runBlocking<Unit> {
        insertAnime(1)
        insertEpisode(id = 11, animeId = 1, url = "/e/1")
        ChapterRepositoryImpl(handler).syncFromSource(listOf(11), emptyList(), emptyList())
        exec("INSERT INTO categories(_id, name, sort, flags, hidden) VALUES (5, 'C', 0, 0, 0)")
        CategoryRepositoryImpl(handler).delete(5)

        sync.countPendingDeletions(listOf(SyncKind.EPISODE, SyncKind.CATEGORY)) shouldBe 0L
    }

    @Test
    fun `deleted categories are queued by uid`() = runBlocking<Unit> {
        exec("INSERT INTO categories(_id, name, sort, flags, hidden, uid) VALUES (5, 'C', 0, 0, 0, 4242)")
        CategoryRepositoryImpl(handler).delete(5, queueForSync = true)
        sync.pendingDeletionKeys(SyncKind.CATEGORY) shouldContainExactly setOf("uid:4242")
    }

    @Test
    fun `a delta holds entries with a newer watch, and seasons of library entries`() = runBlocking<Unit> {
        insertAnime(1)
        insertAnime(2)
        insertAnime(3, favorite = 0, parentId = 1)
        insertAnime(4, favorite = 0)
        insertEpisode(id = 21, animeId = 2, url = "/e/21")
        exec("UPDATE animes SET last_modified_at = 10, favorite_modified_at = CASE WHEN favorite = 1 THEN 10 END")
        exec("UPDATE episodes SET last_modified_at = 10")
        exec("INSERT INTO history(episode_id, last_seen, time_watch) VALUES (21, 2000000, 1)")

        sync.getAnimesToSync().map { it.id } shouldContainExactlyInAnyOrder listOf(1L, 2L, 3L)
        sync.getAnimesModifiedSince(1000).map { it.id } shouldContainExactly listOf(2L)
    }

    private fun insertAnime(id: Long, favorite: Int = 1, parentId: Long? = null) = exec(
        """
        INSERT INTO animes(_id, source, url, title, status, favorite, initialized, viewer, episode_flags,
            cover_last_modified, date_added, season_flags, season_number, season_source_order, background_last_modified,
            parent_id)
        VALUES ($id, 1, '/a/$id', 'A', 0, $favorite, 1, 0, 0, 0, 0, 0, -1, 0, 0, ${parentId ?: "NULL"})
        """,
    )

    private fun insertEpisode(id: Long, animeId: Long, url: String) = exec(
        """
        INSERT INTO episodes(_id, anime_id, url, name, seen, bookmark, fillermark, last_second_seen, total_seconds,
            episode_number, source_order, date_fetch, date_upload)
        VALUES ($id, $animeId, '$url', 'E', 0, 0, 0, 0, 0, 1, 0, 0, 0)
        """,
    )

    private fun exec(sql: String) {
        driver.execute(null, sql.trimIndent(), 0)
    }

    private fun long(sql: String): Long = driver.executeQuery(
        null,
        sql,
        { cursor ->
            cursor.next()
            QueryResult.Value(cursor.getLong(0)!!)
        },
        0,
    ).value
}
// ANK <--
