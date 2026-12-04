package eu.kanade.tachiyomi.data.download

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.domain.manga.interactor.GetExcludedScanlators
import exh.log.xLogD
import exh.log.xLogE
import kotlinx.coroutines.CancellationException
import tachiyomi.domain.chapter.repository.ChapterRepository
import tachiyomi.domain.download.model.PendingDownloadDeletion
import tachiyomi.domain.download.repository.PendingDownloadDeletionRepository
import tachiyomi.domain.download.service.DownloadPreferences
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.repository.MangaMergeRepository
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.source.local.isLocal
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

// ANK -->
/**
 * Deletes downloads of library entries that a persistent episode filter hides (Komi-kun #113).
 *
 * A pass only records what is hidden now, with the time first seen hidden; a later pass deletes an
 * episode once it stayed hidden for [GRACE], checking again that it is still hidden, still downloaded
 * and still in the library. A filter toggled for a moment therefore never costs a download. Each pass
 * reads the download index, never the folders, and looks at a bounded window of entries.
 */
@Inject
@SingleIn(AppScope::class)
class FilteredDownloadCleanupService(
    private val downloadPreferences: DownloadPreferences,
    private val downloadManager: DownloadManager,
    private val downloadCache: DownloadCache,
    private val downloadProvider: DownloadProvider,
    private val pendingDeletionRepository: PendingDownloadDeletionRepository,
    private val mangaRepository: MangaRepository,
    private val chapterRepository: ChapterRepository,
    private val mangaMergeRepository: MangaMergeRepository,
    private val getExcludedScanlators: GetExcludedScanlators,
    private val sourceManager: SourceManager,
) {

    internal var now: () -> Instant = { Clock.System.now() }

    private val renewalRequested = AtomicBoolean(false)

    private val enabled get() = downloadPreferences.removeFilteredDownloads().get()

    /**
     * One sweep. Turning the feature on runs it with [discoverOnly] to start the clock for what is
     * already hidden; nothing is backdated, so turning it on never empties the downloads at once.
     */
    suspend fun run(discoverOnly: Boolean = false) {
        if (!enabled) return
        // An index never built looks like an empty downloads folder: expiry would drop every row
        // as no longer downloaded. Ask for one build and let the next pass do the work.
        if (!downloadCache.isIndexBuilt()) {
            if (renewalRequested.compareAndSet(false, true)) {
                xLogD("Download index not built yet, renewing it before the filtered download sweep")
                downloadCache.invalidateCache()
            }
            return
        }
        val instant = now()
        discover(instant, mangaRepository.getFavorites())
        if (discoverOnly) return
        expire(instant)
    }

    suspend fun clearPending() = pendingDeletionRepository.deleteAll()

    private suspend fun discover(now: Instant, favorites: List<Manga>) {
        val pending = pendingDeletionRepository.selectAll()
        val favoriteIds = favorites.mapTo(HashSet()) { it.id }
        val mergedIds = mergedMangaIds()
        // Entries that left the library or became part of a merge
        pending.map { it.mangaId }.distinct().filter { it !in favoriteIds || it in mergedIds }
            .takeIf { it.isNotEmpty() }
            ?.let { pendingDeletionRepository.deleteByMangaIds(it) }

        val pendingByManga = pending.groupBy { it.mangaId }
        val batch = downloadCache.getMangaWithDownloads(favorites.filterNot { it.isLocal() })
            .filterNot { it.id in mergedIds }
            .sortedBy { it.id }
            .runWindow(now, DISCOVERY_BATCH)
        if (batch.isEmpty()) return

        val keepBookmarked = !downloadPreferences.removeBookmarkedChapters().get()
        val toInsert = mutableListOf<PendingDownloadDeletion>()
        val stale = mutableListOf<Long>()
        val restamp = mutableListOf<Long>()
        batch.forEach { manga ->
            try {
                val chapters = chapterRepository.getChapterByMangaId(manga.id)
                val hidden = FilteredDownloadPolicy.hiddenDownloadedChapters(
                    chapters = chapters,
                    manga = manga,
                    excludedScanlators = getExcludedScanlators.await(manga.id),
                    downloadedChapterIds = downloadCache.getDownloadedChapterIdsNoRenew(chapters, manga),
                    keepBookmarked = keepBookmarked,
                )
                val hiddenIds = hidden.mapTo(HashSet()) { it.id }
                hidden.forEach { toInsert += PendingDownloadDeletion(it.id, manga.id, now, it.url) }
                val rows = pendingByManga[manga.id].orEmpty()
                rows.filterNot { it.chapterId in hiddenIds }.forEach { stale += it.chapterId }
                // A stamp in the future (the clock went back) would wait for the clock to catch up
                rows.filter { it.firstHiddenAt > now && it.chapterId in hiddenIds }.forEach { restamp += it.chapterId }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                xLogE("Failed to queue filtered downloads of ${manga.id}", e)
            }
        }
        // Turned off meanwhile: its clear must not be undone
        if (!enabled) return
        pendingDeletionRepository.deleteByChapterIds(restamp)
        pendingDeletionRepository.insertAll(toInsert)
        pendingDeletionRepository.deleteByChapterIds(stale)
    }

    private suspend fun expire(now: Instant) {
        val expired = pendingDeletionRepository.selectExpired(now - GRACE)
        if (expired.isEmpty()) return
        val rowsByManga = expired.groupBy { it.mangaId }
        val mergedIds = mergedMangaIds()
        rowsByManga.keys.filter { it in mergedIds }
            .takeIf { it.isNotEmpty() }
            ?.let { pendingDeletionRepository.deleteByMangaIds(it) }

        val mangaIds = rowsByManga.keys.filterNot { it in mergedIds }.sorted().runWindow(now, EXPIRY_BATCH)
        val keepBookmarked = !downloadPreferences.removeBookmarkedChapters().get()
        for (mangaId in mangaIds) {
            if (!enabled) return
            try {
                val manga = runCatching { mangaRepository.getMangaById(mangaId) }.getOrNull()
                if (manga == null || !manga.favorite || manga.isLocal()) {
                    pendingDeletionRepository.deleteByMangaIds(listOf(mangaId))
                    continue
                }
                val chapters = chapterRepository.getChapterByMangaId(mangaId)
                val stillHidden = FilteredDownloadPolicy.hiddenDownloadedChapters(
                    chapters = chapters,
                    manga = manga,
                    excludedScanlators = getExcludedScanlators.await(mangaId),
                    downloadedChapterIds = downloadCache.getDownloadedChapterIdsNoRenew(chapters, manga),
                    keepBookmarked = keepBookmarked,
                ).associateBy { it.id }
                val rows = rowsByManga.getValue(mangaId)
                // Visible again, gone, or the id now belongs to another episode
                val staleIds = rows.filter { stillHidden[it.chapterId]?.url != it.chapterUrl }.map { it.chapterId }
                pendingDeletionRepository.deleteByChapterIds(staleIds)

                val toDelete = rows.filterNot { it.chapterId in staleIds }.mapNotNull { stillHidden[it.chapterId] }
                if (toDelete.isEmpty()) continue
                val source = sourceManager.get(manga.source) ?: continue
                val toDeleteIds = toDelete.mapTo(HashSet()) { it.id }
                val safe = FilteredDownloadDeletionGuard.safeToDelete(
                    toDelete = toDelete,
                    kept = chapters.filterNot { it.id in toDeleteIds },
                    dirNames = { downloadProvider.getValidChapterDirNames(it.name, it.scanlator) },
                )
                if (!enabled) return
                if (safe.isNotEmpty()) downloadManager.deleteChapters(safe, manga, source, ignoreCategoryExclusion = true)
                // Unsafe ones would never become safe on their own; deleted ones are done
                pendingDeletionRepository.deleteByChapterIds(toDelete.map { it.id })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                xLogE("Failed to delete filtered downloads of $mangaId", e)
            }
        }
    }

    // A merged entry shows the merge's episode list, so its own filters say nothing
    private suspend fun mergedMangaIds(): Set<Long> {
        val merges = mangaMergeRepository.getMergedManga()
        if (merges.isEmpty()) return emptySet()
        return merges.flatMapTo(HashSet()) { merge ->
            listOf(merge.id) + mangaMergeRepository.getReferencesById(merge.id).mapNotNull { it.mangaId }
        }
    }

    // A window that moves every grace period, so a large library is covered over several passes
    private fun <T> List<T>.runWindow(now: Instant, budget: Int): List<T> {
        if (size <= budget) return this
        val windows = now.toEpochMilliseconds() / GRACE.inWholeMilliseconds
        val start = ((windows * budget) % size).toInt()
        return List(budget) { this[(start + it) % size] }
    }

    companion object {
        val GRACE = 1.hours
        const val DISCOVERY_BATCH = 25
        const val EXPIRY_BATCH = 25
    }
}
// ANK <--
