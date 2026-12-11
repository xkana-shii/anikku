// ANK -->
package eu.kanade.tachiyomi.data.sync

import eu.kanade.domain.category.CategoryIdPreferenceKeys
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.sync.models.SyncSettings
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupCategory
import eu.kanade.tachiyomi.data.backup.models.BackupManga
import eu.kanade.tachiyomi.data.backup.models.BackupPreference
import eu.kanade.tachiyomi.data.backup.models.BackupSourcePreferences
import eu.kanade.tachiyomi.data.sync.syncyomi.BackupDeletedItem
import tachiyomi.core.common.preference.Preference
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.sync.SyncKind

/*
 * Decisions of a sync run that do not need the database, kept apart so they can be tested.
 * Adapted from Komi-kun's SyncDelta.kt and SyncDeletions.kt (Komi-kun #1, #42-#63, #97, #106-#110), which
 * port TachiyomiSY #1648, #1658, #1679 and #1685.
 */

private const val EPISODE_KEY_SEPARATOR = '\u001f'
private const val CATEGORY_UID_PREFIX = "uid:"
private const val CATEGORY_NAME_PREFIX = "name:"

/** The server's key of an entry: `<source>|<url>`. */
fun animeSyncKey(source: Long, url: String): String = "$source|$url"

/** The server's key of an episode or history entry: `<source>|<anime url>` + 0x1f + `<episode url>`. */
fun episodeSyncKey(source: Long, animeUrl: String, episodeUrl: String): String =
    "${animeSyncKey(source, animeUrl)}$EPISODE_KEY_SEPARATOR$episodeUrl"

/**
 * Keeps only entries changed at or after [since] (epoch seconds) and, of those, only the changed episodes.
 * A history entry counts as a change of its entry. The server reads an entry without episodes as "nothing
 * to say about episodes", never as "no episodes". Mutates the given entries, which are only uploaded.
 */
internal fun changedSince(entries: List<BackupManga>, since: Long): List<BackupManga> {
    val sinceMillis = since * 1000
    return entries
        .filter { entry ->
            entry.lastModifiedAt >= since ||
                (entry.favoriteModifiedAt ?: 0L) >= since ||
                entry.episodes.any { it.lastModifiedAt >= since } ||
                entry.history.any { it.lastRead >= sinceMillis }
        }
        .onEach { entry -> entry.episodes = entry.episodes.filter { it.lastModifiedAt >= since } }
}

/**
 * Drops history rows a local removal reset (`last_seen = 0`) from a v2 upload. The removal travels as an
 * explicit tombstone; a 0 row would lose the server's newest-read merge and come straight back.
 */
internal fun dropRemovedHistory(entries: List<BackupManga>) {
    entries.forEach { entry ->
        if (entry.history.any { it.lastRead <= 0L }) entry.history = entry.history.filter { it.lastRead > 0L }
    }
}

/**
 * Categories for a v2 delta restore: the server only sends categories that changed, so an empty list keeps
 * the local ones. Remote categories replace local ones with the same uid or name, new ones are added, and
 * one category per name is kept so devices that created it independently do not end up with two.
 */
internal fun mergeSyncCategories(local: List<BackupCategory>, remote: List<BackupCategory>): List<BackupCategory> {
    if (remote.isEmpty()) return local
    fun BackupCategory.nameKey() = name.trim().lowercase()
    val remoteByUid = remote.filter { it.uid != 0L }.associateBy { it.uid }
    val remoteByName = remote.associateBy { it.nameKey() }
    val updated = local.map { category ->
        (if (category.uid != 0L) remoteByUid[category.uid] else null) ?: remoteByName[category.nameKey()] ?: category
    }
    val uids = updated.mapTo(HashSet()) { it.uid }
    val names = updated.mapTo(HashSet()) { it.nameKey() }
    val added = remote.filter { (it.uid == 0L || it.uid !in uids) && it.nameKey() !in names }
    return (updated + added).distinctBy { it.nameKey() }.sortedBy { it.order }
}

/**
 * Local categories a complete remote list no longer names, matched by uid or name. Only a full v2 response
 * is complete, and only a category this run uploaded can have been deleted by the server: one created after
 * the upload was built was never sent. An empty remote list deletes nothing.
 */
internal fun categoriesMissingFromRemote(
    local: List<BackupCategory>,
    remote: List<BackupCategory>,
    uploaded: List<BackupCategory>,
): List<BackupCategory> {
    if (remote.isEmpty()) return emptyList()
    val remoteUids = remote.mapTo(HashSet()) { it.uid }
    val remoteNames = remote.mapTo(HashSet()) { it.name }
    val uploadedUids = uploaded.mapTo(HashSet()) { it.uid }
    val uploadedNames = uploaded.mapTo(HashSet()) { it.name }
    return local.filter {
        it.uid !in remoteUids && it.name !in remoteNames && (it.uid in uploadedUids || it.name in uploadedNames)
    }
}

/**
 * A force push replaces whole entries on the server, so for sections the user does not sync the server's
 * values are copied into the upload instead of blanking them (Komi-kun #49, #53, #63).
 */
internal fun preserveForcePushSections(local: List<BackupManga>, remote: List<BackupManga>, settings: SyncSettings) {
    val remoteByKey = remote.associateBy { it.source to it.url }
    local.forEach { entry ->
        val server = remoteByKey[entry.source to entry.url] ?: return@forEach
        if (!settings.history) entry.history = server.history
        if (!settings.tracking) entry.tracking = server.tracking
        if (!settings.categories) entry.categories = server.categories
        if (!settings.customInfo) {
            entry.customTitle = server.customTitle
            entry.customArtist = server.customArtist
            entry.customAuthor = server.customAuthor
            entry.customThumbnailUrl = server.customThumbnailUrl
            entry.customDescription = server.customDescription
            entry.customGenre = server.customGenre
            entry.customStatus = server.customStatus
        }
    }
}

/**
 * Raises the upload's versions above every peer's. Only the upload changes here; the database is raised
 * once the server accepted it, so an interrupted run leaves nothing behind for an ordinary sync.
 */
internal fun applyForcePushVersions(backup: Backup, version: Long, modifiedAt: Long, favoriteAt: Long, bumpCategories: Boolean) {
    backup.backupManga.forEach { entry ->
        entry.version = maxOf(entry.version, version)
        entry.lastModifiedAt = maxOf(entry.lastModifiedAt, modifiedAt)
        // A season never in the library has no favorite time, and must not look as if it had been
        if (entry.favorite || entry.favoriteModifiedAt != null) {
            entry.favoriteModifiedAt = maxOf(entry.favoriteModifiedAt ?: 0L, favoriteAt)
        }
        entry.episodes.forEach { episode ->
            episode.version = maxOf(episode.version, version)
            episode.lastModifiedAt = maxOf(episode.lastModifiedAt, modifiedAt)
        }
    }
    if (bumpCategories) {
        backup.backupCategories.forEach { category ->
            category.version = maxOf(category.version, version)
            category.lastModifiedAt = maxOf(category.lastModifiedAt, modifiedAt)
        }
    }
}

/** Removes the sections the user does not sync from what a sync restores. */
internal fun withoutDisabledSections(entries: List<BackupManga>, settings: SyncSettings): List<BackupManga> {
    entries.forEach { entry ->
        if (!settings.episodes) entry.episodes = emptyList()
        if (!settings.history) entry.history = emptyList()
        if (!settings.tracking) entry.tracking = emptyList()
        if (!settings.customInfo) {
            entry.customTitle = null
            entry.customArtist = null
            entry.customAuthor = null
            entry.customThumbnailUrl = null
            entry.customDescription = null
            entry.customGenre = null
            entry.customStatus = 0
            entry.customInfoIncluded = false
        }
    }
    return entries
}

/**
 * Preferences that never travel in a sync: device hardware and layout, network limits, local category ids,
 * credentials and the sync configuration itself (Komi-kun #97). Manual backups keep them.
 */
private val NON_SYNCABLE_PREFERENCE_KEYS = setOf(
    "categorized_display",
    "pref_filter_upcoming_included_categories",
    "pref_filter_upcoming_excluded_categories",
    "pref_filter_updates_included_categories",
    "pref_filter_updates_excluded_categories",
    "discord_rpc_incognito_categories",
    "use_biometric_lock",
    "lock_app_after",
    "secure_screen_v2",
    "tablet_ui_mode",
    "pref_library_columns_portrait_key",
    "pref_library_columns_landscape_key",
    "pref_download_only_over_wifi_key",
    "library_update_restriction",
    "sync_service",
    "sync_interval",
    "connection_sync_client_host",
    "connection_sync_client_api_key",
    "sync_etag",
    // ANK: whether this device takes the pins from others is its own choice (Komi-kun b647291717)
    "sync_pinned_sources",
)

/**
 * Player settings that depend on the device's hardware, installed apps or files: decoding and rendering,
 * the external player, brightness and volume, mpv configuration and scripts, fonts and storage locations.
 */
private val NON_SYNCABLE_PREFERENCE_PREFIXES = listOf(
    "connection_webdav_",
    "pref_connections_password_",
    "pref_try_hwdec",
    "pref_gpu_next",
    "use_yuv420p",
    "deband_",
    "external_player_preference",
    "player_brightness_value",
    "player_volume_value",
    "pref_mpv_conf",
    "pref_mpv_input",
    "mpv_scripts",
    "pref_subtitle_font",
    "pref_subtitle_system_fonts",
    "storage_dir",
    "pref_enable_cast",
)

/** Source settings without private keys, where extensions keep logins and tokens; both ways, so a copy left on a server is never restored. */
internal fun filterSyncableSourcePreferences(preferences: List<BackupSourcePreferences>): List<BackupSourcePreferences> =
    preferences.map { group -> group.copy(prefs = group.prefs.filterNot { Preference.isPrivate(it.key) }) }
        .filter { it.prefs.isNotEmpty() }

internal fun filterSyncableAppPreferences(preferences: List<BackupPreference>, syncPinnedSources: Boolean): List<BackupPreference> =
    preferences.filterNot { pref ->
        // Private keys hold credentials: tracker tokens and passwords, webhook URLs and sync headers
        Preference.isPrivate(pref.key) ||
            pref.key in NON_SYNCABLE_PREFERENCE_KEYS ||
            NON_SYNCABLE_PREFERENCE_PREFIXES.any { pref.key.startsWith(it) } ||
            pref.key in CategoryIdPreferenceKeys.all ||
            // Kept device-local as before, though source ids would be stable
            pref.key == LibraryPreferences.UPDATE_SOURCES_EXCLUDE_PREF_KEY ||
            (!syncPinnedSources && pref.key == SourcePreferences.PINNED_SOURCES_PREF_KEY)
    }

/**
 * Whether an entry a sync answer lists without categories is in none: only on a SyncYomi v2 server that keeps the
 * fields an upload leaves out, so an entry last uploaded by a device that does not sync categories keeps them
 * (TachiyomiSY c66aa2299).
 */
internal fun answerListsEveryCategory(protocolV2: Boolean, syncsCategories: Boolean, serverFeatures: Set<String>): Boolean =
    protocolV2 && syncsCategories && "keeps-unstated-lists" in serverFeatures

/**
 * Entries a merged entry needs as members: those its references in [entries] name, and those a merged entry already
 * here still waits for. A member is usually outside the library, so without this a sync never delivered it.
 */
internal fun mergeMemberKeys(entries: List<BackupManga>, waiting: List<Pair<Long, String>>): Set<Pair<Long, String>> =
    buildSet {
        entries.forEach { entry ->
            entry.mergedMangaReferences.forEach { ref ->
                if (ref.mangaSourceId != entry.source || ref.mangaUrl != entry.url) add(ref.mangaSourceId to ref.mangaUrl)
            }
        }
        addAll(waiting)
    }

/** The deletions a response carries, split by what this client applies. */
internal class DeletionPlan(
    val anime: List<AnimeTombstone>,
    val episodes: List<EpisodeTombstone>,
    val history: List<HistoryTombstone>,
    val categoryUids: List<Long>,
    val categoryNames: List<String>,
    val savedSearches: List<Pair<String, Long>>,
    val skippedKinds: Set<String>,
    /** Keys of feed items (SyncYomi #382). */
    // Feed keys, with when each was deleted in seconds (0 when unknown)
    val feeds: Map<String, Long> = emptyMap(),
    val trackers: List<TrackTombstone> = emptyList(),
)

internal data class AnimeTombstone(val source: Long, val url: String, val atSeconds: Long)

internal data class EpisodeTombstone(val source: Long, val animeUrl: String, val episodeUrl: String)

/** A tracker another device unlinked. It applies whatever its time (SyncYomi #440). */
internal data class TrackTombstone(val source: Long, val url: String, val trackerId: Long)

internal fun trackKeyOf(key: String): TrackTombstone? {
    val separator = key.lastIndexOf(EPISODE_KEY_SEPARATOR)
    if (separator < 0) return null
    val (source, url) = animeKeyOf(key.substring(0, separator)) ?: return null
    return TrackTombstone(source, url, key.substring(separator + 1).toLongOrNull() ?: return null)
}

/** [atSeconds] is when the removal happened, 0 when the server recorded no time. */
internal data class HistoryTombstone(val episode: EpisodeTombstone, val atSeconds: Long)

internal fun animeKeyOf(key: String): Pair<Long, String>? {
    val separator = key.indexOf('|')
    if (separator <= 0 || separator == key.lastIndex) return null
    val source = key.substring(0, separator).toLongOrNull() ?: return null
    return source to key.substring(separator + 1)
}

internal fun episodeKeyOf(key: String): EpisodeTombstone? {
    val separator = key.indexOf(EPISODE_KEY_SEPARATOR)
    if (separator < 0 || separator == key.lastIndex) return null
    val (source, animeUrl) = animeKeyOf(key.substring(0, separator)) ?: return null
    return EpisodeTombstone(source, animeUrl, key.substring(separator + 1))
}

internal fun deletionPlan(deletions: List<BackupDeletedItem>): DeletionPlan {
    val anime = mutableListOf<AnimeTombstone>()
    val episodes = mutableListOf<EpisodeTombstone>()
    val history = mutableListOf<HistoryTombstone>()
    val uids = mutableListOf<Long>()
    val names = mutableListOf<String>()
    val savedSearches = mutableListOf<Pair<String, Long>>()
    val skipped = mutableSetOf<String>()
    val feeds = mutableMapOf<String, Long>()
    val trackers = mutableListOf<TrackTombstone>()
    deletions.forEach { item ->
        when (item.kind) {
            SyncKind.ANIME -> animeKeyOf(item.key)?.let { anime += AnimeTombstone(it.first, it.second, item.at) }
            SyncKind.EPISODE -> episodeKeyOf(item.key)?.let(episodes::add)
            SyncKind.HISTORY -> episodeKeyOf(item.key)?.let { history += HistoryTombstone(it, item.at) }
            SyncKind.CATEGORY -> when {
                item.key.startsWith(CATEGORY_UID_PREFIX) ->
                    item.key.removePrefix(CATEGORY_UID_PREFIX).toLongOrNull()?.let(uids::add)
                item.key.startsWith(CATEGORY_NAME_PREFIX) ->
                    item.key.removePrefix(CATEGORY_NAME_PREFIX).takeIf { it.isNotEmpty() }?.let(names::add)
            }
            SyncKind.SAVED_SEARCH -> {
                val separator = item.key.lastIndexOf('|')
                val source = item.key.substring(separator + 1).toLongOrNull()
                if (separator > 0 && source != null) savedSearches += item.key.substring(0, separator) to source
            }
            SyncKind.TRACKING -> trackKeyOf(item.key)?.let(trackers::add)
            SyncKind.FEED -> feeds[item.key] = maxOf(item.at, feeds[item.key] ?: 0)
            // Settings sections are never deleted on the server's word
            else -> skipped += item.kind
        }
    }
    return DeletionPlan(anime, episodes, history, uids, names, savedSearches, skipped, feeds, trackers)
}

/**
 * Whether a history tombstone removes a local read. The server drops an entry whose read is at or before
 * the action time, compared in whole seconds (SyncYomi #340), so a read in a later second survives.
 * A tombstone without a time removes the entry.
 */
internal fun historyTombstoneApplies(atSeconds: Long, localReadAtMillis: Long): Boolean =
    atSeconds <= 0L || localReadAtMillis / 1000 <= atSeconds

/**
 * Whether an anime tombstone may delete the local entry: never one in the library whose favorite time is
 * newer than the deletion, which another device cannot have known about.
 */
internal fun animeTombstoneApplies(favorite: Boolean, favoriteModifiedAt: Long?, atSeconds: Long): Boolean =
    !favorite || (atSeconds > 0L && (favoriteModifiedAt ?: 0L) <= atSeconds)

/**
 * Whether a failed force push will never succeed by retrying, so its resume marker can go: client errors
 * except timeouts (408) and rate limits (429). Server errors may have committed.
 */
internal fun isPermanentForcePushFailure(status: Int?, permanent: Boolean): Boolean =
    permanent || (status != null && status in 400..499 && status != 408 && status != 429)
// ANK <--
