package tachiyomi.domain.release.model

/**
 * Contains information about the latest release.
 */
data class Release(
    val version: String,
    val info: String,
    val releaseLink: String,
    val downloadLink: String,
    // ANK: the asset's SHA-256 as GitHub publishes it (`sha256:<hex>`), null for older releases
    val digest: String? = null,
    // KMK -->
    val preRelease: Boolean = false,
    val draft: Boolean = false,
    // KMK <--
)
