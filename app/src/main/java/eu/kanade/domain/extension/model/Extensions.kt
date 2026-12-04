package eu.kanade.domain.extension.model

import eu.kanade.tachiyomi.extension.model.Extension

data class Extensions(
    val updates: List<Extension.Installed>,
    val installed: List<Extension.Installed>,
    val available: List<Extension.Available>,
    // ANK: installed extensions that did not load, untrusted or not
    val notLoaded: List<Extension.NotLoaded>,
)
