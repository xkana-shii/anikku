package eu.kanade.tachiyomi.extension.model

import android.graphics.drawable.Drawable
import eu.kanade.tachiyomi.source.Source
import mihon.domain.extension.model.ContentWarning
import tachiyomi.domain.source.model.StubSource

sealed class Extension {

    abstract val name: String
    abstract val pkgName: String
    abstract val versionName: String
    abstract val versionCode: Long
    abstract val libVersion: Double
    abstract val lang: String?
    // ANK -->
    abstract val contentWarning: ContentWarning
    val isNsfw: Boolean get() = contentWarning != ContentWarning.SAFE
    // ANK <--
    abstract val isTorrent: Boolean

    // KMK -->
    abstract val signatureHash: String
    abstract val repoName: String?
    // KMK <--

    data class Installed(
        override val name: String,
        override val pkgName: String,
        override val versionName: String,
        override val versionCode: Long,
        override val libVersion: Double,
        override val lang: String,
        // ANK -->
        override val contentWarning: ContentWarning,
        // ANK <--
        override val isTorrent: Boolean,
        // KMK -->
        override val signatureHash: String,
        /** Guessing repo name from built-in signatures preset */
        override val repoName: String? = null,
        // KMK <--
        val pkgFactory: String?,
        val sources: List<Source>,
        val icon: Drawable?,
        val hasUpdate: Boolean = false,
        val isObsolete: Boolean = false,
        val isShared: Boolean,
        val repoUrl: String? = null,
    ) : Extension()

    data class Available(
        override val name: String,
        override val pkgName: String,
        override val versionName: String,
        override val versionCode: Long,
        override val libVersion: Double,
        override val lang: String,
        // ANK -->
        override val contentWarning: ContentWarning,
        // ANK <--
        override val isTorrent: Boolean,
        // KMK -->
        override val signatureHash: String,
        override val repoName: String,
        // KMK <--
        val sources: List<Source>,
        val apkName: String,
        val iconUrl: String,
        val repoUrl: String,
    ) : Extension() {

        data class Source(
            val id: Long,
            val lang: String,
            val name: String,
            val baseUrl: String,
        ) {
            fun toStubSource(): StubSource {
                return StubSource(
                    id = this.id,
                    lang = this.lang,
                    name = this.name,
                )
            }
        }
    }

    // ANK -->
    /**
     * An installed extension that provides no sources, and why (Mihon e6d8efe6f). Before, only
     * untrusted ones showed up here and the rest just went missing from the list.
     */
    data class NotLoaded(
        override val name: String,
        override val pkgName: String,
        override val versionName: String,
        override val versionCode: Long,
        /** 0.0 when the version name doesn't say. */
        override val libVersion: Double,
        /** Empty when the package isn't signed. */
        override val signatureHash: String,
        override val repoName: String? = null,
        override val lang: String? = null,
        override val contentWarning: ContentWarning = ContentWarning.SAFE,
        override val isTorrent: Boolean = false,
        val isShared: Boolean = true,
        /** A store signed with the same key lists a newer one, which may load (Mihon 2d86a70ce). */
        val hasUpdate: Boolean = false,
        val reason: Reason,
    ) : Extension() {

        sealed interface Reason {
            /** Its signature isn't trusted yet; the user can trust it. */
            data class Untrusted(val signatureHash: String) : Reason

            /** Its content warning is one the user chose to hide. */
            data object Filtered : Reason

            /** The package isn't signed. */
            data object Unsigned : Reason

            /** Built against an extension lib this version of the app can't run. */
            data object UnsupportedLibVersion : Reason

            /** Required package metadata is missing. */
            data object Malformed : Reason

            /** Threw while its classes or sources were created. */
            data class Failed(val message: String, val stackTrace: String) : Reason
        }
    }
    // ANK <--
}
