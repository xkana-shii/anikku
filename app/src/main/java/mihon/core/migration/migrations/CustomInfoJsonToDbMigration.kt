package mihon.core.migration.migrations

import android.app.Application
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import logcat.LogPriority
import mihon.core.migration.Migration
import mihon.core.migration.MigrationContext
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.manga.model.CustomMangaInfo
import tachiyomi.domain.manga.repository.MangaRepository
import java.io.File

// ANK -->
/**
 * Copies the user's edited details from edits.json into the entries' rows (Animiru #241, TachiyomiSY 992d7972f).
 *
 * Runs on every start but only works while edits.json exists. The file is renamed to edits.json.migrated only
 * after every stored entry reads back with the same values, so a failed or interrupted run is simply repeated.
 * Edits of entries that no longer exist are skipped: the old file could never show them again either.
 */
class CustomInfoJsonToDbMigration : Migration {
    override val version = Migration.ALWAYS

    override suspend fun invoke(migrationContext: MigrationContext): Boolean = withIOContext {
        val context = migrationContext.get<Application>() ?: return@withIOContext false
        val file = File(context.getExternalFilesDir(null) ?: return@withIOContext true, EDITS_FILE)
        if (!file.isFile) return@withIOContext true
        val repository = migrationContext.get<MangaRepository>() ?: return@withIOContext false

        val result = CustomInfoJsonImport(
            file = file,
            store = repository::updateCustomInfoAll,
            readBack = { id -> runCatching { repository.getMangaById(id) }.getOrNull()?.customMangaInfo },
            exists = { id -> runCatching { repository.getMangaById(id) }.isSuccess },
        ).run()
        logcat(if (result is CustomInfoJsonImport.Result.Mismatch) LogPriority.ERROR else LogPriority.INFO) {
            "Custom information import: $result"
        }
        result !is CustomInfoJsonImport.Result.Mismatch
    }

    companion object {
        const val EDITS_FILE = "edits.json"
        const val MIGRATED_SUFFIX = ".migrated"
    }
}

class CustomInfoJsonImport(
    private val file: File,
    private val store: suspend (List<CustomMangaInfo>) -> Unit,
    private val readBack: suspend (Long) -> CustomMangaInfo?,
    private val exists: suspend (Long) -> Boolean,
) {
    sealed interface Result {
        data object NoFile : Result
        data object Unreadable : Result
        data class Imported(val stored: Int, val skipped: Int) : Result
        data class Mismatch(val ids: List<Long>) : Result
    }

    suspend fun run(): Result {
        if (!file.isFile) return Result.NoFile
        // An unreadable file stays where it is; the old repository ignored it the same way
        val entries = parse(file.readText()) ?: return Result.Unreadable

        val (present, missing) = entries.partition { exists(it.id) }
        if (present.isNotEmpty()) store(present)

        val mismatched = present.filter { readBack(it.id) != it.takeUnless(CustomMangaInfo::isEmpty) }.map { it.id }
        if (mismatched.isNotEmpty()) return Result.Mismatch(mismatched)

        val target = File(file.parentFile, file.name + CustomInfoJsonToDbMigration.MIGRATED_SUFFIX)
        target.delete()
        if (!file.renameTo(target)) {
            // Keep the original if it cannot be renamed; the next start finds the same values already stored
            return Result.Mismatch(emptyList())
        }
        return Result.Imported(stored = present.size, skipped = missing.size)
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        /** Reads edits.json with the same rules the old repository applied. Returns null if unreadable. */
        fun parse(text: String): List<CustomMangaInfo>? {
            val list = try {
                json.decodeFromString<EditsFile>(text)
            } catch (e: Exception) {
                return null
            }
            return list.animes.orEmpty()
                .mapNotNull { entry ->
                    CustomMangaInfo(
                        id = entry.id ?: return@mapNotNull null,
                        title = entry.title?.takeUnless { it.isBlank() },
                        author = entry.author,
                        artist = entry.artist,
                        thumbnailUrl = entry.thumbnailUrl,
                        description = entry.description,
                        genre = entry.genre,
                        status = entry.status?.takeUnless { it == 0L },
                    )
                }
                // The old repository kept the last entry for an id
                .associateBy { it.id }
                .values
                .toList()
        }
    }

    @Serializable
    private data class EditsFile(val animes: List<Entry>? = null)

    @Serializable
    private data class Entry(
        val id: Long? = null,
        val title: String? = null,
        val author: String? = null,
        val artist: String? = null,
        val thumbnailUrl: String? = null,
        val description: String? = null,
        val genre: List<String>? = null,
        val status: Long? = null,
    )
}
// ANK <--
