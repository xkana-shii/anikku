package eu.kanade.tachiyomi.data.backup.restore.restorers

import android.app.Application
import eu.kanade.domain.connections.service.ConnectionsPreferences
import eu.kanade.domain.connections.service.WebhookPreferences
import eu.kanade.tachiyomi.data.backup.models.BackupCategory
import eu.kanade.tachiyomi.data.backup.models.BackupPreference
import eu.kanade.tachiyomi.data.backup.models.StringSetPreferenceValue
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.domain.category.interactor.GetCategories
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.library.service.LibraryPreferences

// ANK -->
class PreferenceRestorerTest {

    private val written = mutableMapOf<String, Set<String>>()

    private val store = mockk<PreferenceStore> {
        every { getAll() } returns emptyMap<String, Any>()
        every { getStringSet(any(), any()) } answers {
            val key = firstArg<String>()
            mockk<Preference<Set<String>>> {
                every { set(any()) } answers { written[key] = firstArg() }
            }
        }
    }

    private val getCategories = mockk<GetCategories> {
        coEvery { await() } returns listOf(Category(id = 2, name = "Watching", order = 0, flags = 0, hidden = false))
    }

    private val restorer = PreferenceRestorer(mockk<Application>(), getCategories, store)

    private fun set(key: String, vararg values: String) = BackupPreference(key, StringSetPreferenceValue(values.toSet()))

    @Test
    fun `category ids in the Discord and webhook sets are translated by name, source ids are kept`() = runBlocking<Unit> {
        restorer.restoreAppPreferences(
            listOf(
                set(ConnectionsPreferences.DISCORD_INCOGNITO_CATEGORIES_KEY, "5"),
                set(WebhookPreferences.EXCLUDED_CATEGORIES_KEY, "5", "9"),
                set(LibraryPreferences.UPDATE_SOURCES_EXCLUDE_PREF_KEY, "2", "8542735178285060053"),
            ),
            backupCategories = listOf(BackupCategory(name = "Watching", id = 5), BackupCategory(name = "Gone", id = 9)),
        )

        written[ConnectionsPreferences.DISCORD_INCOGNITO_CATEGORIES_KEY] shouldBe setOf("2")
        // A category missing here drops out instead of keeping the other device's id
        written[WebhookPreferences.EXCLUDED_CATEGORIES_KEY] shouldBe setOf("2")
        written[LibraryPreferences.UPDATE_SOURCES_EXCLUDE_PREF_KEY] shouldBe setOf("2", "8542735178285060053")
    }
}
// ANK <--
