package eu.kanade.tachiyomi.data.download

import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.applyFilter
import tachiyomi.source.local.isLocal

// ANK -->
/**
 * Which downloaded episodes of a library entry a persistent filter hides (Komi-kun #113).
 *
 * Only the bookmark and filler filters and the excluded fansubs count. The watched and downloaded
 * filters are ignored either way: they are usually set in exactly the direction that hides the files
 * this would delete ("unwatched only" hides watched episodes, "not downloaded" hides every download).
 */
object FilteredDownloadPolicy {

    /**
     * @param keepBookmarked true while bookmarked episodes are protected; they are then never deleted
     */
    fun hiddenDownloadedChapters(
        chapters: List<Chapter>,
        manga: Manga,
        excludedScanlators: Set<String>,
        downloadedChapterIds: Collection<Long>,
        keepBookmarked: Boolean,
    ): List<Chapter> {
        // Filters of an entry outside the library are reset whenever it opens, so they mean nothing
        if (!manga.favorite || manga.isLocal() || downloadedChapterIds.isEmpty()) return emptyList()
        val downloaded = downloadedChapterIds as? Set<Long> ?: downloadedChapterIds.toHashSet()
        val bookmarkedFilter = manga.bookmarkedFilter
        val fillermarkedFilter = manga.fillermarkedFilter
        return chapters.filter { chapter ->
            chapter.id in downloaded &&
                !(keepBookmarked && chapter.bookmark) &&
                (
                    !applyFilter(bookmarkedFilter) { chapter.bookmark } ||
                        !applyFilter(fillermarkedFilter) { chapter.fillermark } ||
                        (chapter.scanlator != null && chapter.scanlator in excludedScanlators)
                    )
        }
    }
}

/**
 * Leaves out the episodes whose folder name a kept episode also resolves to: deleting it would take
 * the kept episode's download (Komi-kun #113).
 */
object FilteredDownloadDeletionGuard {

    fun safeToDelete(
        toDelete: List<Chapter>,
        kept: List<Chapter>,
        dirNames: (Chapter) -> Collection<String>,
    ): List<Chapter> {
        if (toDelete.isEmpty() || kept.isEmpty()) return toDelete
        val keptDirNames = java.util.TreeSet(String.CASE_INSENSITIVE_ORDER)
        kept.forEach { keptDirNames.addAll(dirNames(it)) }
        return toDelete.filterNot { chapter -> dirNames(chapter).any { it in keptDirNames } }
    }
}
// ANK <--
