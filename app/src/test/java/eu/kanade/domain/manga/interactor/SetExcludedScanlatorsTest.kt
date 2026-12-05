package eu.kanade.domain.manga.interactor

import app.cash.sqldelight.async.coroutines.synchronous
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import eu.kanade.tachiyomi.data.backup.restore.restorers.excludedScanlatorChanges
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
class SetExcludedScanlatorsTest {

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
    private val setExcludedScanlators = SetExcludedScanlators(AndroidDatabaseHandler(database))

    @AfterEach
    fun close() = driver.close()

    private fun versionAndStamp() = database.animesQueries.getAnimeById(1).executeAsOne()
        .let { it.version to it.last_modified_at }

    @Test
    fun `an edited filter bumps the entry for the next delta sync, an unchanged one does not`() = runBlocking<Unit> {
        driver.execute(
            null,
            """
            INSERT INTO animes(_id, source, url, title, status, favorite, initialized, viewer, episode_flags,
                cover_last_modified, date_added, season_flags, season_number, season_source_order,
                background_last_modified)
            VALUES (1, 1, '/a/1', 'A', 0, 1, 1, 0, 0, 0, 0, 0, -1, 0, 0)
            """.trimIndent(),
            0,
        )
        val (version, _) = versionAndStamp()

        setExcludedScanlators.await(1, setOf("Group A"))
        val (edited, stamp) = versionAndStamp()
        edited shouldBe version + 1
        (stamp > 0) shouldBe true

        setExcludedScanlators.await(1, setOf("Group A"))
        versionAndStamp().first shouldBe edited

        setExcludedScanlators.await(1, emptySet())
        versionAndStamp().first shouldBe edited + 1
        database.excluded_scanlatorsQueries.getExcludedScanlatorsByAnimeId(1).executeAsList() shouldBe emptyList()
    }

    @Test
    fun `a winning sync payload replaces the filter, a losing one changes nothing, a backup only adds`() {
        val local = setOf("Group A", "Group B")

        excludedScanlatorChanges(local, listOf("Group B", "Group C"), isSync = true, remoteWins = true) shouldBe
            (setOf("Group C") to setOf("Group A"))
        // A cleared filter clears it here too
        excludedScanlatorChanges(local, emptyList(), isSync = true, remoteWins = true) shouldBe
            (emptySet<String>() to local)
        // "Group C" was removed here by a newer edit: an older payload must not bring it back
        excludedScanlatorChanges(local, listOf("Group C"), isSync = true, remoteWins = false) shouldBe
            (emptySet<String>() to emptySet())
        excludedScanlatorChanges(local, listOf("Group C"), isSync = false, remoteWins = true) shouldBe
            (setOf("Group C") to emptySet())
    }
}
// ANK <--
