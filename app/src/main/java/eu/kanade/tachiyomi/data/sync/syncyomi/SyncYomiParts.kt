// ANK -->
package eu.kanade.tachiyomi.data.sync.syncyomi

import kotlinx.serialization.Serializable
import java.util.zip.CRC32

/**
 * Full sync in parts (SyncYomi 1.8.1, #368, `docs/sync-protocol-v2.md`), run as in TachiyomiSY #1706: each part
 * is built, sent, decoded and restored on its own, and a checkpoint after every part lets an interrupted run
 * resume. Every part carries the complete category list; settings travel in part 0 only.
 */
object SyncYomiParts {
    const val MAX_PARTS = 1024

    /** The server sizes parts by chapters (episodes). */
    const val EPISODES_PER_PART = 10_000

    /** Also bound entries, so a part of entries without episodes stays small. */
    const val ENTRIES_PER_PART = 400

    /** A run older than this starts again: other devices may have changed too much since. */
    const val MAX_RUN_AGE_SECONDS = 24 * 60 * 60L

    /** The server's manga key, `<source>|<url>`, the same one the deletions use. */
    fun key(source: Long, url: String) = "$source|$url"

    /** `crc32(key) % count`, IEEE polynomial over the key's UTF-8 bytes, as the server computes it. */
    fun partOf(source: Long, url: String, count: Int): Int {
        val crc = CRC32().apply { update(key(source, url).toByteArray(Charsets.UTF_8)) }.value
        return (crc % count).toInt()
    }

    fun count(suggested: Int, entries: Int, episodes: Long): Int {
        val byEpisodes = (episodes + EPISODES_PER_PART - 1) / EPISODES_PER_PART
        val byEntries = (entries + ENTRIES_PER_PART - 1L) / ENTRIES_PER_PART
        return maxOf(suggested.toLong(), byEpisodes, byEntries, 1L).coerceAtMost(MAX_PARTS.toLong()).toInt()
    }
}

/**
 * A full sync in parts that has not finished. [cursor] is the cursor held before the run, sent with every part;
 * [startedAt] (epoch seconds) becomes the delta start once the run completes, so changes made while it ran are
 * sent again by the next delta.
 */
@Serializable
data class FullSyncRun(
    val identity: String,
    val cursor: Long,
    val count: Int,
    val startedAt: Long,
    val nextPart: Int = 0,
    val smallestCursor: Long? = null,
    val fullRequested: Boolean = false,
) {
    val isFinished: Boolean get() = nextPart >= count

    fun canResume(identity: String, cursor: Long, nowSeconds: Long): Boolean =
        this.identity == identity &&
            this.cursor == cursor &&
            nowSeconds - startedAt in 0..SyncYomiParts.MAX_RUN_AGE_SECONDS &&
            count in 1..SyncYomiParts.MAX_PARTS &&
            nextPart in 0..count &&
            (nextPart == 0 || smallestCursor != null)

    /** The run after part [nextPart] was answered and applied; the smallest cursor of a run is kept. */
    fun after(answerCursor: Long, answerFullRequested: Boolean) = copy(
        nextPart = nextPart + 1,
        smallestCursor = minOf(smallestCursor ?: answerCursor, answerCursor),
        fullRequested = fullRequested || answerFullRequested,
    )

    /** HTTP 413: twice as many parts, from the start. Parts already sent are idempotent on the server. */
    fun splitFiner(): FullSyncRun? = if (count >= SyncYomiParts.MAX_PARTS) {
        null
    } else {
        copy(
            count = (count * 2).coerceAtMost(SyncYomiParts.MAX_PARTS),
            nextPart = 0,
            smallestCursor = null,
            fullRequested = false,
        )
    }
}
// ANK <--
