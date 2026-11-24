// AY -->
package tachiyomi.domain.season.interactor

import dev.zacsweers.metro.Inject
import tachiyomi.domain.anime.model.Anime

/* ANK --> */ @Inject /* ANK <-- */
class ShouldUpdateDbSeason {
    fun await(dbSeason: Anime, sourceSeason: Anime): Boolean {
        // ANK -->
        return dbSeason.ogTitle != sourceSeason.title ||
            // ANK <--
            dbSeason.seasonNumber != sourceSeason.seasonNumber ||
            dbSeason.seasonSourceOrder != sourceSeason.seasonSourceOrder
    }
}
// <-- AY
