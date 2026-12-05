package mihon.core.migration.migrations

import eu.kanade.domain.category.CategoryIdPreferenceKeys
import mihon.core.migration.Migration
import mihon.core.migration.MigrationContext
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.domain.category.interactor.GetCategories
import tachiyomi.domain.library.service.LibraryPreferences

// ANK -->
/**
 * Removes the ids of categories that no longer exist from every preference holding category ids, once. Older
 * builds left them behind: a restore wrote the other device's ids into the Discord and webhook sets, and deleting
 * a category did not prune the webhook set. A stale id applies to whichever category later reuses it.
 *
 * Numbered after the last release (18) so existing installs reach it; a migration numbered at a version an install
 * already applied never runs. It writes only what differs, so running it again changes nothing (Komi-kun #97).
 */
class CategoryPreferenceRepairMigration : Migration {
    override val version = 19f

    override suspend fun invoke(migrationContext: MigrationContext): Boolean {
        val preferenceStore = migrationContext.get<PreferenceStore>() ?: return false
        val getCategories = migrationContext.get<GetCategories>() ?: return false
        val liveIds = getCategories.await().mapTo(mutableSetOf()) { it.id.toString() }

        CategoryIdPreferenceKeys.all
            .filterNot { it == LibraryPreferences.DEFAULT_CATEGORY_PREF_KEY }
            .forEach { key ->
                val preference = preferenceStore.getStringSet(key)
                val ids = preference.get()
                val remaining = ids.intersect(liveIds)
                if (remaining != ids) preference.set(remaining)
            }

        val defaultCategory = preferenceStore.getInt(LibraryPreferences.DEFAULT_CATEGORY_PREF_KEY, -1)
        if (defaultCategory.get() >= 0 && defaultCategory.get().toString() !in liveIds) defaultCategory.delete()
        return true
    }
}
// ANK <--
