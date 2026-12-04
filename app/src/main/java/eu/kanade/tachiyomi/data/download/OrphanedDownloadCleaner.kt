package eu.kanade.tachiyomi.data.download

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import exh.log.xLogE
import kotlinx.coroutines.CancellationException
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.chapter.repository.ChapterRepository
import tachiyomi.domain.download.service.DownloadPreferences
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.source.service.SourceManager

// ANK -->
/**
 * Deletes the downloaded files of episodes a source no longer lists (Komi-kun #91), unless a
 * surviving episode still resolves to the same name.
 */
@Inject
@SingleIn(AppScope::class)
class OrphanedDownloadCleaner(
    private val downloadPreferences: DownloadPreferences,
    private val downloadManager: DownloadManager,
    private val chapterRepository: ChapterRepository,
    private val mangaRepository: MangaRepository,
    private val downloadProvider: DownloadProvider,
    private val sourceManager: SourceManager,
) {

    /**
     * Call after the removed rows are gone: the survivors are read here, so a row that still exists
     * would keep its file. Never throws except on cancellation, so an episode sync is never broken.
     */
    suspend fun cleanupAfterChapterRemoval(removedChapters: List<Chapter>, manga: Manga) {
        try {
            if (!OrphanedDownloads.shouldRun(downloadPreferences.removeOrphanedDownloads().get(), removedChapters)) {
                return
            }
            // Without the extension the folder names cannot be worked out, so nothing is guessed
            val source = sourceManager.getOnlineSources().firstOrNull { it.id == manga.source } ?: return
            val removeBookmarked = downloadPreferences.removeBookmarkedChapters().get()
            val removable = OrphanedDownloads.removableChapters(removedChapters, removeBookmarked)
            if (removable.isEmpty()) return
            // A kept bookmarked episode may share its folder name with a removed one
            val kept = if (removeBookmarked) emptyList() else removedChapters.filter { it.bookmark }

            // Neither folder name is unique: every entry of every source resolving to this folder
            // keeps its files, compared ignoring case like the storage does
            val sourceDirName = downloadProvider.getSourceDirName(source)
            val mangaDirName = downloadProvider.getMangaDirName(manga.ogTitle)
            val survivors = sourceManager.getOnlineSources()
                .filter { downloadProvider.getSourceDirName(it).equals(sourceDirName, ignoreCase = true) }
                .flatMap { mangaRepository.getMangaBySourceId(it.id) }
                .filter { downloadProvider.getMangaDirName(it.ogTitle).equals(mangaDirName, ignoreCase = true) }
                .map { it.id }
                .distinct()
                .flatMap { chapterRepository.getChapterByMangaId(it) }
            downloadManager.deleteOrphanedChapters(removable, survivors + kept, manga, source)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            xLogE("Failed to clean up orphaned downloads of ${manga.id}", e)
        }
    }
}
// ANK <--
