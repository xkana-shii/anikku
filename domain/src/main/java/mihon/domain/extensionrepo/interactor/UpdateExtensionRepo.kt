package mihon.domain.extensionrepo.interactor

import dev.zacsweers.metro.Inject
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import mihon.domain.extensionrepo.model.ExtensionRepo
import mihon.domain.extensionrepo.repository.ExtensionRepoRepository
import mihon.domain.extensionrepo.service.ExtensionRepoService

/* ANK --> */ @Inject /* ANK <-- */
class UpdateExtensionRepo(
    private val repository: ExtensionRepoRepository,
    private val service: ExtensionRepoService,
) {

    suspend fun awaitAll() = coroutineScope {
        repository.getAll()
            .map { async { await(it) } }
            .awaitAll()
    }

    suspend fun await(repo: ExtensionRepo) {
        // ANK: also moves a legacy repo to the store index it now points at (Mihon #3398, #3408)
        val newRepo = service.refresh(repo) ?: return
        if (
            repo.signingKeyFingerprint.startsWith("NOFINGERPRINT") ||
            repo.signingKeyFingerprint == newRepo.signingKeyFingerprint
        ) {
            // ANK -->
            if (newRepo.baseUrl != repo.baseUrl) {
                // The old url goes first, so its signing key does not clash with the moved store
                repository.deleteRepo(repo.baseUrl)
            }
            // ANK <--
            repository.upsertRepo(newRepo)
        }
    }
}
