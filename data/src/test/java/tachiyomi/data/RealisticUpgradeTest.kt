package tachiyomi.data

import app.cash.sqldelight.async.coroutines.synchronous
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import tachiyomi.data.category.CategoryRepositoryImpl
import tachiyomi.data.history.HistoryRepositoryImpl
import tachiyomi.data.manga.MangaMergeRepositoryImpl
import tachiyomi.data.manga.MangaRepositoryImpl
import tachiyomi.data.track.TrackRepositoryImpl
import tachiyomi.data.updates.UpdatesRepositoryImpl
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.sql.DriverManager

// ANK -->
/**
 * Upgrades released schemas holding a realistic library and checks that nothing is lost: every original row keeps
 * its values, and the app's own repositories read the same results as a fresh install holding the same library.
 *
 * The library has a plain entry with watched, in-progress, bookmarked, filler and excluded-scanlator episodes, an
 * entry with two seasons (one fully watched), a merged entry over two sources, a watched entry outside the library,
 * categories, trackers, watch history and the SY/KMK tables.
 */
class RealisticUpgradeTest {

    @TempDir
    lateinit var directory: Path

    @Test
    fun `upgrades keep every original value`() {
        RELEASED_VERSIONS.forEach { version ->
            val file = snapshot(version)
            seed(file)
            exportForDevice(file, version)
            val before = dump(file)

            migrate(file, version)

            val after = dump(file)
            before.forEach { (table, rows) ->
                val columns = rows.firstOrNull()?.keys.orEmpty()
                val kept = after.getValue(table).map { row -> row.filterKeys { it in columns } }
                withClue("$table after upgrading from $version") { kept shouldContainExactlyInAnyOrder rows }
            }
        }
    }

    @Test
    fun `upgraded libraries read like a fresh install`() = runBlocking<Unit> {
        val fresh = directory.resolve("fresh.db")
        JdbcSqliteDriver(url(fresh)).use { Database.Schema.synchronous().create(it) }
        seed(fresh)
        val expected = read(fresh)

        RELEASED_VERSIONS.forEach { version ->
            val file = snapshot(version)
            seed(file)
            migrate(file, version)
            val upgraded = read(file)
            upgraded.keys shouldBe expected.keys
            expected.forEach { (name, value) -> withClue("$name after upgrading from $version") { upgraded[name] shouldBe value } }
        }
    }

    @Test
    fun `upgraded library shows the expected counts`() = runBlocking<Unit> {
        val file = snapshot(RELEASED_VERSIONS.last())
        seed(file)
        migrate(file, RELEASED_VERSIONS.last())

        withRepositories(file) { manga, _, _, _, _, merge ->
            val library = manga.getLibraryManga().associateBy { it.manga.id }
            library.keys shouldBe setOf(10L, 20L, 30L)
            // The excluded scanlator's episode is left out
            library.getValue(10).let {
                it.totalChapters shouldBe 5
                it.readCount shouldBe 2
                it.bookmarkCount shouldBe 1
                it.categories shouldBe listOf(1L)
            }
            // Seasons count as units, and only season 22 is fully watched
            library.getValue(20).let {
                it.totalChapters shouldBe 2
                it.readCount shouldBe 1
            }
            // A merged entry counts its sources' episodes
            library.getValue(30).totalChapters shouldBe 5
            library.getValue(30).categories.toSet() shouldBe setOf(1L, 2L)

            // Watched entries outside the library include seasons and merged sources, as on fresh installs
            manga.getReadMangaNotInLibraryView().map { it.manga.id }.toSet() shouldBe setOf(21L, 22L, 31L, 32L, 40L)
            manga.getAnimeSeasonsById(20).map { it.anime.id to it.seenCount } shouldContainExactlyInAnyOrder
                listOf(21L to 1L, 22L to 2L)
            merge.getReferencesById(30).map { it.mangaId }.toSet() shouldBe setOf(30L, 31L, 32L)
            manga.getMangaById(10).let {
                it.title shouldBe "Standalone"
                it.favoriteModifiedAt shouldBe 1700000000L
                // Seeded at 3; adding it to a category bumped it once before the upgrade
                it.version shouldBe 4L
            }
        }
    }

    private suspend fun read(file: Path): Map<String, String> = withRepositories(file) { manga, history, updates, tracks, categories, merge ->
        mapOf(
            "library" to manga.getLibraryManga().sortedBy { it.manga.id }.toString(),
            "watched outside library" to manga.getReadMangaNotInLibraryView().sortedBy { it.manga.id }.toString(),
            "seasons" to manga.getAnimeSeasonsById(20).sortedBy { it.anime.id }.toString(),
            "history" to history.getHistory("", null, null, null).first().toString(),
            "watch time" to history.getTotalReadDuration().toString(),
            "updates" to updates.subscribeAll(0, 100, null, null, null, false).first().toString(),
            "tracks" to tracks.getTracks().sortedBy { it.id }.toString(),
            "categories" to categories.getAll().toString(),
            "merged" to merge.getReferencesById(30).sortedBy { it.id }.toString(),
        )
            // Triggers stamp the current second while seeding, which differs between the two databases
            .mapValues { (_, value) -> value.replace(SEEDING_TIME, "lastModifiedAt=seeded") }
            // ANK: categories get a random sync uid, and since schema 51 seeding tracks on a fresh install
            // bumps the entry versions through triggers the old schemas did not have. Kept versions are
            // checked by the test above.
            .mapValues { (_, value) -> value.replace(SYNC_UID, "uid=random").replace(VERSION, "version=seeded") }
    }

    private suspend fun <T> withRepositories(
        file: Path,
        block: suspend (
            MangaRepositoryImpl,
            HistoryRepositoryImpl,
            UpdatesRepositoryImpl,
            TrackRepositoryImpl,
            CategoryRepositoryImpl,
            MangaMergeRepositoryImpl,
        ) -> T,
    ): T {
        return JdbcSqliteDriver(url(file)).use { driver ->
            val handler = AndroidDatabaseHandler(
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
            )
            block(
                MangaRepositoryImpl(handler),
                HistoryRepositoryImpl(handler),
                UpdatesRepositoryImpl(handler),
                TrackRepositoryImpl(handler),
                CategoryRepositoryImpl(handler),
                MangaMergeRepositoryImpl(handler),
            )
        }
    }

    private fun seed(file: Path) {
        DriverManager.getConnection(url(file)).use { connection ->
            connection.createStatement().use { statement -> FIXTURE.forEach(statement::executeUpdate) }
        }
    }

    private fun dump(file: Path): Map<String, List<Map<String, String?>>> {
        return DriverManager.getConnection(url(file)).use { connection ->
            TABLES.associateWith { table ->
                connection.createStatement().use { statement ->
                    statement.executeQuery("SELECT * FROM \"$table\"").use { result ->
                        val meta = result.metaData
                        buildList {
                            while (result.next()) {
                                add((1..meta.columnCount).associate { meta.getColumnName(it) to result.getString(it) })
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * Leaves the seeded database in build/fixtures with its schema version set, so the same library can be
     * upgraded by the app on a device: push it as databases/tachiyomi.animedb before the app first opens it.
     */
    private fun exportForDevice(file: Path, version: Long) {
        val target = Path.of("build", "fixtures", "realistic-$version.db")
        Files.createDirectories(target.parent)
        Files.copy(file, target, StandardCopyOption.REPLACE_EXISTING)
        DriverManager.getConnection(url(target)).use { connection ->
            connection.createStatement().use { it.executeUpdate("PRAGMA user_version = $version") }
        }
    }

    private fun snapshot(version: Long): Path {
        val target = directory.resolve("$version-${System.nanoTime()}.db")
        javaClass.getResourceAsStream("/schema/$version.db")!!.use {
            Files.copy(it, target, StandardCopyOption.REPLACE_EXISTING)
        }
        return target
    }

    private fun migrate(file: Path, version: Long) {
        JdbcSqliteDriver(url(file)).use { Database.Schema.synchronous().migrate(it, version, Database.Schema.version) }
    }

    private fun url(file: Path) = "jdbc:sqlite:${file.toAbsolutePath()}"

    private inline fun withClue(clue: String, block: () -> Unit) = io.kotest.assertions.withClue(clue, block)

    private companion object {
        // Released snapshots older than the current schema; 46 and 47 have the same tables
        val SYNC_UID = Regex("uid=-?[0-9]+")
        val VERSION = Regex("(?<![a-zA-Z])version=[0-9]+")
        val RELEASED_VERSIONS = listOf(46L, 47L).filter { it < Database.Schema.version }
        val SEEDING_TIME = Regex("lastModifiedAt=[0-9]+")

        val TABLES = listOf(
            "animes", "episodes", "history", "categories", "animes_categories", "anime_sync", "merged",
            "excluded_scanlators", "libraryUpdateError", "libraryUpdateErrorMessage", "custom_buttons",
            "extension_repos", "saved_search", "feed_saved_search", "sources",
        )

        private fun anime(
            id: Long,
            title: String,
            favorite: Int,
            source: Long = 1001,
            fetchType: Int = 1,
            parent: Long? = null,
            season: Double = -1.0,
        ) = """
            INSERT INTO animes(_id, source, url, artist, author, description, genre, title, status, thumbnail_url,
                favorite, last_update, next_update, initialized, viewer, episode_flags, cover_last_modified,
                date_added, update_strategy, calculate_interval, last_modified_at, favorite_modified_at, version,
                is_syncing, notes, fetch_type, parent_id, season_flags, season_number, season_source_order,
                background_url, background_last_modified)
            VALUES ($id, $source, '/anime/$id', 'Artist $id', 'Author $id', 'About $title', 'Action, Drama',
                '$title', 1, 'https://img/$id.jpg', $favorite, 1700000000000, 1800000000000, 1, 0, 0, 1700000000000,
                1600000000000, 0, 7, 1700000000, ${if (favorite == 1) "1700000000" else "NULL"}, 3, 0,
                'Note $id', $fetchType, ${parent ?: "NULL"}, 0, $season, ${season.toLong()}, NULL, 0)
        """.trimIndent()

        private var episodeId = 0L
        private fun episode(
            anime: Long,
            number: Int,
            seen: Int = 0,
            position: Long = 0,
            bookmark: Int = 0,
            filler: Int = 0,
            scanlator: String? = "Group",
        ): String {
            val id = ++episodeId
            return """
                INSERT INTO episodes(_id, anime_id, url, name, scanlator, seen, bookmark, fillermark,
                    last_second_seen, total_seconds, episode_number, source_order, date_fetch, date_upload,
                    last_modified_at, version, is_syncing, summary, preview_url)
                VALUES ($id, $anime, '/ep/$anime/$number', 'Episode $number',
                    ${scanlator?.let { "'$it'" } ?: "NULL"}, $seen, $bookmark, $filler, $position, 1440000,
                    $number, ${100 - number}, ${1700000000000 + id}, ${1690000000000 + number}, 1700000000, 2, 0,
                    'Summary $number', 'https://img/ep$id.jpg')
            """.trimIndent()
        }

        val FIXTURE: List<String> = buildList {
            episodeId = 0
            add("INSERT INTO categories(_id, name, sort, flags, hidden) VALUES (1, 'Watching', 0, 64, 0)")
            add("INSERT INTO categories(_id, name, sort, flags, hidden) VALUES (2, 'Seasonal', 1, 0, 1)")

            add(anime(10, "Standalone", favorite = 1))
            add(episode(10, 1, seen = 1))
            add(episode(10, 2, seen = 1, bookmark = 1))
            // Rewatch in progress: watched once, position kept
            add(episode(10, 3, position = 600000))
            add(episode(10, 4, filler = 1))
            add(episode(10, 5))
            add(episode(10, 6, scanlator = "Hidden"))
            add("INSERT INTO excluded_scanlators(anime_id, scanlator) VALUES (10, 'Hidden')")

            add(anime(20, "Parent show", favorite = 1, fetchType = 0))
            add(anime(21, "Season 1", favorite = 0, parent = 20, season = 1.0))
            add(anime(22, "Season 2", favorite = 0, parent = 20, season = 2.0))
            add(episode(21, 1, seen = 1))
            add(episode(21, 2))
            add(episode(22, 1, seen = 1))
            add(episode(22, 2, seen = 1))

            add(anime(30, "Merged", favorite = 1, source = 6969))
            add(anime(31, "Merged source A", favorite = 0, source = 1002))
            add(anime(32, "Merged source B", favorite = 0, source = 1003))
            add(episode(31, 1, seen = 1))
            add(episode(31, 2))
            add(episode(32, 1))
            add(episode(32, 2))
            add(episode(32, 3, seen = 1))
            listOf(30L to 6969L, 31L to 1002L, 32L to 1003L).forEach { (anime, source) ->
                add(
                    """
                    INSERT INTO merged(info_anime, get_episode_updates, episode_sort_mode, episode_priority,
                        download_episodes, merge_id, merge_url, anime_id, anime_url, anime_source)
                    VALUES (${if (anime == 31L) 1 else 0}, 1, 0, 0, 1, 30, '/anime/30', $anime, '/anime/$anime', $source)
                    """.trimIndent(),
                )
            }

            add(anime(40, "Watched elsewhere", favorite = 0))
            add(episode(40, 1, seen = 1))

            add("INSERT INTO animes_categories(anime_id, category_id) VALUES (10, 1)")
            add("INSERT INTO animes_categories(anime_id, category_id) VALUES (20, 2)")
            add("INSERT INTO animes_categories(anime_id, category_id) VALUES (30, 1)")
            add("INSERT INTO animes_categories(anime_id, category_id) VALUES (30, 2)")

            // History: episode ids 1, 2, 3 of the standalone entry, a season episode and the merged source
            listOf(1L to 1700000100000, 2L to 1700000200000, 3L to 1700000300000, 7L to 1700000400000, 11L to 1700000500000)
                .forEach { (episode, at) ->
                    add("INSERT INTO history(episode_id, last_seen, time_watch) VALUES ($episode, $at, ${episode * 1000})")
                }

            add(
                """
                INSERT INTO anime_sync(anime_id, sync_id, remote_id, library_id, title, last_episode_seen,
                    total_episodes, status, score, remote_url, start_date, finish_date, private)
                VALUES (10, 1, 555, NULL, 'Standalone', 2.0, 12, 1, 8.5, 'https://tracker/555', 1690000000000, 0, 0)
                """.trimIndent(),
            )
            add(
                """
                INSERT INTO anime_sync(anime_id, sync_id, remote_id, library_id, title, last_episode_seen,
                    total_episodes, status, score, remote_url, start_date, finish_date, private)
                VALUES (20, 2, 777, 42, 'Parent show', 3.0, 0, 2, 0.0, 'https://other/777', 0, 0, 1)
                """.trimIndent(),
            )

            add("INSERT INTO libraryUpdateErrorMessage(_id, message) VALUES (1, 'Source is down')")
            add("INSERT INTO libraryUpdateError(_id, anime_id, message_id, last_update) VALUES (1, 10, 1, 1700000000000)")
            add(
                """
                INSERT INTO custom_buttons(_id, name, isFavorite, sortIndex, content, longPressContent, onStartup)
                VALUES (100, 'Skip OP', 1, 0, 'aniyomi.right(85)', '', '')
                """.trimIndent(),
            )
            add(
                """
                INSERT INTO extension_repos(base_url, name, short_name, website, signing_key_fingerprint)
                VALUES ('https://repo', 'Repo', 'R', 'https://site', 'fingerprint')
                """.trimIndent(),
            )
            add("INSERT INTO saved_search(_id, source, name, query, filters_json) VALUES (1, 1001, 'Fav search', 'isekai', '[]')")
            add("INSERT INTO feed_saved_search(_id, source, saved_search, global, feed_order) VALUES (1, 1001, 1, 0, 0)")
            add("INSERT INTO sources(_id, lang, name) VALUES (1001, 'en', 'Main source')")
        }
    }
}
// ANK <--
