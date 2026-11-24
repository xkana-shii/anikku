package eu.kanade.tachiyomi.di

import android.app.Application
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
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.tachiyomi.core.security.SecurityPreferences
import eu.kanade.tachiyomi.network.NetworkPreferences
import eu.kanade.tachiyomi.torrentServer.TorrentServerPreferences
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
import tachiyomi.domain.backup.service.BackupPreferences
import tachiyomi.domain.download.service.DownloadPreferences
import tachiyomi.domain.history.service.HistoryPreferences
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.storage.service.StoragePreferences
import tachiyomi.domain.updates.service.UpdatesPreferences

// ANK -->
/**
 * The application's dependency graph. Bindings move here in stages. Each migrated singleton is owned by
 * this graph, and the Injekt modules resolve that same instance, so existing consumers and extensions
 * calling `Injekt.get` keep working and no singleton exists twice.
 */
@DependencyGraph(AppScope::class, bindingContainers = [SerializationBindings::class, PreferenceBindings::class])
interface AppGraph {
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
