package eu.kanade.tachiyomi.data.download

import tachiyomi.domain.chapter.model.Chapter
import java.util.TreeSet

// ANK -->
/**
 * The decision half of the orphaned-download cleanup (Komi-kun #91), free of Android and UniFile
 * types so it can be tested on the JVM.
 */
object OrphanedDownloads {

    /**
     * Every file or folder name the given episodes can resolve to on disk, compared ignoring case like
     * the storage they live on: a removed episode's files are only orphaned when no survivor reaches
     * the same name.
     */
    fun reachableFileNames(
        chapters: List<Chapter>,
        namesOf: (name: String, scanlator: String?) -> List<String>,
    ): Set<String> {
        val names = TreeSet(String.CASE_INSENSITIVE_ORDER)
        chapters.forEach { names += namesOf(it.name, it.scanlator) }
        return names
    }

    /** Whether [fileName] is reachable by no surviving episode. An unreadable name is never deleted. */
    fun isOrphaned(fileName: String?, reachable: Set<String>): Boolean {
        return fileName != null && fileName !in reachable
    }

    /** The entries of [items] no surviving episode reaches any more. */
    fun <T> orphaned(items: List<T>, nameOf: (T) -> String?, reachable: Set<String>): List<T> {
        return items.filter { isOrphaned(nameOf(it), reachable) }
    }

    fun shouldRun(enabled: Boolean, removedChapters: List<Chapter>): Boolean {
        return enabled && removedChapters.isNotEmpty()
    }

    /**
     * The removed episodes whose files may go: a bookmarked one keeps its file while bookmarked
     * episodes are protected, as for every other deletion.
     */
    fun removableChapters(removedChapters: List<Chapter>, removeBookmarkedChapters: Boolean): List<Chapter> {
        return if (removeBookmarkedChapters) removedChapters else removedChapters.filterNot { it.bookmark }
    }
}
// ANK <--
