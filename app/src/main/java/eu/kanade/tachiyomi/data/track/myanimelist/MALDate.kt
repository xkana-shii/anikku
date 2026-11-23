package eu.kanade.tachiyomi.data.track.myanimelist

import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Locale

// ANK -->
/**
 * Parses a MyAnimeList date, which may omit the day or month. Missing parts resolve to the first
 * day or month.
 *
 * @return the epoch time in the device time zone, or null if the date is not in a supported format.
 */
internal fun parseMalDate(isoDate: String): Long? {
    val pattern = when (isoDate.length) {
        10 -> "yyyy-MM-dd"
        7 -> "yyyy-MM"
        4 -> "yyyy"
        else -> return null
    }
    return try {
        SimpleDateFormat(pattern, Locale.US)
            .apply { isLenient = false }
            .parse(isoDate)
            ?.time
    } catch (_: ParseException) {
        null
    }
}
// ANK <--
