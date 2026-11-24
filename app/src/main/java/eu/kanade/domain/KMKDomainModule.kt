package eu.kanade.domain

import eu.kanade.tachiyomi.di.AppGraph
import tachiyomi.domain.libraryUpdateError.repository.LibraryUpdateErrorRepository
import tachiyomi.domain.libraryUpdateError.repository.LibraryUpdateErrorWithRelationsRepository
import tachiyomi.domain.libraryUpdateErrorMessage.repository.LibraryUpdateErrorMessageRepository
import uy.kohesive.injekt.api.InjektModule
import uy.kohesive.injekt.api.InjektRegistrar
import uy.kohesive.injekt.api.addFactory
import uy.kohesive.injekt.api.addSingletonFactory

// ANK -->
class KMKDomainModule(private val graph: AppGraph) : InjektModule {
    // ANK <--

    override fun InjektRegistrar.registerInjectables() {
        addSingletonFactory<LibraryUpdateErrorWithRelationsRepository> { graph.libraryUpdateErrorWithRelationsRepository }
        addFactory { graph.getLibraryUpdateErrorWithRelations }

        addSingletonFactory<LibraryUpdateErrorMessageRepository> { graph.libraryUpdateErrorMessageRepository }
        addFactory { graph.getLibraryUpdateErrorMessages }
        addFactory { graph.deleteLibraryUpdateErrorMessages }
        addFactory { graph.insertLibraryUpdateErrorMessages }

        addSingletonFactory<LibraryUpdateErrorRepository> { graph.libraryUpdateErrorRepository }
        addFactory { graph.getLibraryUpdateErrors }
        addFactory { graph.deleteLibraryUpdateErrors }
        addFactory { graph.insertLibraryUpdateErrors }
    }
}
