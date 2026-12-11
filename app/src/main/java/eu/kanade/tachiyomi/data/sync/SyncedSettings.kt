package eu.kanade.tachiyomi.data.sync

import eu.kanade.domain.sync.models.SyncSettings
import eu.kanade.tachiyomi.data.backup.models.Backup
import eu.kanade.tachiyomi.data.backup.models.BackupExtensionRepos
import eu.kanade.tachiyomi.data.backup.models.BackupPreference
import eu.kanade.tachiyomi.data.backup.models.BackupSavedSearch
import eu.kanade.tachiyomi.data.backup.models.BackupSource
import eu.kanade.tachiyomi.data.backup.models.BackupSourcePreferences
import eu.kanade.tachiyomi.data.backup.models.StringSetPreferenceValue
import kotlinx.serialization.protobuf.ProtoBuf
import java.security.MessageDigest
import kotlin.io.encoding.Base64

/**
 * ANK file, adapted from TachiyomiSY b51717edc (#1732).
 *
 * A SyncYomi v2 server stores settings per key without a version, and an upload that differs always wins.
 * A device therefore uploads only what changed since it last agreed with the server, so a stale device
 * cannot overwrite a newer setting from another device.
 */
private const val ENTRY_SEPARATOR = ';'

internal const val SETTING_SOURCE = "source"
internal const val SETTING_APP = "app_pref"
internal const val SETTING_SOURCE_PREF = "source_pref"
internal const val SETTING_EXTENSION_REPO = "ext_store"
internal const val SETTING_SAVED_SEARCH = "saved_search"

internal data class SettingId(val kind: String, val key: String)

internal class SettingsItems(
    val sources: List<BackupSource> = emptyList(),
    val preferences: List<BackupPreference> = emptyList(),
    val sourcePreferences: List<BackupSourcePreferences> = emptyList(),
    val extensionRepos: List<BackupExtensionRepos> = emptyList(),
    val savedSearches: List<BackupSavedSearch> = emptyList(),
)

internal class SettingsRecord(val covers: Set<String>, val fingerprints: Map<SettingId, String>)

internal class SettingsUpload(val items: SettingsItems, val sent: Map<SettingId, String>)

internal fun SyncSettings.settingsCoverage(): Set<String> = buildSet {
    if (appSettings) add("appSettings")
    if (sourceSettings) add("sourceSettings")
    if (privateSettings) add("privateSettings")
    if (extensionRepoSettings) add("extensionRepoSettings")
    if (savedSearchesFeeds) add("savedSearches")
    if (syncPinnedSources) add("pinnedSources")
}

/** A record made while other kinds were synced counts as none, so a kind turned on later is adopted first. */
internal fun SettingsRecord?.fingerprintsFor(covers: Set<String>): Map<SettingId, String>? =
    this?.takeIf { it.covers == covers }?.fingerprints

internal fun Backup.settingsItems() = SettingsItems(
    sources = backupSources,
    preferences = backupPreferences,
    sourcePreferences = backupSourcePreferences,
    extensionRepos = backupExtensionRepo,
    savedSearches = backupSavedSearches,
)

internal fun Backup.withSettings(settings: SettingsItems) = copy(
    backupSources = settings.sources,
    backupPreferences = settings.preferences,
    backupSourcePreferences = settings.sourcePreferences,
    backupExtensionRepo = settings.extensionRepos,
    backupSavedSearches = settings.savedSearches,
)

internal fun SettingsItems.only(keep: (SettingId) -> Boolean) = SettingsItems(
    sources = sources.filter { keep(it.settingId()) },
    preferences = preferences.filter { keep(SettingId(SETTING_APP, it.key)) },
    sourcePreferences = sourcePreferences
        .map { group -> group.copy(prefs = group.prefs.filter { keep(sourcePreferenceId(group.sourceKey, it.key)) }) }
        .filter { it.prefs.isNotEmpty() },
    extensionRepos = extensionRepos.filter { keep(it.settingId()) },
    savedSearches = savedSearches.filter { keep(it.settingId()) },
)

/** The server lists a source it holds no name for with an empty one: not a name to record, restore or upload. */
internal fun SettingsItems.forServerMerge(): SettingsItems {
    val unnamed = sources.filter { it.name.isBlank() }.mapTo(mutableSetOf()) { it.settingId() }
    return only { it !in unnamed }
}

internal fun SettingsItems.fingerprints(protoBuf: ProtoBuf): Map<SettingId, String> = buildMap {
    sources.forEach { put(it.settingId(), digest(protoBuf.encodeToByteArray(BackupSource.serializer(), it))) }
    preferences.forEach { put(SettingId(SETTING_APP, it.key), it.fingerprint(protoBuf)) }
    sourcePreferences.forEach { group ->
        group.prefs.forEach { put(sourcePreferenceId(group.sourceKey, it.key), it.fingerprint(protoBuf)) }
    }
    extensionRepos.forEach {
        put(it.settingId(), digest(protoBuf.encodeToByteArray(BackupExtensionRepos.serializer(), it)))
    }
    savedSearches.forEach {
        put(it.settingId(), digest(protoBuf.encodeToByteArray(BackupSavedSearch.serializer(), it)))
    }
}

/** Without a record nothing is uploaded: the device first adopts the settings the server already holds. */
internal fun settingsUpload(local: SettingsItems, record: Map<SettingId, String>?, protoBuf: ProtoBuf): SettingsUpload {
    if (record == null) return SettingsUpload(SettingsItems(), emptyMap())
    val changed = local.fingerprints(protoBuf).filter { (id, fingerprint) -> record[id] != fingerprint }
    return SettingsUpload(local.only { it in changed }, changed)
}

/**
 * What this device and the server agree on after an applied answer. [before] is what the device held when it
 * uploaded, [after] what it holds once the answer is restored. TachiyomiSY records a setting changed in between
 * as agreed; here it is recorded as the server's value, so that local change still goes with the next sync. A full answer lists
 * every setting of the server, so one it leaves out is uploaded again.
 */
internal fun settledSettings(
    stored: SettingsRecord?,
    covers: Set<String>,
    sent: Map<SettingId, String>,
    answered: Map<SettingId, String>,
    before: Map<SettingId, String>,
    after: Map<SettingId, String>,
    answerIsFull: Boolean,
): SettingsRecord {
    val held = answered.mapNotNull { (id, fingerprint) ->
        val now = after[id]
        val agreed = when {
            // Restored, or already held
            now == fingerprint || before[id] == fingerprint -> fingerprint
            // The restore left the value as it was (a setting this device keeps): agree on it, no upload loop
            now == before[id] -> now
            // Changed again while the answer was restored: recorded as the server's, so the change is sent next
            else -> fingerprint
        }
        agreed?.let { id to it }
    }
    val settled = stored.fingerprintsFor(covers).orEmpty() + sent + held
    return SettingsRecord(covers, if (answerIsFull) settled.filterKeys { it in answered } else settled)
}

internal fun Map<SettingId, String>.encodeSettingEntries(): Set<String> = mapTo(mutableSetOf()) { (id, fingerprint) ->
    listOf(id.kind, fingerprint, id.key).joinToString("$ENTRY_SEPARATOR")
}

internal fun decodeSettingEntries(entries: Set<String>): Map<SettingId, String> = entries.mapNotNull { entry ->
    val parts = entry.split(ENTRY_SEPARATOR, limit = 3)
    if (parts.size != 3) return@mapNotNull null
    SettingId(parts[0], parts[2]) to parts[1]
}.toMap()

private fun sourcePreferenceId(sourceKey: String, key: String) = SettingId(SETTING_SOURCE_PREF, "$sourceKey/$key")

private fun BackupSource.settingId() = SettingId(SETTING_SOURCE, sourceId.toString())

private fun BackupExtensionRepos.settingId() = SettingId(SETTING_EXTENSION_REPO, baseUrl)

/** The database keeps a saved search unique by source and name, and the restore replaces it by the same pair. */
private fun BackupSavedSearch.settingId() = SettingId(SETTING_SAVED_SEARCH, "$name|$source")

/** A string set has no order, and the same set read twice may be listed in a different one. */
private fun BackupPreference.fingerprint(protoBuf: ProtoBuf): String {
    val ordered = if (value is StringSetPreferenceValue) copy(value = StringSetPreferenceValue(value.value.toSortedSet())) else this
    return digest(protoBuf.encodeToByteArray(BackupPreference.serializer(), ordered))
}

private fun digest(payload: ByteArray): String = Base64.encode(MessageDigest.getInstance("SHA-256").digest(payload))
