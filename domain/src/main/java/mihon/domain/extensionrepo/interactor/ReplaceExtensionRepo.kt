package mihon.domain.extensionrepo.interactor

import dev.zacsweers.metro.Inject
import mihon.domain.extensionrepo.model.ExtensionRepo
import mihon.domain.extensionrepo.repository.ExtensionRepoRepository

/* ANK --> */ @Inject /* ANK <-- */
class ReplaceExtensionRepo(
    private val repository: ExtensionRepoRepository,
) {
    suspend fun await(repo: ExtensionRepo) {
        repository.replaceRepo(repo)
    }
}
