package tachiyomi.data.manga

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

// ANK -->
class SourceMemoRepositoryImplTest {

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
    private val repository = SourceMemoRepositoryImpl(AndroidDatabaseHandler(database))

    @AfterEach
    fun close() = driver.close()

    private fun exec(sql: String) = driver.execute(null, sql.trimIndent(), 0)

    private fun insertAnime(id: Long) = exec(
        """
        INSERT INTO animes(_id, source, url, title, status, favorite, initialized, viewer, episode_flags,
            cover_last_modified, date_added, season_flags, season_number, season_source_order, background_last_modified)
        VALUES ($id, 1, '/a/$id', 'A', 0, 1, 1, 0, 0, 0, 0, 0, -1, 0, 0)
        """,
    )

    private fun insertEpisode(id: Long, animeId: Long) = exec(
        """
        INSERT INTO episodes(_id, anime_id, url, name, seen, bookmark, fillermark, last_second_seen,
            total_seconds, episode_number, source_order, date_fetch, date_upload)
        VALUES ($id, $animeId, '/e/$id', 'E', 0, 0, 0, 0, 0, 1, 0, 0, 0)
        """,
    )

    @Test
    fun `memos are stored, an empty one is not, and deleting the row deletes its memo`() = runBlocking<Unit> {
        insertAnime(1)
        insertEpisode(10, 1)
        insertEpisode(11, 1)

        repository.setAnimeMemo(1, """{"id":"abc"}""")
        repository.setEpisodeMemos(1, mapOf(10L to """{"ep":1}""", 11L to "{}"))

        repository.getAnimeMemo(1) shouldBe """{"id":"abc"}"""
        repository.getEpisodeMemos(1) shouldBe mapOf(10L to """{"ep":1}""")

        repository.setAnimeMemo(1, "{ }")
        repository.getAnimeMemo(1) shouldBe null

        repository.setAnimeMemo(1, """{"id":"abc"}""")
        exec("DELETE FROM episodes WHERE _id = 10")
        exec("DELETE FROM animes WHERE _id = 1")
        repository.getEpisodeMemo(10) shouldBe null
        repository.getAnimeMemo(1) shouldBe null
    }

    @Test
    fun `a restored episode memo finds its episode by url`() = runBlocking<Unit> {
        insertAnime(1)
        insertEpisode(10, 1)

        database.memosQueries.setEpisodeMemoByUrl("""{"ep":1}""", 1, "/e/10")
        database.memosQueries.setEpisodeMemoByUrl("""{"ep":2}""", 1, "/e/missing")

        database.memosQueries.getEpisodeMemoUrls(1).executeAsList().map { it.url to it.memo } shouldBe
            listOf("/e/10" to """{"ep":1}""")
    }
}
// ANK <--
