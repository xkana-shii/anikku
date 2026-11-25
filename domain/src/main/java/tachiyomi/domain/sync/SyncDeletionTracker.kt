// ANK -->
package tachiyomi.domain.sync

/**
 * Whether local deletions have to be queued for the SyncYomi v2 server. Repositories queue them in the
 * same transaction as the deletion, so a deletion that fails never reaches the server and one that
 * succeeds is never forgotten.
 */
fun interface SyncDeletionTracker {
    fun isTracking(): Boolean

    companion object {
        val NONE = SyncDeletionTracker { false }
    }
}
// ANK <--
