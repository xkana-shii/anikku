// ANK -->
package eu.kanade.tachiyomi.data.sync.syncyomi

import java.util.zip.CRC32

/**
 * Full sync in parts (SyncYomi 1.8.1, #368, `docs/sync-protocol-v2.md`). A full library is sent as
 * independent requests, each holding the entries of one bucket, so neither side holds a whole library in a
 * single request. Every part carries the complete category list; settings travel in part 0 only.
 */
object SyncYomiParts {
    /** The server's bounds for `X-Sync-Part`. */
    const val MAX_PARTS = 1024

    /** The server suggests one part per 10,000 chapters; this keeps one request well under its body limit. */
    const val MAX_ENTRIES_PER_PART = 400

    /** The server's manga key, `<source>|<url>`, the same one the deletions use. */
    fun key(source: Long, url: String) = "$source|$url"

    /** `crc32(key) % count`, IEEE polynomial over the key's UTF-8 bytes, as the server computes it. */
    fun partOf(key: String, count: Int): Int {
        val crc = CRC32().apply { update(key.toByteArray(Charsets.UTF_8)) }.value
        return (crc % count).toInt()
    }

    /**
     * The part count for a library: the server's suggestion, raised so no part grows past
     * [MAX_ENTRIES_PER_PART] entries (episodes travel inside entries, so entries bound the body).
     */
    fun count(suggested: Int, entries: Int): Int {
        val bySize = (entries + MAX_ENTRIES_PER_PART - 1) / MAX_ENTRIES_PER_PART
        return maxOf(suggested, bySize, 1).coerceAtMost(MAX_PARTS)
    }

    /** The upload of part [index]: its entries and the categories, plus the settings in part 0. */
    fun split(full: SyncYomiBackup, index: Int, count: Int): SyncYomiBackup {
        val entries = full.backupManga.filter { partOf(key(it.source, it.url), count) == index }
        return if (index == 0) {
            full.copy(backupManga = entries)
        } else {
            SyncYomiBackup(backupManga = entries, backupCategories = full.backupCategories, library = full.library)
        }
    }

    /**
     * Joins the answers of a run into one response. Entries never repeat across parts; categories ride
     * every part, so the last answer's list wins, and settings only come in part 0.
     */
    fun combine(answers: List<SyncYomiBackup>): SyncYomiBackup {
        if (answers.size == 1) return answers.single()
        val first = answers.first()
        return first.copy(
            backupManga = answers.flatMap { it.backupManga },
            backupCategories = answers.last().backupCategories,
            deletions = answers.flatMap { it.deletions }.distinctBy { it.kind to it.key },
            library = answers.firstNotNullOfOrNull { it.library },
        )
    }
}
// ANK <--
