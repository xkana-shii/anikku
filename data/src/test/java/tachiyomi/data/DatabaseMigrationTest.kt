package tachiyomi.data

import app.cash.sqldelight.async.coroutines.synchronous
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import io.kotest.matchers.collections.shouldContainAll
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.sql.Connection
import java.sql.DriverManager

/**
 * Runs the migrations SQLDelight generates against snapshots of released schemas.
 *
 * The `verifyMigrations` task cannot be used because migrations 3 to 38 do not exist. No install of this
 * application id can be on one of those versions: its first release already had schema 46.
 *
 * When adding a migration, generate the new `<version>.db` with `:data:generateDebugDatabaseSchema`, move it to
 * `src/test/resources/schema` and keep the older snapshots so every released upgrade path stays covered.
 */
class DatabaseMigrationTest {

    @TempDir
    lateinit var directory: Path

    @Test
    fun `current schema has a snapshot`() {
        javaClass.getResource("/schema/${Database.Schema.version}.db") shouldNotBe null
    }

    @Test
    fun `fresh install matches the current snapshot`() {
        val fresh = freshDatabase()
        val snapshot = copySnapshot(Database.Schema.version)

        describe(snapshot) shouldBe describe(fresh)
    }

    @Test
    fun `every released schema upgrades to a fresh install`() {
        val expected = describe(freshDatabase())

        RELEASED_VERSIONS.forEach { version ->
            describe(migrated(copySnapshot(version), version)) shouldBe expected
        }
    }

    @Test
    fun `upgrades keep existing rows`() {
        RELEASED_VERSIONS.forEach { version ->
            val database = copySnapshot(version)
            connect(database).use { connection ->
                SEEDED_TABLES.forEach { seed(connection, it) }
            }
            val before = connect(database).use { connection -> SEEDED_TABLES.associateWith { rows(connection, it) } }

            migrated(database, version)

            connect(database).use { connection ->
                SEEDED_TABLES.forEach { table ->
                    // ANK: columns added by the upgrade are compared by the test below
                    val oldColumns = before.getValue(table).firstOrNull()?.keys.orEmpty()
                    val after = rows(connection, table).map { row -> row.filterKeys { it in oldColumns } }
                    after.size shouldBe before.getValue(table).size
                    after.shouldContainAll(before.getValue(table))
                }
            }
        }
    }

    @Test
    fun `views are queryable after upgrading`() {
        RELEASED_VERSIONS.forEach { version ->
            val database = migrated(copySnapshot(version), version)
            connect(database).use { connection ->
                val views = names(connection, "view")
                views.isEmpty() shouldBe false
                views.forEach { view ->
                    connection.createStatement().use { it.executeQuery("SELECT * FROM \"$view\" LIMIT 1").close() }
                }
            }
        }
    }

    @Test
    fun `library view returns the same data after upgrading`() {
        val fresh = freshDatabase()
        connect(fresh).use(::seedLibrary)
        val expected = connect(fresh).use(::libraryRows)

        RELEASED_VERSIONS.forEach { version ->
            val database = copySnapshot(version)
            connect(database).use(::seedLibrary)
            migrated(database, version)

            // ANK -->
            // Columns added after this version start empty on upgraded installs; compare them separately
            val added = ADDED_COLUMNS.filterKeys { it > version }.values.flatten().toSet()
            val upgraded = connect(database).use(::libraryRows)
            upgraded.map { row -> row.filterKeys { it !in added } } shouldBe
                expected.map { row -> row.filterKeys { it !in added } }
            upgraded.forEach { row -> added.forEach { column -> row.getValue(column) shouldBe null } }
            // ANK <--
        }
    }

    // ANK -->
    @Test
    fun `duplicate saved searches merge into one and keep their feeds`() {
        val database = copySnapshot(51)
        connect(database).use { connection ->
            connection.createStatement().use {
                it.executeUpdate(
                    "INSERT INTO saved_search(_id, source, name, query) VALUES " +
                        "(1, 7, 'b', 'x'), (2, 7, 'b', 'y'), (3, 7, 'A', NULL), (4, 8, 'b', NULL)",
                )
                it.executeUpdate("INSERT INTO feed_saved_search(_id, source, saved_search, global) VALUES (1, 7, 2, 0)")
            }
        }

        migrated(database, 51)

        connect(database).use { connection ->
            connection.createStatement().use { statement ->
                val searches = statement.executeQuery("SELECT _id, search_order FROM saved_search ORDER BY _id").use { r ->
                    buildList { while (r.next()) add(r.getLong(1) to r.getLong(2)) }
                }
                searches shouldBe listOf(1L to 2L, 3L to 1L, 4L to 1L)
                statement.executeQuery("SELECT saved_search FROM feed_saved_search").use { r ->
                    r.next() shouldBe true
                    r.getLong(1) shouldBe 1L
                }
            }
        }
    }

    @Test
    fun `extension repos stay legacy repos after the store columns are added`() {
        val database = copySnapshot(52)
        connect(database).use { connection ->
            connection.createStatement().use {
                it.executeUpdate(
                    "INSERT INTO extension_repos(base_url, name, short_name, website, signing_key_fingerprint) " +
                        "VALUES ('https://example.org/repo', 'Repo', NULL, 'https://example.org', 'abc')",
                )
            }
        }

        migrated(database, 52)

        connect(database).use { connection ->
            connection.createStatement().use { statement ->
                statement.executeQuery("SELECT base_url, is_legacy, extension_list_url FROM extension_repos").use { r ->
                    r.next() shouldBe true
                    r.getString(1) shouldBe "https://example.org/repo"
                    r.getLong(2) shouldBe 1L
                    r.getString(3) shouldBe null
                }
            }
        }
    }
    // ANK <--

    private fun seedLibrary(connection: Connection) {
        // A standalone anime, then a parent with two seasons
        listOf(Triple(1L, 1L, -1L), Triple(2L, 0L, -1L), Triple(3L, 1L, 2L), Triple(4L, 1L, 2L)).forEach {
            val (id, fetchType, parent) = it
            seed(
                connection,
                "animes",
                mapOf("_id" to "$id", "favorite" to "1", "fetch_type" to "$fetchType", "parent_id" to "$parent"),
            )
        }
        listOf(1L to 3, 3L to 2, 4L to 4).fold(0) { lastId, (animeId, count) ->
            repeat(count) { index ->
                seed(
                    connection,
                    "episodes",
                    mapOf(
                        "_id" to "${lastId + index + 1}",
                        "anime_id" to "$animeId",
                        "seen" to if (index == 0) "1" else "0",
                        "bookmark" to if (index == 1) "1" else "0",
                        "fillermark" to if (index == 2) "1" else "0",
                    ),
                )
            }
            lastId + count
        }
    }

    private fun libraryRows(connection: Connection): List<Map<String, String?>> {
        return rows(connection, "libraryView").sortedBy { it.getValue("_id")!!.toLong() }
    }

    private fun freshDatabase(): Path {
        val file = directory.resolve("fresh.db")
        JdbcSqliteDriver(url(file)).use { Database.Schema.synchronous().create(it) }
        return file
    }

    private fun copySnapshot(version: Long): Path {
        val target = directory.resolve("snapshot-$version-${System.nanoTime()}.db")
        javaClass.getResourceAsStream("/schema/$version.db")!!.use {
            Files.copy(it, target, StandardCopyOption.REPLACE_EXISTING)
        }
        return target
    }

    private fun migrated(file: Path, version: Long): Path {
        JdbcSqliteDriver(url(file)).use { Database.Schema.synchronous().migrate(it, version, Database.Schema.version) }
        return file
    }

    private fun url(file: Path) = "jdbc:sqlite:$file"

    private fun connect(file: Path): Connection = DriverManager.getConnection(url(file))

    private fun names(connection: Connection, type: String): List<String> {
        return connection.prepareStatement(
            "SELECT name FROM sqlite_master WHERE type = ? AND name NOT LIKE 'sqlite_%' ORDER BY name",
        ).use { statement ->
            statement.setString(1, type)
            statement.executeQuery().use { result ->
                buildList { while (result.next()) add(result.getString(1)) }
            }
        }
    }

    /**
     * Compares structure, ignoring column order and SQL formatting, which migrations legitimately change. Views are
     * compared by definition: `47.sqm` rebuilds the ones `46.sqm` wrote differently, so upgrades from 46 must match.
     */
    private fun describe(file: Path): Map<String, Any> {
        return connect(file).use { connection ->
            buildMap {
                names(connection, "table").forEach { put("table $it", columns(connection, it).sorted()) }
                listOf("index", "view", "trigger").forEach { type ->
                    names(connection, type).forEach { name -> put("$type $name", definition(connection, name)) }
                }
            }
        }
    }

    private fun columns(connection: Connection, table: String): List<String> {
        return connection.createStatement().use { statement ->
            statement.executeQuery("PRAGMA table_info(\"$table\")").use { result ->
                buildList {
                    while (result.next()) {
                        val default = result.getString("dflt_value")?.trim('\'', '"')
                        add(
                            "${result.getString("name")} ${result.getString("type").uppercase()} " +
                                "notNull=${result.getInt("notnull")} default=$default pk=${result.getInt("pk")}",
                        )
                    }
                }
            }
        }
    }

    private fun definition(connection: Connection, name: String): String {
        return connection.prepareStatement("SELECT sql FROM sqlite_master WHERE name = ?").use { statement ->
            statement.setString(1, name)
            statement.executeQuery().use { result ->
                result.next()
                result.getString(1).orEmpty()
                    .lowercase()
                    .replace(COMMENT, " ")
                    .replace("if not exists ", "")
                    .replace("\"", "")
                    .replace("`", "")
                    .replace(WHITESPACE, " ")
                    .replace(PUNCTUATION_SPACE, "$1")
                    .trim()
            }
        }
    }

    /** Inserts one row with consistent ids, so the foreign keys between seeded tables line up. */
    private fun seed(connection: Connection, table: String, overrides: Map<String, String> = emptyMap()) {
        val values = connection.createStatement().use { statement ->
            statement.executeQuery("PRAGMA table_info(\"$table\")").use { result ->
                buildMap {
                    while (result.next()) {
                        val value = when {
                            result.getString("type").uppercase().startsWith("INT") -> "$SEED_ID"
                            result.getString("type").uppercase().startsWith("REAL") -> "1.5"
                            else -> "'seed'"
                        }
                        val name = result.getString("name")
                        put(name, overrides[name] ?: value)
                    }
                }
            }
        }
        connection.createStatement().use {
            it.executeUpdate(
                "INSERT INTO \"$table\" (${values.keys.joinToString { name -> "\"$name\"" }}) " +
                    "VALUES (${values.values.joinToString()})",
            )
        }
    }

    private fun rows(connection: Connection, table: String): List<Map<String, String?>> {
        return connection.createStatement().use { statement ->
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

    private companion object {
        val RELEASED_VERSIONS = listOf(46L, 47L, 48L, 49L, 50L, 51L, 52L).filter { it < Database.Schema.version }
        val SEEDED_TABLES = listOf("animes", "episodes", "categories", "animes_categories", "history", "anime_sync")
        const val SEED_ID = 100

        // ANK: animes columns each schema version added, so older snapshots can be compared with fresh installs
        val ADDED_COLUMNS = mapOf(
            50L to listOf(
                "custom_title",
                "custom_author",
                "custom_artist",
                "custom_thumbnail_url",
                "custom_description",
                "custom_genre",
                "custom_status",
            ),
        )

        val COMMENT = Regex("--[^\\n]*")
        val WHITESPACE = Regex("\\s+")
        val PUNCTUATION_SPACE = Regex("\\s*([(),=])\\s*")
    }
}
