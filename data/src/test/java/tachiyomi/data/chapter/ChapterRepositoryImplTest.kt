package tachiyomi.data.chapter

import app.cash.sqldelight.async.coroutines.synchronous
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import io.kotest.assertions.throwables.shouldThrowAny
import io.kotest.matchers.collections.shouldContainExactly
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
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.chapter.model.ChapterUpdate
import java.util.Properties

// ANK -->
class ChapterRepositoryImplTest {

    private val driver = JdbcSqliteDriver(
        JdbcSqliteDriver.IN_MEMORY,
        Properties().apply { put("foreign_keys", "true") },
    ).also { Database.Schema.synchronous().create(it) }
    private val database = Database(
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
    )
    private val repository = ChapterRepositoryImpl(AndroidDatabaseHandler(database))

    @AfterEach
    fun close() = driver.close()

    @Test
    fun `sync applies removals, inserts and updates together`() = runBlocking<Unit> {
        val anime = insertAnime()
        val (kept, removed) = repository.addAll(listOf(episode(anime, "/1"), episode(anime, "/2")))

        val added = repository.syncFromSource(
            removedChapterIds = listOf(removed.id),
            chaptersToAdd = listOf(episode(anime, "/3")),
            chapterUpdates = listOf(ChapterUpdate(id = kept.id, name = "Renamed")),
        )

        added.map { it.url } shouldContainExactly listOf("/3")
        // A delta sync only uploads episodes modified since its last push
        (repository.getChapterById(added.single().id)!!.lastModifiedAt > 0) shouldBe true
        repository.getChapterById(kept.id)!!.version shouldBe kept.version
        repository.getChapterByMangaId(anime).map { it.url to it.name }.sortedBy { it.first } shouldContainExactly
            listOf("/1" to "Renamed", "/3" to "Episode /3")
    }

    @Test
    fun `failed sync leaves the episodes as they were`() = runBlocking<Unit> {
        val anime = insertAnime()
        val (kept, removed) = repository.addAll(listOf(episode(anime, "/1"), episode(anime, "/2")))

        shouldThrowAny {
            repository.syncFromSource(
                removedChapterIds = listOf(removed.id),
                // No such anime, so the foreign key fails after the removal ran
                chaptersToAdd = listOf(episode(anime + 100, "/3")),
                chapterUpdates = listOf(ChapterUpdate(id = kept.id, name = "Renamed")),
            )
        }

        repository.getChapterByMangaId(anime).map { it.url to it.name }.sortedBy { it.first } shouldContainExactly
            listOf("/1" to "Episode /1", "/2" to "Episode /2")
    }

    @Test
    fun `watch time counts full length for watched episodes and progress otherwise`() = runBlocking<Unit> {
        val anime = insertAnime()
        repository.addAll(
            listOf(
                episode(anime, "/1").copy(read = true, totalPages = 1_000, lastPageRead = 10),
                episode(anime, "/2").copy(read = false, totalPages = 1_000, lastPageRead = 300),
            ),
        )

        repository.getWatchTime(listOf(anime)) shouldBe 1_300
        repository.getWatchTime(listOf(anime + 1)) shouldBe 0
        repository.getWatchTime(emptyList()) shouldBe 0
    }

    @Test
    fun `a restore writes the merged metadata, a null clears it and a missing fetch date keeps the local one`() =
        runBlocking<Unit> {
            val anime = insertAnime()
            val (stale) = repository.addAll(
                listOf(episode(anime, "/1").copy(scanlator = "Old group", summary = "Old", dateFetch = 500)),
            )

            database.episodesQueries.restore(
                stale.copy(name = "Renamed", scanlator = null, chapterNumber = 2.5),
                dateFetch = null,
            )

            val restored = repository.getChapterById(stale.id)!!
            restored.name shouldBe "Renamed"
            restored.scanlator shouldBe null
            restored.chapterNumber shouldBe 2.5
            restored.dateFetch shouldBe 500

            database.episodesQueries.restore(restored, dateFetch = 900)
            repository.getChapterById(stale.id)!!.dateFetch shouldBe 900
        }

    private suspend fun tachiyomi.data.EpisodesQueries.restore(chapter: Chapter, dateFetch: Long?) = updateFromBackup(
        name = chapter.name,
        scanlator = chapter.scanlator,
        episodeNumber = chapter.chapterNumber,
        summary = chapter.summary,
        previewUrl = chapter.previewUrl,
        seen = chapter.read,
        bookmark = chapter.bookmark,
        fillermark = chapter.fillermark,
        lastSecondSeen = chapter.lastPageRead,
        totalSeconds = chapter.totalPages,
        sourceOrder = chapter.sourceOrder,
        dateUpload = chapter.dateUpload,
        dateFetch = dateFetch,
        version = chapter.version,
        episodeId = chapter.id,
    )

    private fun insertAnime(): Long {
        driver.execute(
            null,
            """
            INSERT INTO animes(source, url, title, status, favorite, initialized, viewer, episode_flags,
                cover_last_modified, date_added, season_flags, season_number, season_source_order,
                background_last_modified)
            VALUES (1, '/anime', 'Anime', 0, 1, 1, 0, 0, 0, 0, 0, -1, 0, 0)
            """.trimIndent(),
            0,
        )
        return driver.executeQuery(null, "SELECT max(_id) FROM animes", { cursor ->
            cursor.next()
            app.cash.sqldelight.db.QueryResult.Value(cursor.getLong(0)!!)
        }, 0).value
    }

    private fun episode(animeId: Long, url: String) =
        Chapter.create().copy(mangaId = animeId, url = url, name = "Episode $url", chapterNumber = 1.0)
}
// ANK <--
