package tachiyomi.domain.manga.model

// ANK -->
/**
 * Memos an extension returned with browse or search results, until the entry is stored and first sent back to
 * the source. Bounded, so results that are never opened do not pile up.
 */
object PendingSourceMemos {

    private const val MAX_SIZE = 2000

    private val memos = object : LinkedHashMap<Pair<Long, String>, String>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<Long, String>, String>) = size > MAX_SIZE
    }

    fun put(sourceId: Long, url: String, memo: String) {
        synchronized(memos) { memos[sourceId to url] = memo }
    }

    fun take(sourceId: Long, url: String): String? = synchronized(memos) { memos.remove(sourceId to url) }
}
// ANK <--
