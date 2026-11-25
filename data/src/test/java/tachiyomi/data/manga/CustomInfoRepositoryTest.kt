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
import tachiyomi.domain.manga.model.CustomMangaInfo

// ANK -->
class CustomInfoRepositoryTest {

    private val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { Database.Schema.synchronous().create(it) }
    private val repository = MangaRepositoryImpl(
        AndroidDatabaseHandler(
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
        ),
    )

    @AfterEach
    fun close() = driver.close()

    @Test
    fun `edits show while the entry is in the library and clear with nulls`() = runBlocking<Unit> {
        insert(id = 1, favorite = 1)
        val edits = CustomMangaInfo(
            id = 1,
            title = "Edited",
            author = "Author",
            artist = "Artist",
            thumbnailUrl = "https://cover",
            description = "Description",
            genre = listOf("A", "B"),
            status = 2,
        )

        repository.updateCustomInfo(edits)
        repository.getMangaById(1).let {
            it.customMangaInfo shouldBe edits
            it.title shouldBe "Edited"
            it.genre shouldBe listOf("A", "B")
            it.ogTitle shouldBe "Source title"
        }

        repository.updateCustomInfo(edits.copy(author = null, genre = null))
        repository.getMangaById(1).let {
            it.author shouldBe null
            it.genre shouldBe null
            it.title shouldBe "Edited"
        }

        repository.updateCustomInfo(CustomMangaInfo(id = 1, title = null))
        repository.getMangaById(1).let {
            it.customMangaInfo shouldBe null
            it.title shouldBe "Source title"
        }
    }

    @Test
    fun `edits are kept but hidden outside the library`() = runBlocking<Unit> {
        insert(id = 1, favorite = 0)
        repository.updateCustomInfo(CustomMangaInfo(id = 1, title = "Edited"))

        repository.getMangaById(1).let {
            it.title shouldBe "Source title"
            it.customTitle shouldBe "Edited"
        }
    }

    private fun insert(id: Long, favorite: Int) {
        driver.execute(
            null,
            """
            INSERT INTO animes(_id, source, url, title, status, favorite, initialized, viewer, episode_flags,
                cover_last_modified, date_added, season_flags, season_number, season_source_order, background_last_modified)
            VALUES ($id, 1, '/a/$id', 'Source title', 1, $favorite, 1, 0, 0, 0, 0, 0, -1, 0, 0)
            """.trimIndent(),
            0,
        )
    }
}
// ANK <--
