// ANK -->
package eu.kanade.tachiyomi.data.sync.syncyomi

import eu.kanade.tachiyomi.data.backup.models.BackupFeed
import kotlinx.serialization.protobuf.ProtoBuf
import okio.ByteString.Companion.toByteString
import tachiyomi.domain.sync.SyncKind

/**
 * Feeds as SyncYomi client-defined items (SyncYomi #382): each feed merges and is deleted on its own,
 * instead of riding the opaque item where the last uploader replaced every device's feeds.
 *
 * A feed is its source, whether it is global, and its saved search by name, the identity FeedRestorer
 * uses. The payload is the feed as a backup has it; its order stays on each device.
 */
object FeedSyncItems {
    const val KIND = SyncKind.FEED

    /** The server refuses a whole request with a longer key. */
    const val MAX_KEY_BYTES = 1024

    fun key(feed: BackupFeed): String = key(feed.global, feed.source, feed.savedSearch?.name)

    /** Matches `queueFeedDeletions*` in sync.sq. */
    fun key(global: Boolean, source: Long, savedSearchName: String?): String =
        "${if (global) 1 else 0}|$source|${savedSearchName?.let { "+$it" } ?: "-"}"

    fun isSendable(key: String) = key.toByteArray().size <= MAX_KEY_BYTES

    fun payload(protoBuf: ProtoBuf, feed: BackupFeed): ByteArray =
        protoBuf.encodeToByteArray(BackupFeed.serializer(), canonical(feed))

    /**
     * A blank filter list is stored as none and backed up as `[]`. Other clients send it blank, and the copy
     * would then look changed here, outrank another device's deletion and come back on the server.
     */
    private fun canonical(feed: BackupFeed): BackupFeed {
        val search = feed.savedSearch ?: return feed
        return if (search.filterList.isBlank()) feed.copy(savedSearch = search.copy(filterList = "[]")) else feed
    }

    /** Hashes the feed as this device encodes it, so a copy from another device compares equal. */
    fun hash(protoBuf: ProtoBuf, feed: BackupFeed): String = payload(protoBuf, feed).toByteString().sha256().hex()

    fun decode(protoBuf: ProtoBuf, item: BackupSyncItem): BackupFeed? = try {
        protoBuf.decodeFromByteArray(BackupFeed.serializer(), item.payload)
    } catch (_: IllegalArgumentException) {
        null
    }?.takeIf { key(it) == item.key }

    /**
     * The version for a record: the next one when it changed or comes back after a deletion. Versions are at
     * least the time in seconds, so a record re-created after another device deleted it outranks the
     * tombstone, whose version this device may never have seen.
     */
    fun nextVersion(previous: Long, nowSeconds: Long): Long = maxOf(previous + 1, nowSeconds)

    /** What this device knows about one of its items. */
    data class State(val version: Long, val modifiedAt: Long, val hash: String, val deleted: Boolean)

    /** One outgoing item, and the state to store for it. */
    data class Outgoing(val item: BackupSyncItem, val state: State)

    /** A received feed to apply, with the item it came in, or none when it came in the legacy field. */
    data class Incoming(val feed: BackupFeed, val item: BackupSyncItem?)

    /**
     * The received feeds worth applying. Each key once, an item over its copy in the legacy field; an item only
     * when it is newer than what this device has, so an older copy neither undoes a local edit nor brings back
     * a feed deleted here. A legacy copy has no version and never brings back a deleted feed.
     */
    fun incoming(
        protoBuf: ProtoBuf,
        items: List<BackupSyncItem>,
        legacy: List<BackupFeed>,
        states: Map<String, State>,
    ): List<Incoming> {
        val fromItems = items.filter { it.kind == KIND }
            .groupBy { it.key }
            .mapNotNull { (_, copies) -> copies.maxBy { it.version } }
        val itemKeys = fromItems.mapTo(HashSet()) { it.key }
        val accepted = fromItems
            .filter { item -> states[item.key].let { it == null || item.version > it.version } }
            .mapNotNull { item -> decode(protoBuf, item)?.let { Incoming(it, item) } }
        val fromLegacy = legacy
            .distinctBy(::key)
            .filter { feed -> key(feed) !in itemKeys && states[key(feed)]?.deleted != true }
            .map { Incoming(it, null) }
        return accepted + fromLegacy
    }

    /**
     * Whether another device's deletion at [atSeconds] removes the feed here. A feed this device created or
     * changed after it stays, and goes out again with a version above the deletion.
     */
    fun tombstoneApplies(state: State?, atSeconds: Long): Boolean =
        state == null || state.deleted || atSeconds <= 0 || state.modifiedAt <= atSeconds

    /**
     * Every live feed as an item. An unchanged feed keeps its version, so re-sending it changes nothing on
     * the server; a changed or re-created one gets the next version.
     */
    fun outgoing(
        protoBuf: ProtoBuf,
        feeds: List<BackupFeed>,
        states: Map<String, State>,
        nowSeconds: Long,
    ): List<Outgoing> = feeds
        .associateBy(::key)
        .filterKeys(::isSendable)
        .map { (key, feed) ->
            val payload = payload(protoBuf, feed)
            val hash = payload.toByteString().sha256().hex()
            val previous = states[key]
            val state = when {
                previous == null -> State(nextVersion(0, nowSeconds), nowSeconds, hash, deleted = false)
                previous.deleted || previous.hash != hash ->
                    State(nextVersion(previous.version, nowSeconds), nowSeconds, hash, deleted = false)
                else -> previous
            }
            Outgoing(
                BackupSyncItem(
                    kind = KIND,
                    key = key,
                    version = state.version,
                    modifiedAt = state.modifiedAt,
                    payload = payload,
                ),
                state,
            )
        }
}
// ANK <--
