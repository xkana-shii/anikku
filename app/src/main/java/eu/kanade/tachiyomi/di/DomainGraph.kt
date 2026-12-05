package eu.kanade.tachiyomi.di

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.BindingContainer
import dev.zacsweers.metro.Provides
import dev.zacsweers.metro.SingleIn
import eu.kanade.domain.anime.interactor.SetAnimeViewerFlags
import eu.kanade.domain.anime.interactor.SyncSeasonsWithSource
import eu.kanade.domain.chapter.interactor.GetAvailableScanlators
import eu.kanade.domain.chapter.interactor.SetReadStatus
import eu.kanade.domain.chapter.interactor.SyncChaptersWithSource
import eu.kanade.domain.download.interactor.DeleteDownload
import eu.kanade.domain.extension.interactor.GetExtensionLanguages
import eu.kanade.domain.extension.interactor.GetExtensionSources
import eu.kanade.domain.extension.interactor.GetExtensionsByType
import eu.kanade.domain.extension.interactor.TrustExtension
import eu.kanade.domain.manga.interactor.CreateSortTag
import eu.kanade.domain.manga.interactor.DeleteSortTag
import eu.kanade.domain.manga.interactor.GetExcludedScanlators
import eu.kanade.domain.manga.interactor.GetSortTag
import eu.kanade.domain.manga.interactor.GetStructuredRelations
import eu.kanade.domain.manga.interactor.ReorderSortTag
import eu.kanade.domain.manga.interactor.SetExcludedScanlators
import eu.kanade.domain.manga.interactor.SmartSearchMerge
import eu.kanade.domain.manga.interactor.UpdateManga
import eu.kanade.domain.source.interactor.CreateSourceCategory
import eu.kanade.domain.source.interactor.DeleteSourceCategory
import eu.kanade.domain.source.interactor.GetEnabledSources
import eu.kanade.domain.source.interactor.GetExhSavedSearch
import eu.kanade.domain.source.interactor.GetIncognitoState
import eu.kanade.domain.source.interactor.GetLanguagesWithSources
import eu.kanade.domain.source.interactor.GetShowLatest
import eu.kanade.domain.source.interactor.GetSourceCategories
import eu.kanade.domain.source.interactor.GetSourcesWithFavoriteCount
import eu.kanade.domain.source.interactor.RenameSourceCategory
import eu.kanade.domain.source.interactor.SetMigrateSorting
import eu.kanade.domain.source.interactor.SetSourceCategories
import eu.kanade.domain.source.interactor.SourceMemos
import eu.kanade.domain.source.interactor.ToggleIncognito
import eu.kanade.domain.source.interactor.ToggleLanguage
import eu.kanade.domain.source.interactor.ToggleSource
import eu.kanade.domain.source.interactor.ToggleSourcePin
import eu.kanade.domain.sync.SyncPreferences
import eu.kanade.domain.track.interactor.AddTracks
import eu.kanade.domain.track.interactor.RefreshTracks
import eu.kanade.domain.track.interactor.SyncChapterProgressWithTrack
import eu.kanade.domain.track.interactor.TrackChapter
import eu.kanade.domain.track.interactor.UpdateTracks
import eu.kanade.tachiyomi.data.webhook.WebhookNotifier
import eu.kanade.tachiyomi.ui.player.domain.TrackSelect
import exh.search.SearchEngine
import mihon.data.repository.ExtensionRepoRepositoryImpl
import mihon.domain.chapter.interactor.FilterChaptersForDownload
import mihon.domain.extensionrepo.interactor.CreateExtensionRepo
import mihon.domain.extensionrepo.interactor.DeleteExtensionRepo
import mihon.domain.extensionrepo.interactor.GetExtensionRepo
import mihon.domain.extensionrepo.interactor.GetExtensionRepoCount
import mihon.domain.extensionrepo.interactor.ReplaceExtensionRepo
import mihon.domain.extensionrepo.interactor.UpdateExtensionRepo
import mihon.domain.extensionrepo.repository.ExtensionRepoRepository
import mihon.domain.extensionrepo.service.ExtensionRepoService
import mihon.domain.migration.usecases.MigrateMangaUseCase
import mihon.domain.upcoming.interactor.GetUpcomingManga
import tachiyomi.data.category.CategoryRepositoryImpl
import tachiyomi.data.chapter.ChapterRepositoryImpl
import tachiyomi.data.custombutton.CustomButtonRepositoryImpl
import tachiyomi.data.download.PendingDownloadDeletionRepositoryImpl
import tachiyomi.data.history.HistoryRepositoryImpl
import tachiyomi.data.libraryUpdateError.LibraryUpdateErrorRepositoryImpl
import tachiyomi.data.libraryUpdateError.LibraryUpdateErrorWithRelationsRepositoryImpl
import tachiyomi.data.libraryUpdateErrorMessage.LibraryUpdateErrorMessageRepositoryImpl
import tachiyomi.data.manga.MangaMergeRepositoryImpl
import tachiyomi.data.manga.MangaRepositoryImpl
import tachiyomi.data.manga.SourceMemoRepositoryImpl
import tachiyomi.data.release.ReleaseServiceImpl
import tachiyomi.data.source.FeedSavedSearchRepositoryImpl
import tachiyomi.data.source.SavedSearchRepositoryImpl
import tachiyomi.data.source.SourceRepositoryImpl
import tachiyomi.data.source.StubSourceRepositoryImpl
import tachiyomi.data.sync.SyncRepositoryImpl
import tachiyomi.data.track.TrackRepositoryImpl
import tachiyomi.data.updates.UpdatesRepositoryImpl
import tachiyomi.domain.anime.interactor.SetAnimeSeasonFlags
import tachiyomi.domain.category.interactor.CreateCategoryWithName
import tachiyomi.domain.category.interactor.DeleteCategory
import tachiyomi.domain.category.interactor.GetCategories
import tachiyomi.domain.category.interactor.HideCategory
import tachiyomi.domain.category.interactor.RenameCategory
import tachiyomi.domain.category.interactor.ReorderCategory
import tachiyomi.domain.category.interactor.ResetCategoryFlags
import tachiyomi.domain.category.interactor.SetDisplayMode
import tachiyomi.domain.category.interactor.SetMangaCategories
import tachiyomi.domain.category.interactor.SetSortModeForCategory
import tachiyomi.domain.category.interactor.UpdateCategory
import tachiyomi.domain.category.repository.CategoryRepository
import tachiyomi.domain.chapter.interactor.DeleteChapters
import tachiyomi.domain.chapter.interactor.GetChapter
import tachiyomi.domain.chapter.interactor.GetChapterByUrl
import tachiyomi.domain.chapter.interactor.GetChapterByUrlAndMangaId
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.chapter.interactor.GetMergedChaptersByMangaId
import tachiyomi.domain.chapter.interactor.SetMangaDefaultChapterFlags
import tachiyomi.domain.chapter.interactor.ShouldUpdateDbChapter
import tachiyomi.domain.chapter.interactor.UpdateChapter
import tachiyomi.domain.chapter.repository.ChapterRepository
import tachiyomi.domain.custombuttons.interactor.CreateCustomButton
import tachiyomi.domain.custombuttons.interactor.DeleteCustomButton
import tachiyomi.domain.custombuttons.interactor.GetCustomButtons
import tachiyomi.domain.custombuttons.interactor.ReorderCustomButton
import tachiyomi.domain.custombuttons.interactor.ToggleFavoriteCustomButton
import tachiyomi.domain.custombuttons.interactor.UpdateCustomButton
import tachiyomi.domain.custombuttons.repository.CustomButtonRepository
import tachiyomi.domain.download.repository.PendingDownloadDeletionRepository
import tachiyomi.domain.history.interactor.GetHistory
import tachiyomi.domain.history.interactor.GetNextChapters
import tachiyomi.domain.history.interactor.GetTotalReadDuration
import tachiyomi.domain.history.interactor.RemoveHistory
import tachiyomi.domain.history.interactor.UpsertHistory
import tachiyomi.domain.history.repository.HistoryRepository
import tachiyomi.domain.libraryUpdateError.interactor.DeleteLibraryUpdateErrors
import tachiyomi.domain.libraryUpdateError.interactor.GetLibraryUpdateErrorWithRelations
import tachiyomi.domain.libraryUpdateError.interactor.GetLibraryUpdateErrors
import tachiyomi.domain.libraryUpdateError.interactor.InsertLibraryUpdateErrors
import tachiyomi.domain.libraryUpdateError.repository.LibraryUpdateErrorRepository
import tachiyomi.domain.libraryUpdateError.repository.LibraryUpdateErrorWithRelationsRepository
import tachiyomi.domain.libraryUpdateErrorMessage.interactor.DeleteLibraryUpdateErrorMessages
import tachiyomi.domain.libraryUpdateErrorMessage.interactor.GetLibraryUpdateErrorMessages
import tachiyomi.domain.libraryUpdateErrorMessage.interactor.InsertLibraryUpdateErrorMessages
import tachiyomi.domain.libraryUpdateErrorMessage.repository.LibraryUpdateErrorMessageRepository
import tachiyomi.domain.manga.interactor.DeleteByMergeId
import tachiyomi.domain.manga.interactor.DeleteMangaById
import tachiyomi.domain.manga.interactor.DeleteMergeById
import tachiyomi.domain.manga.interactor.FetchInterval
import tachiyomi.domain.manga.interactor.GetAllManga
import tachiyomi.domain.manga.interactor.GetDuplicateLibraryManga
import tachiyomi.domain.manga.interactor.GetFavorites
import tachiyomi.domain.manga.interactor.GetLibraryManga
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.interactor.GetMangaBySource
import tachiyomi.domain.manga.interactor.GetMangaByUrlAndSourceId
import tachiyomi.domain.manga.interactor.GetMangaWithChaptersAndSeasons
import tachiyomi.domain.manga.interactor.GetMergedManga
import tachiyomi.domain.manga.interactor.GetMergedMangaById
import tachiyomi.domain.manga.interactor.GetMergedMangaForDownloading
import tachiyomi.domain.manga.interactor.GetMergedReferencesById
import tachiyomi.domain.manga.interactor.GetReadMangaNotInLibraryView
import tachiyomi.domain.manga.interactor.InsertMergedReference
import tachiyomi.domain.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.manga.interactor.ResetViewerFlags
import tachiyomi.domain.manga.interactor.SetCustomMangaInfo
import tachiyomi.domain.manga.interactor.SetMangaChapterFlags
import tachiyomi.domain.manga.interactor.UpdateMangaNotes
import tachiyomi.domain.manga.interactor.UpdateMergedSettings
import tachiyomi.domain.manga.repository.MangaMergeRepository
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.manga.repository.SourceMemoRepository
import tachiyomi.domain.release.interactor.GetApplicationRelease
import tachiyomi.domain.release.service.ReleaseService
import tachiyomi.domain.season.interactor.GetAnimeSeasonsByParentId
import tachiyomi.domain.season.interactor.SetAnimeDefaultSeasonFlags
import tachiyomi.domain.season.interactor.ShouldUpdateDbSeason
import tachiyomi.domain.source.interactor.CountFeedSavedSearchBySourceId
import tachiyomi.domain.source.interactor.CountFeedSavedSearchGlobal
import tachiyomi.domain.source.interactor.DeleteFeedSavedSearchById
import tachiyomi.domain.source.interactor.DeleteSavedSearchById
import tachiyomi.domain.source.interactor.GetFeedSavedSearchBySourceId
import tachiyomi.domain.source.interactor.GetFeedSavedSearchGlobal
import tachiyomi.domain.source.interactor.GetRemoteManga
import tachiyomi.domain.source.interactor.GetSavedSearchById
import tachiyomi.domain.source.interactor.GetSavedSearchBySourceId
import tachiyomi.domain.source.interactor.GetSavedSearchBySourceIdFeed
import tachiyomi.domain.source.interactor.GetSavedSearchGlobalFeed
import tachiyomi.domain.source.interactor.GetSourcesWithNonLibraryManga
import tachiyomi.domain.source.interactor.InsertFeedSavedSearch
import tachiyomi.domain.source.interactor.InsertSavedSearch
import tachiyomi.domain.source.interactor.ReorderFeed
import tachiyomi.domain.source.repository.FeedSavedSearchRepository
import tachiyomi.domain.source.repository.SavedSearchRepository
import tachiyomi.domain.source.repository.SourceRepository
import tachiyomi.domain.source.repository.StubSourceRepository
import tachiyomi.domain.sync.SyncDeletionTracker
import tachiyomi.domain.sync.SyncRepository
import tachiyomi.domain.track.interactor.DeleteTrack
import tachiyomi.domain.track.interactor.GetTracks
import tachiyomi.domain.track.interactor.GetTracksPerManga
import tachiyomi.domain.track.interactor.InsertTrack
import tachiyomi.domain.track.repository.TrackRepository
import tachiyomi.domain.updates.interactor.GetUpdates
import tachiyomi.domain.updates.repository.UpdatesRepository
import xyz.nulldev.ts.api.http.serializer.FilterSerializer

// ANK -->
/** Repositories and interactors. Interactors stay unscoped, so each request gets a new instance as before. */
interface DomainGraph {
    val categoryRepository: CategoryRepository
    val getCategories: GetCategories
    val resetCategoryFlags: ResetCategoryFlags
    val setDisplayMode: SetDisplayMode
    val setSortModeForCategory: SetSortModeForCategory
    val createCategoryWithName: CreateCategoryWithName
    val renameCategory: RenameCategory
    val reorderCategory: ReorderCategory
    val updateCategory: UpdateCategory
    val deleteCategory: DeleteCategory
    val hideCategory: HideCategory
    val mangaRepository: MangaRepository
    val getDuplicateLibraryManga: GetDuplicateLibraryManga
    val getFavorites: GetFavorites
    val getLibraryManga: GetLibraryManga
    val getMangaByUrlAndSourceId: GetMangaByUrlAndSourceId
    val getManga: GetManga
    val getStructuredRelations: GetStructuredRelations
    val getNextChapters: GetNextChapters
    val getUpcomingManga: GetUpcomingManga
    val resetViewerFlags: ResetViewerFlags
    val setMangaChapterFlags: SetMangaChapterFlags
    val fetchInterval: FetchInterval
    val setMangaDefaultChapterFlags: SetMangaDefaultChapterFlags
    val setAnimeViewerFlags: SetAnimeViewerFlags
    val networkToLocalManga: NetworkToLocalManga
    val updateManga: UpdateManga
    val updateMangaNotes: UpdateMangaNotes
    val setMangaCategories: SetMangaCategories
    val getExcludedScanlators: GetExcludedScanlators
    val sourceMemos: SourceMemos // ANK
    val setExcludedScanlators: SetExcludedScanlators
    val migrateMangaUseCase: MigrateMangaUseCase
    val getMangaWithChaptersAndSeasons: GetMangaWithChaptersAndSeasons
    val getAnimeSeasonsByParentId: GetAnimeSeasonsByParentId
    val setAnimeSeasonFlags: SetAnimeSeasonFlags
    val setAnimeDefaultSeasonFlags: SetAnimeDefaultSeasonFlags
    val shouldUpdateDbSeason: ShouldUpdateDbSeason
    val syncSeasonsWithSource: SyncSeasonsWithSource
    val releaseService: ReleaseService
    val getApplicationRelease: GetApplicationRelease
    val trackRepository: TrackRepository
    val trackChapter: TrackChapter
    val updateTracks: UpdateTracks
    val webhookNotifier: WebhookNotifier
    val addTracks: AddTracks
    val refreshTracks: RefreshTracks
    val deleteTrack: DeleteTrack
    val getTracksPerManga: GetTracksPerManga
    val getTracks: GetTracks
    val insertTrack: InsertTrack
    val syncChapterProgressWithTrack: SyncChapterProgressWithTrack
    val chapterRepository: ChapterRepository
    val getChapter: GetChapter
    val getChaptersByMangaId: GetChaptersByMangaId
    val getChapterByUrlAndMangaId: GetChapterByUrlAndMangaId
    val updateChapter: UpdateChapter
    val setReadStatus: SetReadStatus
    val shouldUpdateDbChapter: ShouldUpdateDbChapter
    val syncChaptersWithSource: SyncChaptersWithSource
    val getAvailableScanlators: GetAvailableScanlators
    val filterChaptersForDownload: FilterChaptersForDownload
    val historyRepository: HistoryRepository
    // ANK -->
    val syncRepository: SyncRepository
    val syncDeletionTracker: SyncDeletionTracker
    // ANK <--
    val getHistory: GetHistory
    val upsertHistory: UpsertHistory
    val removeHistory: RemoveHistory
    val getTotalReadDuration: GetTotalReadDuration
    val deleteDownload: DeleteDownload
    val getExtensionsByType: GetExtensionsByType
    val getExtensionSources: GetExtensionSources
    val getExtensionLanguages: GetExtensionLanguages
    val updatesRepository: UpdatesRepository
    val getUpdates: GetUpdates
    val sourceRepository: SourceRepository
    val stubSourceRepository: StubSourceRepository
    val getEnabledSources: GetEnabledSources
    val getLanguagesWithSources: GetLanguagesWithSources
    val getRemoteManga: GetRemoteManga
    val getSourcesWithFavoriteCount: GetSourcesWithFavoriteCount
    val getSourcesWithNonLibraryManga: GetSourcesWithNonLibraryManga
    val setMigrateSorting: SetMigrateSorting
    val toggleLanguage: ToggleLanguage
    val toggleSource: ToggleSource
    val toggleSourcePin: ToggleSourcePin
    val trustExtension: TrustExtension
    val extensionRepoRepository: ExtensionRepoRepository
    val extensionRepoService: ExtensionRepoService
    val getExtensionRepo: GetExtensionRepo
    val getExtensionRepoCount: GetExtensionRepoCount
    val createExtensionRepo: CreateExtensionRepo
    val deleteExtensionRepo: DeleteExtensionRepo
    val replaceExtensionRepo: ReplaceExtensionRepo
    val updateExtensionRepo: UpdateExtensionRepo
    val toggleIncognito: ToggleIncognito
    val getIncognitoState: GetIncognitoState
    val customButtonRepository: CustomButtonRepository
    val createCustomButton: CreateCustomButton
    val deleteCustomButton: DeleteCustomButton
    val getCustomButtons: GetCustomButtons
    val updateCustomButton: UpdateCustomButton
    val reorderCustomButton: ReorderCustomButton
    val toggleFavoriteCustomButton: ToggleFavoriteCustomButton
    val trackSelect: TrackSelect
    val libraryUpdateErrorWithRelationsRepository: LibraryUpdateErrorWithRelationsRepository
    val getLibraryUpdateErrorWithRelations: GetLibraryUpdateErrorWithRelations
    val libraryUpdateErrorMessageRepository: LibraryUpdateErrorMessageRepository
    val getLibraryUpdateErrorMessages: GetLibraryUpdateErrorMessages
    val deleteLibraryUpdateErrorMessages: DeleteLibraryUpdateErrorMessages
    val insertLibraryUpdateErrorMessages: InsertLibraryUpdateErrorMessages
    val libraryUpdateErrorRepository: LibraryUpdateErrorRepository
    val getLibraryUpdateErrors: GetLibraryUpdateErrors
    val deleteLibraryUpdateErrors: DeleteLibraryUpdateErrors
    val insertLibraryUpdateErrors: InsertLibraryUpdateErrors
    val getShowLatest: GetShowLatest
    val setSourceCategories: SetSourceCategories
    val getAllManga: GetAllManga
    val getMangaBySource: GetMangaBySource
    val deleteChapters: DeleteChapters
    val deleteMangaById: DeleteMangaById
    val filterSerializer: FilterSerializer
    val getChapterByUrl: GetChapterByUrl
    val getSourceCategories: GetSourceCategories
    val createSourceCategory: CreateSourceCategory
    val renameSourceCategory: RenameSourceCategory
    val deleteSourceCategory: DeleteSourceCategory
    val getSortTag: GetSortTag
    val createSortTag: CreateSortTag
    val deleteSortTag: DeleteSortTag
    val reorderSortTag: ReorderSortTag
    val searchEngine: SearchEngine
    val getReadMangaNotInLibraryView: GetReadMangaNotInLibraryView
    val mangaMergeRepository: MangaMergeRepository
    val getMergedManga: GetMergedManga
    val getMergedMangaById: GetMergedMangaById
    val getMergedReferencesById: GetMergedReferencesById
    val getMergedChaptersByMangaId: GetMergedChaptersByMangaId
    val insertMergedReference: InsertMergedReference
    val updateMergedSettings: UpdateMergedSettings
    val deleteByMergeId: DeleteByMergeId
    val deleteMergeById: DeleteMergeById
    val getMergedMangaForDownloading: GetMergedMangaForDownloading
    val smartSearchMerge: SmartSearchMerge
    val savedSearchRepository: SavedSearchRepository
    val getSavedSearchById: GetSavedSearchById
    val getSavedSearchBySourceId: GetSavedSearchBySourceId
    val deleteSavedSearchById: DeleteSavedSearchById
    val insertSavedSearch: InsertSavedSearch
    val getExhSavedSearch: GetExhSavedSearch
    val feedSavedSearchRepository: FeedSavedSearchRepository
    val insertFeedSavedSearch: InsertFeedSavedSearch
    val deleteFeedSavedSearchById: DeleteFeedSavedSearchById
    val getFeedSavedSearchGlobal: GetFeedSavedSearchGlobal
    val getFeedSavedSearchBySourceId: GetFeedSavedSearchBySourceId
    val countFeedSavedSearchGlobal: CountFeedSavedSearchGlobal
    val countFeedSavedSearchBySourceId: CountFeedSavedSearchBySourceId
    val getSavedSearchGlobalFeed: GetSavedSearchGlobalFeed
    val getSavedSearchBySourceIdFeed: GetSavedSearchBySourceIdFeed
    val reorderFeed: ReorderFeed
    val setCustomMangaInfo: SetCustomMangaInfo
}

@BindingContainer
object DomainBindings {
    @Provides
    @SingleIn(AppScope::class)
    fun bindCategoryRepository(implementation: CategoryRepositoryImpl): CategoryRepository = implementation

    @Provides
    @SingleIn(AppScope::class)
    fun bindMangaRepository(implementation: MangaRepositoryImpl): MangaRepository = implementation

    // ANK -->
    @Provides
    fun bindSourceMemoRepository(implementation: SourceMemoRepositoryImpl): SourceMemoRepository = implementation
    // ANK <--

    @Provides
    @SingleIn(AppScope::class)
    fun bindReleaseService(implementation: ReleaseServiceImpl): ReleaseService = implementation

    @Provides
    @SingleIn(AppScope::class)
    fun bindTrackRepository(implementation: TrackRepositoryImpl): TrackRepository = implementation

    @Provides
    @SingleIn(AppScope::class)
    fun bindChapterRepository(implementation: ChapterRepositoryImpl): ChapterRepository = implementation

    @Provides
    @SingleIn(AppScope::class)
    fun bindHistoryRepository(implementation: HistoryRepositoryImpl): HistoryRepository = implementation

    // ANK -->
    @Provides
    @SingleIn(AppScope::class)
    fun bindSyncRepository(implementation: SyncRepositoryImpl): SyncRepository = implementation

    /** Deletions are queued for the SyncYomi server while it is the sync service. */
    @Provides
    @SingleIn(AppScope::class)
    fun provideSyncDeletionTracker(syncPreferences: SyncPreferences): SyncDeletionTracker =
        SyncDeletionTracker { syncPreferences.tracksDeletions() }
    // ANK <--

    @Provides
    @SingleIn(AppScope::class)
    fun bindUpdatesRepository(implementation: UpdatesRepositoryImpl): UpdatesRepository = implementation

    @Provides
    @SingleIn(AppScope::class)
    fun bindSourceRepository(implementation: SourceRepositoryImpl): SourceRepository = implementation

    @Provides
    @SingleIn(AppScope::class)
    fun bindStubSourceRepository(implementation: StubSourceRepositoryImpl): StubSourceRepository = implementation

    @Provides
    @SingleIn(AppScope::class)
    fun bindExtensionRepoRepository(implementation: ExtensionRepoRepositoryImpl): ExtensionRepoRepository = implementation

    // ANK -->
    @Provides
    @SingleIn(AppScope::class)
    fun bindPendingDownloadDeletionRepository(
        implementation: PendingDownloadDeletionRepositoryImpl,
    ): PendingDownloadDeletionRepository = implementation
    // ANK <--

    @Provides
    @SingleIn(AppScope::class)
    fun bindCustomButtonRepository(implementation: CustomButtonRepositoryImpl): CustomButtonRepository = implementation

    @Provides
    @SingleIn(AppScope::class)
    fun bindLibraryUpdateErrorWithRelationsRepository(implementation: LibraryUpdateErrorWithRelationsRepositoryImpl): LibraryUpdateErrorWithRelationsRepository = implementation

    @Provides
    @SingleIn(AppScope::class)
    fun bindLibraryUpdateErrorMessageRepository(implementation: LibraryUpdateErrorMessageRepositoryImpl): LibraryUpdateErrorMessageRepository = implementation

    @Provides
    @SingleIn(AppScope::class)
    fun bindLibraryUpdateErrorRepository(implementation: LibraryUpdateErrorRepositoryImpl): LibraryUpdateErrorRepository = implementation

    @Provides
    fun provideFilterSerializer(): FilterSerializer = FilterSerializer()

    @Provides
    @SingleIn(AppScope::class)
    fun bindMangaMergeRepository(implementation: MangaMergeRepositoryImpl): MangaMergeRepository = implementation

    @Provides
    @SingleIn(AppScope::class)
    fun bindSavedSearchRepository(implementation: SavedSearchRepositoryImpl): SavedSearchRepository = implementation

    @Provides
    @SingleIn(AppScope::class)
    fun bindFeedSavedSearchRepository(implementation: FeedSavedSearchRepositoryImpl): FeedSavedSearchRepository = implementation
}
// ANK <--
