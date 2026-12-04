package eu.kanade.tachiyomi.di

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import androidx.core.content.getSystemService
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import animiru.feature.mpvfiles.MpvConfig
import app.cash.sqldelight.db.SqlDriver
import com.eygraber.sqldelight.androidx.driver.AndroidxSqliteConcurrencyModel.MultipleReadersSingleWriter
import com.eygraber.sqldelight.androidx.driver.AndroidxSqliteConfiguration
import com.eygraber.sqldelight.androidx.driver.AndroidxSqliteConnectionFactory
import com.eygraber.sqldelight.androidx.driver.AndroidxSqliteDatabaseType
import com.eygraber.sqldelight.androidx.driver.AndroidxSqliteDriver
import com.eygraber.sqldelight.androidx.driver.FileProvider
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.BindingContainer
import dev.zacsweers.metro.Provides
import dev.zacsweers.metro.SingleIn
import eu.kanade.domain.extension.interactor.TrustExtension
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.sync.SyncPreferences
import eu.kanade.domain.track.store.DelayedTrackingStore
import eu.kanade.tachiyomi.core.security.SecurityPreferences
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
import eu.kanade.tachiyomi.data.track.TrackerDependencies
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.network.JavaScriptEngine
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.network.NetworkPreferences
import eu.kanade.tachiyomi.source.AndroidSourceManager
import eu.kanade.tachiyomi.ui.player.ExternalIntents
import eu.kanade.tachiyomi.ui.player.domain.AudioManager
import eu.kanade.tachiyomi.ui.player.domain.BrightnessManager
import eu.kanade.tachiyomi.ui.player.settings.AdvancedPlayerPreferences
import eu.kanade.tachiyomi.util.system.isDebugBuildType
import mihon.core.archive.CbzCrypto
import net.zetetic.database.sqlcipher.driver.SQLCipherDriver
import tachiyomi.data.AndroidDatabaseHandler
import tachiyomi.data.Animes
import tachiyomi.data.Database
import tachiyomi.data.DatabaseHandler
import tachiyomi.data.DateColumnAdapter
import tachiyomi.data.FetchTypeColumnAdapter
import tachiyomi.data.History
import tachiyomi.data.StringListColumnAdapter
import tachiyomi.data.UpdateStrategyColumnAdapter
import tachiyomi.domain.category.interactor.GetCategories
import tachiyomi.domain.custombuttons.interactor.GetCustomButtons
import tachiyomi.domain.download.service.DownloadPreferences
import tachiyomi.domain.manga.interactor.GetMergedReferencesById
import tachiyomi.domain.source.repository.StubSourceRepository
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.storage.service.StorageManager
import tachiyomi.domain.storage.service.StoragePreferences
import tachiyomi.source.local.LocalFetchTypeManager
import tachiyomi.source.local.image.LocalBackgroundManager
import tachiyomi.source.local.image.LocalCoverManager
import tachiyomi.source.local.image.LocalEpisodeThumbnailManager
import tachiyomi.source.local.io.LocalSourceFileSystem
import uy.kohesive.injekt.Injekt

// SY -->
private const val LEGACY_DATABASE_NAME = "tachiyomi.animedb"

// ANK -->
private const val DATABASE_BUSY_TIMEOUT_MS = 3000
// ANK <--
// SY <--

// ANK -->
/**
 * App-wide infrastructure. Every provider is lazy, so startup order is unchanged. Classes whose
 * dependencies are not in [AppGraph] yet resolve them through Injekt, which shares the same instances.
 */
@BindingContainer
object InfrastructureBindings {
    @Provides
    fun provideContext(application: Application): Context = application

    // ANK -->
    /**
     * SQLDelight over the AndroidX SQLite driver, as in Mihon 8c480c635 and 38e93086c, TachiyomiSY cd52aad08 and
     * Komikku 8efcaecbc. Unencrypted databases use the bundled SQLite; encrypted ones keep the same file and password
     * through SQLCipher's own AndroidX driver. Every pooled connection gets a busy timeout, and WAL lets one writer
     * run beside the readers. Low-RAM devices get one reader instead of four, since each connection has its own cache.
     */
    @Provides
    @SingleIn(AppScope::class)
    fun provideSqlDriver(application: Application, securityPreferences: SecurityPreferences): SqlDriver {
        val isLowRam = application.getSystemService<ActivityManager>()?.isLowRamDevice == true
        val configuration = AndroidxSqliteConfiguration(
            // Android Studio's Database Inspector holds a connection while a cached statement stays open
            cacheSize = if (isDebugBuildType) 0 else 25,
            isForeignKeyConstraintsEnabled = true,
            concurrencyModel = MultipleReadersSingleWriter(isWal = true, walCount = if (isLowRam) 1 else 4),
        )
        // SY -->
        val encrypted = securityPreferences.encryptDatabase().get()
        if (encrypted) {
            System.loadLibrary("sqlcipher")
        }
        // SY <--
        val sqliteDriver = if (encrypted) {
            SQLCipherDriver(CbzCrypto.getDecryptedPasswordSql(), null, null)
        } else {
            BundledSQLiteDriver()
        }
        return AndroidxSqliteDriver(
            connectionFactory = object : AndroidxSqliteConnectionFactory {
                override val driver: SQLiteDriver = sqliteDriver

                override fun createConnection(name: String): SQLiteConnection {
                    return driver.open(name).apply {
                        execSQL("PRAGMA busy_timeout = $DATABASE_BUSY_TIMEOUT_MS")
                    }
                }
            },
            databaseType = AndroidxSqliteDatabaseType.FileProvider(
                application,
                if (encrypted) CbzCrypto.DATABASE_NAME else LEGACY_DATABASE_NAME,
            ),
            schema = Database.Schema,
            configuration = configuration,
        )
    }
    // ANK <--

    @Provides
    @SingleIn(AppScope::class)
    fun provideDatabase(driver: SqlDriver): Database = Database(
        driver = driver,
        historyAdapter = History.Adapter(
            last_seenAdapter = DateColumnAdapter,
        ),
        animesAdapter = Animes.Adapter(
            genreAdapter = StringListColumnAdapter,
            update_strategyAdapter = UpdateStrategyColumnAdapter,
            // AY -->
            fetch_typeAdapter = FetchTypeColumnAdapter,
            // <-- AY
            // ANK -->
            custom_genreAdapter = StringListColumnAdapter,
            // ANK <--
        ),
    )

    @Provides
    @SingleIn(AppScope::class)
    fun provideDatabaseHandler(database: Database): DatabaseHandler =
        AndroidDatabaseHandler(database)

    @Provides
    @SingleIn(AppScope::class)
    fun provideCoverCache(application: Application): CoverCache = CoverCache(application)

    @Provides
    @SingleIn(AppScope::class)
    fun provideBackgroundCache(application: Application): BackgroundCache = BackgroundCache(application)

    @Provides
    @SingleIn(AppScope::class)
    fun provideNetworkHelper(application: Application, preferences: NetworkPreferences): NetworkHelper =
        NetworkHelper(application, preferences, isDebugBuildType)

    @Provides
    @SingleIn(AppScope::class)
    fun provideJavaScriptEngine(application: Application): JavaScriptEngine = JavaScriptEngine(application)

    @Provides
    @SingleIn(AppScope::class)
    fun provideSourceManager(
        application: Application,
        extensionManager: ExtensionManager,
        stubSourceRepository: StubSourceRepository,
        downloadManager: Lazy<DownloadManager>,
        sourcePreferences: SourcePreferences,
        getMergedReferencesById: GetMergedReferencesById,
        localFileSystem: LocalSourceFileSystem,
        localCoverManager: LocalCoverManager,
        localBackgroundManager: LocalBackgroundManager,
        localThumbnailManager: LocalEpisodeThumbnailManager,
        localFetchTypeManager: LocalFetchTypeManager,
    ): SourceManager = AndroidSourceManager(
        application,
        extensionManager,
        stubSourceRepository,
        downloadManager,
        sourcePreferences,
        getMergedReferencesById,
        localFileSystem,
        localCoverManager,
        localBackgroundManager,
        localThumbnailManager,
        localFetchTypeManager,
    )

    @Provides
    @SingleIn(AppScope::class)
    fun provideExtensionManager(
        application: Application,
        preferences: SourcePreferences,
        trustExtension: TrustExtension,
    ): ExtensionManager = ExtensionManager(application, preferences, trustExtension)

    @Provides
    @SingleIn(AppScope::class)
    fun provideDownloadProvider(
        application: Application,
        storageManager: StorageManager,
        localFileSystem: LocalSourceFileSystem,
    ): DownloadProvider = DownloadProvider(application, storageManager, localFileSystem)

    @Provides
    @SingleIn(AppScope::class)
    fun provideDownloadManager(
        application: Application,
        storageManager: StorageManager,
        provider: DownloadProvider,
        cache: DownloadCache,
        getCategories: GetCategories,
        sourceManager: SourceManager,
        downloadPreferences: DownloadPreferences,
    ): DownloadManager =
        DownloadManager(application, storageManager, provider, cache, getCategories, sourceManager, downloadPreferences)

    @Provides
    @SingleIn(AppScope::class)
    fun provideDownloadCache(
        application: Application,
        provider: DownloadProvider,
        sourceManager: SourceManager,
        extensionManager: ExtensionManager,
        storageManager: StorageManager,
        downloadPreferences: DownloadPreferences,
    ): DownloadCache =
        DownloadCache(application, provider, sourceManager, extensionManager, storageManager, downloadPreferences)

    @Provides
    @SingleIn(AppScope::class)
    fun provideTrackerManager(deps: TrackerDependencies): TrackerManager = TrackerManager(deps)

    @Provides
    @SingleIn(AppScope::class)
    fun provideDelayedTrackingStore(application: Application): DelayedTrackingStore = DelayedTrackingStore(application)

    @Provides
    @SingleIn(AppScope::class)
    fun provideImageSaver(application: Application): ImageSaver = ImageSaver(application)

    @Provides
    @SingleIn(AppScope::class)
    fun provideLocalSourceFileSystem(storageManager: StorageManager): LocalSourceFileSystem =
        LocalSourceFileSystem(storageManager)

    @Provides
    @SingleIn(AppScope::class)
    fun provideLocalCoverManager(application: Application, fileSystem: LocalSourceFileSystem): LocalCoverManager =
        LocalCoverManager(application, fileSystem)

    @Provides
    @SingleIn(AppScope::class)
    fun provideLocalFetchTypeManager(application: Application, fileSystem: LocalSourceFileSystem): LocalFetchTypeManager =
        LocalFetchTypeManager(application, fileSystem)

    @Provides
    @SingleIn(AppScope::class)
    fun provideLocalBackgroundManager(application: Application, fileSystem: LocalSourceFileSystem): LocalBackgroundManager =
        LocalBackgroundManager(application, fileSystem)

    @Provides
    @SingleIn(AppScope::class)
    fun provideLocalEpisodeThumbnailManager(
        application: Application,
        fileSystem: LocalSourceFileSystem,
    ): LocalEpisodeThumbnailManager = LocalEpisodeThumbnailManager(application, fileSystem)

    @Provides
    @SingleIn(AppScope::class)
    fun provideStorageManager(application: Application, preferences: StoragePreferences): StorageManager =
        StorageManager(application, preferences)

    @Provides
    @SingleIn(AppScope::class)
    fun provideExternalIntents(): ExternalIntents = ExternalIntents()

    @Provides
    @SingleIn(AppScope::class)
    fun provideConnectionsManager(): ConnectionsManager = ConnectionsManager()

    @Provides
    @SingleIn(AppScope::class)
    fun provideBackupRestoreStatus(): BackupRestoreStatus = BackupRestoreStatus()

    @Provides
    @SingleIn(AppScope::class)
    fun provideSyncStatus(): SyncStatus = SyncStatus()

    @Provides
    @SingleIn(AppScope::class)
    fun provideLibraryUpdateStatus(): LibraryUpdateStatus = LibraryUpdateStatus()

    @Provides
    @SingleIn(AppScope::class)
    fun provideMpvConfig(
        application: Application,
        storageManager: StorageManager,
        advancedPlayerPreferences: AdvancedPlayerPreferences,
        getCustomButtons: GetCustomButtons,
    ): MpvConfig = MpvConfig(application, storageManager, advancedPlayerPreferences, getCustomButtons)

    @Provides
    @SingleIn(AppScope::class)
    fun provideAudioManager(application: Application): AudioManager = AudioManager(application)

    @Provides
    @SingleIn(AppScope::class)
    fun provideBrightnessManager(application: Application): BrightnessManager = BrightnessManager(application)

    @Provides
    @SingleIn(AppScope::class)
    fun provideGoogleDriveService(application: Application, syncPreferences: SyncPreferences): GoogleDriveService =
        GoogleDriveService(application, syncPreferences)
}
// ANK <--
