package eu.kanade.tachiyomi.ui.history

import androidx.lifecycle.ViewModel
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ClassKey
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.TriState
import tachiyomi.core.common.preference.getAndSet
import tachiyomi.domain.history.service.HistoryPreferences

/* ANK --> */
@Inject
@ClassKey(HistorySettingsViewModel::class)
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>()) /* ANK <-- */
class HistorySettingsViewModel(
    val historyPreferences: HistoryPreferences,
) : ViewModel() {

    fun toggleFilter(preference: (HistoryPreferences) -> Preference<TriState>) {
        preference(historyPreferences).getAndSet {
            it.next()
        }
    }

    fun toggleSwitch(preference: (HistoryPreferences) -> Preference<Boolean>) {
        preference(historyPreferences).getAndSet { !it }
    }
}
