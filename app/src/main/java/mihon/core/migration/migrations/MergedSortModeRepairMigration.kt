package mihon.core.migration.migrations

import mihon.core.migration.Migration
import mihon.core.migration.MigrationContext
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.data.DatabaseHandler
import tachiyomi.data.manga.MergedMangaMapper
import tachiyomi.domain.manga.interactor.UpdateMergedSettings
import tachiyomi.domain.manga.model.MergeMangaSettingsUpdate
import tachiyomi.domain.manga.model.MergedMangaReference

// ANK -->
/**
 * The merge modes moved down by one in versionCode 5 (no-dedupe removed), but the migration shifting stored modes
 * carried Komikku's number and never ran. Installs past that point may hold the old highest mode, 4, which no longer
 * exists; it can only mean "highest episode number". The other old values are valid modes now and cannot be told
 * apart from ones saved since, so they are left as they are.
 */
class MergedSortModeRepairMigration : Migration {
    override val version = 19f

    override suspend fun invoke(migrationContext: MigrationContext): Boolean = withIOContext {
        val handler = migrationContext.get<DatabaseHandler>() ?: return@withIOContext false
        val updateMergedSettings = migrationContext.get<UpdateMergedSettings>() ?: return@withIOContext false

        val stale = handler.awaitList { mergedQueries.selectAll(MergedMangaMapper::map) }
            .filter { it.chapterSortMode > MergedMangaReference.CHAPTER_SORT_HIGHEST_CHAPTER_NUMBER }
        if (stale.isEmpty()) return@withIOContext true
        updateMergedSettings.awaitAll(
            stale.map {
                MergeMangaSettingsUpdate(
                    id = it.id,
                    chapterSortMode = MergedMangaReference.CHAPTER_SORT_HIGHEST_CHAPTER_NUMBER,
                    isInfoManga = null,
                    getChapterUpdates = null,
                    chapterPriority = null,
                    downloadChapters = null,
                )
            },
        )
        true
    }
}
// ANK <--
