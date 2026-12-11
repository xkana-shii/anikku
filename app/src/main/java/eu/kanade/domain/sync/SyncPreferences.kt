package eu.kanade.domain.sync

import eu.kanade.domain.sync.models.SyncSettings
import eu.kanade.tachiyomi.data.sync.SettingsRecord
import eu.kanade.tachiyomi.data.sync.SyncManager
import eu.kanade.tachiyomi.data.sync.decodeSettingEntries
import eu.kanade.tachiyomi.data.sync.encodeSettingEntries
import eu.kanade.tachiyomi.data.sync.fingerprintsFor
import eu.kanade.tachiyomi.data.sync.models.SyncTriggerOptions
import eu.kanade.tachiyomi.data.sync.settingsCoverage
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import java.security.MessageDigest
import java.util.UUID

class SyncPreferences(
    private val preferenceStore: PreferenceStore,
) {
    fun clientHost() = preferenceStore.getString("connection_sync_client_host", "https://sync.tachiyomi.org")
    fun clientAPIKey() = preferenceStore.getString("connection_sync_client_api_key", "")
    // ANK -->
    // Headers for a proxy in front of the server (TachiyomiSY #1711); private, so never in a backup
    fun clientExtraHeadersEnabled() = preferenceStore.getBoolean(
        Preference.privateKey("sync_client_extra_headers_enabled"),
        false,
    )
    fun clientExtraHeaders() = preferenceStore.getString(Preference.privateKey("sync_client_extra_headers"), "")
    // ANK <--
    // ANK: the sync service of the last successful sync, so timestamp tombstones never cross services
    fun lastSyncedService() = preferenceStore.getInt(Preference.appStateKey("last_synced_service"), -1)
    fun lastSyncTimestamp() = preferenceStore.getLong(Preference.appStateKey("last_sync_timestamp"), 0L)

    fun lastSyncEtag() = preferenceStore.getString("sync_etag", "")

    fun syncInterval() = preferenceStore.getInt("sync_interval", 0)
    fun syncService() = preferenceStore.getInt("sync_service", 0)

    // KMK -->
    fun webDavUrl() = preferenceStore.getString("connection_webdav_url", "")
    fun webDavUsername() = preferenceStore.getString("connection_webdav_username", "")
    fun webDavPassword() = preferenceStore.getString("connection_webdav_password", "")
    fun webDavFolder() = preferenceStore.getString("connection_webdav_folder", "anikku")
    // KMK <--

    fun googleDriveAccessToken() = preferenceStore.getString(
        Preference.appStateKey("connection_google_drive_access_token"),
        "",
    )

    fun googleDriveRefreshToken() = preferenceStore.getString(
        Preference.appStateKey("connection_google_drive_refresh_token"),
        "",
    )

    fun uniqueDeviceID(): String {
        val uniqueIDPreference = preferenceStore.getString(Preference.appStateKey("unique_device_id"), "")

        // Retrieve the current value of the preference
        var uniqueID = uniqueIDPreference.get()
        if (uniqueID.isBlank()) {
            uniqueID = UUID.randomUUID().toString()
            uniqueIDPreference.set(uniqueID)
        }

        return uniqueID
    }

    fun isSyncEnabled(): Boolean {
        return syncService().get() != SyncManager.SyncService.NONE.value
    }

    // ANK -->
    // SyncYomi protocol v2 state (TachiyomiSY #1648, Komi-kun #1, #42-#63). Everything below belongs to
    // one server account: [syncStateIdentity] records which, and SyncManager resets the rest when the
    // host or API key changes, so a cursor is never sent to an account it does not belong to.

    /** The server's sequence number this device has applied up to; 0 before the first v2 sync. */
    fun syncCursor() = preferenceStore.getLong(Preference.appStateKey("sync_v2_cursor"), 0L)

    /** Epoch seconds: everything modified before this reached the server. */
    fun lastPushedAt() = preferenceStore.getLong(Preference.appStateKey("sync_v2_last_pushed_at"), 0L)

    /** Epoch milliseconds of the last full v2 sync whose restore succeeded. */
    // A full sync in parts that has not finished, as JSON; see FullSyncRun
    fun fullSyncRun() = preferenceStore.getString(Preference.appStateKey("sync_v2_full_run"), "")

    fun lastFullSync() = preferenceStore.getLong(Preference.appStateKey("sync_v2_last_full_sync"), 0L)

    /** Set by the server or by a failed restore: the next sync uploads and receives everything. */
    fun fullSyncRequested() = preferenceStore.getBoolean(Preference.appStateKey("sync_v2_full_requested"), false)

    /** A force push the server may have accepted but whose local half did not finish. */
    fun forcePushPending() = preferenceStore.getBoolean(Preference.appStateKey("sync_v2_force_push_pending"), false)

    fun v2ProbedIdentity() = preferenceStore.getString(Preference.appStateKey("sync_v2_probed_identity"), "")
    fun serverSupportsV2() = preferenceStore.getBoolean(Preference.appStateKey("sync_v2_supported"), false)

    /** Whether the server merges client-defined items (SyncYomi #382), learnt with [serverSupportsV2]. */
    fun serverSupportsItems() = preferenceStore.getBoolean(Preference.appStateKey("sync_v2_items"), false)

    /** The capability `features` of the last probe, and when it was made (epoch milliseconds). */
    fun serverFeatures() = preferenceStore.getStringSet(Preference.appStateKey("sync_v2_features"), emptySet())
    fun lastCapabilitiesProbe() = preferenceStore.getLong(Preference.appStateKey("sync_v2_probe_time"), 0L)

    /** The account whose feeds already travel as items, so the opaque feed field is no longer read. */
    fun feedItemsIdentity() = preferenceStore.getString(Preference.appStateKey("sync_v2_feed_items_identity"), "")

    /** What the last capabilities probe could learn; an older probe is made again. */
    fun capabilitiesProbeVersion() = preferenceStore.getInt(Preference.appStateKey("sync_v2_probe_version"), 0)

    /**
     * The account the user confirmed as used by Anikku alone. Protocol v2 stores anime as the server's
     * manga entries, so sharing the account with a manga app would mix both libraries. Until the user
     * confirms, SyncYomi keeps using protocol v1.
     */
    fun v2ConfirmedIdentity() = preferenceStore.getString(Preference.appStateKey("sync_v2_confirmed_identity"), "")

    /** The account whose server library was found to belong to another app; sync stops until changed. */
    fun v2BlockedIdentity() = preferenceStore.getString(Preference.appStateKey("sync_v2_blocked_identity"), "")

    /** The account whose protocol v1 library (if any) was merged in before the first v2 upload. */
    fun v2MigratedIdentity() = preferenceStore.getString(Preference.appStateKey("sync_v2_migrated_identity"), "")

    fun syncStateIdentity() = preferenceStore.getString(Preference.appStateKey("sync_v2_state_identity"), "")

    /** Whether the one full sync that delivers merged members older versions left out has run. */
    fun mergeMembersRefetched() = preferenceStore.getBoolean(Preference.appStateKey("sync_v2_merge_members_refetched"), false)

    private val syncedSettingEntries by lazy { preferenceStore.getStringSet(Preference.appStateKey("sync_v2_settings_record"), emptySet()) }
    private val syncedSettingKinds by lazy { preferenceStore.getStringSet(Preference.appStateKey("sync_v2_settings_kinds"), emptySet()) }

    /** The settings this device last agreed on with the server; null until a sync has settled them. */
    internal fun syncedSettings(): SettingsRecord? {
        if (!syncedSettingEntries.isSet()) return null
        return SettingsRecord(syncedSettingKinds.get(), decodeSettingEntries(syncedSettingEntries.get()))
    }

    internal fun setSyncedSettings(record: SettingsRecord) {
        syncedSettingKinds.set(record.covers)
        syncedSettingEntries.set(record.fingerprints.encodeSettingEntries())
    }

    /** Whether the server holds settings this device agreed with, for the sections now selected. */
    fun hasSettingsRecord(): Boolean = syncedSettings().fingerprintsFor(getSyncSettings().settingsCoverage()) != null

    /** Host plus a hash of the API key, so the key itself is not stored a second time. */
    fun accountIdentity(): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(clientAPIKey().get().trim().toByteArray())
        val hash = digest.take(8).joinToString("") { "%02x".format(it) }
        return "${clientHost().get().trimEnd('/')}|$hash"
    }

    fun isV2Confirmed(): Boolean = v2ConfirmedIdentity().get() == accountIdentity()

    /** Local deletions are queued while SyncYomi is the sync service; other services never send them. */
    fun tracksDeletions(): Boolean = syncService().get() == SyncManager.SyncService.SYNCYOMI.value

    /** Forgets every per-account v2 state, for a different account or a reset. */
    fun resetV2State() {
        syncCursor().delete()
        lastPushedAt().delete()
        lastFullSync().delete()
        fullSyncRun().delete()
        fullSyncRequested().delete()
        forcePushPending().delete()
        v2ProbedIdentity().delete()
        serverSupportsV2().delete()
        serverSupportsItems().delete()
        serverFeatures().delete()
        lastCapabilitiesProbe().delete()
        feedItemsIdentity().delete()
        syncedSettingEntries.delete()
        syncedSettingKinds.delete()
        syncStateIdentity().set(accountIdentity())
    }
    // ANK <--

    fun getSyncSettings(): SyncSettings {
        return SyncSettings(
            libraryEntries = preferenceStore.getBoolean("sync_anime_lib_entries", true).get(),
            categories = preferenceStore.getBoolean("sync_anime_categories", true).get(),
            episodes = preferenceStore.getBoolean("sync_episodes", true).get(),
            tracking = preferenceStore.getBoolean("sync_anime_tracking", true).get(),
            history = preferenceStore.getBoolean("sync_anime_history", true).get(),
            appSettings = preferenceStore.getBoolean("sync_appSettings", true).get(),
            extensionRepoSettings = preferenceStore.getBoolean("sync_extensionRepoSettings", true).get(),
            sourceSettings = preferenceStore.getBoolean("sync_sourceSettings", true).get(),
            privateSettings = preferenceStore.getBoolean("sync_privateSettings", true).get(),

            // SY -->
            customInfo = preferenceStore.getBoolean("sync_customInfo", true).get(),
            seenEntries = preferenceStore.getBoolean("sync_seenEntries", true).get(),
            savedSearchesFeeds = preferenceStore.getBoolean("sync_savedSearchesFeeds", true).get(),
            // SY <--

            // ANK -->
            seasons = preferenceStore.getBoolean("sync_seasons", true).get(),
            syncPinnedSources = preferenceStore.getBoolean("sync_pinned_sources", false).get(),
            // ANK <--
        )
    }

    fun setSyncSettings(syncSettings: SyncSettings) {
        preferenceStore.getBoolean("sync_anime_lib_entries", true).set(syncSettings.libraryEntries)
        preferenceStore.getBoolean("sync_anime_categories", true).set(syncSettings.categories)
        preferenceStore.getBoolean("sync_episodes", true).set(syncSettings.episodes)
        preferenceStore.getBoolean("sync_anime_tracking", true).set(syncSettings.tracking)
        preferenceStore.getBoolean("sync_anime_history", true).set(syncSettings.history)
        preferenceStore.getBoolean("sync_appSettings", true).set(syncSettings.appSettings)
        preferenceStore.getBoolean("sync_extensionRepoSettings", true).set(syncSettings.extensionRepoSettings)
        preferenceStore.getBoolean("sync_sourceSettings", true).set(syncSettings.sourceSettings)
        preferenceStore.getBoolean("sync_privateSettings", true).set(syncSettings.privateSettings)

        // SY -->
        preferenceStore.getBoolean("sync_customInfo", true).set(syncSettings.customInfo)
        preferenceStore.getBoolean("sync_seenEntries", true).set(syncSettings.seenEntries)
        preferenceStore.getBoolean("sync_savedSearchesFeeds", true).set(syncSettings.savedSearchesFeeds)
        // SY <--

        // ANK -->
        preferenceStore.getBoolean("sync_seasons", true).set(syncSettings.seasons)
        preferenceStore.getBoolean("sync_pinned_sources", false).set(syncSettings.syncPinnedSources)
        // ANK <--
    }

    fun getSyncTriggerOptions(): SyncTriggerOptions {
        return SyncTriggerOptions(
            syncOnEpisodeSeen = preferenceStore.getBoolean("sync_on_episode_seen", false).get(),
            syncOnEpisodeOpen = preferenceStore.getBoolean("sync_on_episode_open", false).get(),
            syncOnAppStart = preferenceStore.getBoolean("sync_on_app_start", false).get(),
            syncOnAppResume = preferenceStore.getBoolean("sync_on_app_resume", false).get(),
        )
    }

    fun setSyncTriggerOptions(syncTriggerOptions: SyncTriggerOptions) {
        preferenceStore.getBoolean("sync_on_episode_seen", false)
            .set(syncTriggerOptions.syncOnEpisodeSeen)
        preferenceStore.getBoolean("sync_on_episode_open", false)
            .set(syncTriggerOptions.syncOnEpisodeOpen)
        preferenceStore.getBoolean("sync_on_app_start", false)
            .set(syncTriggerOptions.syncOnAppStart)
        preferenceStore.getBoolean("sync_on_app_resume", false)
            .set(syncTriggerOptions.syncOnAppResume)
    }

    // KMK -->
    fun showSyncingProgressBanner() = preferenceStore.getBoolean(
        Preference.appStateKey("pref_show_syncing_progress_banner_key"),
        true,
    )
    // KMK <--

    // ANK -->
    /** Whether the pinned-source set is synced; the same key as [SyncSettings.syncPinnedSources]. */
    fun syncPinnedSources() = preferenceStore.getBoolean("sync_pinned_sources", false)

    /** Whether the configured server is in protocol v2 use: the server supports it and this account is confirmed. */
    fun usesSyncYomiV2(): Boolean = syncService().get() == SyncManager.SyncService.SYNCYOMI.value &&
        serverSupportsV2().get() &&
        isV2Confirmed()
    // ANK <--
}
