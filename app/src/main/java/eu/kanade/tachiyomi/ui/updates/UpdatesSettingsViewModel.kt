package eu.kanade.tachiyomi.ui.updates

import androidx.lifecycle.ViewModel
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ClassKey
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.TriState
import tachiyomi.core.common.preference.getAndSet
import tachiyomi.domain.updates.service.UpdatesPreferences

/* ANK --> */
@Inject
@ClassKey(UpdatesSettingsViewModel::class)
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>()) /* ANK <-- */
class UpdatesSettingsViewModel(
    val updatesPreferences: UpdatesPreferences,
) : ViewModel() {

    fun toggleFilter(preference: (UpdatesPreferences) -> Preference<TriState>) {
        preference(updatesPreferences).getAndSet {
            it.next()
        }
    }

    // KMK -->
    fun toggleSwitch(preference: (UpdatesPreferences) -> Preference<Boolean>) {
        preference(updatesPreferences).getAndSet { !it }
    }
    // KMK <--
}
