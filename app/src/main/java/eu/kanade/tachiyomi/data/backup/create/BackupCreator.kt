package eu.kanade.tachiyomi.data.backup.create

import android.app.Application
import android.net.Uri
import com.hippo.unifile.UniFile
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import eu.kanade.tachiyomi.BuildConfig
import eu.kanade.tachiyomi.animesource.model.FetchType
import eu.kanade.tachiyomi.data.backup.BackupFileValidator
import eu.kanade.tachiyomi.data.backup.BackupStream
import eu.kanade.tachiyomi.data.backup.create.creators.CategoriesBackupCreator
import eu.kanade.tachiyomi.data.backup.create.creators.CustomButtonBackupCreator
import eu.kanade.tachiyomi.data.backup.create.creators.ExtensionRepoBackupCreator
import eu.kanade.tachiyomi.data.backup.create.creators.ExtensionsBackupCreator
import eu.kanade.tachiyomi.data.backup.create.creators.FeedBackupCreator
import eu.kanade.tachiyomi.data.backup.create.creators.MangaBackupCreator
import eu.kanade.tachiyomi.data.backup.create.creators.PreferenceBackupCreator
import eu.kanade.tachiyomi.data.backup.create.creators.SavedSearchBackupCreator
import eu.kanade.tachiyomi.data.backup.create.creators.SourcesBackupCreator
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupCategory
import eu.kanade.tachiyomi.data.backup.models.BackupCustomButtons
import eu.kanade.tachiyomi.data.backup.models.BackupExtension
import eu.kanade.tachiyomi.data.backup.models.BackupExtensionRepos
import eu.kanade.tachiyomi.data.backup.models.BackupFeed
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import eu.kanade.tachiyomi.data.backup.models.BackupPreference
import eu.kanade.tachiyomi.data.backup.models.BackupSavedSearch
import eu.kanade.tachiyomi.data.backup.models.BackupSource
import eu.kanade.tachiyomi.data.backup.models.BackupSourcePreferences
import kotlinx.serialization.protobuf.ProtoBuf
import logcat.LogPriority
import okio.buffer
import okio.gzip
import okio.sink
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.backup.service.BackupPreferences
import tachiyomi.domain.manga.interactor.GetFavorites
import tachiyomi.domain.manga.interactor.GetLibraryManga
import tachiyomi.domain.manga.interactor.GetMergedManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.i18n.MR
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.time.Instant
import java.util.Date
import java.util.Locale

// ANK: Metro
@AssistedInject
class BackupCreator(
    private val context: Application,
    @Assisted private val isAutoBackup: Boolean,

    private val parser: ProtoBuf,
    private val getFavorites: GetFavorites,
    private val getLibraryManga: GetLibraryManga,
    private val backupPreferences: BackupPreferences,
    private val mangaRepository: MangaRepository,

    private val categoriesBackupCreator: CategoriesBackupCreator,
    private val mangaBackupCreator: MangaBackupCreator,
    private val preferenceBackupCreator: PreferenceBackupCreator,
    private val extensionRepoBackupCreator: ExtensionRepoBackupCreator,
    private val customButtonBackupCreator: CustomButtonBackupCreator,
    private val sourcesBackupCreator: SourcesBackupCreator,
    private val extensionsBackupCreator: ExtensionsBackupCreator,
    // KMK -->
    private val feedBackupCreator: FeedBackupCreator,
    // KMK <--
    // SY -->
    private val savedSearchBackupCreator: SavedSearchBackupCreator,
    private val getMergedManga: GetMergedManga,
    // SY <--
    // ANK -->
    private val backupFileValidator: BackupFileValidator,
    // ANK <--
) {
    // ANK -->
    @AssistedFactory
    fun interface Factory {
        fun create(isAutoBackup: Boolean): BackupCreator
    }
    // ANK <--

    suspend fun backup(
        uri: Uri,
        options: BackupOptions,
        entryFilter: BackupEntryFilter = BackupEntryFilter(),
    ): String {
        var file: UniFile? = null
        try {
            file = if (isAutoBackup) {
                // Get dir of file and create
                val dir = UniFile.fromUri(context, uri)

                // Delete older backups
                dir?.listFiles { _, filename -> FILENAME_REGEX.matches(filename) }
                    .orEmpty()
                    .sortedByDescending { it.name }
                    .drop(MAX_AUTO_BACKUPS - 1)
                    .forEach { it.delete() }

                // Create new file to place backup
                dir?.createFile(getFilename())
            } else {
                UniFile.fromUri(context, uri)
            }

            if (file == null || !file.isFile) {
                throw IllegalStateException(context.stringResource(MR.strings.create_backup_file_error))
            }

            val nonFavoriteManga = if (options.readEntries) mangaRepository.getReadMangaNotInLibrary() else emptyList()
            // SY -->
            val mergedManga = getMergedManga.await()
            // SY <--
            // ANK -->
            val mainMangas = filterLibraryEntries(
                getFavorites.await() /* SY --> */ + mergedManga /* SY <-- */,
                entryFilter,
            ) + if (entryFilter.enabled) emptyList() else nonFavoriteManga
            val unfavoritedSeasons = if (options.seasons) {
                val mainMangaIds = mainMangas.mapTo(mutableSetOf()) { it.id }
                val seasonParentIds = mainMangas
                    .filter { it.fetchType == FetchType.Seasons }
                    .map { it.id }
                if (seasonParentIds.isNotEmpty()) {
                    mangaRepository.getChildrenByParentIds(seasonParentIds).filter { it.id !in mainMangaIds }
                } else {
                    emptyList()
                }
            } else {
                emptyList()
            }
            // ANK <--

            // ANK -->
            // Streamed: entries are made and written a page at a time instead of building the whole library
            // and its encoded bytes in memory. The file is the same protobuf message.
            val entries = mainMangas + unfavoritedSeasons
            val sourceIds = LinkedHashSet<Long>()
            var written = 0
            val sink = file.openOutputStream()
                .also {
                    // Force overwrite old file
                    (it as? FileOutputStream)?.channel?.truncate(0)
                }
                .sink().gzip().buffer()
            sink.use { out ->
                if (options.libraryEntries) {
                    entries.chunked(BACKUP_PAGE_SIZE).forEach { page ->
                        backupMangas(page, options).forEach { entry ->
                            BackupStream.writeEntry(out, parser, entry)
                            sourceIds += entry.source
                            written++
                        }
                    }
                }
                // ANK <--

                val backup = Backup(
                    backupManga = emptyList(),
                    backupCategories = backupCategories(options, entryFilter),
                    // ANK
                    backupSources = sourcesBackupCreator.fromIds(sourceIds),
                    backupPreferences = backupAppPreferences(options),
                    backupExtensionRepo = backupExtensionRepos(options),
                    backupSourcePreferences = backupSourcePreferences(options),

                    backupCustomButton = backupCustomButtons(options),
                    backupExtensions = backupExtensions(options),

                    // SY -->
                    backupSavedSearches = backupSavedSearches(options),
                    // SY <--

                    // KMK -->
                    backupFeeds = backupFeeds(options),
                    // KMK <--
                )

                // ANK -->
                val rest = parser.encodeToByteArray(Backup.serializer(), backup)
                // Only the legacy flag: nothing to back up
                if (written == 0 && rest.size <= EMPTY_BACKUP_SIZE) {
                    throw IllegalStateException(context.stringResource(MR.strings.empty_backup_error))
                }
                out.write(rest)
            }
            // ANK <--
            val fileUri = file.uri

            // Make sure it's a valid backup file
            backupFileValidator.validate(fileUri)

            if (isAutoBackup) {
                backupPreferences.lastAutoBackupTimestamp().set(Instant.now().toEpochMilli())
            }

            return fileUri.toString()
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e)
            file?.delete()
            throw e
        }
    }

    suspend fun backupCategories(
        options: BackupOptions,
        entryFilter: BackupEntryFilter = BackupEntryFilter(),
    ): List<BackupCategory> {
        if (!options.categories) return emptyList()

        return categoriesBackupCreator().filter { !entryFilter.enabled || it.id in entryFilter.categoryIds }
    }

    suspend fun backupMangas(mangas: List<Manga>, options: BackupOptions): List<BackupManga> {
        if (!options.libraryEntries) return emptyList()

        return mangaBackupCreator(mangas, options)
    }

    private suspend fun filterLibraryEntries(
        mangas: List<Manga>,
        entryFilter: BackupEntryFilter,
    ): List<Manga> {
        if (!entryFilter.enabled) return mangas

        val categoriesByMangaId = getLibraryManga.await().associate { libraryManga ->
            libraryManga.manga.id to libraryManga.categories
        }
        return mangas.filter { manga ->
            val categories = categoriesByMangaId[manga.id].orEmpty()
            entryFilter.includes(categories)
        }
    }

    fun backupSources(mangas: List<BackupManga>): List<BackupSource> {
        return sourcesBackupCreator(mangas)
    }

    /* KMK --> */ suspend /* KMK <-- */ fun backupAppPreferences(options: BackupOptions): List<BackupPreference> {
        if (!options.appSettings) return emptyList()

        return preferenceBackupCreator.createApp(includePrivatePreferences = options.privateSettings)
    }

    suspend fun backupExtensionRepos(options: BackupOptions): List<BackupExtensionRepos> {
        if (!options.extensionRepoSettings) return emptyList()

        return extensionRepoBackupCreator()
    }

    private suspend fun backupCustomButtons(options: BackupOptions): List<BackupCustomButtons> {
        if (!options.customButton) return emptyList()

        return customButtonBackupCreator()
    }

    fun backupSourcePreferences(options: BackupOptions): List<BackupSourcePreferences> {
        if (!options.sourceSettings) return emptyList()

        return preferenceBackupCreator.createSource(includePrivatePreferences = options.privateSettings)
    }

    // SY -->
    suspend fun backupSavedSearches(options: BackupOptions): List<BackupSavedSearch> {
        if (!options.savedSearchesFeeds) return emptyList()

        return savedSearchBackupCreator()
    }
    // SY <--

    // KMK -->
    /**
     * Backup global Popular/Latest feeds
     */
    suspend fun backupFeeds(options: BackupOptions): List<BackupFeed> {
        if (!options.savedSearchesFeeds) return emptyList()

        return feedBackupCreator()
    }
    // KMK <--

    private fun backupExtensions(options: BackupOptions): List<BackupExtension> {
        if (!options.extensions) return emptyList()

        return extensionsBackupCreator()
    }

    companion object {
        private const val MAX_AUTO_BACKUPS: Int = 4

        // ANK -->
        /** Entries made and written at once while streaming a backup. */
        private const val BACKUP_PAGE_SIZE = 50

        /** A backup holding nothing but the flag at field 500. */
        private const val EMPTY_BACKUP_SIZE = 3
        // ANK <--
        // ANK: seconds, so two backups in one minute do not become "name.tachibk (1)" (Mihon #4403)
        private val FILENAME_REGEX =
            """${BuildConfig.APPLICATION_ID}_\d{4}-\d{2}-\d{2}_\d{2}-\d{2}(-\d{2})?\.tachibk""".toRegex()

        fun getFilename(): String {
            val date = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.ENGLISH).format(Date())
            return "${BuildConfig.APPLICATION_ID}_$date.tachibk"
        }
    }
}

data class BackupEntryFilter(
    val categoryIds: Set<Long> = emptySet(),
    val includeUncategorized: Boolean = true,
    val enabled: Boolean = false,
) {
    fun includes(entryCategoryIds: List<Long>): Boolean = !enabled ||
        entryCategoryIds.any { it in categoryIds } ||
        (includeUncategorized && entryCategoryIds.isEmpty())
}
