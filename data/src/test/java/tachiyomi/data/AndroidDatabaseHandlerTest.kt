package tachiyomi.data

import app.cash.sqldelight.async.coroutines.synchronous
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test

// ANK -->
/**
 * Covers the handler on SQLDelight's suspending transacter. The production AndroidX driver needs Android, so this
 * runs the same generated code on the JDBC driver.
 */
class AndroidDatabaseHandlerTest {

    private val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { Database.Schema.synchronous().create(it) }
    private val handler = AndroidDatabaseHandler(
        Database(
            driver = driver,
            historyAdapter = History.Adapter(last_seenAdapter = DateColumnAdapter),
            animesAdapter = Animes.Adapter(
                genreAdapter = StringListColumnAdapter,
                update_strategyAdapter = UpdateStrategyColumnAdapter,
                fetch_typeAdapter = FetchTypeColumnAdapter,
                // ANK -->
                custom_genreAdapter = StringListColumnAdapter,
                // ANK <--
            ),
        ),
    )

    @AfterEach
    fun close() = driver.close()

    @Test
    fun `insert returning id gives the inserted row`() = runBlocking<Unit> {
        val first = insertCategory("First")
        val second = insertCategory("Second")

        first shouldBe idOf("First")
        second shouldBe idOf("Second")
    }

    @Test
    fun `failed transaction rolls back every statement`() = runBlocking<Unit> {
        shouldThrow<IllegalStateException> {
            handler.await(inTransaction = true) {
                categoriesQueries.insert("Kept?", 1, 0, 0)
                categoriesQueries.insert("Also kept?", 2, 0, 0)
                error("abort")
            }
        }

        names() shouldContainExactly emptyList()
    }

    @Test
    fun `nested transactions join the outer one`() = runBlocking<Unit> {
        shouldThrow<IllegalStateException> {
            handler.await(inTransaction = true) {
                handler.await(inTransaction = true) { categoriesQueries.insert("Inner", 1, 0, 0) }
                error("abort outer")
            }
        }
        names() shouldContainExactly emptyList()

        handler.await(inTransaction = true) {
            handler.await(inTransaction = true) { categoriesQueries.insert("Inner", 1, 0, 0) }
            categoriesQueries.insert("Outer", 2, 0, 0)
        }
        names() shouldContainExactly listOf("Inner", "Outer")
    }

    private suspend fun insertCategory(name: String): Long = handler.awaitOneExecutable(inTransaction = true) {
        categoriesQueries.insertReturningId(name, 1, 0, 0)
    }

    private suspend fun idOf(name: String): Long =
        handler.awaitList { categoriesQueries.getCategories() }.single { it.name == name }.id

    // The schema creates the system category with id 0
    private suspend fun names(): List<String> =
        handler.awaitList { categoriesQueries.getCategories() }.filter { it.id != 0L }.map { it.name }
}
// ANK <--
