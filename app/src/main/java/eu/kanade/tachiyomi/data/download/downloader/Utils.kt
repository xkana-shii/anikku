package eu.kanade.tachiyomi.data.download.downloader

import java.net.URI

// ANK --> Animiru native downloader (Animiru #236, #237, #242, #248, #250, #253, #274)

internal fun resolveUrl(base: String, relative: String): String =
    URI(base).resolve(relative).toString()
// ANK <--
