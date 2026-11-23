package eu.kanade.tachiyomi.ui.browse.source.globalsearch

import eu.kanade.tachiyomi.source.CatalogueSource
import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.toPersistentMap

// ANK -->
/**
 * Sorts search items for display. A sorted map drops keys that compare as equal, so the source id
 * is always the final tie-breaker: sources sharing a name and language must all stay visible.
 */
internal fun sortSearchItems(
    items: Map<CatalogueSource, SearchItemResult>,
    comparator: Comparator<CatalogueSource>,
): PersistentMap<CatalogueSource, SearchItemResult> {
    return items
        .toSortedMap(comparator.then(compareBy<CatalogueSource> { it.id }))
        .toPersistentMap()
}

/**
 * Returns these items with [result] applied to [source]. Must be called from inside an atomic state
 * update so that results finishing together cannot overwrite each other. A source that is no longer
 * part of the current search is ignored.
 */
internal fun PersistentMap<CatalogueSource, SearchItemResult>.withSearchResult(
    source: CatalogueSource,
    result: SearchItemResult,
    comparatorFor: (Map<CatalogueSource, SearchItemResult>) -> Comparator<CatalogueSource>,
): PersistentMap<CatalogueSource, SearchItemResult> {
    if (source !in this) return this
    val updated = put(source, result)
    return sortSearchItems(updated, comparatorFor(updated))
}
// ANK <--
