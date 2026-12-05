package mihon.core.migration.migrations

import eu.kanade.domain.connections.service.ConnectionsPreferences
import eu.kanade.domain.connections.service.WebhookPreferences
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import mihon.core.migration.MigrationContext
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.domain.category.interactor.GetCategories
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.library.service.LibraryPreferences
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton

// ANK -->
class CategoryPreferenceRepairMigrationTest {

    private val stored = mutableMapOf(
        ConnectionsPreferences.DISCORD_INCOGNITO_CATEGORIES_KEY to setOf("2", "7"),
        WebhookPreferences.EXCLUDED_CATEGORIES_KEY to setOf("2"),
        LibraryPreferences.UPDATE_SOURCES_EXCLUDE_PREF_KEY to setOf("7"),
    )
    private val written = mutableMapOf<String, Set<String>>()
    private var defaultDeleted = false

    private val store = mockk<PreferenceStore> {
        every { getStringSet(any(), any()) } answers {
            val key = firstArg<String>()
            mockk<Preference<Set<String>>> {
                every { get() } returns stored[key].orEmpty()
                every { set(any()) } answers { written[key] = firstArg() }
            }
        }
        every { getInt(LibraryPreferences.DEFAULT_CATEGORY_PREF_KEY, any()) } returns mockk {
            every { get() } returns 7
            every { delete() } answers { defaultDeleted = true }
        }
    }

    @Test
    fun `ids of deleted categories are removed, live ids and source ids are left alone`() = runBlocking<Unit> {
        Injekt.addSingleton<PreferenceStore>(store)
        Injekt.addSingleton<GetCategories>(
            mockk { coEvery { await() } returns listOf(Category(2, "Watching", 0, 0, false)) },
        )

        CategoryPreferenceRepairMigration()(MigrationContext(dryrun = false)) shouldBe true

        // only the set that held a deleted id is written
        written shouldBe mapOf(ConnectionsPreferences.DISCORD_INCOGNITO_CATEGORIES_KEY to setOf("2"))
        defaultDeleted shouldBe true
    }
}
// ANK <--
