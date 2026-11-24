package eu.kanade.tachiyomi.di

import tachiyomi.core.common.preference.PreferenceStore
import uy.kohesive.injekt.api.InjektModule
import uy.kohesive.injekt.api.InjektRegistrar
import uy.kohesive.injekt.api.addSingletonFactory

// ANK --> Instances are owned by AppGraph, so Injekt and Metro always share them
class PreferenceModule(private val graph: AppGraph) : InjektModule {

    override fun InjektRegistrar.registerInjectables() {
        addSingletonFactory<PreferenceStore> { graph.preferenceStore }
        addSingletonFactory { graph.networkPreferences }
        addSingletonFactory { graph.sourcePreferences }
        addSingletonFactory { graph.securityPreferences }
        addSingletonFactory { graph.libraryPreferences }
        addSingletonFactory { graph.updatesPreferences }
        addSingletonFactory { graph.historyPreferences }
        addSingletonFactory { graph.playerPreferences }
        addSingletonFactory { graph.gesturePreferences }
        addSingletonFactory { graph.decoderPreferences }
        addSingletonFactory { graph.subtitlePreferences }
        addSingletonFactory { graph.audioPreferences }
        addSingletonFactory { graph.advancedPlayerPreferences }
        addSingletonFactory { graph.torrentServerPreferences }
        addSingletonFactory { graph.trackPreferences }
        addSingletonFactory { graph.downloadPreferences }
        addSingletonFactory { graph.backupPreferences }
        addSingletonFactory { graph.storagePreferences }
        addSingletonFactory { graph.uiPreferences }
        addSingletonFactory { graph.basePreferences }
        addSingletonFactory { graph.connectionsPreferences }
        addSingletonFactory { graph.webhookPreferences }
        addSingletonFactory { graph.syncPreferences }
        addSingletonFactory { graph.localHttpServerHolder }
        addSingletonFactory { graph.castSubtitlePreferences }
    }
}
// ANK <--
