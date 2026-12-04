package eu.kanade.tachiyomi.data.track

import eu.kanade.tachiyomi.data.track.anilist.Anilist
import eu.kanade.tachiyomi.data.track.bangumi.Bangumi
import eu.kanade.tachiyomi.data.track.jellyfin.Jellyfin
import eu.kanade.tachiyomi.data.track.kitsu.Kitsu
import eu.kanade.tachiyomi.data.track.myanimelist.MyAnimeList
import eu.kanade.tachiyomi.data.track.shikimori.Shikimori
import eu.kanade.tachiyomi.data.track.simkl.Simkl
import kotlinx.coroutines.flow.combine

// ANK: trackers get their dependencies from the graph
class TrackerManager(deps: TrackerDependencies) {

    companion object {
        const val MYANIMELIST = 1L
        const val ANILIST = 2L
        const val KITSU = 3L
        const val SHIKIMORI = 4L
        const val BANGUMI = 5L
        const val SIMKL = 101L
        const val JELLYFIN = 102L
    }

    val myAnimeList = MyAnimeList(MYANIMELIST, deps)
    val aniList = Anilist(ANILIST, deps)
    val kitsu = Kitsu(KITSU, deps)
    val shikimori = Shikimori(SHIKIMORI, deps)
    val bangumi = Bangumi(BANGUMI, deps)
    val simkl = Simkl(SIMKL, deps)
    private val jellyfin = Jellyfin(JELLYFIN, deps)

    val trackers: List<BaseTracker> = listOf(
        myAnimeList,
        aniList,
        kitsu,
        shikimori,
        bangumi,
        simkl,
        jellyfin,
    )

    fun loggedInTrackers() = trackers.filter { it.isLoggedIn }

    fun loggedInTrackersFlow() = combine(trackers.map { it.isLoggedInFlow }) {
        it.mapIndexedNotNull { index, isLoggedIn ->
            if (isLoggedIn) trackers[index] else null
        }
    }

    fun get(id: Long) = trackers.find { it.id == id }

    fun getAll(ids: Set<Long>) = trackers.filter { it.id in ids }
}
