package eu.kanade.tachiyomi.data.backup.restore

import android.app.Application
import android.net.Uri
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import eu.kanade.tachiyomi.data.backup.BackupDecoder
import eu.kanade.tachiyomi.data.backup.BackupNotifier
import eu.kanade.tachiyomi.data.backup.BackupStream
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupCategory
import eu.kanade.tachiyomi.data.backup.models.BackupCustomButtons
import eu.kanade.tachiyomi.data.backup.models.BackupExtension
import eu.kanade.tachiyomi.data.backup.models.BackupExtensionRepos
import eu.kanade.tachiyomi.data.backup.models.BackupFeed
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import eu.kanade.tachiyomi.data.backup.models.BackupPreference
import eu.kanade.tachiyomi.data.backup.models.BackupSavedSearch
import eu.kanade.tachiyomi.data.backup.models.BackupSourcePreferences
import eu.kanade.tachiyomi.data.backup.restore.restorers.CategoriesRestorer
import eu.kanade.tachiyomi.data.backup.restore.restorers.CustomButtonRestorer
import eu.kanade.tachiyomi.data.backup.restore.restorers.ExtensionRepoRestorer
import eu.kanade.tachiyomi.data.backup.restore.restorers.ExtensionsRestorer
import eu.kanade.tachiyomi.data.backup.restore.restorers.FeedRestorer
import eu.kanade.tachiyomi.data.backup.restore.restorers.MangaRestorer
import eu.kanade.tachiyomi.data.backup.restore.restorers.PreferenceRestorer
import eu.kanade.tachiyomi.data.backup.restore.restorers.SavedSearchRestorer
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.di.appGraph
import eu.kanade.tachiyomi.util.system.createFileInCacheDir
import exh.source.MERGED_SOURCE_ID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.i18n.MR
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.i18n.kmk.KMR
import java.io.File
import java.text.SimpleDateFormat
import java.util.Collections
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

// ANK: Metro
@AssistedInject
class BackupRestorer(
    @Assisted private val notifier: BackupNotifier,
    @Assisted private val isSync: Boolean,
    // ANK: a sync shares its restorer, which remembers what it restored
    @Assisted mangaRestorer: MangaRestorer?,
    private val context: Application,

    categoriesRestorerFactory: CategoriesRestorer.Factory,
    private val preferenceRestorer: PreferenceRestorer,
    private val extensionRepoRestorer: ExtensionRepoRestorer,
    private val customButtonRestorer: CustomButtonRestorer,
    mangaRestorerFactory: MangaRestorer.Factory,
    private val extensionsRestorer: ExtensionsRestorer,
    // SY -->
    private val savedSearchRestorer: SavedSearchRestorer,
    // SY <--
    // KMK -->
    private val feedRestorer: FeedRestorer,
    // KMK <--
    // ANK -->
    private val backupDecoder: BackupDecoder,
    // ANK <--
) {
    // ANK -->
    @AssistedFactory
    fun interface Factory {
        fun create(notifier: BackupNotifier, isSync: Boolean, mangaRestorer: MangaRestorer?): BackupRestorer
    }

    private val categoriesRestorer = categoriesRestorerFactory.create(isSync)
    private val mangaRestorer = mangaRestorer ?: mangaRestorerFactory.create(isSync)
    // ANK <--

    private var restoreAmount = 0
    private val restoreProgress = AtomicInteger(0)
    private val errors = Collections.synchronizedList(mutableListOf<Pair<Date, String>>())
    private val lastProgressNotification = AtomicLong(0L)

    /**
     * Mapping of source ID to source name from backup data
     */
    private var sourceMapping: Map<Long, String> = emptyMap()

    suspend fun restore(uri: Uri, options: RestoreOptions) {
        val startTime = System.currentTimeMillis()

        restoreFromFile(uri, options)
        // ANK: restored entries may have downloads the cache does not know yet
        if (options.libraryEntries) context.appGraph.downloadCache.invalidateCache()

        val time = System.currentTimeMillis() - startTime

        val logFile = writeErrorLog()

        notifier.showRestoreComplete(
            time,
            errors.size,
            logFile.parent,
            logFile.name,
            isSync,
        )
    }

    // ANK -->
    /**
     * Restores a sync's remote state, already decoded, and returns how many entries failed. SyncManager
     * only commits the sync when nothing failed, so a partial restore is retried by the next full sync.
     */
    suspend fun restoreSync(backup: Backup, options: RestoreOptions): Int {
        restoreBackup(backup, options)
        if (options.libraryEntries && backup.backupManga.isNotEmpty()) context.appGraph.downloadCache.invalidateCache()
        if (errors.isNotEmpty()) writeErrorLog()
        return errors.size
    }
    // ANK <--

    private suspend fun restoreFromFile(uri: Uri, options: RestoreOptions) {
        // ANK -->
        // Streamed: a first pass reads every section but the entries, and only a header of each entry;
        // the entries are then decoded one at a time, so the library is never in memory as a whole
        val decoder = backupDecoder
        val index = decoder.index(uri)
        restoreBackup(index.rest, options, StreamedEntries(decoder, uri, index.entries))
    }

    /** Entries read from the file while restoring, instead of from [Backup.backupManga]. */
    private class StreamedEntries(
        val decoder: BackupDecoder,
        val uri: Uri,
        val headers: List<BackupStream.EntryHeader>,
    )

    private suspend fun restoreBackup(backup: Backup, options: RestoreOptions, streamed: StreamedEntries? = null) {
        // ANK <--

        // Store source mapping for error messages
        val backupMaps = backup.backupSources
        sourceMapping = backupMaps.associate { it.sourceId to it.name }

        if (options.libraryEntries) {
            // ANK: a season restored with its parent counts as part of it
            restoreAmount += if (streamed != null) {
                val ids = streamed.headers.mapNotNullTo(HashSet()) { it.id }
                streamed.headers.count { it.parentId == null || it.parentId !in ids }
            } else {
                val ids = backup.backupManga.mapNotNullTo(HashSet()) { it.id }
                backup.backupManga.count { it.parentId == null || it.parentId !in ids }
            }
        }
        if (options.categories) {
            restoreAmount += 1
        }
        // SY -->
        if (options.savedSearchesFeeds) {
            restoreAmount += 1
        }
        // SY <--
        if (options.appSettings) {
            restoreAmount += 1
        }
        if (options.extensionRepoSettings) {
            restoreAmount += backup.backupExtensionRepo.size
        }
        if (options.customButtons) {
            restoreAmount += 1
        }
        if (options.sourceSettings) {
            restoreAmount += 1
        }
        if (options.extensions) {
            restoreAmount += 1
        }

        coroutineScope {
            if (options.categories) {
                restoreCategories(backup.backupCategories)
            }
            // SY -->
            if (options.savedSearchesFeeds) {
                restoreSavedSearches(
                    backup.backupSavedSearches,
                    // KMK -->
                    backup.backupFeeds,
                    // KMK <--
                )
            }
            // SY <--
            if (options.appSettings) {
                restoreAppPreferences(backup.backupPreferences, backup.backupCategories.takeIf { options.categories })
            }
            if (options.sourceSettings) {
                restoreSourcePreferences(backup.backupSourcePreferences)
            }
            if (options.libraryEntries) {
                // ANK -->
                val categories = if (options.categories) backup.backupCategories else emptyList()
                if (streamed != null) {
                    restoreStreamedManga(streamed, categories)
                } else {
                    restoreManga(backup.backupManga, categories)
                }
                // ANK <--
            }
            if (options.extensionRepoSettings) {
                restoreExtensionRepos(backup.backupExtensionRepo)
            }
            if (options.customButtons) {
                restoreCustomButtons(backup.backupCustomButton)
            }
            if (options.extensions) {
                restoreExtensions(backup.backupExtensions)
            }

            // TODO: optionally trigger online library + tracker update
        }
    }

    context(scope: CoroutineScope)
    private /* KMK --> */suspend /* KMK <-- */ fun restoreCategories(backupCategories: List<BackupCategory>) {
        scope.ensureActive()
        categoriesRestorer(backupCategories)

        reportProgress(context.stringResource(MR.strings.categories))
    }

    // SY -->
    private fun CoroutineScope.restoreSavedSearches(
        backupSavedSearches: List<BackupSavedSearch>,
        // KMK -->
        backupFeeds: List<BackupFeed>,
        // KMK <--
    ) = launch {
        ensureActive()
        savedSearchRestorer.restoreSavedSearches(backupSavedSearches)
        // KMK -->
        feedRestorer.restoreFeeds(backupFeeds)
        // KMK <--

        reportProgress(context.stringResource(KMR.strings.saved_searches_feeds))
    }
    // SY <--

    private fun CoroutineScope.restoreManga(
        backupMangas: List<BackupManga>,
        backupCategories: List<BackupCategory>,
    ) = launch {
        val sorted = mangaRestorer.sortByNew(backupMangas)
        val parentIds = backupMangas.mapNotNull { it.id }.toSet()
        val restoreUnits = sorted.filter { it.parentId == null || it.parentId !in parentIds }
        // Four independent transactions keep database contention and memory pressure modest on TVs.
        restoreUnits.chunked(PARALLEL_RESTORE_LIMIT).forEach { batch ->
            batch.map { manga ->
                async(Dispatchers.IO) {
                    ensureActive()
                    val seasons = manga.id?.let { id -> backupMangas.filter { it.parentId == id } }.orEmpty()
                    try {
                        mangaRestorer.restore(manga, backupCategories, seasons)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        val sourceName = sourceMapping[manga.source] ?: manga.source.toString()
                        errors.add(Date() to "${manga.title} [$sourceName]: ${e.message}")
                    }
                    reportProgress(manga.title)
                }
            }.awaitAll()
        }
    }

    // ANK -->
    /**
     * Restores entries as the file delivers them. An entry and its seasons form one unit, restored once
     * every member was read; at most [PARALLEL_RESTORE_LIMIT] units are restored at a time, and reading
     * waits for one to finish, so memory holds only the units being restored. Merged entries are restored
     * last, after the entries they merge, as [MangaRestorer.sortByNew] ordered them.
     */
    private fun CoroutineScope.restoreStreamedManga(
        streamed: StreamedEntries,
        backupCategories: List<BackupCategory>,
    ) = launch(Dispatchers.IO) {
        val headers = streamed.headers
        val indexById = HashMap<Long, Int>()
        headers.forEachIndexed { i, header -> header.id?.let { indexById.putIfAbsent(it, i) } }
        val unitOf = IntArray(headers.size) { i -> headers[i].parentId?.let(indexById::get)?.takeIf { it != i } ?: i }
        val remaining = IntArray(headers.size).also { counts -> unitOf.forEach { counts[it]++ } }
        val pending = HashMap<Int, MutableList<BackupManga>>()
        val merged = mutableListOf<Pair<BackupManga, List<BackupManga>>>()
        val slots = Semaphore(PARALLEL_RESTORE_LIMIT)

        coroutineScope {
            streamed.decoder.forEachEntry(streamed.uri) { i, entry ->
                // A cancelled restore stops reading the file
                ensureActive()
                val unit = unitOf[i]
                val members = pending.getOrPut(unit) { mutableListOf() }
                if (i == unit) members.add(0, entry) else members.add(entry)
                if (--remaining[unit] > 0) return@forEachEntry
                pending.remove(unit)
                val main = members.first()
                val seasons = members.drop(1)
                if (main.source == MERGED_SOURCE_ID) {
                    merged += main to seasons
                } else {
                    // Waits here while every slot is busy, which stops reading too
                    runBlocking { slots.acquire() }
                    launch {
                        try {
                            restoreUnit(main, backupCategories, seasons)
                        } finally {
                            slots.release()
                        }
                    }
                }
            }
        }
        merged.forEach { (main, seasons) -> restoreUnit(main, backupCategories, seasons) }
    }

    private suspend fun restoreUnit(manga: BackupManga, backupCategories: List<BackupCategory>, seasons: List<BackupManga>) {
        currentCoroutineContext().ensureActive()
        try {
            mangaRestorer.restore(manga, backupCategories, seasons)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val sourceName = sourceMapping[manga.source] ?: manga.source.toString()
            errors.add(Date() to "${manga.title} [$sourceName]: ${e.message}")
        }
        reportProgress(manga.title)
    }
    // ANK <--

    private fun CoroutineScope.restoreAppPreferences(
        preferences: List<BackupPreference>,
        categories: List<BackupCategory>?,
    ) = launch {
        ensureActive()
        preferenceRestorer.restoreApp(
            preferences,
            categories,
        )

        reportProgress(context.stringResource(MR.strings.app_settings))
    }

    private fun CoroutineScope.restoreSourcePreferences(preferences: List<BackupSourcePreferences>) = launch {
        ensureActive()
        preferenceRestorer.restoreSource(preferences)

        reportProgress(context.stringResource(MR.strings.source_settings))
    }

    private fun CoroutineScope.restoreExtensionRepos(
        backupExtensionRepo: List<BackupExtensionRepos>,
    ) = launch {
        backupExtensionRepo
            .forEach {
                ensureActive()

                try {
                    extensionRepoRestorer(it)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    errors.add(Date() to "Error Adding Repo: ${it.name} : ${e.message}")
                }

                reportProgress(context.stringResource(MR.strings.extensionRepo_settings))
            }
    }

    private fun CoroutineScope.restoreCustomButtons(customButtons: List<BackupCustomButtons>) = launch {
        ensureActive()
        customButtonRestorer(customButtons)

        reportProgress(context.stringResource(AYMR.strings.custom_button_settings))
    }

    private fun CoroutineScope.restoreExtensions(extensions: List<BackupExtension>) = launch {
        ensureActive()
        extensionsRestorer.restoreExtensions(extensions)

        reportProgress(context.stringResource(MR.strings.source_settings))
    }

    private suspend fun reportProgress(content: String) {
        val progress = restoreProgress.incrementAndGet().coerceAtMost(restoreAmount)
        val now = System.currentTimeMillis()
        val shouldNotify = progress == restoreAmount ||
            progress % PROGRESS_NOTIFICATION_BATCH_SIZE == 0 ||
            now - lastProgressNotification.get() >= PROGRESS_NOTIFICATION_MIN_INTERVAL_MS
        if (shouldNotify && lastProgressNotification.compareAndSet(lastProgressNotification.get(), now)) {
            notifier.updateRestoreProgress(content, progress, restoreAmount, isSync)
        }
    }

    private fun writeErrorLog(): File {
        try {
            if (errors.isNotEmpty()) {
                val file = context.createFileInCacheDir("anikku_restore_error.txt")
                val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.getDefault())

                file.bufferedWriter().use { out ->
                    errors.forEach { (date, message) ->
                        out.write("[${sdf.format(date)}] $message\n")
                    }
                }
                return file
            }
        } catch (_: Exception) {
            // Empty
        }
        return File("")
    }
}

private const val PARALLEL_RESTORE_LIMIT = 4
private const val PROGRESS_NOTIFICATION_BATCH_SIZE = 5
private const val PROGRESS_NOTIFICATION_MIN_INTERVAL_MS = 1_000L
