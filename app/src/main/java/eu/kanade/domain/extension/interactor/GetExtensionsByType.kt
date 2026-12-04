package eu.kanade.domain.extension.interactor

import dev.zacsweers.metro.Inject
import eu.kanade.domain.extension.model.Extensions
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.extension.model.Extension
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/* ANK --> */ @Inject /* ANK <-- */
class GetExtensionsByType(
    private val preferences: SourcePreferences,
    private val extensionManager: ExtensionManager,
) {

    fun subscribe(): Flow<Extensions> {
        return combine(
            // ANK -->
            // Also re-filter when the content settings change (komi-kun 5a3c266458)
            combine(
                preferences.enabledLanguages().changes(),
                preferences.showNsfwSource().changes(),
                preferences.enabledContentWarnings().changes(),
            ) { languages, _, _ -> languages },
            // ANK <--
            extensionManager.installedExtensionsFlow,
            extensionManager.notLoadedExtensionsFlow,
            extensionManager.availableExtensionsFlow,
        ) { enabledLanguages, _installed, _untrusted, _available ->
            val (updates, installed) = _installed
                // ANK -->
                .filter { preferences.allowsContentWarning(it.contentWarning) }
                // ANK <--
                .sortedWith(
                    compareBy<Extension.Installed> {
                        !it.isObsolete
                    }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name },
                )
                .partition { it.hasUpdate }

            val untrusted = _untrusted
                // ANK -->
                // Hidden on purpose, like the parental controls always did
                .filter { it.reason != Extension.NotLoaded.Reason.Filtered }
                // ANK <--
                .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })

            val available = _available
                .filter { extension ->
                    _installed.none {
                        // KMK -->
                        it.signatureHash == extension.signatureHash &&
                            // KMK <--
                            it.pkgName == extension.pkgName
                    } &&
                        _untrusted.none {
                            // KMK -->
                            it.signatureHash == extension.signatureHash &&
                                // KMK <--
                                it.pkgName == extension.pkgName
                        } &&
                        // ANK -->
                        preferences.allowsContentWarning(extension.contentWarning)
                    // ANK <--
                }
                .flatMap { ext ->
                    if (ext.sources.isEmpty()) {
                        return@flatMap if (ext.lang in enabledLanguages) listOf(ext) else emptyList()
                    }
                    ext.sources.filter { it.lang in enabledLanguages }
                        .map {
                            ext.copy(
                                name = it.name,
                                lang = it.lang,
                                pkgName = "${ext.pkgName}-${it.id}",
                                sources = listOf(it),
                            )
                        }
                }
                .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })

            Extensions(updates, installed, available, untrusted)
        }
    }
}
