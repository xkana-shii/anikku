package eu.kanade.tachiyomi.ui.player

// ANK -->
/**
 * Names the selected audio and subtitle tracks in a way that outlives the process, so a player the system killed
 * selects them again when the episode reloads. mpv's track ids are only valid for one load, so a track is named by
 * what identifies it in the next one: an embedded track by its id, language and title, an external one by its url.
 */
internal object TrackRestore {

    /** Saved when no track of the kind was selected. */
    const val NONE = "none"

    /**
     * The key of the track of [type] mpv selected as [id], or [NONE]; null when it is not in [tracks] yet.
     * mpv numbers video, audio and subtitle tracks separately, so an id alone names up to three of them.
     */
    fun keyOf(id: Int?, type: String, tracks: List<TrackNode>, externalUrls: List<String>): String? {
        if (id == null) return NONE
        val node = tracks.firstOrNull { it.type == type && it.id == id } ?: return null
        val tagged = node.title?.takeIf { it.startsWith(VideoTrack.TRACK_TITLE_TAG) }
        if (tagged != null) {
            val index = tagged.substringAfter("=").toIntOrNull() ?: return null
            return externalUrls.getOrNull(index)?.let { "$EXTERNAL$it" }
        }
        return "$INTERNAL${node.id}|${node.lang.orEmpty()}|${node.title.orEmpty()}"
    }

    /**
     * The track to select for the saved [key] among [candidates]: none for [NONE], and [fallback] (the preferred
     * track) when nothing was saved or the saved track is gone.
     */
    fun choose(key: String?, candidates: List<VideoTrack>, fallback: () -> VideoTrack?): VideoTrack? {
        if (key == null) return fallback()
        if (key == NONE) return null
        return candidates.firstOrNull { keyOf(it) == key } ?: renumbered(key, candidates) ?: fallback()
    }

    /** The one embedded track with the saved language and title, when the reloaded file numbers it differently. */
    private fun renumbered(key: String, candidates: List<VideoTrack>): VideoTrack? {
        if (!key.startsWith(INTERNAL)) return null
        val name = key.substringAfter('|')
        // Neither a language nor a title: nothing tells one such track from another
        if (name == "|") return null
        return candidates.singleOrNull { it is VideoTrack.Internal && keyOf(it).substringAfter('|') == name }
    }

    private fun keyOf(track: VideoTrack): String = when (track) {
        is VideoTrack.External -> "$EXTERNAL${track.data.url}"
        is VideoTrack.Internal ->
            "$INTERNAL${track.data.id}|${track.data.lang.orEmpty()}|${track.data.title.orEmpty()}"
    }

    private const val INTERNAL = "i:"
    private const val EXTERNAL = "e:"
}
// ANK <--
