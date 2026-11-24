package eu.kanade.tachiyomi.di

import uy.kohesive.injekt.api.InjektModule
import uy.kohesive.injekt.api.InjektRegistrar
import uy.kohesive.injekt.api.addSingletonFactory

// ANK --> Instances are owned by AppGraph
class SYPreferenceModule(private val graph: AppGraph) : InjektModule {

    override fun InjektRegistrar.registerInjectables() {
        addSingletonFactory { graph.delegateSourcePreferences }
        addSingletonFactory { graph.exhPreferences }
    }
}
// ANK <--
