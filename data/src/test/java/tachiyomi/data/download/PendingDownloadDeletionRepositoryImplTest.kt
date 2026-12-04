package tachiyomi.data.download

import app.cash.sqldelight.async.coroutines.synchronous
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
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
import tachiyomi.domain.download.model.PendingDownloadDeletion
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

// ANK -->
class PendingDownloadDeletionRepositoryImplTest {

    private val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { Database.Schema.synchronous().create(it) }
    private val repository = PendingDownloadDeletionRepositoryImpl(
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

    private val start = Instant.fromEpochMilliseconds(1_000_000)

    @Test
    fun `an episode queued again keeps the time it was first seen hidden`(): Unit = runBlocking {
        repository.insertAll(listOf(PendingDownloadDeletion(1, 10, start, "/e1")))
        repository.insertAll(listOf(PendingDownloadDeletion(1, 10, start + 5.hours, "/e1")))

        repository.selectAll() shouldBe listOf(PendingDownloadDeletion(1, 10, start, "/e1"))
    }

    @Test
    fun `expiry, deletes by id and empty lists`(): Unit = runBlocking {
        repository.insertAll(
            listOf(
                PendingDownloadDeletion(1, 10, start, "/e1"),
                PendingDownloadDeletion(2, 10, start + 2.hours, "/e2"),
                PendingDownloadDeletion(3, 20, start, "/e3"),
            ),
        )

        repository.selectExpired(start + 1.hours).map { it.chapterId } shouldContainExactlyInAnyOrder listOf(1L, 3L)
        repository.deleteByChapterIds(emptyList())
        repository.deleteByMangaIds(emptyList())
        repository.deleteByMangaIds(listOf(20))
        repository.deleteByChapterIds(listOf(1))
        repository.selectAll().map { it.chapterId } shouldBe listOf(2L)
        repository.deleteAll()
        repository.selectAll() shouldBe emptyList()
    }
}
// ANK <--
