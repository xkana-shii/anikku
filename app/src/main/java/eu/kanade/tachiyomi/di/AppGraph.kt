package eu.kanade.tachiyomi.di

import android.app.Application
import animiru.feature.mpvfiles.MpvConfig
import app.cash.sqldelight.db.SqlDriver
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.BindingContainer
import dev.zacsweers.metro.DependencyGraph
import dev.zacsweers.metro.Provides
import dev.zacsweers.metro.SingleIn
import eu.kanade.domain.base.BasePreferences
import eu.kanade.domain.connections.service.ConnectionsPreferences
import eu.kanade.domain.connections.service.WebhookPreferences
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.sync.SyncPreferences
import eu.kanade.domain.track.service.TrackPreferences
import eu.kanade.domain.track.store.DelayedTrackingStore
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.tachiyomi.core.security.SecurityPreferences
import eu.kanade.tachiyomi.data.BackupRestoreStatus
import eu.kanade.tachiyomi.data.LibraryUpdateStatus
import eu.kanade.tachiyomi.data.SyncStatus
import eu.kanade.tachiyomi.data.backup.restore.BackupRestoreJob
import eu.kanade.tachiyomi.data.cache.BackgroundCache
import eu.kanade.tachiyomi.data.cache.CoverCache
import eu.kanade.tachiyomi.data.connections.ConnectionsManager
import eu.kanade.tachiyomi.data.download.DownloadCache
import eu.kanade.tachiyomi.data.download.DownloadJob
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.download.DownloadProvider
import eu.kanade.tachiyomi.data.library.LibraryUpdateJob
import eu.kanade.tachiyomi.data.library.MetadataUpdateJob
import eu.kanade.tachiyomi.data.notification.NotificationReceiver
import eu.kanade.tachiyomi.data.saver.ImageSaver
import eu.kanade.tachiyomi.data.sync.SyncDataJob
import eu.kanade.tachiyomi.data.sync.service.GoogleDriveService
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.data.updater.AppUpdateDownloadJob
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.network.JavaScriptEngine
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.NetworkPreferences
import eu.kanade.tachiyomi.torrentServer.TorrentServerPreferences
import eu.kanade.tachiyomi.ui.player.ExternalIntents
import eu.kanade.tachiyomi.ui.player.domain.AudioManager
import eu.kanade.tachiyomi.ui.player.domain.BrightnessManager
import eu.kanade.tachiyomi.ui.player.settings.AdvancedPlayerPreferences
import eu.kanade.tachiyomi.ui.player.settings.AudioPreferences
import eu.kanade.tachiyomi.ui.player.settings.CastSubtitlePreferences
import eu.kanade.tachiyomi.ui.player.settings.DecoderPreferences
import eu.kanade.tachiyomi.ui.player.settings.GesturePreferences
import eu.kanade.tachiyomi.ui.player.settings.PlayerPreferences
import eu.kanade.tachiyomi.ui.player.settings.SubtitlePreferences
import eu.kanade.tachiyomi.util.LocalHttpServerHolder
import eu.kanade.tachiyomi.util.system.isDebugBuildType
import exh.pref.DelegateSourcePreferences
import exh.source.ExhPreferences
import kotlinx.serialization.json.Json
import kotlinx.serialization.protobuf.ProtoBuf
import nl.adaptivity.xmlutil.XmlDeclMode
import nl.adaptivity.xmlutil.core.XmlVersion
import nl.adaptivity.xmlutil.serialization.XML
import tachiyomi.core.common.preference.AndroidPreferenceStore
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.core.common.storage.AndroidStorageFolderProvider
import tachiyomi.data.Database
import tachiyomi.data.DatabaseHandler
import tachiyomi.domain.backup.service.BackupPreferences
import tachiyomi.domain.download.service.DownloadPreferences
import tachiyomi.domain.history.service.HistoryPreferences
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.storage.service.StorageManager
import tachiyomi.domain.storage.service.StoragePreferences
import tachiyomi.domain.updates.service.UpdatesPreferences
import tachiyomi.source.local.LocalFetchTypeManager
import tachiyomi.source.local.image.LocalBackgroundManager
import tachiyomi.source.local.image.LocalCoverManager
import tachiyomi.source.local.image.LocalEpisodeThumbnailManager
import tachiyomi.source.local.io.LocalSourceFileSystem

// ANK -->
/**
 * The application's dependency graph. Bindings move here in stages. Each migrated singleton is owned by
 * this graph, and the Injekt modules resolve that same instance, so existing consumers and extensions
 * calling `Injekt.get` keep working and no singleton exists twice.
 */
@DependencyGraph(AppScope::class, bindingContainers = [SerializationBindings::class, PreferenceBindings::class, InfrastructureBindings::class, DomainBindings::class])
interface AppGraph : DomainGraph, ViewModelFactories {
    val application: Application
    val viewModelFactory: AnikkuViewModelFactory
    val json: Json
    val xml: XML
    val protoBuf: ProtoBuf

    val preferenceStore: PreferenceStore
    val storageFolderProvider: AndroidStorageFolderProvider

    val networkPreferences: NetworkPreferences
    val sourcePreferences: SourcePreferences
    val securityPreferences: SecurityPreferences
    val libraryPreferences: LibraryPreferences
    val updatesPreferences: UpdatesPreferences
    val historyPreferences: HistoryPreferences
    val playerPreferences: PlayerPreferences
    val gesturePreferences: GesturePreferences
    val decoderPreferences: DecoderPreferences
    val subtitlePreferences: SubtitlePreferences
    val audioPreferences: AudioPreferences
    val advancedPlayerPreferences: AdvancedPlayerPreferences
    val torrentServerPreferences: TorrentServerPreferences
    val trackPreferences: TrackPreferences
    val downloadPreferences: DownloadPreferences
    val backupPreferences: BackupPreferences
    val storagePreferences: StoragePreferences
    val uiPreferences: UiPreferences
    val basePreferences: BasePreferences
    val connectionsPreferences: ConnectionsPreferences
    val webhookPreferences: WebhookPreferences
    val syncPreferences: SyncPreferences
    val localHttpServerHolder: LocalHttpServerHolder
    val castSubtitlePreferences: CastSubtitlePreferences
    val delegateSourcePreferences: DelegateSourcePreferences
    val exhPreferences: ExhPreferences

    val sqlDriver: SqlDriver
    val database: Database
    val databaseHandler: DatabaseHandler
    val coverCache: CoverCache
    val backgroundCache: BackgroundCache
    val networkHelper: NetworkHelper
    val javaScriptEngine: JavaScriptEngine
    val sourceManager: SourceManager
    val extensionManager: ExtensionManager
    val downloadProvider: DownloadProvider
    val downloadManager: DownloadManager

    // ANK: native downloader (Animiru #236)
    val videoDownloader: eu.kanade.tachiyomi.data.download.downloader.VideoDownloader

    // ANK: filtered download sweep (Komi-kun #113)
    val filteredDownloadCleanupService: eu.kanade.tachiyomi.data.download.FilteredDownloadCleanupService
    val downloadCache: DownloadCache
    val trackerManager: TrackerManager

    // ANK -->
    val backupNotifier: eu.kanade.tachiyomi.data.backup.BackupNotifier
    val backupFileValidator: eu.kanade.tachiyomi.data.backup.BackupFileValidator
    val backupCreatorFactory: eu.kanade.tachiyomi.data.backup.create.BackupCreator.Factory
    val backupRestorerFactory: eu.kanade.tachiyomi.data.backup.restore.BackupRestorer.Factory
    val mangaRestorerFactory: eu.kanade.tachiyomi.data.backup.restore.restorers.MangaRestorer.Factory
    val playerViewModelFactory: eu.kanade.tachiyomi.ui.player.PlayerViewModel.Factory
    val getAnime: tachiyomi.domain.anime.interactor.GetAnime
    val getEpisodesByAnimeId: tachiyomi.domain.episode.interactor.GetEpisodesByAnimeId
    val updateEpisode: tachiyomi.domain.episode.interactor.UpdateEpisode
    // ANK <--
    val delayedTrackingStore: DelayedTrackingStore
    val imageSaver: ImageSaver
    val localSourceFileSystem: LocalSourceFileSystem
    val localCoverManager: LocalCoverManager
    val localFetchTypeManager: LocalFetchTypeManager
    val localBackgroundManager: LocalBackgroundManager
    val localEpisodeThumbnailManager: LocalEpisodeThumbnailManager
    val storageManager: StorageManager
    val externalIntents: ExternalIntents
    val connectionsManager: ConnectionsManager
    val backupRestoreStatus: BackupRestoreStatus
    val syncStatus: SyncStatus
    val libraryUpdateStatus: LibraryUpdateStatus
    val mpvConfig: MpvConfig
    val audioManager: AudioManager
    val brightnessManager: BrightnessManager
    val googleDriveService: GoogleDriveService

    fun inject(target: BackupRestoreJob)
    fun inject(target: DownloadJob)
    fun inject(target: LibraryUpdateJob)
    fun inject(target: MetadataUpdateJob)
    fun inject(target: SyncDataJob)
    fun inject(target: AppUpdateDownloadJob)

    fun inject(target: NotificationReceiver)

    @DependencyGraph.Factory
    fun interface Factory {
        fun create(@Provides application: Application): AppGraph
    }
}

@BindingContainer
object SerializationBindings {
    @Provides
    @SingleIn(AppScope::class)
    fun provideJson(): Json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    @Provides
    @SingleIn(AppScope::class)
    fun provideXml(): XML = XML {
        defaultPolicy {
            ignoreUnknownChildren()
        }
        autoPolymorphic = true
        xmlDeclMode = XmlDeclMode.Charset
        indent = 2
        xmlVersion = XmlVersion.XML10
    }

    @Provides
    @SingleIn(AppScope::class)
    fun provideProtoBuf(): ProtoBuf = ProtoBuf
}

@BindingContainer
object PreferenceBindings {
    @Provides
    @SingleIn(AppScope::class)
    fun providePreferenceStore(application: Application): PreferenceStore = AndroidPreferenceStore(application)

    @Provides
    @SingleIn(AppScope::class)
    fun provideStorageFolderProvider(application: Application): AndroidStorageFolderProvider = AndroidStorageFolderProvider(application)

    @Provides
    @SingleIn(AppScope::class)
    fun provideNetworkPreferences(store: PreferenceStore): NetworkPreferences = NetworkPreferences(
        preferenceStore = store,
        verboseLogging = isDebugBuildType,
    )

    @Provides
    @SingleIn(AppScope::class)
    fun provideSourcePreferences(store: PreferenceStore): SourcePreferences = SourcePreferences(store)

    @Provides
    @SingleIn(AppScope::class)
    fun provideSecurityPreferences(store: PreferenceStore): SecurityPreferences = SecurityPreferences(store)

    @Provides
    @SingleIn(AppScope::class)
    fun provideLibraryPreferences(store: PreferenceStore): LibraryPreferences = LibraryPreferences(store)

    @Provides
    @SingleIn(AppScope::class)
    fun provideUpdatesPreferences(store: PreferenceStore): UpdatesPreferences = UpdatesPreferences(store)

    @Provides
    @SingleIn(AppScope::class)
    fun provideHistoryPreferences(store: PreferenceStore): HistoryPreferences = HistoryPreferences(store)

    @Provides
    @SingleIn(AppScope::class)
    fun providePlayerPreferences(store: PreferenceStore): PlayerPreferences = PlayerPreferences(store)

    @Provides
    @SingleIn(AppScope::class)
    fun provideGesturePreferences(store: PreferenceStore): GesturePreferences = GesturePreferences(store)

    @Provides
    @SingleIn(AppScope::class)
    fun provideDecoderPreferences(store: PreferenceStore): DecoderPreferences = DecoderPreferences(store)

    @Provides
    @SingleIn(AppScope::class)
    fun provideSubtitlePreferences(store: PreferenceStore): SubtitlePreferences = SubtitlePreferences(store)

    @Provides
    @SingleIn(AppScope::class)
    fun provideAudioPreferences(store: PreferenceStore): AudioPreferences = AudioPreferences(store)

    @Provides
    @SingleIn(AppScope::class)
    fun provideAdvancedPlayerPreferences(store: PreferenceStore): AdvancedPlayerPreferences = AdvancedPlayerPreferences(store)

    @Provides
    @SingleIn(AppScope::class)
    fun provideTorrentServerPreferences(store: PreferenceStore): TorrentServerPreferences = TorrentServerPreferences(store)

    @Provides
    @SingleIn(AppScope::class)
    fun provideTrackPreferences(store: PreferenceStore): TrackPreferences = TrackPreferences(store)

    @Provides
    @SingleIn(AppScope::class)
    fun provideDownloadPreferences(store: PreferenceStore): DownloadPreferences = DownloadPreferences(store)

    @Provides
    @SingleIn(AppScope::class)
    fun provideBackupPreferences(store: PreferenceStore): BackupPreferences = BackupPreferences(store)

    @Provides
    @SingleIn(AppScope::class)
    fun provideStoragePreferences(folderProvider: AndroidStorageFolderProvider, store: PreferenceStore): StoragePreferences =
        StoragePreferences(folderProvider = folderProvider, preferenceStore = store)

    @Provides
    @SingleIn(AppScope::class)
    fun provideUiPreferences(store: PreferenceStore): UiPreferences = UiPreferences(store)

    @Provides
    @SingleIn(AppScope::class)
    fun provideBasePreferences(application: Application, store: PreferenceStore): BasePreferences = BasePreferences(application, store)

    @Provides
    @SingleIn(AppScope::class)
    fun provideConnectionsPreferences(store: PreferenceStore): ConnectionsPreferences = ConnectionsPreferences(store)

    @Provides
    @SingleIn(AppScope::class)
    fun provideWebhookPreferences(store: PreferenceStore): WebhookPreferences = WebhookPreferences(store)

    @Provides
    @SingleIn(AppScope::class)
    fun provideSyncPreferences(store: PreferenceStore): SyncPreferences = SyncPreferences(store)

    @Provides
    @SingleIn(AppScope::class)
    fun provideLocalHttpServerHolder(store: PreferenceStore): LocalHttpServerHolder = LocalHttpServerHolder(store)

    @Provides
    @SingleIn(AppScope::class)
    fun provideCastSubtitlePreferences(store: PreferenceStore): CastSubtitlePreferences = CastSubtitlePreferences(store)

    @Provides
    @SingleIn(AppScope::class)
    fun provideDelegateSourcePreferences(store: PreferenceStore): DelegateSourcePreferences = DelegateSourcePreferences(preferenceStore = store)

    @Provides
    @SingleIn(AppScope::class)
    fun provideExhPreferences(store: PreferenceStore): ExhPreferences = ExhPreferences(store)
}
// ANK <--
