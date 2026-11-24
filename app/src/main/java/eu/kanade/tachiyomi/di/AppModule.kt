package eu.kanade.tachiyomi.di

import android.app.Application
import androidx.core.content.ContextCompat
import animiru.feature.mpvfiles.MpvConfig
import app.cash.sqldelight.db.SqlDriver
import eu.kanade.domain.track.store.DelayedTrackingStore
import eu.kanade.tachiyomi.data.BackupRestoreStatus
import eu.kanade.tachiyomi.data.LibraryUpdateStatus
import eu.kanade.tachiyomi.data.SyncStatus
import eu.kanade.tachiyomi.data.cache.BackgroundCache
import eu.kanade.tachiyomi.data.cache.CoverCache
import eu.kanade.tachiyomi.data.connections.ConnectionsManager
import eu.kanade.tachiyomi.data.download.DownloadCache
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.download.DownloadProvider
import eu.kanade.tachiyomi.data.saver.ImageSaver
import eu.kanade.tachiyomi.data.sync.service.GoogleDriveService
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.network.JavaScriptEngine
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.ui.player.ExternalIntents
import eu.kanade.tachiyomi.ui.player.domain.AudioManager
import eu.kanade.tachiyomi.ui.player.domain.BrightnessManager
import kotlinx.serialization.json.Json
import kotlinx.serialization.protobuf.ProtoBuf
import nl.adaptivity.xmlutil.serialization.XML
import tachiyomi.core.common.storage.AndroidStorageFolderProvider
import tachiyomi.data.Database
import tachiyomi.data.DatabaseHandler
import tachiyomi.domain.manga.interactor.GetCustomMangaInfo
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.storage.service.StorageManager
import tachiyomi.source.local.LocalFetchTypeManager
import tachiyomi.source.local.image.LocalBackgroundManager
import tachiyomi.source.local.image.LocalCoverManager
import tachiyomi.source.local.image.LocalEpisodeThumbnailManager
import tachiyomi.source.local.io.LocalSourceFileSystem
import uy.kohesive.injekt.api.InjektModule
import uy.kohesive.injekt.api.InjektRegistrar
import uy.kohesive.injekt.api.addSingleton
import uy.kohesive.injekt.api.addSingletonFactory
import uy.kohesive.injekt.api.get

// ANK --> Instances are owned by AppGraph, so Injekt and Metro always share them
class AppModule(val app: Application, private val graph: AppGraph) : InjektModule {

    override fun InjektRegistrar.registerInjectables() {
        addSingleton(app)

        addSingletonFactory<Json> { graph.json }
        addSingletonFactory<XML> { graph.xml }
        addSingletonFactory<ProtoBuf> { graph.protoBuf }
        addSingletonFactory<AndroidStorageFolderProvider> { graph.storageFolderProvider }
        addSingletonFactory<SqlDriver> { graph.sqlDriver }
        addSingletonFactory<Database> { graph.database }
        addSingletonFactory<DatabaseHandler> { graph.databaseHandler }
        addSingletonFactory<CoverCache> { graph.coverCache }
        addSingletonFactory<BackgroundCache> { graph.backgroundCache }
        addSingletonFactory<NetworkHelper> { graph.networkHelper }
        addSingletonFactory<JavaScriptEngine> { graph.javaScriptEngine }
        addSingletonFactory<SourceManager> { graph.sourceManager }
        addSingletonFactory<ExtensionManager> { graph.extensionManager }
        addSingletonFactory<DownloadProvider> { graph.downloadProvider }
        addSingletonFactory<DownloadManager> { graph.downloadManager }
        addSingletonFactory<DownloadCache> { graph.downloadCache }
        addSingletonFactory<TrackerManager> { graph.trackerManager }
        addSingletonFactory<DelayedTrackingStore> { graph.delayedTrackingStore }
        addSingletonFactory<ImageSaver> { graph.imageSaver }
        addSingletonFactory<LocalSourceFileSystem> { graph.localSourceFileSystem }
        addSingletonFactory<LocalCoverManager> { graph.localCoverManager }
        addSingletonFactory<LocalFetchTypeManager> { graph.localFetchTypeManager }
        addSingletonFactory<LocalBackgroundManager> { graph.localBackgroundManager }
        addSingletonFactory<LocalEpisodeThumbnailManager> { graph.localEpisodeThumbnailManager }
        addSingletonFactory<StorageManager> { graph.storageManager }
        addSingletonFactory<ExternalIntents> { graph.externalIntents }
        addSingletonFactory<ConnectionsManager> { graph.connectionsManager }
        addSingletonFactory<BackupRestoreStatus> { graph.backupRestoreStatus }
        addSingletonFactory<SyncStatus> { graph.syncStatus }
        addSingletonFactory<LibraryUpdateStatus> { graph.libraryUpdateStatus }
        addSingletonFactory<MpvConfig> { graph.mpvConfig }
        addSingletonFactory<AudioManager> { graph.audioManager }
        addSingletonFactory<BrightnessManager> { graph.brightnessManager }
        addSingletonFactory<GoogleDriveService> { graph.googleDriveService }

        // Asynchronously init expensive components for a faster cold start
        ContextCompat.getMainExecutor(app).execute {
            get<NetworkHelper>()

            get<SourceManager>()

            get<Database>()

            get<DownloadManager>()

            // SY -->
            get<GetCustomMangaInfo>()
            // SY <--
        }
    }
}
// ANK <--
