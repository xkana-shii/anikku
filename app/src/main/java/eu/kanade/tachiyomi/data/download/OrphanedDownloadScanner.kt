package eu.kanade.tachiyomi.data.download

import com.hippo.unifile.UniFile
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.source.Source
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.chapter.repository.ChapterRepository
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.storage.service.StorageManager
import java.util.TreeMap

// ANK -->
/**
 * Finds downloaded files no episode can reach any more, for the review screen (Komi-kun #91, #93).
 *
 * An entry under an entry's folder is kept when its name is one [DownloadProvider.getValidChapterDirNames]
 * gives for any episode of any entry resolving to that folder. Nothing is deleted without [delete].
 */
@Inject
@SingleIn(AppScope::class)
class OrphanedDownloadScanner(
    private val provider: DownloadProvider,
    private val storageManager: StorageManager,
    private val sourceManager: SourceManager,
    private val mangaRepository: MangaRepository,
    private val chapterRepository: ChapterRepository,
    private val downloadCache: DownloadCache,
) {

    enum class Kind {
        /** One episode's folder. */
        EPISODE,

        /** A whole entry folder that maps to no entry of its source. */
        ENTRY,

        /** A whole source folder that maps to no installed source. */
        SOURCE,
    }

    /** @param relativePath its path under the downloads folder, also its identity in the UI */
    data class OrphanedDownload(
        val relativePath: String,
        val sizeBytes: Long,
        val kind: Kind,
        val file: UniFile,
    )

    private class SourceFolder(val dir: UniFile, val name: String, val entryDirs: List<UniFile>)

    /**
     * Walks the downloads folder. A folder that cannot be read throws instead of looking empty, which
     * would hide everything behind a revoked grant or a removed card.
     */
    suspend fun scan(onProgress: (scanned: Int, total: Int) -> Unit = { _, _ -> }): List<OrphanedDownload> =
        withContext(Dispatchers.IO) {
            val root = downloadsRoot()
            // Several sources can share a folder name, and the storage ignores case
            val sourcesByDirName = TreeMap<String, MutableList<Source>>(String.CASE_INSENSITIVE_ORDER).apply {
                sourceManager.getOnlineSources().forEach { source ->
                    getOrPut(provider.getSourceDirName(source)) { mutableListOf() } += source
                }
            }

            val sourceFolders = (root.listFiles() ?: throw downloadsUnavailable())
                .filter { it.isDirectory && it.name != null }
                .map { dir ->
                    val entryDirs = dir.listFiles().orEmpty()
                        .filter { it.isDirectory && it.name?.endsWith(Downloader.TMP_DIR_SUFFIX) == false }
                    SourceFolder(dir, dir.name!!, entryDirs)
                }

            val total = sourceFolders.sumOf { if (it.name !in sourcesByDirName) 1 else it.entryDirs.size }
            var scanned = 0
            onProgress(scanned, total)

            val orphans = mutableListOf<OrphanedDownload>()
            for (folder in sourceFolders) {
                ensureActive()
                if (folder.name !in sourcesByDirName) {
                    // Only listed for review: an uninstalled source still owns these
                    orphans += folder.dir.toOrphan(folder.name, Kind.SOURCE)
                    onProgress(++scanned, total)
                    continue
                }

                val entriesByDirName = entriesByDirName(sourcesByDirName.getValue(folder.name))
                for (entryDir in folder.entryDirs) {
                    ensureActive()
                    val entryDirName = entryDir.name
                    if (entryDirName != null) {
                        val relativePath = "${folder.name}/$entryDirName"
                        val entries = entriesByDirName[entryDirName]
                        if (entries.isNullOrEmpty()) {
                            orphans += entryDir.toOrphan(relativePath, Kind.ENTRY)
                        } else {
                            val reachable = OrphanedDownloads.reachableFileNames(
                                entries.flatMap { chapterRepository.getChapterByMangaId(it.id) },
                                provider::getValidChapterDirNames,
                            )
                            // A temporary name is a download in progress; hidden files and unreadable names are kept
                            val children = entryDir.listFiles().orEmpty().mapNotNull { child ->
                                child.name?.takeUnless { it.endsWith(Downloader.TMP_DIR_SUFFIX) || it.startsWith(".") }?.let { child to it }
                            }
                            OrphanedDownloads.orphaned(children, { it.second }, reachable).forEach { (child, name) ->
                                orphans += child.toOrphan("$relativePath/$name", Kind.EPISODE)
                            }
                        }
                    }
                    onProgress(++scanned, total)
                }
            }
            orphans
        }

    /**
     * Deletes [items] and the entry and source folders that become empty. The download index is
     * rebuilt at the end even when cancelled, since some files are gone by then.
     *
     * @return the paths that were deleted
     */
    suspend fun delete(items: List<OrphanedDownload>): Set<String> = withContext(Dispatchers.IO) {
        val root = downloadsRoot()
        val rootUri = root.uri.toString()
        val deleted = mutableSetOf<String>()
        try {
            items.forEach { item ->
                ensureActive()
                if (item.file.uri.toString() == rootUri || !item.file.isUnder(rootUri)) {
                    logcat(LogPriority.ERROR) { "Refusing to delete ${item.file.uri} outside the downloads folder" }
                    return@forEach
                }
                val parent = item.file.parentFile
                if (item.file.delete()) {
                    deleted += item.relativePath
                    pruneEmptyDirectories(parent, rootUri)
                }
            }
        } finally {
            withContext(NonCancellable) { downloadCache.invalidateCache() }
        }
        deleted
    }

    // By parents, not by prefix: a storage access framework child is not a prefix of its tree's uri
    private fun UniFile.isUnder(rootUri: String): Boolean {
        var current: UniFile? = this
        while (current != null) {
            if (current.uri.toString() == rootUri) return true
            current = current.parentFile
        }
        return false
    }

    private fun pruneEmptyDirectories(start: UniFile?, rootUri: String) {
        var dir = start
        while (dir != null) {
            if (dir.uri.toString() == rootUri || !dir.isUnder(rootUri)) return
            if (!dir.isDirectory || dir.listFiles().orEmpty().isNotEmpty()) return
            dir.delete()
            dir = dir.parentFile
        }
    }

    private suspend fun entriesByDirName(sources: List<Source>): Map<String, List<Manga>> {
        val byDirName = TreeMap<String, MutableList<Manga>>(String.CASE_INSENSITIVE_ORDER)
        sources.forEach { source ->
            mangaRepository.getMangaBySourceId(source.id).forEach { entry ->
                byDirName.getOrPut(provider.getMangaDirName(entry.ogTitle)) { mutableListOf() } += entry
            }
        }
        return byDirName
    }

    private fun downloadsRoot(): UniFile = storageManager.getDownloadsDirectory() ?: throw downloadsUnavailable()

    private fun downloadsUnavailable() = IllegalStateException("Downloads directory unavailable")

    private suspend fun UniFile.toOrphan(relativePath: String, kind: Kind) =
        OrphanedDownload(relativePath, measure(), kind, this)

    private suspend fun UniFile.measure(): Long {
        currentCoroutineContext().ensureActive()
        if (!isDirectory) return length()
        return listFiles().orEmpty().sumOf { it.measure() }
    }
}
// ANK <--
