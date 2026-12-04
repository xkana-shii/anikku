package eu.kanade.tachiyomi.extension.model

sealed interface LoadResult {
    data class Success(val extension: Extension.Installed) : LoadResult
    // ANK: was Untrusted; now any installed extension that did not load
    data class NotLoaded(val extension: Extension.NotLoaded) : LoadResult
    data object Error : LoadResult
}
