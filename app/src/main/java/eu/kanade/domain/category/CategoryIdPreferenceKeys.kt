package eu.kanade.domain.category

import eu.kanade.domain.connections.service.ConnectionsPreferences
import eu.kanade.domain.connections.service.WebhookPreferences
import tachiyomi.domain.download.service.DownloadPreferences
import tachiyomi.domain.library.service.LibraryPreferences

// ANK -->
/**
 * Every preference that holds local category ids, as a set of strings. Category ids are database row ids, so
 * they differ between devices: a backup restore translates them by category name, a sync leaves them out and
 * deleting a category removes its id (Komi-kun #97).
 */
object CategoryIdPreferenceKeys {
    val all: Set<String> = LibraryPreferences.categoryPreferenceKeys +
        DownloadPreferences.categoryPreferenceKeys +
        ConnectionsPreferences.DISCORD_INCOGNITO_CATEGORIES_KEY +
        WebhookPreferences.EXCLUDED_CATEGORIES_KEY
}
// ANK <--
