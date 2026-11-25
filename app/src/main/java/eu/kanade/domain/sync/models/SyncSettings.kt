package eu.kanade.domain.sync.models

data class SyncSettings(
    val libraryEntries: Boolean = true,
    val categories: Boolean = true,
    val episodes: Boolean = true,
    val tracking: Boolean = true,
    val history: Boolean = true,
    val appSettings: Boolean = true,
    val extensionRepoSettings: Boolean = true,
    val sourceSettings: Boolean = true,
    val privateSettings: Boolean = false,

    // SY -->
    val customInfo: Boolean = true,
    val seenEntries: Boolean = true,
    val savedSearchesFeeds: Boolean = true,
    // SY <--

    // ANK -->
    val seasons: Boolean = true,
    // Pinned sources are device-local unless the user syncs them (Komi-kun #97)
    val syncPinnedSources: Boolean = false,
    // ANK <--
) {
    // ANK -->
    /** A force push replaces whole entries, so it needs the entries and their episodes. */
    val supportsForcePush: Boolean get() = libraryEntries && episodes

    /** Sections a force push must copy from the server instead of blanking them. */
    val forcePushNeedsSnapshot: Boolean get() = !categories || !tracking || !history || !customInfo
    // ANK <--
}
