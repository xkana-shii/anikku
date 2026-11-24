package eu.kanade.tachiyomi.ui.browse.source.globalsearch

import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import eu.kanade.tachiyomi.source.CatalogueSource

/* ANK --> */ @AssistedInject /* ANK <-- */
class GlobalSearchViewModel(
    // ANK -->
    @Assisted initialQuery: String,
    @Assisted initialExtensionFilter: String?,
    deps: SearchViewModel.Dependencies,
) : SearchViewModel(State(searchQuery = initialQuery), deps) {
    @AssistedFactory
    fun interface Factory {
        fun create(
            @Assisted initialQuery: String,
            @Assisted initialExtensionFilter: String?,
        ): GlobalSearchViewModel
    }
    // ANK <--

    init {
        extensionFilter = initialExtensionFilter
        if (initialQuery.isNotBlank() || !initialExtensionFilter.isNullOrBlank()) {
            if (extensionFilter != null) {
                // we're going to use custom extension filter instead
                setSourceFilter(SourceFilter.All)
            }
            search()
        }

        // KMK -->
        shouldPinnedSourcesHidden()
        // KMK <--
    }

    override fun getEnabledSources(): List<CatalogueSource> {
        return super.getEnabledSources()
            .filter { state.value.sourceFilter != SourceFilter.PinnedOnly || "${it.id}" in pinnedSources }
    }
}
