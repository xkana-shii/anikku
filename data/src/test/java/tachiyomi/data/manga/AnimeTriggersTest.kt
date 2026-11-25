package tachiyomi.data.manga

import app.cash.sqldelight.async.coroutines.synchronous
import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import tachiyomi.data.Database

// ANK -->
/** Sync relies on these stamps meaning what they say. */
class AnimeTriggersTest {

    private val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { Database.Schema.synchronous().create(it) }

    @AfterEach
    fun close() = driver.close()

    @Test
    fun `favorite stamp changes only with the favorite flag`() {
        insert(id = 1, favorite = 0)
        exec("UPDATE animes SET favorite_modified_at = 100 WHERE _id = 1")

        exec("UPDATE animes SET title = 'Renamed', favorite = 0 WHERE _id = 1")
        long("SELECT favorite_modified_at FROM animes WHERE _id = 1") shouldBe 100

        exec("UPDATE animes SET favorite = 1 WHERE _id = 1")
        long("SELECT favorite_modified_at FROM animes WHERE _id = 1") shouldNotBe 100
    }

    @Test
    fun `entry inserted as a favorite is stamped`() {
        insert(id = 1, favorite = 1)
        insert(id = 2, favorite = 0)

        long("SELECT favorite_modified_at IS NOT NULL FROM animes WHERE _id = 1") shouldBe 1
        long("SELECT favorite_modified_at IS NULL FROM animes WHERE _id = 2") shouldBe 1
    }

    @Test
    fun `clearing the description bumps the version`() {
        insert(id = 1, favorite = 1)
        exec("UPDATE animes SET description = 'Text' WHERE _id = 1")
        val before = long("SELECT version FROM animes WHERE _id = 1")

        exec("UPDATE animes SET description = NULL WHERE _id = 1")

        long("SELECT version FROM animes WHERE _id = 1") shouldBe before + 1
    }

    private fun insert(id: Long, favorite: Int) = exec(
        """
        INSERT INTO animes(_id, source, url, title, status, favorite, initialized, viewer, episode_flags,
            cover_last_modified, date_added, season_flags, season_number, season_source_order, background_last_modified)
        VALUES ($id, 1, '/a/$id', 'A', 0, $favorite, 1, 0, 0, 0, 0, 0, -1, 0, 0)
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
