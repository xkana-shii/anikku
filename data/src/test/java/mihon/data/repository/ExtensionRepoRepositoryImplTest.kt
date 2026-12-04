package mihon.data.repository

import app.cash.sqldelight.async.coroutines.synchronous
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import mihon.domain.extensionrepo.model.ExtensionRepo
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
class ExtensionRepoRepositoryImplTest {

    private val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { Database.Schema.synchronous().create(it) }
    private val repository = ExtensionRepoRepositoryImpl(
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

    private val legacy = ExtensionRepo("https://old.example", "Old", null, "https://o", "key")
    private val store = legacy.copy(baseUrl = "https://new.example/index.pb", name = "New", isLegacy = false)

    @Test
    fun `a refresh writes the details while the repo exists`(): Unit = runBlocking {
        repository.upsertRepo(legacy)

        repository.refreshRepo(legacy, legacy.copy(name = "Renamed")) shouldBe true

        repository.getAll().map { it.name } shouldContainExactly listOf("Renamed")
    }

    @Test
    fun `a repo that moved keeps its signing key under the new url`(): Unit = runBlocking {
        repository.upsertRepo(legacy)

        repository.refreshRepo(legacy, store) shouldBe true

        repository.getAll() shouldContainExactly listOf(store)
    }

    @Test
    fun `a repo removed while it was fetched stays removed`(): Unit = runBlocking {
        repository.upsertRepo(legacy)
        repository.deleteRepo(legacy.baseUrl)

        repository.refreshRepo(legacy, store) shouldBe false

        repository.getAll() shouldBe emptyList()
    }
}
// ANK <--
