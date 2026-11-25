package tachiyomi.data.manga

import app.cash.sqldelight.async.coroutines.synchronous
import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import tachiyomi.data.Database

// ANK -->
/**
 * `getAnimeSeasonsById` computes the stats of one parent's seasons itself instead of reading `animeseasonsView`,
 * which covers every episode. Both must return the same rows.
 */
class SeasonsQueryTest {

    private val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { Database.Schema.synchronous().create(it) }

    @AfterEach
    fun close() = driver.close()

    @Test
    fun `scoped seasons query matches the view`() {
        // Parent 1 has two plain seasons and one season with its own seasons; parent 6 has none
        anime(1, parent = null, fetchType = 0)
        anime(2, parent = 1, fetchType = 1)
        anime(3, parent = 1, fetchType = 1)
        anime(4, parent = 1, fetchType = 0)
        anime(5, parent = 4, fetchType = 1)
        anime(6, parent = null, fetchType = 1)
        var episode = 1
        listOf(2, 3, 5, 6).forEach { anime ->
            repeat(4) { index ->
                exec(
                    """
                    INSERT INTO episodes(_id, anime_id, url, name, scanlator, seen, bookmark, fillermark,
                        last_second_seen, total_seconds, episode_number, source_order, date_fetch, date_upload)
                    VALUES ($episode, $anime, '/e/$episode', 'E', ${if (index == 3) "'Hidden'" else "NULL"},
                        ${index % 2}, ${if (index == 0) 1 else 0}, 0, 0, 0, $index, $index, ${100 + episode}, ${200 + episode})
                    """,
                )
                if (index < 2) exec("INSERT INTO history(episode_id, last_seen, time_watch) VALUES ($episode, ${1000 + episode}, 0)")
                episode++
            }
        }
        exec("INSERT INTO excluded_scanlators(anime_id, scanlator) VALUES (3, 'Hidden')")

        listOf(1L, 4L, 6L, 99L).forEach { parent ->
            val scoped = rows(SEASONS_QUERY, parent)
            scoped shouldBe rows("SELECT * FROM animeseasonsView WHERE parent_id = ?", parent)
            if (parent == 1L) scoped shouldHaveSize 3
        }
    }

    private fun anime(id: Long, parent: Long?, fetchType: Int) = exec(
        """
        INSERT INTO animes(_id, source, url, title, status, favorite, initialized, viewer, episode_flags,
            cover_last_modified, date_added, season_flags, season_number, season_source_order,
            background_last_modified, fetch_type, parent_id)
        VALUES ($id, 1, '/a/$id', 'A$id', 0, 1, 1, 0, 0, 0, 0, 0, -1, 0, 0, $fetchType, ${parent ?: "NULL"})
        """,
    )

    private fun exec(sql: String) {
        driver.execute(null, sql.trimIndent(), 0)
    }

    private fun rows(sql: String, parent: Long): List<List<String?>> {
        return driver.executeQuery(
            null,
            sql,
            { cursor ->
                val result = mutableListOf<List<String?>>()
                while (cursor.next().value) {
                    result += (0 until COLUMNS).map { cursor.getString(it) }
                }
                QueryResult.Value(result)
            },
            1,
        ) { bindLong(0, parent) }.value
    }

    private companion object {
        // animes columns plus the eight computed ones
        const val COLUMNS = 41

        val SEASONS_QUERY: String by lazy {
            val file = java.io.File("src/main/sqldelight/tachiyomi/view/animeseasonsView.sq").readText()
            file.substringAfter("getAnimeSeasonsById:\n")
                .substringBefore(";\n")
                .replace(":parentId", "?1")
        }
    }
}
// ANK <--
