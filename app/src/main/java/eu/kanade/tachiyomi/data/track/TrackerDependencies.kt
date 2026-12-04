package eu.kanade.tachiyomi.data.track

import android.app.Application
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.domain.track.interactor.AddTracks
import eu.kanade.domain.track.service.TrackPreferences
import eu.kanade.tachiyomi.network.NetworkHelper
import kotlinx.serialization.json.Json
import tachiyomi.domain.source.service.SourceManager
import tachiyomi.domain.track.interactor.InsertTrack

// ANK -->
/**
 * What the trackers use from the graph, injected once into [TrackerManager] and handed to each tracker.
 * [addTracks] is lazy because it needs the tracker manager itself.
 */
@Inject
@SingleIn(AppScope::class)
class TrackerDependencies(
    val application: Application,
    val trackPreferences: TrackPreferences,
    val networkService: NetworkHelper,
    val json: Json,
    val sourceManager: SourceManager,
    val insertTrack: InsertTrack,
    addTracks: Lazy<AddTracks>,
) {
    val addTracks: AddTracks by addTracks
}
// ANK <--
