package tachiyomi.data.sync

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
import tachiyomi.data.track.TrackRepositoryImpl
import tachiyomi.domain.sync.SyncKind
import tachiyomi.domain.track.model.Track

// ANK -->
/** Tracker unlinks queued for SyncYomi (#440) with the server's key, and dropped when linked again. */
class TrackSyncDeletionTest {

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
    private val handler = AndroidDatabaseHandler(database)
    private val tracks = TrackRepositoryImpl(handler)
    private val sync = SyncRepositoryImpl(handler)
    private val key = "7|/a2"

    @AfterEach
    fun close() = driver.close()

    private val track = Track(
        id = 0, mangaId = 1, trackerId = 2, remoteId = 3, libraryId = null, title = "A", lastChapterRead = 0.0,
        totalChapters = 0, status = 0, score = 0.0, remoteUrl = "", startDate = 0, finishDate = 0, private = false,
    )

    init {
        driver.execute(
            null,
            "INSERT INTO animes(_id, source, url, title, status, favorite, initialized, viewer, episode_flags, " +
                "cover_last_modified, date_added, fetch_type, parent_id, season_flags, season_number, " +
                "season_source_order, background_last_modified) " +
                "VALUES (1, 7, '/a', 'A', 0, 1, 1, 0, 0, 0, 0, 0, NULL, 0, 0, 0, 0)",
            0,
        )
    }

    @Test
    fun `an unlink is queued with the server's key, and linking again drops it`() = runBlocking<Unit> {
        tracks.insert(track)
        tracks.delete(1, 2, queueForSync = true)

        sync.pendingDeletionKeys(SyncKind.TRACKING) shouldBe setOf(key)
        tracks.getTracksByMangaId(1) shouldBe emptyList()

        tracks.insert(track)
        sync.pendingDeletionKeys(SyncKind.TRACKING) shouldBe emptySet()
    }

    @Test
    fun `a delete that is not the user's queues nothing`() = runBlocking<Unit> {
        tracks.insert(track)
        tracks.delete(1, 2)
        // Nothing to unlink either
        tracks.delete(1, 9, queueForSync = true)

        sync.pendingDeletionKeys(SyncKind.TRACKING) shouldBe emptySet()
    }
}
// ANK <--
