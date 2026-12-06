package eu.kanade.tachiyomi.ui.player

// ANK -->
/**
 * The decisions that keep one player alive across its screens and the background service, kept apart from the
 * Android classes that act on them so they can be tested.
 */
internal object PlayerLifecycle {

    /**
     * Whether the player outlives a [PlayerActivity] being destroyed: for a configuration change, and while the
     * background service plays on. A screen replaced by one for another anime always lets it go.
     */
    fun keepsPlayingAfterDestroy(
        replacedByAnotherAnime: Boolean,
        changingConfigurations: Boolean,
        playingInBackground: Boolean,
    ): Boolean = !replacedByAnotherAnime && (changingConfigurations || playingInBackground)

    /**
     * Whether a [PlayerBackgroundService] instance being destroyed has to close the player itself: the system stopped
     * it, as nothing asked for its end since it was created ([createdGeneration] is still [currentGeneration]) while
     * the player still wanted it ([playing]). A later instance started meanwhile must not be closed by an old one.
     */
    fun serviceStopClosesPlayer(playing: Boolean, createdGeneration: Int, currentGeneration: Int): Boolean =
        playing && createdGeneration == currentGeneration

    /** The hardware decoding to set aside while the player has no surface, or null when it decodes in software. */
    fun hwdecToPark(current: String?): String? = current?.takeIf { it.isNotEmpty() && it != "no" }

    /** The hardware decoding set aside by [hwdecToPark], as mpv's `user-data` gives it back (a JSON string). */
    fun hwdecToRestore(saved: String?): String? = saved?.removeSurrounding("\"")?.takeIf { it.isNotEmpty() }
}
// ANK <--
