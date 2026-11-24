package mihon.domain.extensionrepo.interactor

import dev.zacsweers.metro.Inject
import mihon.domain.extensionrepo.repository.ExtensionRepoRepository

/* ANK --> */ @Inject /* ANK <-- */
class GetExtensionRepoCount(
    private val repository: ExtensionRepoRepository,
) {
    fun subscribe() = repository.getCount()
}
