package mihon.domain.extensionrepo.interactor

import dev.zacsweers.metro.Inject
import mihon.domain.extensionrepo.repository.ExtensionRepoRepository

/* ANK --> */ @Inject /* ANK <-- */
class DeleteExtensionRepo(
    private val repository: ExtensionRepoRepository,
) {
    suspend fun await(baseUrl: String) {
        repository.deleteRepo(baseUrl)
    }
}
